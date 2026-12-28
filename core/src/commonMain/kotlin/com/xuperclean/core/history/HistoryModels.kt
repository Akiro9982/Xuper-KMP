package com.xuperclean.core.history

import kotlinx.serialization.Serializable

/** Versión del formato de archivo del historial. */
public const val HISTORY_SCHEMA_VERSION: Int = 1

@Serializable
public enum class HistoryKind {
    SERIES,
    MOVIE,
}

/**
 * Ficha local de una serie o película.
 *
 * El [id] local no cambia aunque el portal cambie el id del asset o el host. Los
 * [assetIds] (assets de temporada en series, `contentId` en películas) y las
 * [identityKeys] normalizadas son alias para seguir reconociendo la ficha.
 */
@Serializable
public data class HistoryTitle(
    val id: String,
    val kind: HistoryKind,
    val title: String,
    val originalTitle: String? = null,
    val tmdbId: Int? = null,
    val assetIds: List<String> = emptyList(),
    /** Claves normalizadas de título y alias conocidos. */
    val identityKeys: List<String> = emptyList(),
    /** Solo URL; nunca se guardan las imágenes. */
    val posterUrls: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val lastActivityAt: Long = 0L,
    val lastActivitySeq: Long = 0L,
    /** Siguiente episodio conocido tras completar el último; se muestra a 0:00. */
    val upNext: HistoryNextEpisode? = null,
)

@Serializable
public data class HistoryNextEpisode(
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
    /** Asset de temporada del episodio, para poder abrirlo desde Historial. */
    val assetId: String? = null,
)

/**
 * Un episodio (o una película) con su avance. La clave [key] es local a la ficha:
 * temporada+número, id de episodio o título cuando faltan los números.
 */
@Serializable
public data class HistoryEpisode(
    val titleId: String,
    val key: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    /** Id principal del episodio y alias conocidos del portal. */
    val episodeIds: List<String> = emptyList(),
    val episodeTitle: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val startedAt: Long? = null,
    val lastWatchedAt: Long? = null,
    val completedAt: Long? = null,
    /** Solo el nombre del host de la última fuente; nunca URL, ruta ni token. */
    val sourceHost: String? = null,
    val lastActivityAt: Long = 0L,
    val lastActivitySeq: Long = 0L,
)

@Serializable
public data class HistoryData(
    val schemaVersion: Int = HISTORY_SCHEMA_VERSION,
    /** Sube en cada cambio; sirve para elegir la copia más reciente al recuperar. */
    val revision: Long = 0L,
    /** Siguiente número de actividad; ordena sin depender del reloj del equipo. */
    val nextSequence: Long = 1L,
    val titles: List<HistoryTitle> = emptyList(),
    val episodes: List<HistoryEpisode> = emptyList(),
) {
    public fun episodesOf(titleId: String): List<HistoryEpisode> =
        episodes.filter { it.titleId == titleId }
}
