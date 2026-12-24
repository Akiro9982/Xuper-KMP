package com.xuperclean.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Proxy HLS real contra un CDN falso en loopback: sin red, sin ventanas. */
class LiveHlsProxyTest {

    private class FakeCdn {
        val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val authHeaders = mutableListOf<String>()
        val bufferHeaders = mutableListOf<String>()
        val segmentHits = AtomicInteger(0)
        val lateHits = AtomicInteger(0)
        var playlistStatus = 200
        var failPlaylist = false
        var segmentFailFirst = 0
        var segmentAlwaysFail = listOf<String>()

        val base: String get() = "http://127.0.0.1:${server.address.port}"

        fun start(): FakeCdn {
            server.createContext("/live/chan.m3u8") { ex ->
                registrar(ex)
                if (failPlaylist) {
                    responder(ex, 500, "fallo", "text/plain")
                } else {
                    responder(
                        ex,
                        playlistStatus,
                        "#EXTM3U\n#EXTINF:6.0,\nseg1.ts\n#EXTINF:6.0,\nlate.ts\n",
                        "application/vnd.apple.mpegurl",
                    )
                }
            }
            server.createContext("/live/seg1.ts") { ex ->
                registrar(ex)
                segmentHits.incrementAndGet()
                if ("seg1.ts" in segmentAlwaysFail) responder(ex, 404, "", "video/mp2t")
                else responder(ex, 200, "SEGMENTO-OK", "video/mp2t")
            }
            server.createContext("/live/late.ts") { ex ->
                registrar(ex)
                val n = lateHits.incrementAndGet()
                when {
                    "late.ts" in segmentAlwaysFail -> responder(ex, 404, "no", "video/mp2t")
                    n <= segmentFailFirst -> responder(ex, 404, "aun no", "video/mp2t")
                    else -> responder(ex, 200, "TARDE-OK", "video/mp2t")
                }
            }
            server.start()
            return this
        }

        private fun registrar(ex: HttpExchange) {
            val auth = ex.requestHeaders.getFirst("Content-Auth").orEmpty()
            synchronized(authHeaders) { authHeaders += auth }
            synchronized(bufferHeaders) { bufferHeaders += ex.requestHeaders.getFirst("X-Buffer").orEmpty() }
        }

        private fun responder(ex: HttpExchange, code: Int, texto: String, tipo: String) {
            val bytes = texto.toByteArray()
            ex.responseHeaders.add("Content-Type", tipo)
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { if (bytes.isNotEmpty()) it.write(bytes) }
        }
    }

    private fun get(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 5_000
        val code = c.responseCode
        val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        c.disconnect()
        return code to bytes.decodeToString()
    }

    private val authBase = "sign_type=cfl&link=cf&expired=9999999999&token=ABCDEF0123456789ABCDEF0123456789"
    private val license = "app_id=com.android.msandroid&scheme=md5-01&token=LIC123"

    @Test
    fun `sirve la playlist proxificada y los segmentos con firma nueva por peticion`() {
        val cdn = FakeCdn().start()
        val proxy = LiveHlsProxy(nowMs = { contador.addAndGet(1_000L) }, sleepMs = {})
        try {
            val url = proxy.urlFor(listOf(LiveCdnSource("${cdn.base}/live/chan.m3u8", authBase, license)))
            val (codePlaylist, playlist) = get(url)
            assertEquals(200, codePlaylist)
            assertTrue(playlist.startsWith("#EXTM3U"))
            assertTrue(playlist.contains("127.0.0.1:${proxy.port}/seg?u="))
            val segs = playlist.lines().filter { it.startsWith("http://127.0.0.1:") }
            assertEquals(2, segs.size)

            val (codeSeg, body) = get(segs[0])
            assertEquals(200, codeSeg)
            assertEquals("SEGMENTO-OK", body)

            // Cada petición al CDN lleva Content-Auth firmado con un momento distinto.
            assertTrue(cdn.authHeaders.all { it.contains("sign2_method=sign_o3") && it.contains("sign2=") })
            assertEquals(2, cdn.authHeaders.size)
            val momentos = cdn.authHeaders.map { Regex("start_moment=(\\d+)").find(it)!!.groupValues[1] }
            assertNotEquals(momentos[0], momentos[1])
            // Y conserva el querystring del portal y X-Buffer: 0.
            assertTrue(cdn.authHeaders.all { it.startsWith(authBase) })
            assertTrue(cdn.bufferHeaders.all { it == "0" })
        } finally {
            proxy.close()
            cdn.server.stop(0)
        }
    }

    @Test
    fun `reintenta un segmento 404 hasta que el borde lo publica`() {
        val cdn = FakeCdn().apply { segmentFailFirst = 2 }.start()
        val proxy = LiveHlsProxy(nowMs = { 1_000L }, sleepMs = {})
        try {
            val url = proxy.urlFor(listOf(LiveCdnSource("${cdn.base}/live/chan.m3u8", authBase, license)))
            val (_, playlist) = get(url)
            val tarde = playlist.lines().first { it.startsWith("http://127.0.0.1:") && it.contains("late.ts") }
            val (code, body) = get(tarde)
            assertEquals(200, code)
            assertEquals("TARDE-OK", body)
            assertEquals(3, cdn.lateHits.get())
        } finally {
            proxy.close()
            cdn.server.stop(0)
        }
    }

    @Test
    fun `un segmento que no aparece responde 502 al reproductor`() {
        val cdn = FakeCdn().apply { segmentAlwaysFail = listOf("late.ts") }.start()
        val proxy = LiveHlsProxy(nowMs = { 1_000L }, sleepMs = {})
        try {
            val url = proxy.urlFor(listOf(LiveCdnSource("${cdn.base}/live/chan.m3u8", authBase, license)))
            val (_, playlist) = get(url)
            val tarde = playlist.lines().first { it.startsWith("http://127.0.0.1:") && it.contains("late.ts") }
            val (code, body) = get(tarde)
            assertEquals(502, code)
            assertTrue(body.isEmpty())
        } finally {
            proxy.close()
            cdn.server.stop(0)
        }
    }

    @Test
    fun `pasa al siguiente CDN si el primero falla`() {
        val caido = FakeCdn().apply { failPlaylist = true }.start()
        val sano = FakeCdn().start()
        val proxy = LiveHlsProxy(nowMs = { 1_000L }, sleepMs = {})
        try {
            val url = proxy.urlFor(
                listOf(
                    LiveCdnSource("${caido.base}/live/chan.m3u8", authBase, license),
                    LiveCdnSource("${sano.base}/live/chan.m3u8", authBase, license),
                ),
            )
            val (code, playlist) = get(url)
            assertEquals(200, code)
            assertTrue(playlist.contains("#EXTM3U"))
            assertTrue(sano.authHeaders.isNotEmpty())
        } finally {
            proxy.close()
            caido.server.stop(0)
            sano.server.stop(0)
        }
    }

    private companion object {
        val contador = AtomicLong(0)
    }
}
