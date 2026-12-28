package com.xuperclean.core.history

import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.Poster
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryMigrationTest {

    private fun legacy(
        contentId: String,
        assetId: String = contentId,
        name: String,
        isSeries: Boolean,
        positionMs: Long = 60_000L,
        durationMs: Long = 1_360_000L,
        updatedAt: Long = 1_000L,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        episodeId: String? = null,
        episodeName: String? = null,
        aliasKey: String? = null,
        posterUrl: String? = null,
        posterCandidatas: List<Poster> = emptyList(),
    ) = WatchProgress(
        contentId = contentId,
        assetId = assetId,
        name = name,
        type = if (isSeries) "0" else "1",
        isSeries = isSeries,
        posterUrl = posterUrl,
        posterCandidatas = posterCandidatas,
        episodeId = episodeId,
        episodeNumber = episodeNumber,
        episodeName = episodeName,
        seasonNumber = seasonNumber,
        aliasKey = aliasKey,
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAt = updatedAt,
    )

    private fun migrate(entradas: List<WatchProgress>): HistoryData {
        var contador = 0
        val raw = WatchHistory.encode(entradas)
        return assertNotNull(HistoryMigration.migrate(raw) { "t${++contador}" })
    }

    @Test
    fun `migra series y películas conservando temporadas episodios y progreso`() {
        val entradas = listOf(
            legacy(
                contentId = "ep-s1-1", assetId = "copia-t1",
                name = "Star vs. las fuerzas del mal T1",
                isSeries = true,
                positionMs = 60_000L, durationMs = 1_360_000L, updatedAt = 1_000L,
                seasonNumber = 1, episodeNumber = 1, episodeId = "ep-s1-1",
                aliasKey = "Star vs. the Forces of Evil",
                posterUrl = "https://img/poster.jpg",
                posterCandidatas = listOf(Poster(fileUrl = "https://img/icon.jpg")),
            ),
            legacy(
                contentId = "p1", assetId = "p1", name = "Una película", isSeries = false,
                positionMs = 120_000L, durationMs = 3_600_000L, updatedAt = 2_000L,
                posterCandidatas = listOf(Poster(fileUrl = "https://img/peli.jpg")),
            ),
            legacy(
                contentId = "ep-s2-1", assetId = "copia-t2",
                name = "Star vs. las fuerzas del mal T2",
                isSeries = true,
                positionMs = 30_000L, durationMs = 1_360_000L, updatedAt = 5_000L,
                seasonNumber = 2, episodeNumber = 1, episodeId = "ep-s2-1",
                aliasKey = "Star vs. the Forces of Evil",
            ),
        )
        val data = migrate(entradas)
        assertEquals(2, data.titles.size)
        val serie = data.titles.single { it.kind == HistoryKind.SERIES }
        assertEquals("Star vs. las fuerzas del mal", serie.title)
        assertEquals("Star vs. the Forces of Evil", serie.originalTitle)
        assertTrue("copia-t1" in serie.assetIds && "copia-t2" in serie.assetIds)
        // Pósters de las dos entradas, sin duplicados.
        assertEquals(
            listOf("https://img/icon.jpg", "https://img/poster.jpg"),
            serie.posterUrls,
        )
        val episodios = HistoryRules.episodesFor(data, serie.id)
        assertEquals(listOf("s1e1", "s2e1"), episodios.map { it.key })
        assertEquals(60_000L, episodios[0].positionMs)
        assertEquals(1_360_000L, episodios[0].durationMs)
        assertEquals("ep-s1-1", episodios[0].episodeIds.single())
        assertEquals(30_000L, episodios[1].positionMs)
        assertFalse(episodios.any { it.completed })
        // La serie tiene la actividad más reciente (updatedAt 5000).
        assertEquals(serie.id, HistoryRules.continueWatching(data).first().title.id)

        val peli = data.titles.single { it.kind == HistoryKind.MOVIE }
        assertEquals("Una película", peli.title)
        val epPeli = data.episodes.single { it.titleId == peli.id }
        assertEquals("movie", epPeli.key)
        assertEquals(listOf("p1"), epPeli.episodeIds)
        assertEquals(120_000L, epPeli.positionMs)
        assertEquals(3_600_000L, epPeli.durationMs)
        assertEquals(listOf("https://img/peli.jpg"), peli.posterUrls)
    }

    @Test
    fun `conserva el estado visto y la temporada deducida del nombre del capítulo`() {
        val entradas = listOf(
            legacy(
                contentId = "ep-2-1", assetId = "copia",
                name = "Star vs. the Forces of Evil",
                isSeries = true,
                positionMs = 1_360_000L, durationMs = 1_360_000L, updatedAt = 9_000L,
                seasonNumber = null, episodeNumber = 1, episodeId = "ep-2-1",
                episodeName = "Star vs. the Forces of Evil Season 2 - 1",
                aliasKey = "star vs. the forces of evil",
            ),
            legacy(
                contentId = "ep-3-1", assetId = "copia3",
                name = "Otra serie", isSeries = true,
                positionMs = 1_300_000L, durationMs = 1_360_000L, updatedAt = 8_000L,
                seasonNumber = 3, episodeNumber = 1, episodeId = "ep-3-1",
            ),
        )
        val data = migrate(entradas)
        val ep = data.episodes.single { it.episodeIds.contains("ep-2-1") }
        assertEquals(2, ep.seasonNumber)
        assertEquals("s2e1", ep.key)
        assertTrue(ep.completed)
        assertEquals(9_000L, ep.completedAt)
        assertEquals(0L, HistoryRules.resumePositionMs(ep))
        val otro = data.episodes.single { it.episodeIds.contains("ep-3-1") }
        assertTrue(otro.completed)
        assertEquals(1_300_000L, otro.positionMs)
    }

    @Test
    fun `un JSON antiguo inválido o vacío no inventa datos`() {
        assertNull(HistoryMigration.migrate(null))
        assertNull(HistoryMigration.migrate(""))
        assertNull(HistoryMigration.migrate("no es json"))
        assertNull(HistoryMigration.migrate("{}"))
        val vacio = assertNotNull(HistoryMigration.migrate("[]") { "t" })
        assertTrue(vacio.titles.isEmpty())
        assertTrue(vacio.episodes.isEmpty())
    }
}
