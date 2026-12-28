package com.xuperclean.core.presentation

import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.history.HistoryPlayback
import com.xuperclean.core.history.HistoryRules
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.tmdb.TmdbEpisode
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.tmdb.TmdbSeason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pruebas de los presentadores puros: portal + TMDB sin Compose ni red. */
class MediaPresentationTest {

    private fun serie(contentId: String, name: String, alias: String? = null) = VodAsset(
        contentId = contentId,
        name = name,
        alias = alias,
        type = "0",
        programType = "teleplay",
        releaseTime = "2008-01-20",
    )

    @Test
    fun titulo_y_sinopsis_usan_tmdb_y_conservan_portal_si_falta() {
        val peli = VodAsset(contentId = "m1", name = "Inception", description = "Portal sin N/A")
        val info = TmdbInfo(
            tmdbId = 27205, serie = false, titulo = "Origen", tituloOriginal = "Inception",
            sinopsis = "Un ladrón roba secretos desde los sueños.",
        )
        assertEquals("Origen", tituloVisible(peli, info))
        assertEquals("Un ladrón roba secretos desde los sueños.", sinopsisVisible(peli, info))
        assertEquals("Origen", mediaDetail(peli, info).title)

        // Sin TMDB: el título se limpia de temporada y la sinopsis cae al portal.
        val seriePortal = serie("s1", "Breaking Bad T1", "Breaking Bad S1").copy(description = "Sinopsis del portal")
        assertEquals("Breaking Bad", tituloVisible(seriePortal, null))
        assertEquals("Sinopsis del portal", sinopsisVisible(seriePortal, null))
        assertNull(mediaDetail(VodAsset(contentId = "x", name = "X", description = "N/A"), null).synopsis)
    }

    @Test
    fun detalle_y_episodios_combinan_portal_y_tmdb() {
        val asset = serie("bb-t1", "Breaking Bad T1", "Breaking Bad S1")
        val info = TmdbInfo(
            tmdbId = 1396, serie = true, titulo = "Breaking Bad", tituloOriginal = "Breaking Bad",
            anio = 2008, evaluacion = 8.9, generos = listOf("Drama", "Crimen"),
            sinopsis = "Un profesor de química diagnostica una enfermedad terminal.",
            posterUrl = "https://image.tmdb.org/t/p/w500/p.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w780/b.jpg",
            temporada = TmdbSeason(
                numero = 1,
                episodios = listOf(
                    TmdbEpisode(
                        numero = 1, titulo = "Piloto", sinopsis = "Todo comienza.",
                        imagenUrl = "https://image.tmdb.org/t/p/w300/s1.jpg", fecha = "2008-01-20",
                        evaluacion = 8.1,
                    ),
                ),
            ),
        )
        val episodios = listOf(
            SeasonEpisode(EpisodeInfo(contentId = "e1", name = "Breaking Bad T1_1", seriesNumber = 1), asset),
            SeasonEpisode(EpisodeInfo(contentId = "e2", name = "El final", seriesNumber = 2), asset),
        )
        val detalle = mediaDetail(asset, info, episodios)
        assertEquals("Breaking Bad", detalle.title)
        assertEquals("Un profesor de química diagnostica una enfermedad terminal.", detalle.synopsis)
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", detalle.posterUrl)
        assertEquals(2008, detalle.year)
        assertEquals(8.9, detalle.rating)
        assertEquals(listOf("Drama", "Crimen"), detalle.genres)
        assertEquals(2, detalle.episodes.size)

        val primero = detalle.episodes[0]
        assertEquals(1, primero.number)
        assertEquals("Piloto", primero.title)
        assertEquals("Todo comienza.", primero.synopsis)
        assertEquals("https://image.tmdb.org/t/p/w300/s1.jpg", primero.imageUrl)
        assertTrue(primero.fromTmdb)

        // El episodio sin datos TMDB usa el título limpio del portal y su número.
        val segundo = detalle.episodes[1]
        assertEquals(2, segundo.number)
        assertEquals("El final", segundo.title)
        assertNull(segundo.synopsis)
        assertFalse(segundo.fromTmdb)
    }

