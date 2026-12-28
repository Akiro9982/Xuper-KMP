package com.xuperclean.core.history

import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset

/** Estado visible de una entrada del historial. */
public enum class HistoryItemStatus {
    WATCHED,
    IN_PROGRESS,
    NOT_STARTED,
}

/** Episodeo concreto que el reproductor debe abrir desde el historial. */
public data class HistoryTarget(
    val titleId: String,
    val kind: HistoryKind,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
    /** El episodio empieza en 0:00 (visto o siguiente conocido). */
    val startsFromZero: Boolean = false,
    /** Asset de temporada conocido, si el reproductor lo guardó al ofrecer el siguiente. */
    val assetId: String? = null,
) {
    public val isMovie: Boolean get() = kind == HistoryKind.MOVIE
}

/** Fila de episodio dentro de la ficha de una serie en el historial. */
public data class HistoryEpisodeView(
    val episode: HistoryEpisode,
    val label: String,
    val name: String?,
    val status: HistoryItemStatus,
    val progressFraction: Float,
    val statusText: String,
    val target: HistoryTarget,
)

/** Una entrada de la sección Historial: una por serie o película, ordenada por actividad. */
public data class HistoryTitleView(
    val title: HistoryTitle,
    val latestEpisode: HistoryEpisode?,
    val latestLabel: String?,
    val latestName: String?,
    val status: HistoryItemStatus,
    val progressFraction: Float,
    val statusText: String,
    val subtitle: String,
    /** Todos los episodios registrados, ordenados por temporada y número. */
    val episodes: List<HistoryEpisodeView>,
    /** Solo los episodios ya vistos, en el mismo orden. */
    val watchedEpisodes: List<HistoryEpisodeView>,
    val watchedCount: Int,
    val totalCount: Int,
    /** Acción de «Reanudar»: episodio en curso, siguiente conocido o el último visto. */
    val target: HistoryTarget?,
    val posterAsset: VodAsset,
)

/** Tarjeta de «Continuar viendo»: un episodio a medias o el siguiente conocido a 0:00. */
public data class HistoryContinueView(
    val title: HistoryTitle,
    val episode: HistoryEpisode?,
    val next: HistoryNextEpisode?,
    val label: String?,
    val name: String?,
    val progressFraction: Float,
    val subtitle: String,
    val target: HistoryTarget?,
    val posterAsset: VodAsset,
)

/**
 * Lógica de presentación del historial. No usa red ni Compose: solo lee [HistoryData]
 * y devuelve textos, estados y objetivos de reproducción listos para pintar.
 */
public object HistoryPresentation {

    public const val EMPTY_TITLE: String = "Todavía no hay historial"
    public const val EMPTY_MESSAGE: String =
        "Las películas y los episodios que veas aparecerán aquí."
    public const val CONTINUE_EMPTY: String =
        "Empieza a ver algo y aparecerá aquí para reanudarlo."
    public const val EPISODES_EMPTY: String =
        "Esta serie todavía no tiene episodios en tu historial."
    public const val SECTION_CONTINUE: String = "Continuar viendo"
    public const val SECTION_HISTORY: String = "Historial"
    public const val ACTION_RESUME: String = "Reanudar"
    public const val ACTION_WATCH: String = "Marcar como visto"
    public const val ACTION_UNWATCH: String = "Marcar como no visto"
    public const val ACTION_REMOVE: String = "Eliminar del historial"
    public const val ACTION_WATCH_SERIES: String = "Marcar serie como vista"
    public const val ACTION_VIEW_ALL: String = "Ver todo"
    public const val WATCHED_TEXT: String = "Visto"
    public const val NOT_STARTED_TEXT: String = "Sin empezar"

    /** Mensaje cuando la serie ya no está en el catálogo: el registro no se borra. */
    public fun unavailableMessage(titleName: String): String =
        "«$titleName» ya no está disponible para reproducir. Tu registro se conserva."

    /** Etiqueta de episodio: «T1 · E2» o, en películas, «Película». */
    public fun label(
        kind: HistoryKind,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String? = null,
    ): String {
        if (kind == HistoryKind.MOVIE) return "Película"
        return when {
            seasonNumber != null && episodeNumber != null -> "T$seasonNumber · E$episodeNumber"
            episodeNumber != null -> "E$episodeNumber"
            else -> episodeTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "Episodio"
        }
    }

    public fun progressFraction(episode: HistoryEpisode?): Float {
        if (episode == null) return 0f
        if (episode.durationMs <= 0L) return if (HistoryRules.isWatched(episode)) 1f else 0f
        return (episode.positionMs.toDouble() / episode.durationMs.toDouble())
            .toFloat()
            .coerceIn(0f, 1f)
    }

