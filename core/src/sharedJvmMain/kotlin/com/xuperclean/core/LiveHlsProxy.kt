package com.xuperclean.core

import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Un CDN del directo tal como lo necesita el proxy: playlist, auth y licencia. */
public data class LiveCdnSource(
    val playlistUrl: String,
    val authBase: String,
    val license: String,
)

/**
 * Proxy HLS local para el directo. Solo escucha en `127.0.0.1`, así que no queda
 * expuesto a la red local.
 *
 * Para qué sirve: el `Content-Auth` del CDN caduca en segundos y cada segmento
 * necesita una firma `sign2` nueva. El proxy pide la playlist, reescribe sus URIs
 * con [LivePlaylistPolicy] para que los segmentos vuelvan a pasar por él, firma
 * cada petición al CDN con el momento actual y reintenta un segmento que el borde
 * todavía no publicó. Si un CDN no contesta, prueba el siguiente; si ninguno sirve,
 * el reproductor recibe 502 (nunca un 200 vacío).
 *
 * Endurecimiento portado del cliente webOS:
 *
 * - **Reloj por host**: el `Date` de cada respuesta del CDN (manifiesto y
 *   segmentos pueden ser hosts distintos con desfases distintos) se usa para
 *   corregir `start_moment` y evitar los 409 por reloj desfasado.
 * - **Renovación de token**: si un 401/403/409/451 persiste tras re-firmar con
 *   el reloj corregido, se pide una lista nueva de fuentes con
 *   [urlFor] y se reintenta con la firma fresca.
 * - **Rotación de CDN**: al cambiar de host a mitad de reproducción se inserta
 *   `#EXT-X-DISCONTINUITY` en el siguiente manifiesto.
 * - **Segmentos en paralelo**: si el CDN tarda en contestar un segmento, se
 *   lanzan intentos de respaldo y gana el primero que responda.
 * - **Reanudación por rangos**: si la conexión se corta a mitad de un segmento,
 *   se reanuda con `Range: bytes=<enviado>-` sin cerrar la respuesta al
 *   reproductor (hasta [MAX_RESUMES] veces).
 *
 * Es opcional: el camino directo del reproductor (`XuperRepository.liveStreams`)
 * no cambia.
 */