    @Test
    fun ficha_comun_resuelve_temporadas_metadatos_y_estado_de_episodios() {
        val t1 = serie("bb-t1", "Breaking Bad T1", "Breaking Bad S1")
        val original = VodAsset(
            contentId = "bb-t1-orig", name = "Breaking Bad S1", alias = "Breaking Bad S1",
            type = "0", programType = "teleplay",
        )
        val t2 = serie("bb-t2", "Breaking Bad T2", "Breaking Bad S2")
        val temporadas = listOf(
            SeasonEntry(asset = t1, number = 1, variantes = listOf(original)),
            SeasonEntry(asset = t2, number = 2),
        )
        val info = TmdbInfo(
            tmdbId = 1396, serie = true, titulo = "Breaking Bad", tituloOriginal = "Breaking Bad",
            anio = 2008, evaluacion = 8.9, generos = listOf("Drama", "Crimen"),
            sinopsis = "Sinopsis TMDB",
            posterUrl = "https://image.tmdb.org/t/p/w500/p.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w780/b.jpg",
        )
        val episodios = listOf(
            SeasonEpisode(EpisodeInfo(contentId = "e1", name = "Piloto", seriesNumber = 1), t1),
            SeasonEpisode(EpisodeInfo(contentId = "e2", name = "Gato en la bolsa", seriesNumber = 2), t1),
        )
        val visto = WatchProgress(
            contentId = "e1", assetId = "bb-t1", name = "Breaking Bad", type = "0",
            isSeries = true, positionMs = 1_950_000, durationMs = 2_000_000, updatedAt = 1,
        )
        val detalle = mediaDetail(
            asset = original,
            tmdb = info,
            episodios = episodios,
            temporadas = temporadas,
            progreso = mapOf("e1" to visto),
        )
        assertEquals("Breaking Bad", detalle.title)
        assertEquals(original.name, detalle.hero.name)
        assertEquals(1, detalle.currentSeason)
        assertEquals(2, detalle.seasons.size)
        assertEquals(SeriesGrouping.baseName("Breaking Bad S1"), detalle.seriesKey)
        assertEquals(mapOf("bb-t1" to 1, "bb-t1-orig" to 1, "bb-t2" to 2), detalle.seasonNumbers)
        assertEquals("8,9", detalle.metadata.first())
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", detalle.hero.posterList.first().fileUrl)
        assertEquals("https://image.tmdb.org/t/p/w780/b.jpg", detalle.backdropUrl)
        assertEquals(2, detalle.episodeItems.size)
        assertTrue(detalle.episodeItems[0].watched)
        assertFalse(detalle.episodeItems[0].next)
        assertTrue(detalle.episodeItems[1].next)
        assertEquals("e2", detalle.nextEpisode?.episode?.episode?.contentId)
        assertTrue(mediaDetail(original, null, tmdbCargando = true).hero.posterList.isEmpty())
    }

