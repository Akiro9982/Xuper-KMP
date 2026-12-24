package com.xuperclean.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reloj, renovación de token, discontinuidad, segmentos paralelos y rangos. */
class LiveHlsProxyHardeningTest {

    private val authBase = "sign_type=cfl&link=cf&expired=9999999999&token=ABCDEF0123456789ABCDEF0123456789"
    private val license = "app_id=com.android.msandroid&scheme=md5-01&token=LIC123"

    private fun get(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 10_000
        val code = c.responseCode
        val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        c.disconnect()
        return code to bytes.decodeToString()
    }

    private fun httpDate(ms: Long): String =
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("GMT") }
            .format(Date(ms))

    private fun momentOf(auth: String): Long? =
        Regex("start_moment=(\\d+)").find(auth)?.groupValues?.get(1)?.toLongOrNull()

    private fun responder(ex: HttpExchange, code: Int, texto: String, tipo: String) {
        val bytes = texto.toByteArray()
        ex.responseHeaders.add("Content-Type", tipo)
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
    }

    @Test
    fun `recalibra el reloj con el Date del CDN y supera el 409 por desfase`() {
        val playlist = "#EXTM3U\n#EXTINF:6.0,\nseg1.ts\n"
        val hits = AtomicInteger(0)
        val momentos = mutableListOf<Long>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/live/chan.m3u8") { ex ->
            val auth = ex.requestHeaders.getFirst("Content-Auth").orEmpty()
            val moment = momentOf(auth)
            if (moment != null) synchronized(momentos) { momentos += moment }
            hits.incrementAndGet()
            val serverNow = System.currentTimeMillis()
            ex.responseHeaders.set("Date", httpDate(serverNow))
            // El CDN rechaza firmas con más de 8 s de diferencia con su reloj.
            val desfasado = moment == null || kotlin.math.abs(moment - serverNow) > 8_000
            if (desfasado) {
                responder(ex, 409, "clock", "text/plain")
            } else {
                responder(ex, 200, playlist, "application/vnd.apple.mpegurl")
            }
        }
        server.executor = Executors.newCachedThreadPool()
        server.start()
        // El reloj del equipo está 30 s adelantado.
        val proxy = LiveHlsProxy(nowMs = { System.currentTimeMillis() + 30_000 }, sleepMs = {})
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val url = proxy.urlFor(listOf(LiveCdnSource("$base/live/chan.m3u8", authBase, license)))
            val (code, body) = get(url)
            assertEquals(200, code)
            assertTrue(body.startsWith("#EXTM3U"))
            assertEquals(2, hits.get(), "debe rechazar una vez por reloj y reintentar re-firmado")
            assertEquals(2, momentos.size)
            assertTrue(kotlin.math.abs(momentos[1] - System.currentTimeMillis()) < 8_000)
        } finally {
            proxy.close()
            server.stop(0)
        }
    }

    @Test
    fun `renueva las fuentes cuando el CDN insiste en 409 tras re-firmar`() {
        val caido = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val caidoHits = AtomicInteger(0)
        caido.createContext("/live/chan.m3u8") { ex ->
            caidoHits.incrementAndGet()
            ex.responseHeaders.set("Date", httpDate(System.currentTimeMillis()))
            responder(ex, 409, "token vencido", "text/plain")
        }
        caido.start()
        val sano = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val sanoHits = AtomicInteger(0)
        sano.createContext("/live/chan.m3u8") { ex ->
            sanoHits.incrementAndGet()
            ex.responseHeaders.set("Date", httpDate(System.currentTimeMillis()))
            responder(ex, 200, "#EXTM3U\n#EXTINF:6.0,\nseg1.ts\n", "application/vnd.apple.mpegurl")
        }
        sano.start()
        val refrescos = AtomicInteger(0)
        val proxy = LiveHlsProxy(nowMs = { System.currentTimeMillis() }, sleepMs = {})
        try {
            val baseCaido = "http://127.0.0.1:${caido.address.port}"
            val baseSano = "http://127.0.0.1:${sano.address.port}"
            val url = proxy.urlFor(listOf(LiveCdnSource("$baseCaido/live/chan.m3u8", authBase, license))) {
                refrescos.incrementAndGet()
                listOf(LiveCdnSource("$baseSano/live/chan.m3u8", authBase, license))
            }
            val (code, body) = get(url)
            assertEquals(200, code)
            assertTrue(body.startsWith("#EXTM3U"))
            assertEquals(1, refrescos.get())
            assertEquals(2, caidoHits.get())
            assertTrue(sanoHits.get() >= 1)
        } finally {
            proxy.close()
            caido.stop(0)
            sano.stop(0)
        }
    }

    @Test
    fun `al rotar de CDN inserta EXT-X-DISCONTINUITY en el siguiente manifiesto`() {
        val cdn1 = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val fail1 = AtomicReference(false)
        cdn1.createContext("/live/chan.m3u8") { ex ->
            if (fail1.get()) responder(ex, 500, "caido", "text/plain")
            else responder(ex, 200, "#EXTM3U\n#EXTINF:6.0,\nseg1.ts\n", "application/vnd.apple.mpegurl")
        }
        cdn1.start()
        val cdn2 = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        cdn2.createContext("/live/chan.m3u8") { ex ->
            responder(ex, 200, "#EXTM3U\n#EXTINF:6.0,\nhttps://cdn2.example/live/seg1.ts\n", "application/vnd.apple.mpegurl")
        }
        cdn2.start()
        val proxy = LiveHlsProxy(nowMs = { System.currentTimeMillis() }, sleepMs = {})
        try {
            val url = proxy.urlFor(
                listOf(
                    LiveCdnSource("http://127.0.0.1:${cdn1.address.port}/live/chan.m3u8", authBase, license),
                    LiveCdnSource("http://127.0.0.1:${cdn2.address.port}/live/chan.m3u8", authBase, license),
                ),
            )
            val (code1, first) = get(url)
            assertEquals(200, code1)
            assertTrue(!first.contains("#EXT-X-DISCONTINUITY"))

            fail1.set(true)
            val (code2, second) = get(url)
            assertEquals(200, code2)
            assertTrue(second.contains("#EXT-X-DISCONTINUITY"), "faltó la discontinuidad: $second")
            val iDisc = second.lines().indexOf("#EXT-X-DISCONTINUITY")
            val iSeg = second.lines().indexOfFirst { it.startsWith("http://127.0.0.1:") }
            assertEquals(iSeg, iDisc + 1)
        } finally {
            proxy.close()
            cdn1.stop(0)
            cdn2.stop(0)
        }
    }

    @Test
    fun `un segmento lento se gana con un intento de respaldo en paralelo`() {
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/live/chan.m3u8") { ex ->
            responder(ex, 200, "#EXTM3U\n#EXTINF:6.0,\nslow.ts\n", "application/vnd.apple.mpegurl")
        }
        server.createContext("/live/slow.ts") { ex ->
            val n = hits.incrementAndGet()
            if (n == 1) {
                Thread.sleep(3_000)
                runCatching { responder(ex, 200, "LENTO", "video/mp2t") }
            } else {
                responder(ex, 200, "RAPIDO", "video/mp2t")
            }
        }
        server.executor = Executors.newCachedThreadPool()
        server.start()
        val proxy = LiveHlsProxy(
            nowMs = { System.currentTimeMillis() },
            sleepMs = {},
            spareDelaysMs = listOf(150L),
        )
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val url = proxy.urlFor(listOf(LiveCdnSource("$base/live/chan.m3u8", authBase, license)))
            val (_, playlist) = get(url)
            val seg = playlist.lines().first { it.startsWith("http://127.0.0.1:") }
            val t0 = System.currentTimeMillis()
            val (code, body) = get(seg)
            val ms = System.currentTimeMillis() - t0
            assertEquals(200, code)
            assertEquals("RAPIDO", body)
            assertTrue(ms < 2_000, "el respaldo tardó demasiado: ${ms}ms")
            assertTrue(hits.get() >= 2)
        } finally {
            proxy.close()
            server.stop(0)
        }
    }

    @Test
    fun `reanuda un segmento cortado a mitad con Range y entrega el contenido completo`() {
        // Servidor crudo: primer tramo 5 de 10 bytes y cierre abrupto; el reintento con Range devuelve el resto.
        val raw = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val ranges = mutableListOf<String>()
        val hilo = Thread {
            while (!raw.isClosed) {
                val sock = runCatching { raw.accept() }.getOrNull() ?: break
                Thread {
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        var range = ""
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.lowercase().startsWith("range:")) range = line.substringAfter(":").trim()
                        }
                        synchronized(ranges) { ranges += range }
                        val out = s.getOutputStream()
                        if (range.contains("bytes=5-")) {
                            out.write(
                                ("HTTP/1.1 206 Partial Content\r\n" +
                                    "Content-Type: video/mp2t\r\n" +
                                    "Content-Range: bytes 5-9/10\r\n" +
                                    "Content-Length: 5\r\n" +
                                    "Connection: close\r\n\r\n56789").toByteArray(),
                            )
                        } else {
                            out.write(
                                ("HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: video/mp2t\r\n" +
                                    "Content-Length: 10\r\n" +
                                    "Connection: close\r\n\r\n01234").toByteArray(),
                            )
                        }
                        out.flush()
                    }
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }
        hilo.start()

        val segUrl = "http://127.0.0.1:${raw.localPort}/seg.ts"
        val playlistServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val playlistBase = AtomicReference("")
        playlistServer.createContext("/live/chan.m3u8") { ex ->
            responder(ex, 200, "#EXTM3U\n#EXTINF:6.0,\n$segUrl\n", "application/vnd.apple.mpegurl")
        }
        playlistServer.start()
        playlistBase.set("http://127.0.0.1:${playlistServer.address.port}/live/chan.m3u8")
        val proxy = LiveHlsProxy(nowMs = { System.currentTimeMillis() }, sleepMs = {})
        try {
            val url = proxy.urlFor(listOf(LiveCdnSource(playlistBase.get(), authBase, license)))
            val (_, playlist) = get(url)
            val seg = playlist.lines().first { it.startsWith("http://127.0.0.1:") }
            val (code, body) = get(seg)
            assertEquals(200, code)
            assertEquals("0123456789", body)
            assertTrue(synchronized(ranges) { ranges.any { it.contains("bytes=5-") } }, "no pidió Range: $ranges")
        } finally {
            proxy.close()
            playlistServer.stop(0)
            raw.close()
        }
    }
}
