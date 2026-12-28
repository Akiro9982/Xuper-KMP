package com.xuperclean.core.presentation

import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SearchResult
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.tituloLimpio
import com.xuperclean.core.tmdb.TmdbEpisode
import com.xuperclean.core.tmdb.TmdbEpisodeMap
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.ui.design.XuperMeta

/**
 * Presentadores puros de la ficha, los episodios y la búsqueda.
 *
 * Combinan los datos del portal con los de TMDB sin depender de Compose ni de la red:
 * las pantallas solo pintan el resultado y las pruebas viven en `commonTest`.
 */

/** Un episodio de la temporada junto con su avance y su marca de visto/siguiente. */
public data class EpisodeItem(
    val episode: SeasonEpisode,
    /** Posición 1-based en la temporada (fallback del número y de la captura). */
    val index: Int,
    val view: EpisodeView,
    val progress: WatchProgress? = null,
    val watched: Boolean = false,
    val next: Boolean = false,
)

/** Ficha de detalle lista para pintar. */
public data class MediaDetail(
    val title: String,
    val originalTitle: String? = null,
    val synopsis: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val genres: List<String> = emptyList(),
    val tmdbId: Int? = null,
    val episodes: List<EpisodeView> = emptyList(),
    val isSeries: Boolean = false,
    /** Alias normalizado de la serie, si alguna temporada lo trae. */
    val seriesKey: String? = null,
    /** Temporada abierta (la del asset actual o la deducida del nombre). */
    val currentSeason: Int = 1,
    val seasons: List<SeasonEntry> = emptyList(),
    /** Número de temporada para cada copia publicada (asset principal y variantes). */
    val seasonNumbers: Map<String, Int> = emptyMap(),
    /** Fragmentos de metadatos en el orden común (nota · año · duración · género/país). */
    val metadata: List<String> = emptyList(),
    /** true si TMDB trae episodios para la temporada abierta (aunque el portal no los tenga). */
    val hasTmdbEpisodes: Boolean = false,
    /** Lista de episodios con avance, visto y siguiente ya resueltos. */
    val episodeItems: List<EpisodeItem> = emptyList(),
    /** Asset listo para el póster del hero (póster TMDB delante o vacío mientras carga). */
    val hero: VodAsset = VodAsset(contentId = ""),
    /** Episodio a ofrecer en «Reproducir»: el marcado como siguiente o el primero. */
    val nextEpisode: EpisodeItem? = episodeItems.firstOrNull { it.next } ?: episodeItems.firstOrNull(),
)

/** Un episodio de la temporada con los datos combinados de portal y TMDB. */
public data class EpisodeView(
    val number: Int,
    val title: String? = null,
    val synopsis: String? = null,
    val imageUrl: String? = null,
    val airDate: String? = null,
    val rating: Double? = null,
    val fromTmdb: Boolean = false,
)

/** Página de búsqueda unificada: agrupada por serie y con relleno TMDB. */
public data class SearchPage(
    val query: String,
    val results: List<SearchResult> = emptyList(),
    val page: Int = 1,
    val total: Int = 0,
    val hasMore: Boolean = false,
    val tmdbFallback: Boolean = false,
)

/** Título visible: TMDB manda cuando trae traducción; si no, el nombre limpio del portal. */
public fun tituloVisible(
    asset: VodAsset,
    tmdb: TmdbInfo?,
    nombrePortal: String? = null,
): String {
    val portal = SeriesGrouping.searchTitle(nombrePortal ?: asset.name)
    return tmdb?.tituloVisible(portal) ?: portal
}

/** Sinopsis utilizable (TMDB primero; del portal se descarta vacío y el literal «N/A»). */
public fun sinopsisVisible(asset: VodAsset, tmdb: TmdbInfo?): String? =
    tmdb?.sinopsisUtil
        ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }

/** Póster visible: el de TMDB si existe; si no, el primero del portal. */
public fun posterVisible(asset: VodAsset, tmdb: TmdbInfo?): String? =
    tmdb?.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
        ?: asset.posterList.firstOrNull()?.fileUrl?.trim()?.takeIf { it.isNotEmpty() }

/** Asset del hero: póster de TMDB delante; mientras TMDB carga no se pide el póster lento del portal. */
public fun heroAsset(
    asset: VodAsset,
    tmdb: TmdbInfo?,
    tmdbCargando: Boolean = false,
): VodAsset {
    val url = tmdb?.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        url != null -> asset.copy(
            posterList = listOf(Poster(fileUrl = url, fileType = "poster")) +
                asset.posterList.filterNot { it.fileUrl == url },
        )
        tmdbCargando -> asset.copy(posterList = emptyList())
        else -> asset
    }
}

/** Episodio combinado: número fiable, título/sinopsis/captura de TMDB o del portal. */
public fun episodeView(
    episodio: SeasonEpisode,
    indice1Based: Int,
    tmdb: TmdbEpisode?,
): EpisodeView = EpisodeView(
    number = episodio.episode.seriesNumber?.takeIf { it > 0 } ?: indice1Based,
    title = tmdb?.titulo?.trim()?.takeIf { it.isNotEmpty() } ?: episodio.episode.tituloLimpio,
    synopsis = tmdb?.sinopsisUtil,
    imageUrl = tmdb?.imagenUrl?.trim()?.takeIf { it.isNotEmpty() },
    airDate = tmdb?.fecha?.trim()?.takeIf { it.isNotEmpty() },
    rating = tmdb?.evaluacion,
    fromTmdb = tmdb != null,
)

