package com.xuperclean.core.history

import com.xuperclean.core.model.AssetData
import com.xuperclean.core.model.EpisodeInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryPresentationTest {

    private fun identity(
        title: String,
        season: Int? = null,
        episode: Int? = null,
        episodeId: String? = null,
        episodeTitle: String? = null,
        assetId: String = "season-$title",
        kind: HistoryKind = HistoryKind.SERIES,
    ) = EpisodeIdentity(
        titleKind = kind,
        title = title,
        originalTitle = title,
        assetIds = listOf(assetId),
        posterUrls = listOf("https://img/$title.jpg"),
        seasonNumber = season,
        episodeNumber = episode,
        episodeId = episodeId,
        episodeTitle = episodeTitle,
    )

    private fun watched(
        data: HistoryData,
        title: String,
        season: Int,
        episode: Int,
        at: Long,
        durationMs: Long = 2_400_000L,
    ): HistoryData = HistoryRules.recordProgress(
        data = data,
        identity = identity(title, season, episode, episodeId = "ep-$title-$season-$episode"),
        positionMs = durationMs,
        durationMs = durationMs,
        reachedEnd = true,
        nowMs = at,
    )

    private fun inProgress(
        data: HistoryData,
        title: String,
        season: Int,
        episode: Int,
        positionMs: Long,
        durationMs: Long,
        at: Long,
    ): HistoryData = HistoryRules.recordProgress(
        data = data,
        identity = identity(title, season, episode, episodeId = "ep-$title-$season-$episode"),
        positionMs = positionMs,
        durationMs = durationMs,
        nowMs = at,
    )

    @Test
    fun `una entrada por serie ordenada por ultima actividad`() {
        var data = HistoryData()
        data = inProgress(data, "Alfa", 1, 1, 600_000L, 2_400_000L, at = 1_000L)
        data = inProgress(data, "Beta", 1, 1, 300_000L, 1_800_000L, at = 2_000L)
        data = inProgress(data, "Alfa", 1, 2, 120_000L, 2_400_000L, at = 3_000L)

        val entries = HistoryPresentation.entries(data)
        assertEquals(listOf("Alfa", "Beta"), entries.map { it.title.title })
        assertEquals(2, entries.first().totalCount)
        assertEquals("T1 · E2", entries.first().latestLabel)
        assertEquals(HistoryItemStatus.IN_PROGRESS, entries.first().status)
        assertTrue(entries.first().statusText.startsWith("En curso"))
    }

    @Test
    fun `episodio visto se marca como visto y su reanudacion es desde cero`() {
        var data = HistoryData()
        data = inProgress(data, "Gamma", 2, 4, 2_300_000L, 2_400_000L, at = 1_000L)
        val entry = HistoryPresentation.entries(data).single()
        assertEquals(HistoryItemStatus.WATCHED, entry.status)
        assertEquals("Visto", entry.statusText)
        assertEquals(1, entry.watchedCount)
        val target = assertNotNull(entry.target)
        assertTrue(target.startsFromZero)
        assertEquals(2, target.seasonNumber)
        assertEquals(4, target.episodeNumber)
    }

    @Test
    fun `siguiente conocido se ofrece a cero y como continuar`() {
        var data = HistoryData()
        data = watched(data, "Delta", 1, 1, at = 1_000L)
        val title = data.titles.single()
        data = HistoryRules.setUpNext(
            data = data,
            titleId = title.id,
            next = HistoryNextEpisode(
                seasonNumber = 1,
                episodeNumber = 2,
                episodeId = "ep-delta-1-2",
                episodeTitle = "Segundo",
                assetId = "asset-delta-t1",
            ),
            nowMs = 2_000L,
        )
        val entry = HistoryPresentation.entries(data).single()
        assertEquals("Visto · siguiente T1 · E2", entry.statusText)
        val target = assertNotNull(entry.target)
        assertTrue(target.startsFromZero)
        assertEquals("ep-delta-1-2", target.episodeId)
        assertEquals("asset-delta-t1", target.assetId)

        val continuar = HistoryPresentation.continueEntries(data).single()
        assertEquals(0f, continuar.progressFraction)
        assertTrue(continuar.subtitle.contains("empieza desde 0:00"))
        assertTrue(assertNotNull(continuar.target).startsFromZero)
    }

    @Test
    fun `episodios vistos dentro de la ficha con temporada y numero`() {
        var data = HistoryData()
        data = watched(data, "Epsilon", 1, 1, at = 1_000L)
        data = watched(data, "Epsilon", 1, 2, at = 2_000L)
        data = inProgress(data, "Epsilon", 2, 1, 300_000L, 1_200_000L, at = 3_000L)
        val entry = HistoryPresentation.entries(data).single()
        assertEquals(3, entry.episodes.size)
        assertEquals(listOf("T1 · E1", "T1 · E2", "T2 · E1"), entry.episodes.map { it.label })
        assertEquals(2, entry.watchedEpisodes.size)
        assertEquals(listOf("T1 · E1", "T1 · E2"), entry.watchedEpisodes.map { it.label })
    }

    @Test
    fun `estado vacio claro y mensaje de no disponible`() {
        assertTrue(HistoryPresentation.entries(HistoryData()).isEmpty())
        assertTrue(HistoryPresentation.continueEntries(HistoryData()).isEmpty())
        assertEquals("Todavía no hay historial", HistoryPresentation.EMPTY_TITLE)
        assertTrue(HistoryPresentation.EMPTY_MESSAGE.isNotBlank())
        assertTrue(HistoryPresentation.CONTINUE_EMPTY.isNotBlank())
        val mensaje = HistoryPresentation.unavailableMessage("Serie vieja")
        assertTrue(mensaje.contains("Serie vieja"))
        assertTrue(mensaje.contains("se conserva"))
    }

    @Test
    fun `pelicula usa etiqueta propia y objetivo de pelicula`() {
        var data = HistoryData()
        data = HistoryRules.recordProgress(
            data = data,
            identity = identity(
                title = "Una película",
                kind = HistoryKind.MOVIE,
                assetId = "movie-1",
                episodeId = "movie-1",
            ),
            positionMs = 1_200_000L,
            durationMs = 6_000_000L,
            nowMs = 1_000L,
        )
        val entry = HistoryPresentation.entries(data).single()
        assertEquals("Película", entry.latestLabel)
        assertEquals(HistoryItemStatus.IN_PROGRESS, entry.status)
        val target = assertNotNull(entry.target)
        assertTrue(target.isMovie)
        assertFalse(target.startsFromZero)
    }

    @Test
    fun `resolutor encuentra el episodio en la temporada guardada sin red real`() = kotlinx.coroutines.runBlocking {
        var data = HistoryData()
        data = inProgress(data, "Zeta", 1, 3, 300_000L, 2_400_000L, at = 1_000L)
        val entry = HistoryPresentation.entries(data).single()
        val target = assertNotNull(entry.target)

        val llamadas = mutableListOf<String>()
        val resuelto = HistoryPlaybackResolver.resolve(entry.title, target) { id, type ->
            llamadas += "$id|$type"
            if (id != "season-Zeta") return@resolve null
            AssetData(
                contentId = id,
                name = "Zeta",
                type = "0",
                programType = "teleplay",
                simpleProgramList = listOf(
                    EpisodeInfo(contentId = "ep-zeta-1-3", name = "Tercero", seriesNumber = 3),
                ),
            )
        }
        assertNotNull(resuelto)
        assertEquals("ep-zeta-1-3", resuelto.episode?.contentId)
        assertEquals("Zeta", resuelto.tituloSerie)
        assertFalse(resuelto.startsFromZero)
    }

    @Test
    fun `resolutor devuelve null si la serie ya no esta disponible`() = kotlinx.coroutines.runBlocking {
        var data = HistoryData()
        data = inProgress(data, "Vieja", 1, 1, 300_000L, 2_400_000L, at = 1_000L)
        val entry = HistoryPresentation.entries(data).single()
        val resuelto = HistoryPlaybackResolver.resolve(
            entry.title,
            assertNotNull(entry.target),
        ) { _, _ -> throw IllegalStateException("sin red") }
        assertNull(resuelto)
    }
}