    public fun status(episode: HistoryEpisode?): HistoryItemStatus = when {
        episode == null -> HistoryItemStatus.NOT_STARTED
        HistoryRules.isWatched(episode) -> HistoryItemStatus.WATCHED
        HistoryRules.isInProgress(episode) ||
            (episode.positionMs > 0L && !episode.completed) -> HistoryItemStatus.IN_PROGRESS
        else -> HistoryItemStatus.NOT_STARTED
    }

    public fun remainingMinutes(episode: HistoryEpisode): Int {
        if (episode.durationMs <= 0L) return 0
        val restante = (episode.durationMs - episode.positionMs).coerceAtLeast(0L)
        return (restante / 60_000L).toInt()
    }

    public fun statusText(episode: HistoryEpisode?): String = when (status(episode)) {
        HistoryItemStatus.WATCHED -> WATCHED_TEXT
        HistoryItemStatus.IN_PROGRESS -> {
            val min = remainingMinutes(episode!!)
            if (min > 0) "En curso · quedan $min min" else "En curso"
        }
        HistoryItemStatus.NOT_STARTED -> NOT_STARTED_TEXT
    }

    public fun playTarget(title: HistoryTitle, episode: HistoryEpisode): HistoryTarget =
        HistoryTarget(
            titleId = title.id,
            kind = title.kind,
            seasonNumber = episode.seasonNumber,
            episodeNumber = episode.episodeNumber,
            episodeId = episode.episodeIds.firstOrNull(),
            episodeTitle = episode.episodeTitle,
            // Un episodio visto nunca se retoma al final: empieza desde el inicio.
            startsFromZero = HistoryRules.isWatched(episode),
        )

    public fun nextTarget(title: HistoryTitle, next: HistoryNextEpisode): HistoryTarget =
        HistoryTarget(
            titleId = title.id,
            kind = title.kind,
            seasonNumber = next.seasonNumber,
            episodeNumber = next.episodeNumber,
            episodeId = next.episodeId,
            episodeTitle = next.episodeTitle,
            startsFromZero = true,
            assetId = next.assetId,
        )

    public fun posterAsset(title: HistoryTitle): VodAsset = VodAsset(
        contentId = title.assetIds.firstOrNull() ?: title.id,
        name = title.title,
        type = if (title.kind == HistoryKind.SERIES) "0" else "1",
        programType = if (title.kind == HistoryKind.SERIES) "teleplay" else "movie",
        alias = title.originalTitle,
        posterList = title.posterUrls.map { Poster(fileUrl = it, fileType = "poster") },
    )

    private fun nextMatches(next: HistoryNextEpisode, episode: HistoryEpisode): Boolean {
        if (!episode.completed) return false
        val id = next.episodeId?.trim().orEmpty()
        if (id.isNotEmpty() && id in episode.episodeIds) return true
        return next.seasonNumber != null && next.episodeNumber != null &&
            next.seasonNumber == episode.seasonNumber && next.episodeNumber == episode.episodeNumber
    }

    private fun nextIsSeen(title: HistoryTitle, next: HistoryNextEpisode, all: List<HistoryEpisode>): Boolean =
        all.any { nextMatches(next, it) }

    private fun episodesOfTitle(data: HistoryData, titleId: String): List<HistoryEpisode> =
        HistoryRules.episodesFor(data, titleId)

    private fun episodeView(title: HistoryTitle, episode: HistoryEpisode): HistoryEpisodeView {
        val label = label(
            kind = title.kind,
            seasonNumber = episode.seasonNumber,
            episodeNumber = episode.episodeNumber,
            episodeTitle = episode.episodeTitle,
        )
        return HistoryEpisodeView(
            episode = episode,
            label = label,
            name = episode.episodeTitle,
            status = status(episode),
            progressFraction = progressFraction(episode),
            statusText = statusText(episode),
            target = playTarget(title, episode),
        )
    }

    /** Una entrada por título, ordenada por última actividad (la más reciente primero). */
    public fun entries(data: HistoryData): List<HistoryTitleView> =
        data.titles
            .filter { title -> data.episodes.any { it.titleId == title.id } || title.upNext != null }
            .sortedWith(
                compareByDescending<HistoryTitle> { it.lastActivitySeq }
                    .thenByDescending { it.lastActivityAt },
            )
            .map { title -> buildEntry(title, data) }