public class LiveHlsProxy(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
    private val spareDelaysMs: List<Long> = listOf(2_500L, 2_000L),
) : AutoCloseable {

    @Volatile private var server: ServerSocket? = null
    @Volatile private var running = false
    @Volatile private var token: String = ""
    @Volatile private var sources: List<LiveCdnSource> = emptyList()
    @Volatile private var activeSource: LiveCdnSource? = null
    @Volatile private var activeHost: String? = null
    @Volatile private var pendingDiscontinuity: Boolean = false
    @Volatile private var refreshSources: (() -> List<LiveCdnSource>?)? = null

    private val skewByHost = ConcurrentHashMap<String, Long>()
    private val pool = Executors.newCachedThreadPool { r ->
        Thread(r, "xuper-live-proxy").apply { isDaemon = true }
    }

    public val port: Int get() = server?.localPort ?: -1

    @Synchronized
    public fun start(): Int {
        server?.let { if (running && !it.isClosed) return it.localPort }
        val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = socket
        running = true
        if (token.isEmpty()) token = generateToken()
        Thread {
            while (running && !socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                Thread { handle(client) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        return socket.localPort
    }

    @Synchronized
    override fun close() {
        running = false
        runCatching { server?.close() }
        server = null
        sources = emptyList()
        activeSource = null
        activeHost = null
        refreshSources = null
        runCatching { pool.shutdownNow() }
    }

    /**
     * Registra los CDN del canal y devuelve la URL local que se entrega al reproductor.
     * [refreshSources] se llama si el CDN rechaza la firma incluso después de
     * recalibrar el reloj: debe devolver fuentes nuevas (resolviendo el canal de
     * nuevo en el portal) o null si no hay.
     */
    @Synchronized
    public fun urlFor(
        candidates: List<LiveCdnSource>,
        refreshSources: (() -> List<LiveCdnSource>?)? = null,
    ): String {
        require(candidates.isNotEmpty()) { "sin CDN para el canal" }
        sources = candidates
        activeSource = null
        activeHost = null
        pendingDiscontinuity = false
        this.refreshSources = refreshSources
        if (port <= 0) start()
        return "http://127.0.0.1:$port/live.m3u8?t=$token"
    }

    private fun generateToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun handle(client: Socket) = client.use { socket ->
        runCatching {
            val reader = socket.getInputStream().bufferedReader()
            val requestLine = reader.readLine() ?: return@runCatching
            val path = requestLine.split(" ").getOrNull(1) ?: return@runCatching
            val out = socket.getOutputStream()
            if (!hasValidToken(path)) {
                writeEmpty(out, "403 Forbidden")
                return@runCatching
            }
            when {
                path.startsWith("/live.m3u8") -> servePlaylist(out)
                path.startsWith("/seg?") -> serveSegment(path, out)
                else -> writeEmpty(out, "404 Not Found")
            }
        }
    }

    private fun hasValidToken(path: String): Boolean {
        val query = path.substringAfter('?', "")
        val given = query.split('&')
            .firstOrNull { it.startsWith("t=") }
            ?.substringAfter("t=")
            .orEmpty()
        return token.isNotEmpty() && given == token
    }

    private fun writeEmpty(out: OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host }.getOrNull()?.lowercase()
            ?: runCatching { URL(url).host }.getOrNull()?.lowercase()
            ?: ""

    /** Host y puerto: dos CDN en el mismo host con puertos distintos son CDN distintos. */
    private fun authorityOf(url: String): String =
        runCatching { URI(url).authority }.getOrNull()?.lowercase()?.takeIf { it.isNotEmpty() } ?: hostOf(url)

    private fun skewFor(host: String): Long = skewByHost[host] ?: 0L

    /** Ajusta el reloj del host con el header `Date` que acaba de responder. */
    private fun noteClock(url: String, conn: HttpURLConnection) {
        val host = hostOf(url)
        if (host.isEmpty()) return
        val serverDate = LiveCdnClock.parseServerDate(conn.getHeaderField("Date")) ?: return
        val skew = LiveCdnClock.skewMs(serverDate, nowMs())
        // Un desfase absurdo (respuesta corrupta) no debe fijar la firma.
        if (skew in -86_400_000L..86_400_000L) skewByHost[host] = skew
    }

    private fun open(
        url: String,
        source: LiveCdnSource,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpURLConnection {
        val host = hostOf(url)
        val moment = LiveCdnClock.signMoment(nowMs(), skewFor(host))
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            StreamBuilder.liveHeaders(source.authBase, source.license, moment).forEach { (k, v) ->
                setRequestProperty(k, v)
            }
            setRequestProperty("X-Buffer", "0")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
    }

    private fun orderedSources(): List<LiveCdnSource> {
        val actual = activeSource
        val lista = sources
        if (actual == null || actual !in lista) return lista
        return listOf(actual) + lista.filter { it != actual }
    }

    private fun refreshSourcesNow(): List<LiveCdnSource>? {
        val cb = refreshSources ?: return null
        val fresh = runCatching { cb() }.getOrNull() ?: return null
        if (fresh.isEmpty()) return null
        synchronized(this) {
            sources = fresh
            activeSource = null
            activeHost = null
        }
        return fresh
    }

    private class Attempt(val code: Int, val conn: HttpURLConnection?)

    private fun servePlaylist(out: OutputStream) {
        val base = "http://127.0.0.1:$port"
        for (original in orderedSources()) {
            var source = original
            var authRetried = false
            var refreshTried = false
            var cuerpo: String? = null
            while (true) {
                val conn = runCatching { open(source.playlistUrl, source) }.getOrNull() ?: break
                val code = runCatching { conn.responseCode }.getOrDefault(-1)
                noteClock(source.playlistUrl, conn)
                val body = if (code in 200..299) {
                    runCatching { conn.inputStream.bufferedReader().use { it.readText() } }.getOrNull()
                } else {
                    null
                }
                runCatching { conn.disconnect() }
                if (body != null) {
                    cuerpo = body
                    break
                }
                if (!LivePlaylistPolicy.isAuthRejection(code)) break
                if (!authRetried) {
                    authRetried = true
                    continue
                }
                if (!refreshTried) {
                    refreshTried = true
                    val fresh = refreshSourcesNow() ?: break
                    source = fresh.firstOrNull { authorityOf(it.playlistUrl) == authorityOf(source.playlistUrl) } ?: fresh.first()
                    continue
                }
                break
            }
            if (cuerpo == null) continue
            val origen = authorityOf(source.playlistUrl)
            if (activeHost != null && activeHost != origen) pendingDiscontinuity = true
            activeHost = origen
            activeSource = source
            val reescrita = LivePlaylistPolicy.proxify(
                cuerpo,
                source.playlistUrl,
                base,
                token,
                insertDiscontinuity = pendingDiscontinuity,
            )
            pendingDiscontinuity = false
            val bytes = reescrita.toByteArray()
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                    "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            out.write(bytes)
            out.flush()
            return
        }
        writeEmpty(out, "502 Bad Gateway")
    }

    private fun serveSegment(path: String, out: OutputStream) {
        val encoded = path.substringAfter("u=", "").substringBefore('&')
        val url = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
        if (url.isNullOrBlank()) {
            writeEmpty(out, "404 Not Found")
            return
        }
        for (original in orderedSources()) {
            var source = original
            var authRetried = false
            var refreshTried = false
            var tries = 0
            while (true) {
                val candidate = if (source == activeSource || activeSource == null) url else swapAuthority(url, source.playlistUrl)
                val attempt = attemptWithSpares(candidate, source)
                if (attempt.code in 200..299 && attempt.conn != null) {
                    val origen = authorityOf(source.playlistUrl)
                    if (activeHost != null && activeHost != origen) pendingDiscontinuity = true
                    activeHost = origen
                    activeSource = source
                    streamSegment(candidate, source, attempt.conn, out)
                    return
                }
                if (LivePlaylistPolicy.isAuthRejection(attempt.code)) {
                    if (!authRetried) {
                        authRetried = true
                        continue
                    }
                    if (!refreshTried) {
                        refreshTried = true
                        val fresh = refreshSourcesNow()
                        if (fresh != null) {
                            source = fresh.firstOrNull { authorityOf(it.playlistUrl) == authorityOf(source.playlistUrl) } ?: fresh.first()
                            continue
                        }
                    }
                    break
                }
                tries++
                if (!LivePlaylistPolicy.shouldRetrySegment(attempt.code) || tries >= LivePlaylistPolicy.SEGMENT_ATTEMPTS) break
                runCatching { sleepMs(LivePlaylistPolicy.SEGMENT_WAIT_MS) }
            }
        }
        val status = LivePlaylistPolicy.statusForPlayer(404)
        writeEmpty(out, if (status == 502) "502 Bad Gateway" else "404 Not Found")
    }

    private fun openAndRead(url: String, source: LiveCdnSource, headers: Map<String, String> = emptyMap()): Attempt {
        var conn: HttpURLConnection? = null
        return try {
            conn = open(url, source, headers)
            val code = conn.responseCode
            noteClock(url, conn)
            if (code in 200..299) {
                Attempt(code, conn)
            } else {
                runCatching { conn.disconnect() }
                Attempt(code, null)
            }
        } catch (_: Exception) {
            runCatching { conn?.disconnect() }
            Attempt(0, null)
        }
    }

    /**
     * Pide una petición y, si tarda más que cada entrada de [spareDelaysMs],
     * lanza intentos de respaldo en paralelo. Gana la primera respuesta con
     * código HTTP; las conexiones perdedoras se cierran.
     */
    private fun attemptWithSpares(url: String, source: LiveCdnSource, headers: Map<String, String> = emptyMap()): Attempt {
        val abiertas = ConcurrentLinkedQueue<HttpURLConnection>()
        val cs = ExecutorCompletionService<Attempt>(pool)
        fun submit() {
            cs.submit {
                var conn: HttpURLConnection? = null
                try {
                    conn = open(url, source, headers)
                    abiertas.add(conn)
                    val code = conn.responseCode
                    noteClock(url, conn)
                    if (code in 200..299) {
                        Attempt(code, conn)
                    } else {
                        runCatching { conn.disconnect() }
                        Attempt(code, null)
                    }
                } catch (_: Exception) {
                    runCatching { conn?.disconnect() }
                    Attempt(0, null)
                }
            }
        }
        submit()
        var pendientes = 1
        var spare = 0
        var result: Attempt? = null
        while (pendientes > 0 && result == null) {
            val espera = if (spare < spareDelaysMs.size) spareDelaysMs[spare] else connectTimeoutMs + readTimeoutMs.toLong()
            val future = cs.poll(espera, TimeUnit.MILLISECONDS)
            if (future == null) {
                if (spare < spareDelaysMs.size) {
                    submit()
                    pendientes++
                    spare++
                    continue
                }
                break
            }
            pendientes--
            val attempt = runCatching { future.get() }.getOrNull()
            if (attempt != null && attempt.code != 0) {
                result = attempt
                break
            }
        }
        val ganadora = result?.conn
        abiertas.forEach { conn ->
            if (conn !== ganadora) runCatching { conn.disconnect() }
        }
        return result ?: Attempt(0, null)
    }

    /**
     * Copia el segmento al reproductor y, si el CDN corta la conexión a mitad,
     * reanuda con `Range: bytes=<enviado>-` hasta [MAX_RESUMES] veces sin cerrar
     * la respuesta HTTP ya empezada.
     */
    private fun streamSegment(url: String, source: LiveCdnSource, firstConn: HttpURLConnection, out: OutputStream) {
        try {
            out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            var conn = firstConn
            var sent = 0L
            var resumes = 0
            var skip = 0L
            while (true) {
                var failed = false
                val esperado = runCatching { conn.contentLengthLong }.getOrDefault(-1L)
                var leidos = 0L
                try {
                    val input = conn.inputStream
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        leidos += n
                        var chunk = n
                        var desde = 0
                        if (skip > 0) {
                            if (skip >= chunk) {
                                skip -= chunk
                                continue
                            }
                            desde = skip.toInt()
                            skip = 0
                            chunk -= desde
                        }
                        out.write(buf, desde, chunk)
                        out.flush()
                        sent += chunk
                    }
                    if (esperado > 0 && leidos < esperado) failed = true
                } catch (_: IOException) {
                    failed = true
                }
                runCatching { conn.disconnect() }
                if (!failed) break
                if (resumes >= MAX_RESUMES) break
                resumes++
                val next = attemptWithSpares(url, source, mapOf("Range" to "bytes=$sent-"))
                if (next.conn == null) break
                conn = next.conn
                skip = if (next.code == 206) 0L else sent
            }
        } catch (_: IOException) {
            runCatching { firstConn.disconnect() }
        }
    }

    /** Cambia el host de un segmento por el del CDN candidato (misma ruta y query). */
    private fun swapAuthority(segmentUrl: String, playlistUrl: String): String = runCatching {
        val segmento = URI(segmentUrl)
        val base = URI(playlistUrl)
        URI(
            segmento.scheme ?: base.scheme,
            segmento.userInfo,
            base.host,
            base.port,
            segmento.path,
            segmento.query,
            segmento.fragment,
        ).toString()
    }.getOrDefault(segmentUrl)

    private companion object {
        const val MAX_RESUMES = 2
    }
}
