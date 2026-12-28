package com.xuperclean.core.history

import com.xuperclean.core.SeriesGrouping

/**
 * Identidades que construyen los reproductores para el historial. Vive en el núcleo
 * para que móvil, TV y escritorio normalicen título, alias, temporada y episodio igual.
 */
public object HistoryPlayback {

    public fun identity(
        isSeries: Boolean,
        title: String,
        originalTitle: String? = null,
        assetId: String? = null,
        posterUrls: List<String> = emptyList(),
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        episodeId: String? = null,
        episodeTitle: String? = null,
    ): EpisodeIdentity {
        val cleanTitle = if (isSeries) {
            SeriesGrouping.searchTitle(title).ifBlank { title }
        } else {
            title
        }
        val cleanOriginal = originalTitle?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (isSeries) SeriesGrouping.baseName(it) else it
        }
        val cleanAssetId = assetId?.trim()?.takeIf { it.isNotEmpty() }
        val posters = posterUrls.mapNotNull { url -> url.trim().takeIf { it.isNotEmpty() } }
            .distinct()
            .take(8)
        return EpisodeIdentity(
            titleKind = if (isSeries) HistoryKind.SERIES else HistoryKind.MOVIE,
            title = cleanTitle.trim(),
            originalTitle = cleanOriginal,
            assetIds = listOfNotNull(cleanAssetId),
            posterUrls = posters,
            seasonNumber = if (isSeries) seasonNumber else null,
            episodeNumber = if (isSeries) episodeNumber else null,
            episodeId = if (isSeries) {
                episodeId?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                cleanAssetId
            },
            episodeTitle = if (isSeries) {
                episodeTitle?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            },
        )
    }

    public fun nextEpisode(
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeId: String?,
        episodeTitle: String?,
        assetId: String? = null,
    ): HistoryNextEpisode = HistoryNextEpisode(
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber?.takeIf { it > 0 },
        episodeId = episodeId?.trim()?.takeIf { it.isNotEmpty() },
        episodeTitle = episodeTitle?.trim()?.takeIf { it.isNotEmpty() },
        assetId = assetId?.trim()?.takeIf { it.isNotEmpty() },
    )
}