    @Test
    fun temporada_elegida_reproduce_su_propio_episodio_y_tiempo_de_reanudacion() {
        val t1 = serie("bb-t1", "Breaking Bad T1", "Breaking Bad S1")
        val t2 = serie("bb-t2", "Breaking Bad T2", "Breaking Bad S2")
        val temporadas = listOf(
            SeasonEntry(asset = t1, number = 1),
            SeasonEntry(asset = t2, number = 2),
        )
        val episodiosT2 = listOf(
            SeasonEpisode(EpisodeInfo(contentId = "e1-t2", name = "Nuevo inicio", seriesNumber = 1), t2),
        )
        // Avance guardado en T1 E1 a 1:29; T2 E1 no tiene avance todavía.
        val identidadT1 = HistoryPlayback.identity(
            isSeries = true,
            title = "Breaking Bad",
            originalTitle = "Breaking Bad",
            assetId = "e1-t1",
            seasonNumber = 1,
            episodeNumber = 1,
            episodeId = "e1-t1",
            episodeTitle = "Piloto",
        )
        val historial = HistoryRules.recordProgress(
            data = com.xuperclean.core.history.HistoryData(),
            identity = identidadT1,
            positionMs = 89_000L,
            durationMs = 2_000_000L,
            nowMs = 1L,
        )
        assertEquals(89_000L, HistoryRules.resumePositionFor(historial, identidadT1))

        val progreso = mapOf("e1-t1" to WatchProgress(
            contentId = "e1-t1", assetId = "bb-t1", name = "Breaking Bad", type = "0",
            isSeries = true, positionMs = 89_000, durationMs = 2_000_000, updatedAt = 1,
        ))
        val detalleT2 = mediaDetail(t2, null, episodiosT2, temporadas = temporadas, progreso = progreso)
        val siguiente = detalleT2.nextEpisode?.episode
        assertNotNull(siguiente)
        assertEquals(2, detalleT2.currentSeason)
        assertEquals("e1-t2", siguiente.episode.contentId)
        assertEquals("bb-t2", siguiente.season.contentId)
        assertEquals(2, detalleT2.seasonNumbers[siguiente.season.contentId])

        val identidadT2 = HistoryPlayback.identity(
            isSeries = true,
            title = detalleT2.title,
            originalTitle = detalleT2.title,
            assetId = siguiente.episode.contentId,
            seasonNumber = detalleT2.seasonNumbers[siguiente.season.contentId],
            episodeNumber = siguiente.episode.seriesNumber,
            episodeId = siguiente.episode.contentId,
            episodeTitle = siguiente.episode.name,
        )
        assertEquals(0L, HistoryRules.resumePositionFor(historial, identidadT2))
    }

    @Test
    fun tarjeta_de_busqueda_se_rellena_con_tmdb_sin_perder_el_asset() {
        val asset = serie("gv-t2", "Gen V T2", "Gen V S2")
        val info = TmdbInfo(
            tmdbId = 118357, serie = true, titulo = "Gen V", tituloOriginal = "Gen V",
            posterUrl = "https://image.tmdb.org/t/p/w500/gv.jpg",
        )
        val resultado = com.xuperclean.core.SearchResult(asset = asset, title = "Gen V")
        val enriquecido = enrichSearchResult(resultado, info)
        assertEquals("Gen V", enriquecido.title)
        assertEquals("Gen V", enriquecido.cardAsset.name)
        assertEquals("gv-t2", enriquecido.cardAsset.contentId)
        assertEquals("Gen V S2", enriquecido.cardAsset.alias)
        assertEquals("https://image.tmdb.org/t/p/w500/gv.jpg", enriquecido.cardAsset.posterList.first().fileUrl)
        // Sin TMDB el resultado queda intacto.
        assertEquals(resultado, enrichSearchResult(resultado, null))
    }

    @Test
    fun pagina_de_busqueda_agrupa_temporadas_en_una_ficha() {
        val t1 = serie("gv-t1", "Generación V T1", "Gen V S1")
        val t2 = serie("gv-t2", "Gen V T2", "Gen V S2")
        val peli = VodAsset(contentId = "p1", name = "Origen", type = "1", programType = "movie")
        val pagina = searchPage("gen v", listOf(t1, t2, peli), total = 3)
        assertEquals("gen v", pagina.query)
        assertEquals(2, pagina.results.size)
        val grupo = pagina.results.first { it.asset.contentId == "gv-t1" || it.asset.contentId == "gv-t2" }
        assertNotNull(grupo)
        assertEquals(1, pagina.results.count { it.asset.isSeries })
        assertEquals(3, pagina.total)
    }
}
