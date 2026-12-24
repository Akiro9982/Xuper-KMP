package com.xuperclean.core

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.security.SecureRandom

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
 * Es opcional: el camino directo del reproductor (`XuperRepository.liveStreams`)
 * no cambia.
 */
public class LiveHlsProxy(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
) : AutoCloseable {

    @Volatile private var server: ServerSocket? = null
    @Volatile private var running = false
    @Volatile private var token: String = ""
    @Volatile private var sources: List<LiveCdnSource> = emptyList()
    @Volatile private var activeSource: LiveCdnSource? = null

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
    }

    /** Registra los CDN del canal y devuelve la URL local que se entrega al reproductor. */
    @Synchronized
    public fun urlFor(candidates: List<LiveCdnSource>): String {
        require(candidates.isNotEmpty()) { "sin CDN para el canal" }
        sources = candidates
        activeSource = null
        if (port <= 0) start()
        return "http://127.0.0.1:$port/live.m3u8?t=$token"
    }

    private fun generateToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.hex()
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

    private fun writeEmpty(out: java.io.OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        out.flush()
    }

    private fun open(url: String, source: LiveCdnSource): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            StreamBuilder.liveHeaders(source.authBase, source.license, nowMs()).forEach { (k, v) ->
                setRequestProperty(k, v)
            }
            setRequestProperty("X-Buffer", "0")
        }

    private fun orderedSources(): List<LiveCdnSource> {
        val actual = activeSource
        val lista = sources
        if (actual == null || actual !in lista) return lista
        return listOf(actual) + lista.filter { it != actual }
    }

    private fun servePlaylist(out: java.io.OutputStream) {
        val base = "http://127.0.0.1:$port"
        for (source in orderedSources()) {
            val conexion = runCatching { open(source.playlistUrl, source) }.getOrNull() ?: continue
            val cuerpo = runCatching {
                conexion.inputStream.bufferedReader().use { if (conexion.responseCode == 200) it.readText() else null }
            }.getOrNull()
            conexion.disconnect()
            if (cuerpo == null) continue
            activeSource = source
            val reescrita = LivePlaylistPolicy.proxify(cuerpo, source.playlistUrl, base, token)
            val bytes = reescrita.toByteArray()
            out.write(
                ("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                    "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
            )
            out.write(bytes)
            out.flush()
            return
        }
        writeEmpty(out, "502 Bad Gateway")
    }

    private fun serveSegment(path: String, out: java.io.OutputStream) {
        val encoded = path.substringAfter("u=", "").substringBefore('&')
        val url = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
        if (url.isNullOrBlank()) {
            writeEmpty(out, "404 Not Found")
            return
        }
        for (source in orderedSources()) {
            val candidato = if (source == activeSource) url else swapAuthority(url, source.playlistUrl)
            val conexion = fetchSegment(candidato, source)
            if (conexion != null) {
                activeSource = source
                out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\n\r\n".toByteArray())
                runCatching { conexion.inputStream.copyTo(out, 64 * 1024) }
                conexion.disconnect()
                out.flush()
                return
            }
        }
        val status = LivePlaylistPolicy.statusForPlayer(404)
        writeEmpty(out, if (status == 502) "502 Bad Gateway" else "404 Not Found")
    }

    /** Pide un segmento con reintentos si el CDN aún no lo publicó; devuelve la conexión con 200. */
    private fun fetchSegment(url: String, source: LiveCdnSource): HttpURLConnection? {
        repeat(LivePlaylistPolicy.SEGMENT_ATTEMPTS) { attempt ->
            val conexion = runCatching { open(url, source) }.getOrNull() ?: return@repeat
            val status = runCatching { conexion.responseCode }.getOrDefault(-1)
            if (status in 200..299) return conexion
            conexion.disconnect()
            if (!LivePlaylistPolicy.shouldRetrySegment(status) || attempt == LivePlaylistPolicy.SEGMENT_ATTEMPTS - 1) {
                return null
            }
            runCatching { sleepMs(LivePlaylistPolicy.SEGMENT_WAIT_MS) }
        }
        return null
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
}
