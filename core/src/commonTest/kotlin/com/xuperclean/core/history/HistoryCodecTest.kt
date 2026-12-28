package com.xuperclean.core.history

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryCodecTest {

    private fun muestra(revision: Long = 1L, positionMs: Long = 60_000L) = HistoryData(
        revision = revision,
        nextSequence = 2L,
        titles = listOf(
            HistoryTitle(
                id = "t1",
                kind = HistoryKind.SERIES,
                title = "Star vs. las fuerzas del mal",
                originalTitle = "Star vs. the Forces of Evil",
                identityKeys = listOf("star vs las fuerzas del mal", "star vs the forces of evil"),
                lastActivityAt = 5_000L,
                lastActivitySeq = 1L,
            ),
        ),
        episodes = listOf(
            HistoryEpisode(
                titleId = "t1",
                key = "s2e1",
                seasonNumber = 2,
                episodeNumber = 1,
                episodeIds = listOf("ep-s2-1"),
                episodeTitle = "Star vs. the Forces of Evil Season 2 - 1",
                positionMs = positionMs,
                durationMs = 1_360_000L,
                startedAt = 1_000L,
                lastWatchedAt = 5_000L,
                lastActivityAt = 5_000L,
                lastActivitySeq = 1L,
            ),
        ),
    )

    @Test
    fun `sha256 coincide con vectores conocidos`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HistorySha256.hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HistorySha256.hex("abc".encodeToByteArray()),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            HistorySha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
        )
    }

    @Test
    fun `codificar y decodificar conserva todos los campos`() {
        val original = muestra()
        val decoded = HistoryCodec.decode(HistoryCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `una suma incorrecta rechaza el archivo`() {
        val encoded = HistoryCodec.encode(muestra(positionMs = 60_000L))
        assertTrue(encoded.contains("\"positionMs\":60000"))
        val alterado = encoded.replace("\"positionMs\":60000", "\"positionMs\":60001")
        assertNull(HistoryCodec.decode(alterado))
    }

    @Test
    fun `archivo truncado o texto inválido se rechaza`() {
        val encoded = HistoryCodec.encode(muestra())
        assertNull(HistoryCodec.decode(encoded.dropLast(15)))
        assertNull(HistoryCodec.decode("no es json"))
        assertNull(HistoryCodec.decode(""))
        assertNull(HistoryCodec.decode(null))
    }

    @Test
    fun `una versión futura del formato se rechaza pero se reconoce como futura`() {
        val encoded = HistoryCodec.encode(muestra()).replace("\"schemaVersion\":1", "\"schemaVersion\":2")
        assertNull(HistoryCodec.decode(encoded))
        val inspection = HistoryCodec.inspect(encoded)
        assertTrue(inspection is HistoryCodec.Inspection.FutureVersion)
        assertEquals(2, (inspection as HistoryCodec.Inspection.FutureVersion).schemaVersion)
    }

    @Test
    fun `un archivo de versión futura con otro contenido no se confunde con dañado`() {
        val futuro = """{"schemaVersion":2,"checksum":"x","payload":{"schemaVersion":2,"nuevo":true}}"""
        val inspection = HistoryCodec.inspect(futuro)
        assertTrue(inspection is HistoryCodec.Inspection.FutureVersion)
        assertEquals(2, HistoryCodec.futureVersion(listOf(StoredHistory(HistoryStorage.MAIN, futuro))))
        assertNull(HistoryCodec.futureVersion(listOf(StoredHistory(HistoryStorage.MAIN, "roto"))))
    }

    @Test
    fun `se elige la copia válida con más revisión`() {
        val vieja = StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(muestra(revision = 1L)))
        val nueva = StoredHistory(HistoryStorage.TEMP, HistoryCodec.encode(muestra(revision = 3L)))
        val danada = StoredHistory(HistoryStorage.BACKUP, "{\"roto\":")
        val selected = HistoryCodec.selectBest(listOf(vieja, danada, nueva))
        assertNotNull(selected)
        assertEquals(HistoryStorage.TEMP, selected.source)
        assertEquals(3L, selected.data.revision)
    }

    @Test
    fun `ante empate manda el orden de los candidatos`() {
        val principal = StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(muestra(revision = 2L)))
        val respaldo = StoredHistory(HistoryStorage.BACKUP, HistoryCodec.encode(muestra(revision = 2L)))
        val selected = HistoryCodec.selectBest(listOf(principal, respaldo))
        assertNotNull(selected)
        assertEquals(HistoryStorage.MAIN, selected.source)
        assertNull(HistoryCodec.selectBest(listOf(StoredHistory(HistoryStorage.MAIN, "roto"))))
    }
}