    public fun entryFor(data: HistoryData, titleId: String): HistoryTitleView? {
        val title = data.titles.firstOrNull { it.id == titleId } ?: return null
        return buildEntry(title, data)
    }

    private fun buildEntry(title: HistoryTitle, data: HistoryData): HistoryTitleView {
        val episodes = episodesOfTitle(data, title.id)
        val views = episodes.map { episodeView(title, it) }
        val latest = episodes.maxByOrNull { it.lastActivitySeq }
        val latestView = views.firstOrNull { it.episode.key == latest?.key }
        val inProgress = episodes
            .filter { HistoryRules.isInProgress(it) }
            .maxByOrNull { it.lastActivitySeq }
        val next = title.upNext?.takeIf { nxt ->
            title.kind == HistoryKind.SERIES && !nextIsSeen(title, nxt, data.episodes)
        }
        val target: HistoryTarget? = when {
            latest != null && HistoryRules.isInProgress(latest) -> playTarget(title, latest)
            inProgress != null && latest == null -> playTarget(title, inProgress)
            next != null && episodes.any { it.completed } -> nextTarget(title, next)
            latest != null -> playTarget(title, latest)
            next != null -> nextTarget(title, next)
            else -> null
        }
        val baseStatus = status(latest)
        val nextLabel = next?.let {
            label(title.kind, it.seasonNumber, it.episodeNumber, it.episodeTitle)
        }
        val nextActivo = next != null && episodes.any { it.completed } &&
            (latest == null || !HistoryRules.isInProgress(latest))
        val statusText = when {
            latest == null -> NONE_EPISODE_TEXT
            baseStatus == HistoryItemStatus.WATCHED && nextActivo ->
                "$WATCHED_TEXT · siguiente $nextLabel"
            else -> statusText(latest)
        }
        val latestLabel = if (latest == null) {
            nextLabel
        } else {
            label(title.kind, latest.seasonNumber, latest.episodeNumber, latest.episodeTitle)
        }
        val latestName = latest?.episodeTitle ?: next?.episodeTitle
        val subtitle = listOfNotNull(
            latestLabel,
            latestName?.takeIf { it.isNotBlank() && it != latestLabel },
        ).joinToString(" · ").ifBlank { statusText }
        return HistoryTitleView(
            title = title,
            latestEpisode = latest,
            latestLabel = latestLabel,
            latestName = latestName,
            status = baseStatus,
            progressFraction = progressFraction(latest),
            statusText = statusText,
            subtitle = subtitle,
            episodes = views,
            watchedEpisodes = views.filter { it.status == HistoryItemStatus.WATCHED },
            watchedCount = views.count { it.status == HistoryItemStatus.WATCHED },
            totalCount = views.size,
            target = target,
            posterAsset = posterAsset(title),
        )
    }

    private const val NONE_EPISODE_TEXT: String = "Sin episodios"

    /** Tarjetas de «Continuar viendo» a partir de las reglas del historial. */
    public fun continueEntries(data: HistoryData): List<HistoryContinueView> =
        HistoryRules.continueWatching(data).map { entry ->
            val title = entry.title
            val episode = entry.episode
            val next = entry.next
            if (episode != null) {
                val label = label(
                    kind = title.kind,
                    seasonNumber = episode.seasonNumber,
                    episodeNumber = episode.episodeNumber,
                    episodeTitle = episode.episodeTitle,
                )
                val name = episode.episodeTitle
                val min = remainingMinutes(episode)
                val subtitle = listOfNotNull(
                    label,
                    name?.takeIf { it.isNotBlank() && it != label },
                    if (min > 0) "quedan $min min" else null,
                ).joinToString(" · ")
                HistoryContinueView(
                    title = title,
                    episode = episode,
                    next = null,
                    label = label,
                    name = name,
                    progressFraction = progressFraction(episode),
                    subtitle = subtitle,
                    target = playTarget(title, episode),
                    posterAsset = posterAsset(title),
                )
            } else {
                val label = next?.let {
                    label(title.kind, it.seasonNumber, it.episodeNumber, it.episodeTitle)
                }
                val name = next?.episodeTitle
                val subtitle = listOfNotNull(
                    label,
                    name?.takeIf { it.isNotBlank() && it != label },
                    "empieza desde 0:00",
                ).joinToString(" · ")
                HistoryContinueView(
                    title = title,
                    episode = null,
                    next = next,
                    label = label,
                    name = name,
                    progressFraction = 0f,
                    subtitle = subtitle,
                    target = next?.let { nextTarget(title, it) },
                    posterAsset = posterAsset(title),
                )
            }
        }
}