/** Lista de episodios con avance, «visto» y «siguiente» resueltos en una sola pasada. */
public fun episodeItems(
    episodios: List<SeasonEpisode>,
    tmdb: TmdbInfo?,
    progreso: Map<String, WatchProgress> = emptyMap(),
): List<EpisodeItem> {
    val mapa = TmdbEpisodeMap.from(tmdb)
    val siguienteId = WatchHistory.siguienteSinVer(
        episodios.map { it.episode.contentId },
        progreso,
    )
    return episodios.mapIndexed { indice, episodio ->
        val numero = indice + 1
        val view = episodeView(episodio, numero, mapa.buscar(episodio.episode.seriesNumber, numero))
        val avance = progreso[episodio.episode.contentId]
        EpisodeItem(
            episode = episodio,
            index = numero,
            view = view,
            progress = avance,
            watched = WatchHistory.isWatched(avance),
            next = episodio.episode.contentId == siguienteId,
        )
    }
}

/** Lista de episodios enriquecida con el mapa de TMDB (por número o por posición). */
public fun episodesFor(
    episodios: List<SeasonEpisode>,
    tmdb: TmdbInfo?,
): List<EpisodeView> = episodeItems(episodios, tmdb).map { it.view }

/** Entrada de temporada que corresponde a un asset (principal o copia). */
public fun seasonEntryFor(temporadas: List<SeasonEntry>, contentId: String): SeasonEntry? =
    temporadas.firstOrNull { entrada ->
        entrada.asset.contentId == contentId ||
            entrada.variantes.any { it.contentId == contentId }
    }

/** Número de temporada para cada copy publicada (principal y variantes). */
public fun seasonNumbers(temporadas: List<SeasonEntry>): Map<String, Int> = buildMap {
    temporadas.forEach { entrada ->
        put(entrada.asset.contentId, entrada.number)
        entrada.variantes.forEach { put(it.contentId, entrada.number) }
    }
}

/** Clave estable de la serie: alias base de la primera temporada que lo traiga. */
public fun seriesKeyFor(temporadas: List<SeasonEntry>): String? =
    temporadas.firstNotNullOfOrNull { entrada ->
        entrada.asset.alias?.takeIf { it.isNotBlank() }
    }?.let { SeriesGrouping.baseName(it) }

/**
 * Ficha completa a partir del asset del portal, su TMDB, sus episodios, sus temporadas
 * y el avance local. Las pantallas solo leen este resultado.
 */
public fun mediaDetail(
    asset: VodAsset,
    tmdb: TmdbInfo?,
    episodios: List<SeasonEpisode> = emptyList(),
    nombrePortal: String? = null,
    temporadas: List<SeasonEntry> = emptyList(),
    progreso: Map<String, WatchProgress> = emptyMap(),
    tmdbCargando: Boolean = false,
): MediaDetail {
    val entradaActual = seasonEntryFor(temporadas, asset.contentId)
    val portal = nombrePortal ?: entradaActual?.asset?.name ?: asset.name
    val items = episodeItems(episodios, tmdb, progreso)
    return MediaDetail(
        title = tituloVisible(asset, tmdb, portal),
        originalTitle = tmdb?.tituloOriginal?.trim()?.takeIf { it.isNotEmpty() },
        synopsis = sinopsisVisible(asset, tmdb),
        posterUrl = posterVisible(asset, tmdb),
        backdropUrl = tmdb?.backdropUrl?.trim()?.takeIf { it.isNotEmpty() },
        year = tmdb?.anio ?: asset.releaseTime?.take(4)?.toIntOrNull(),
        rating = tmdb?.evaluacion ?: asset.score,
        genres = tmdb?.generos.orEmpty(),
        tmdbId = tmdb?.tmdbId,
        episodes = items.map { it.view },
        isSeries = asset.isSeries,
        seriesKey = seriesKeyFor(temporadas),
        currentSeason = entradaActual?.number ?: SeriesGrouping.seasonOf(asset),
        seasons = temporadas,
        seasonNumbers = seasonNumbers(temporadas),
        metadata = XuperMeta.partesFicha(asset, tmdb),
        hasTmdbEpisodes = TmdbEpisodeMap.from(tmdb).isNotEmpty,
        episodeItems = items,
        hero = heroAsset(asset, tmdb, tmdbCargando),
    )
}

/** Asset de tarjeta con el título y el póster de TMDB delante de los del portal. */
public fun cardAsset(asset: VodAsset, tmdb: TmdbInfo?, nombrePortal: String? = null): VodAsset {
    if (tmdb == null) return asset
    val url = tmdb.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
    val posters = if (url != null) {
        listOf(Poster(fileUrl = url, fileType = "poster")) + asset.posterList.filterNot { it.fileUrl == url }
    } else {
        asset.posterList
    }
    val titulo = tituloVisible(asset, tmdb, nombrePortal)
    return asset.copy(name = titulo, posterList = posters)
}

/** Resultado de búsqueda con título y póster rellenos por TMDB (conserva el asset base). */
public fun enrichSearchResult(resultado: SearchResult, tmdb: TmdbInfo?): SearchResult {
    if (tmdb == null) return resultado
    val titulo = tituloVisible(resultado.asset, tmdb, resultado.title)
    val asset = cardAsset(resultado.cardAsset, tmdb, resultado.title)
    return SearchResult(asset = asset, title = titulo)
}

/** Página de búsqueda pura: agrupa por serie (una ficha por serie, sin sufijos de temporada). */
public fun searchPage(
    query: String,
    items: List<VodAsset>,
    page: Int = 1,
    total: Int = items.size,
    hasMore: Boolean = false,
    tmdbFallback: Boolean = false,
): SearchPage = SearchPage(
    query = query,
    results = SeriesGrouping.searchResults(items),
    page = page,
    total = maxOf(total, items.size),
    hasMore = hasMore,
    tmdbFallback = tmdbFallback,
)
