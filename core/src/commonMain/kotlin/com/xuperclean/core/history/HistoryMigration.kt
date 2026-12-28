package com.xuperclean.core.history

import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.WatchProgress
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Migra el JSON antiguo de `WatchProgress` (lista plana) al modelo normalizado.
 *
 * El formato antiguo solo conservaba el último episodio de cada serie, así que no se
 * puede recuperar lo que ya se había reemplazado. Todo lo que sí está en el JSON se
 * conserva: título, alias, temporada, episodio, progreso, pósters y fechas. Si hay
 * varias entradas de la misma serie, se agrupan en una ficha con todos sus episodios.
 */
public object HistoryMigration {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val listSerializer = ListSerializer(WatchProgress.serializer())

    /** Devuelve `null` si el texto está vacío o no se puede leer como lista antigua. */
    public fun migrate(
        raw: String?,
        newTitleId: () -> String = { HistoryRules.newTitleId(currentEpochMs()) },
    ): HistoryData? {
        if (raw.isNullOrBlank()) return null
        val legacy = runCatching {
            json.decodeFromString(listSerializer, raw)
        }.getOrNull() ?: return null

        var data = HistoryData()
        legacy.sortedBy { it.updatedAt }.forEach { item ->
            val normalized = item.normalized()
            val isSeries = normalized.isSeries
            val kind = if (isSeries) HistoryKind.SERIES else HistoryKind.MOVIE
            val title = if (isSeries) {
                SeriesGrouping.searchTitle(normalized.name).ifBlank { normalized.name }
            } else {
                normalized.name
            }.ifBlank { "Sin título" }
            val assetId = normalized.assetId.trim().ifEmpty { normalized.contentId.trim() }
            val episodeId = if (isSeries) {
                (normalized.episodeId ?: normalized.contentId).trim().ifEmpty { null }
            } else {
                normalized.contentId.trim().ifEmpty { null }
            }
            val posterUrls = (normalized.posterCandidatas.mapNotNull { it.fileUrl } +
                listOfNotNull(normalized.posterUrl))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(8)
            val completed = normalized.durationMs > 0L && (
                normalized.positionMs >= normalized.durationMs ||
                    normalized.positionMs.toDouble() / normalized.durationMs >= 0.95
                )
            val identity = EpisodeIdentity(
                titleKind = kind,
                title = title,
                originalTitle = normalized.aliasKey?.trim()?.takeIf { it.isNotEmpty() },
                assetIds = listOfNotNull(assetId.takeIf { it.isNotEmpty() }),
                posterUrls = posterUrls,
                seasonNumber = if (isSeries) normalized.seasonNumber else null,
                episodeNumber = if (isSeries) normalized.episodeNumber else null,
                episodeId = episodeId,
                episodeTitle = if (isSeries) normalized.episodeName else null,
            )
            data = HistoryRules.recordProgress(
                data = data,
                identity = identity,
                positionMs = normalized.positionMs,
                durationMs = normalized.durationMs,
                reachedEnd = completed,
                sourceHost = null,
                nowMs = normalized.updatedAt,
                newTitleId = { newTitleId() },
            )
        }
        return data
    }
}
