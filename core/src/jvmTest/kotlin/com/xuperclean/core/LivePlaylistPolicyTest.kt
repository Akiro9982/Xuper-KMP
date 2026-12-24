package com.xuperclean.core

import java.net.URLDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LivePlaylistPolicyTest {

    @Test
    fun `un 404 se reintenta y cualquier fallo llega al reproductor como 502`() {
        assertTrue(LivePlaylistPolicy.shouldRetrySegment(404))
        assertTrue(LivePlaylistPolicy.shouldRetrySegment(503))
        assertFalse(LivePlaylistPolicy.shouldRetrySegment(403))
        assertEquals(200, LivePlaylistPolicy.statusForPlayer(200))
        assertEquals(502, LivePlaylistPolicy.statusForPlayer(404))
        assertEquals(502, LivePlaylistPolicy.statusForPlayer(403))
    }

    @Test
    fun `el cambio de CDN inserta una sola discontinuidad antes del primer segmento`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            seg1.ts
            #EXTINF:6.0,
            seg2.ts
        """.trimIndent()
        val salida = LivePlaylistPolicy.proxify(
            playlist,
            "https://cdn.example/live/chan.m3u8",
            "http://127.0.0.1:9999",
            insertDiscontinuity = true,
        )
        val lineas = salida.lines()
        assertEquals(1, lineas.count { it == "#EXT-X-DISCONTINUITY" })
        val iDisc = lineas.indexOf("#EXT-X-DISCONTINUITY")
        val iSeg = lineas.indexOfFirst { it.startsWith("http://127.0.0.1:9999/seg?u=") }
        assertEquals(iSeg, iDisc + 1)
    }

    @Test
    fun `un 409 o 403 cuenta como rechazo de firma y no como reintento de segmento`() {
        assertTrue(LivePlaylistPolicy.isAuthRejection(401))
        assertTrue(LivePlaylistPolicy.isAuthRejection(403))
        assertTrue(LivePlaylistPolicy.isAuthRejection(409))
        assertTrue(LivePlaylistPolicy.isAuthRejection(451))
        assertFalse(LivePlaylistPolicy.isAuthRejection(404))
    }

    @Test
    fun `la playlist reescribe segmentos absolutos, relativos y la clave`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example/key.bin"
            #EXTINF:6.0,
            https://cdn.example/live/seg1.ts
            #EXTINF:6.0,
            seg2.ts
            #EXTINF:6.0,
            //cdn2.example/live/seg3.ts
        """.trimIndent()
        val salida = LivePlaylistPolicy.proxify(
            playlist,
            "https://cdn.example/live/chan.m3u8",
            "http://127.0.0.1:9999",
        )
        val lineas = salida.lines()
        assertTrue(lineas.contains("#EXTM3U"))
        assertTrue(lineas.contains("#EXT-X-VERSION:3"))
        // Etiquetas sin URI pasan intactas.
        assertTrue(lineas.any { it == "#EXTINF:6.0," })
        // La URI de la clave se reescribe dentro de la etiqueta.
        assertTrue(lineas.any { it.startsWith("#EXT-X-KEY:") && it.contains("http://127.0.0.1:9999/seg?u=") })
        // Los tres segmentos quedan resueltos contra la URL base y proxificados.
        val segmentos = lineas.filter { it.startsWith("http://127.0.0.1:9999/seg?u=") }
        assertTrue(segmentos.size >= 3)
        val destinos = segmentos.map { URLDecoder.decode(it.substringAfter("u="), "UTF-8") }
        assertTrue("https://cdn.example/live/seg1.ts" in destinos)
        assertTrue("https://cdn.example/live/seg2.ts" in destinos)
        assertTrue("https://cdn2.example/live/seg3.ts" in destinos)
    }
}
