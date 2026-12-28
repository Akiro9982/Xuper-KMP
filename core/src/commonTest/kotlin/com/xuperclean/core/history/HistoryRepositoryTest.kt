package com.xuperclean.core.history

import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryRepositoryTest {

    private class FakeStorage(initial: List<StoredHistory> = emptyList()) : HistoryStorage {
        val candidates = initial.toMutableList()
        val commits = mutableListOf<String>()
        var failCommits = 0
        var quarantined = false

        override fun readCandidates(): List<StoredHistory> = candidates.toList()

        override fun commit(text: String): Boolean {
            if (failCommits > 0) {
                failCommits--
                return false
            }
            val oldMain = candidates.firstOrNull { it.source == HistoryStorage.MAIN }?.text
            candidates.removeAll { it.source == HistoryStorage.MAIN || it.source == HistoryStorage.TEMP }
            if (oldMain != null) {
                candidates.removeAll { it.source == HistoryStorage.BACKUP }
                candidates.add(StoredHistory(HistoryStorage.BACKUP, oldMain))
            }
            candidates.add(0, StoredHistory(HistoryStorage.MAIN, text))
            commits += text
            return true
        }

        override fun quarantine() {
            quarantined = true
            candidates.clear()
        }
    }

    private fun pelicula(id: String, titulo: String = "Peli $id") = EpisodeIdentity(
        titleKind = HistoryKind.MOVIE,
        title = titulo,
        assetIds = listOf(id),
        episodeId = id,
    )

    private fun dataDeEjemplo(): HistoryData {
        var data = HistoryData()
        data = HistoryRules.recordProgress(
            data, pelicula("p1"), 60_000L, 3_600_000L,
            nowMs = 1_000L, newTitleId = { "t1" },
        )
        return data
    }

    @Test
    fun `carga el archivo principal válido sin escribir de más`() {
        val data = dataDeEjemplo()
        val storage = FakeStorage(listOf(StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(data))))
        val repo = HistoryRepository(storage, clock = { 9_000L }, newTitleId = { "t-nuevo" })
        assertEquals(HistoryLoadOutcome.LOADED, repo.loadOutcome)
        assertEquals(data, repo.state.value)
        assertTrue(storage.commits.isEmpty())
        assertFalse(storage.quarantined)
    }

    @Test
    fun `si el principal está dañado recupera el respaldo y lo guarda`() {
        val data = dataDeEjemplo()
        val storage = FakeStorage(
            listOf(
                StoredHistory(HistoryStorage.MAIN, "{\"roto\":"),
                StoredHistory(HistoryStorage.BACKUP, HistoryCodec.encode(data)),
            ),
        )
        val repo = HistoryRepository(storage, clock = { 9_000L }, newTitleId = { "t-nuevo" })
        assertEquals(HistoryLoadOutcome.RECOVERED, repo.loadOutcome)
        assertEquals(data, repo.state.value)
        assertEquals(1, storage.commits.size)
        val main = storage.candidates.single { it.source == HistoryStorage.MAIN }
        assertEquals(data, HistoryCodec.decode(main.text))
    }

    @Test
    fun `si todas las copias están dañadas las aparta sin borrarlas`() {
        val storage = FakeStorage(
            listOf(
                StoredHistory(HistoryStorage.MAIN, "{\"roto\":"),
                StoredHistory(HistoryStorage.TEMP, "{\"schemaVersion\":1"),
            ),
        )
        val repo = HistoryRepository(storage, clock = { 9_000L }, newTitleId = { "t-nuevo" })
        assertEquals(HistoryLoadOutcome.DAMAGED, repo.loadOutcome)
        assertTrue(repo.state.value.titles.isEmpty())
        assertTrue(storage.quarantined)
        assertTrue(storage.commits.isEmpty())
    }

    @Test
    fun `migra el JSON antiguo una sola vez y lo deja guardado en el archivo nuevo`() {
        val legacy = WatchHistory.encode(
            listOf(
                WatchProgress(
                    contentId = "ep1",
                    assetId = "serie-1",
                    name = "Una serie T1",
                    type = "0",
                    isSeries = true,
                    episodeId = "ep1",
                    episodeNumber = 1,
                    seasonNumber = 1,
                    positionMs = 60_000L,
                    durationMs = 1_360_000L,
                    updatedAt = 1_000L,
                ),
            ),
        )
        val storage = FakeStorage()
        val repo = HistoryRepository(
            storage,
            legacyRaw = legacy,
            clock = { 9_000L },
            newTitleId = { "t-migrada" },
        )
        assertEquals(HistoryLoadOutcome.MIGRATED, repo.loadOutcome)
        assertEquals(1, repo.state.value.titles.size)
        assertEquals(1, repo.state.value.episodes.size)
        assertEquals(1, storage.commits.size)
        assertEquals(repo.state.value, HistoryCodec.decode(storage.commits.single()))
        assertFalse(storage.quarantined)

        // Al reabrir, el archivo nuevo manda y el JSON antiguo no se vuelve a importar.
        val reabierto = HistoryRepository(
            storage,
            legacyRaw = legacy,
            clock = { 10_000L },
            newTitleId = { "t-otra" },
        )
        assertEquals(HistoryLoadOutcome.LOADED, reabierto.loadOutcome)
        assertEquals(repo.state.value, reabierto.state.value)
        assertEquals(1, storage.commits.size)
    }

    @Test
    fun `si el archivo nuevo está dañado pero el antiguo sirve se migra`() {
        val legacy = WatchHistory.encode(
            listOf(
                WatchProgress(
                    contentId = "p1",
                    assetId = "p1",
                    name = "Peli antigua",
                    type = "1",
                    isSeries = false,
                    positionMs = 120_000L,
                    durationMs = 3_600_000L,
                    updatedAt = 2_000L,
                ),
            ),
        )
        val storage = FakeStorage(listOf(StoredHistory(HistoryStorage.MAIN, "archivo roto")))
        val repo = HistoryRepository(storage, legacyRaw = legacy, clock = { 9_000L }, newTitleId = { "t-migrada" })
        assertEquals(HistoryLoadOutcome.MIGRATED, repo.loadOutcome)
        assertTrue(storage.quarantined)
        assertEquals("Peli antigua", repo.state.value.titles.single().title)
        assertEquals(1, storage.commits.size)
    }

    @Test
    fun `un fallo de escritura conserva el estado y flush reintenta`() {
        val storage = FakeStorage(
            listOf(StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(dataDeEjemplo()))),
        )
        val repo = HistoryRepository(storage, clock = { 5_000L }, newTitleId = { "t2" })
        storage.failCommits = 1
        val guardado = repo.recordProgress(pelicula("p2"), 60_000L, 3_600_000L)
        assertFalse(guardado)
        assertEquals(2, repo.state.value.titles.size)
        assertTrue(storage.commits.isEmpty())

        assertTrue(repo.flush())
        assertEquals(1, storage.commits.size)
        assertEquals(repo.state.value, HistoryCodec.decode(storage.commits.single()))
        // Sin cambios pendientes, flush no vuelve a escribir.
        assertTrue(repo.flush())
        assertEquals(1, storage.commits.size)
    }

    @Test
    fun `un avance menor de 15 segundos no crea historial ni escribe`() {
        val storage = FakeStorage()
        val repo = HistoryRepository(storage, clock = { 1_000L }, newTitleId = { "t1" })
        assertFalse(repo.recordProgress(pelicula("p1"), 10_000L, 3_600_000L))
        assertTrue(repo.state.value.titles.isEmpty())
        assertTrue(storage.commits.isEmpty())
        assertEquals(HistoryLoadOutcome.EMPTY, repo.loadOutcome)
    }

    @Test
    fun `un archivo de versión futura se conserva intacto y bloquea la escritura`() {
        val futuro = """{"schemaVersion":2,"checksum":"x","payload":{"schemaVersion":2}}"""
        val anterior = HistoryCodec.encode(dataDeEjemplo())
        val storage = FakeStorage(
            listOf(
                StoredHistory(HistoryStorage.MAIN, futuro),
                StoredHistory(HistoryStorage.BACKUP, anterior),
            ),
        )
        val repo = HistoryRepository(storage, legacyRaw = null, clock = { 9_000L }, newTitleId = { "t-nuevo" })
        assertEquals(HistoryLoadOutcome.FUTURE_VERSION, repo.loadOutcome)
        assertTrue(repo.isWriteProtected)
        assertTrue(repo.state.value.titles.isEmpty())
        assertFalse(storage.quarantined)
        assertTrue(storage.commits.isEmpty())

        assertFalse(repo.recordProgress(pelicula("p2"), 60_000L, 3_600_000L))
        assertFalse(repo.flush())
        assertTrue(repo.state.value.titles.isEmpty())
        assertTrue(storage.commits.isEmpty())
        assertEquals(futuro, storage.candidates.first { it.source == HistoryStorage.MAIN }.text)
        assertEquals(anterior, storage.candidates.first { it.source == HistoryStorage.BACKUP }.text)
    }

    @Test
    fun `si aparece un archivo futuro o más nuevo en disco no se sobrescribe`() {
        val storage = FakeStorage(
            listOf(StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(dataDeEjemplo()))),
        )
        val repo = HistoryRepository(storage, clock = { 9_000L }, newTitleId = { "t-nuevo" })
        assertEquals(HistoryLoadOutcome.LOADED, repo.loadOutcome)

        val futuro = """{"schemaVersion":2,"checksum":"x","payload":{"schemaVersion":2}}"""
        storage.candidates.removeAll { it.source == HistoryStorage.MAIN }
        storage.candidates.add(0, StoredHistory(HistoryStorage.MAIN, futuro))
        assertFalse(repo.recordProgress(pelicula("p2"), 60_000L, 3_600_000L))
        assertTrue(repo.isWriteProtected)
        assertEquals(1, repo.state.value.titles.size)
        assertTrue(storage.commits.isEmpty())
        assertEquals(futuro, storage.candidates.first { it.source == HistoryStorage.MAIN }.text)

        // Otra instancia escribió una revisión más nueva del mismo formato.
        val storage2 = FakeStorage(
            listOf(StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(dataDeEjemplo()))),
        )
        val repo2 = HistoryRepository(storage2, clock = { 9_000L }, newTitleId = { "t-nuevo" })
        val masNueva = dataDeEjemplo().copy(revision = 50L, nextSequence = 60L)
        storage2.candidates.removeAll { it.source == HistoryStorage.MAIN }
        storage2.candidates.add(0, StoredHistory(HistoryStorage.MAIN, HistoryCodec.encode(masNueva)))
        assertFalse(repo2.recordProgress(pelicula("p2"), 60_000L, 3_600_000L))
        assertTrue(repo2.isWriteProtected)
        assertTrue(storage2.commits.isEmpty())
    }

    @Test
    fun `consulta por identidad reanuda y guarda el siguiente`() {
        val storage = FakeStorage()
        val repo = HistoryRepository(storage, clock = { 9_000L }, newTitleId = { "t1" })
        val serie = EpisodeIdentity(
            titleKind = HistoryKind.SERIES,
            title = "Serie",
            assetIds = listOf("serie-1"),
            seasonNumber = 1,
            episodeNumber = 2,
            episodeId = "ep2",
            episodeTitle = "Dos",
        )
        assertTrue(repo.resumePositionMs(serie) == 0L)
        assertTrue(repo.recordProgress(serie, 120_000L, 1_200_000L))
        assertEquals(120_000L, repo.resumePositionMs(serie))
        assertNotNull(repo.findTitle(serie))
        assertNotNull(repo.findEpisode(serie))

        val next = HistoryNextEpisode(2, 1, "ep-s2-1", "Uno de la dos")
        assertTrue(repo.setUpNext(serie, next))
        assertEquals(next, repo.state.value.titles.single().upNext)

        assertTrue(repo.recordProgress(serie, 1_120_000L, 1_200_000L, reachedEnd = true))
        assertEquals(0L, repo.resumePositionMs(serie))
        assertEquals(next, repo.state.value.titles.single().upNext)
    }

    @Test
    fun `acciones del usuario se guardan al instante`() {
        val storage = FakeStorage()
        val repo = HistoryRepository(storage, clock = { 1_000L }, newTitleId = { "t1" })
        assertTrue(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L))
        val titleId = assertNotNull(repo.state.value.titles.singleOrNull()).id
        assertTrue(repo.markWatched(titleId, "movie"))
        assertTrue(repo.state.value.episodes.single().completed)
        assertTrue(repo.continueWatching().isEmpty())
        assertTrue(repo.markUnwatched(titleId, "movie"))
        assertTrue(repo.state.value.titles.isEmpty())
        assertTrue(repo.removeTitle(titleId).not())
        assertTrue(storage.commits.size >= 2)
        assertNotNull(HistoryCodec.decode(storage.candidates.first { it.source == HistoryStorage.MAIN }.text))
        assertNull(repo.resumeEpisode(titleId))
    }
}
