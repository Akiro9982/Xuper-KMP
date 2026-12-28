package com.xuperclean.core.history

import com.xuperclean.core.SeriesGrouping
import kotlin.random.Random

/**
 * Datos que llegan del reproductor o de la ficha para registrar un episodio. [titleId]
 * solo se usa cuando la pantalla ya conoce la ficha; si falta, se busca por alias.
 */
public data class EpisodeIdentity(
    val titleKind: HistoryKind,
    val title: String,
    val originalTitle: String? = null,
    val titleId: String? = null,
    val tmdbId: Int? = null,
    val assetIds: List<String> = emptyList(),
    val posterUrls: List<String> = emptyList(),
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
)

/** Episodio disponible en la ficha, en el orden en que se debe ofrecer el siguiente. */
public data class EpisodeCandidate(
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
)

/** Una entrada de «Continuar viendo»: un episodio a medias o el siguiente conocido. */
public data class ContinueEntry(
    val title: HistoryTitle,
    val episode: HistoryEpisode? = null,
    val next: HistoryNextEpisode? = null,
) {
    public val positionMs: Long get() = HistoryRules.resumePositionMs(episode)
    public val startsFromZero: Boolean get() = episode == null && next != null
}

/**
 * Reglas puras del historial: no leen ni escriben archivos. Todas devuelven el mismo
 * objeto [HistoryData] cuando no hay cambios, para que el repositorio no escriba de más.
 */
public object HistoryRules {

    /** No se crea historial por un toque accidental antes de este tiempo. */
    public const val MIN_RECORD_MS: Long = 15_000L

    /** Por debajo de este tiempo se empieza desde 0, aunque haya registro. */
    public const val MIN_RESUME_MS: Long = 30_000L

    /** Un episodio se considera visto al 95 % o al entrar en su último minuto. */
    public const val WATCHED_FRACTION: Double = 0.95
    public const val END_MARGIN_MS: Long = 60_000L

    private const val MAX_POSTERS: Int = 8

    public fun newTitleId(nowMs: Long): String =
        "t-${nowMs.toString(36)}-${Random.nextInt().toUInt().toString(36)}"

    public fun isWatchedByThreshold(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || positionMs <= 0L) return false
        val pos = positionMs.coerceAtMost(durationMs)
        if (pos >= durationMs) return true
        val remaining = durationMs - pos
        return pos.toDouble() / durationMs >= WATCHED_FRACTION || remaining <= END_MARGIN_MS
    }

    public fun isWatched(episode: HistoryEpisode?): Boolean =
        episode != null && (episode.completed ||
            isWatchedByThreshold(episode.positionMs, episode.durationMs))

    public fun isResumable(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || positionMs < MIN_RESUME_MS) return false
        val pos = positionMs.coerceAtMost(durationMs)
        if (pos >= durationMs) return false
        return !isWatchedByThreshold(pos, durationMs)
    }

    public fun isInProgress(episode: HistoryEpisode?): Boolean =
        episode != null && !episode.completed &&
            isResumable(episode.positionMs, episode.durationMs)

    /** Un episodio visto nunca se retoma al final: se abre en 0. */
    public fun resumePositionMs(episode: HistoryEpisode?): Long {
        if (episode == null || episode.completed) return 0L
        return if (isResumable(episode.positionMs, episode.durationMs)) episode.positionMs else 0L
    }

    /** Clave local del episodio dentro de una ficha. */
    public fun episodeKey(
        kind: HistoryKind,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeId: String?,
        episodeTitle: String?,
    ): String {
        if (kind == HistoryKind.MOVIE) return "movie"
        if (seasonNumber != null && episodeNumber != null) return "s${seasonNumber}e${episodeNumber}"
        if (episodeNumber != null) return "e${episodeNumber}"
        val id = episodeId?.trim().orEmpty()
        if (id.isNotEmpty()) return "id:$id"
        val title = normalizeEpisodeTitle(episodeTitle)
        if (title.isNotEmpty()) return "title:$title"
        return "unknown"
    }

    public fun normalizedTitleKey(kind: HistoryKind, text: String): String {
        if (text.isBlank()) return ""
        return if (kind == HistoryKind.SERIES) {
            SeriesGrouping.baseName(text)
        } else {
            SeriesGrouping.normalize(text)
        }
    }

    public fun titleIdentityKeys(
        kind: HistoryKind,
        title: String,
        originalTitle: String?,
    ): List<String> = listOfNotNull(title, originalTitle)
        .mapNotNull { raw -> normalizedTitleKey(kind, raw).takeIf { it.isNotEmpty() } }
        .distinct()

    /** Guarda solo el nombre del host; quita esquema, usuario, puerto, ruta y consulta. */
    public fun sanitizeSourceHost(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        var host = text.substringAfter("://", text)
        host = host.substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        host = if (host.startsWith("[")) {
            val close = host.indexOf(']')
            if (close > 0) host.substring(0, close + 1) else host.substringBefore(':')
        } else {
            val firstColon = host.indexOf(':')
            if (firstColon >= 0 && host.indexOf(':', firstColon + 1) < 0) {
                host.substring(0, firstColon)
            } else {
                host
            }
        }
        host = host.trim().trimEnd('.').lowercase()
        val valid = host.isNotEmpty() && host.length <= 255 &&
            host.all { c -> c.isLetterOrDigit() || c == '.' || c == '-' || c == ':' || c == '[' || c == ']' }
        return host.takeIf { valid }
    }

    /** Busca la ficha por id conocido, TMDB, id de asset/temporada o título/alias. */
    public fun findTitle(data: HistoryData, identity: EpisodeIdentity): HistoryTitle? {
        val titles = data.titles.filter { it.kind == identity.titleKind }
        val knownId = identity.titleId?.trim().orEmpty()
        if (knownId.isNotEmpty()) {
            titles.firstOrNull { it.id == knownId }?.let { return it }
        }
        identity.tmdbId?.let { tmdb ->
            val matches = titles.filter { it.tmdbId == tmdb }
            if (matches.size == 1) return matches[0]
            if (matches.size > 1) return null
        }
        val incomingAssets = identity.assetIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (incomingAssets.isNotEmpty()) {
            val matches = titles.filter { title -> title.assetIds.any { it in incomingAssets } }
            if (matches.size == 1) return matches[0]
            if (matches.size > 1) return null
        }
        val incomingKeys = titleIdentityKeys(identity.titleKind, identity.title, identity.originalTitle).toSet()
        if (incomingKeys.isNotEmpty()) {
            val matches = titles.filter { title ->
                title.identityKeys.any { stored ->
                    normalizedTitleKey(title.kind, stored) in incomingKeys
                }
            }
            if (matches.size == 1) return matches[0]
            if (matches.size > 1) return null
        }
        return null
    }

    /** Episodio guardado que coincide con la identidad del reproductor. */
    public fun findEpisode(data: HistoryData, identity: EpisodeIdentity): HistoryEpisode? {
        val title = findTitle(data, identity) ?: return null
        return findEpisodeIn(data, title, identity)
    }

    /** Posición de reanudación de la identidad: 0 si es nuevo, está a medias <30 s o ya se vio. */
    public fun resumePositionFor(data: HistoryData, identity: EpisodeIdentity): Long =
        resumePositionMs(findEpisode(data, identity))

    /**
     * Registra avance. No crea una entrada antes de [MIN_RECORD_MS] salvo que el
     * reproductor haya llegado al final o la acción sea explícita.
     */
    public fun recordProgress(
        data: HistoryData,
        identity: EpisodeIdentity,
        positionMs: Long,
        durationMs: Long,
        reachedEnd: Boolean = false,
        sourceHost: String? = null,
        nowMs: Long,
        newTitleId: (Long) -> String = ::newTitleId,
    ): HistoryData = upsert(
        data = data,
        identity = identity,
        positionMs = positionMs,
        durationMs = durationMs,
        reachedEnd = reachedEnd,
        sourceHost = sourceHost,
        nowMs = nowMs,
        newTitleId = newTitleId,
        force = false,
    )

    /** Marca un episodio ya existente como visto. */
    public fun markWatched(
        data: HistoryData,
        titleId: String,
        episodeKey: String,
        nowMs: Long,
    ): HistoryData {
        val title = data.titles.firstOrNull { it.id == titleId } ?: return data
        val episode = data.episodes.firstOrNull { it.titleId == titleId && it.key == episodeKey }
            ?: return data
        val seq = data.nextSequence
        val now = maxOf(nowMs, title.lastActivityAt, episode.lastActivityAt)
        val episodeIds = episode.episodeIds
        val updatedEpisode = episode.copy(
            positionMs = if (episode.durationMs > 0L) episode.durationMs else episode.positionMs,
            completed = true,
            completedAt = now,
            lastWatchedAt = now,
            lastActivityAt = now,
            lastActivitySeq = seq,
        )
        val clearNext = title.upNext?.let {
            nextMatches(it, episode.seasonNumber, episode.episodeNumber, episodeIds)
        } == true
        val updatedTitle = title.copy(
            lastActivityAt = now,
            lastActivitySeq = seq,
            upNext = if (clearNext) null else title.upNext,
        )
        return data.copy(
            revision = data.revision + 1,
            nextSequence = seq + 1,
            titles = data.titles.map { if (it.id == titleId) updatedTitle else it },
            episodes = data.episodes.map {
                if (it.titleId == titleId && it.key == episodeKey) updatedEpisode else it
            },
        )
    }

    /** Marca como visto un episodio que aún no existía (por ejemplo desde la ficha). */
    public fun markEpisodeWatched(
        data: HistoryData,
        identity: EpisodeIdentity,
        durationMs: Long,
        nowMs: Long,
        newTitleId: (Long) -> String = ::newTitleId,
    ): HistoryData = upsert(
        data = data,
        identity = identity,
        positionMs = durationMs.coerceAtLeast(0L),
        durationMs = durationMs,
        reachedEnd = true,
        sourceHost = null,
        nowMs = nowMs,
        newTitleId = newTitleId,
        force = true,
    )

    /** Marcar no visto borra el avance de ese episodio. */
    public fun markUnwatched(
        data: HistoryData,
        titleId: String,
        episodeKey: String,
    ): HistoryData = removeEpisode(data, titleId, episodeKey)

    public fun removeEpisode(
        data: HistoryData,
        titleId: String,
        episodeKey: String,
    ): HistoryData {
        val exists = data.episodes.any { it.titleId == titleId && it.key == episodeKey }
        if (!exists) return data
        val remaining = data.episodes.filterNot { it.titleId == titleId && it.key == episodeKey }
        val titleStillHasEpisodes = remaining.any { it.titleId == titleId }
        val titles = if (titleStillHasEpisodes) {
            data.titles
        } else {
            data.titles.filterNot { it.id == titleId }
        }
        return data.copy(
            revision = data.revision + 1,
            nextSequence = data.nextSequence + 1,
            titles = titles,
            episodes = remaining,
        )
    }

    public fun removeTitle(data: HistoryData, titleId: String): HistoryData {
        if (data.titles.none { it.id == titleId }) return data
        return data.copy(
            revision = data.revision + 1,
            nextSequence = data.nextSequence + 1,
            titles = data.titles.filterNot { it.id == titleId },
            episodes = data.episodes.filterNot { it.titleId == titleId },
        )
    }

    /** Guarda el siguiente episodio conocido (para mostrarlo a 0:00 al terminar). */
    public fun setUpNext(
        data: HistoryData,
        titleId: String,
        next: HistoryNextEpisode?,
        nowMs: Long,
    ): HistoryData {
        val title = data.titles.firstOrNull { it.id == titleId } ?: return data
        if (title.upNext == next) return data
        val seq = data.nextSequence
        val now = maxOf(nowMs, title.lastActivityAt)
        val updated = title.copy(
            upNext = next,
            lastActivityAt = now,
            lastActivitySeq = seq,
        )
        return data.copy(
            revision = data.revision + 1,
            nextSequence = seq + 1,
            titles = data.titles.map { if (it.id == titleId) updated else it },
        )
    }

    /** Episodios de una ficha en orden de temporada y número. */
    public fun episodesFor(data: HistoryData, titleId: String): List<HistoryEpisode> =
        data.episodes
            .filter { it.titleId == titleId }
            .sortedWith(
                compareBy<HistoryEpisode> { it.seasonNumber ?: Int.MAX_VALUE }
                    .thenBy { it.episodeNumber ?: Int.MAX_VALUE }
                    .thenBy { it.key },
            )

    /** Último episodio en curso de una serie (el de actividad más reciente). */
    public fun lastInProgress(data: HistoryData, titleId: String): HistoryEpisode? =
        data.episodes
            .filter { it.titleId == titleId && isInProgress(it) }
            .maxByOrNull { it.lastActivitySeq }

    /**
     * Una entrada por ficha, ordenada por última actividad:
     *  - si hay un episodio a medias, se devuelve ese;
     *  - si no, y el último terminado tiene un siguiente conocido sin ver, se
     *    devuelve el siguiente para empezar en 0;
     *  - las películas terminadas no aparecen.
     */
    public fun continueWatching(data: HistoryData): List<ContinueEntry> =
        data.titles.mapNotNull { title ->
            val episodes = data.episodes.filter { it.titleId == title.id }
            // Manda el episodio más reciente. Un capítulo viejo a medias no vuelve a
            // «Continuar viendo» si el último que se vio ya terminó.
            val latest = episodes.maxByOrNull { it.lastActivitySeq }
            if (latest != null && isInProgress(latest)) {
                ContinueEntry(title = title, episode = latest)
            } else if (title.kind == HistoryKind.SERIES) {
                val next = title.upNext
                val hasCompleted = episodes.any { it.completed }
                val nextAlreadySeen = next != null && episodes.any { episode ->
                    episode.completed &&
                        nextMatches(next, episode.seasonNumber, episode.episodeNumber, episode.episodeIds)
                }
                if (next != null && hasCompleted && !nextAlreadySeen) {
                    ContinueEntry(title = title, next = next)
                } else {
                    null
                }
            } else {
                null
            }
        }.sortedByDescending { it.title.lastActivitySeq }

    /**
     * Siguiente episodio no visto en la lista disponible (ordenada por temporada y
     * número). Retoma primero uno a medias; si no, avanza tras el último visto; si no
     * hay historial, devuelve el primero. `null` si ya no queda ninguno.
     */
    public fun nextUnseen(
        available: List<EpisodeCandidate>,
        episodes: List<HistoryEpisode>,
    ): EpisodeCandidate? {
        if (available.isEmpty()) return null
        val states = available.map { candidate -> candidate to findEpisodeForCandidate(episodes, candidate) }
        states.firstOrNull { (_, episode) ->
            episode != null && !isWatched(episode)
        }?.let { return it.first }
        val lastWatchedIndex = states.indexOfLast { (_, episode) -> isWatched(episode) }
        if (lastWatchedIndex >= 0) return available.getOrNull(lastWatchedIndex + 1)
        return available.first()
    }

    /** Último episodio en curso para retomar una ficha desde «Continuar viendo». */
    public fun resumeEpisode(data: HistoryData, titleId: String): HistoryEpisode? =
        lastInProgress(data, titleId)

    private fun upsert(
        data: HistoryData,
        identity: EpisodeIdentity,
        positionMs: Long,
        durationMs: Long,
        reachedEnd: Boolean,
        sourceHost: String?,
        nowMs: Long,
        newTitleId: (Long) -> String,
        force: Boolean,
    ): HistoryData {
        val pos = positionMs.coerceAtLeast(0L)
        val dur = durationMs.coerceAtLeast(0L)
        val existingTitle = findTitle(data, identity)
        val existingEpisode = existingTitle?.let { findEpisodeIn(data, it, identity) }
        val started = force || reachedEnd || pos >= MIN_RECORD_MS
        if (!started && existingEpisode == null) return data

        val now = maxOf(
            nowMs,
            existingTitle?.lastActivityAt ?: 0L,
            existingEpisode?.lastActivityAt ?: 0L,
        )
        val seq = data.nextSequence
        val titleId = existingTitle?.id ?: freshTitleId(data, newTitleId(nowMs))
        val incomingKeys = titleIdentityKeys(identity.titleKind, identity.title, identity.originalTitle)
        val incomingAssets = identity.assetIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val incomingPosters = identity.posterUrls.map { it.trim() }.filter { it.isNotEmpty() }

        val effectiveSeason = identity.seasonNumber ?: existingEpisode?.seasonNumber
        val effectiveNumber = identity.episodeNumber ?: existingEpisode?.episodeNumber
        val effectiveIds = (existingEpisode?.episodeIds.orEmpty() + listOfNotNull(identity.episodeId))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val effectiveDuration = if (dur > 0L) dur else existingEpisode?.durationMs ?: 0L
        val effectivePosition = if (effectiveDuration > 0L) {
            pos.coerceAtMost(effectiveDuration)
        } else {
            pos
        }
        val justCompleted = reachedEnd || isWatchedByThreshold(effectivePosition, effectiveDuration)

        val baseTitle = if (existingTitle != null) {
            existingTitle.copy(
                title = identity.title.trim().ifEmpty { existingTitle.title },
                originalTitle = identity.originalTitle?.trim()?.takeIf { it.isNotEmpty() }
                    ?: existingTitle.originalTitle,
                tmdbId = identity.tmdbId ?: existingTitle.tmdbId,
                assetIds = (existingTitle.assetIds + incomingAssets).distinct(),
                identityKeys = (existingTitle.identityKeys + incomingKeys)
                    .map { normalizedTitleKey(existingTitle.kind, it) }
                    .filter { it.isNotEmpty() }
                    .distinct(),
                posterUrls = mergePosters(existingTitle.posterUrls, incomingPosters),
                lastActivityAt = now,
                lastActivitySeq = seq,
            )
        } else {
            HistoryTitle(
                id = titleId,
                kind = identity.titleKind,
                title = identity.title.trim(),
                originalTitle = identity.originalTitle?.trim()?.takeIf { it.isNotEmpty() },
                tmdbId = identity.tmdbId,
                assetIds = incomingAssets,
                identityKeys = incomingKeys,
                posterUrls = mergePosters(emptyList(), incomingPosters),
                createdAt = nowMs,
                lastActivityAt = now,
                lastActivitySeq = seq,
            )
        }

        val key = existingEpisode?.key ?: newEpisodeKey(
            kind = identity.titleKind,
            seasonNumber = effectiveSeason,
            episodeNumber = effectiveNumber,
            episodeId = identity.episodeId,
            episodeTitle = identity.episodeTitle,
            existingEpisodes = data.episodes.filter { it.titleId == titleId },
        )
        // El «Siguiente» solo se limpia cuando el episodio ya es reanudable (30 s),
        // se completa o termina: si se sale a los 20 s, la tarjeta sigue ofreciéndolo.
        val upNextCleared = baseTitle.upNext?.let {
            nextMatches(it, effectiveSeason, effectiveNumber, effectiveIds)
        } == true && (reachedEnd || justCompleted || effectivePosition >= MIN_RESUME_MS)
        val title = if (upNextCleared) baseTitle.copy(upNext = null) else baseTitle

        val completed = existingEpisode?.completed == true || justCompleted
        val completedAt = when {
            !completed -> null
            existingEpisode?.completed == true && !reachedEnd -> existingEpisode.completedAt ?: now
            justCompleted -> now
            else -> existingEpisode?.completedAt
        }
        val episode = HistoryEpisode(
            titleId = titleId,
            key = key,
            seasonNumber = effectiveSeason,
            episodeNumber = effectiveNumber,
            episodeIds = effectiveIds,
            episodeTitle = identity.episodeTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: existingEpisode?.episodeTitle,
            positionMs = effectivePosition,
            durationMs = effectiveDuration,
            completed = completed,
            startedAt = existingEpisode?.startedAt ?: now,
            lastWatchedAt = now,
            completedAt = completedAt,
            sourceHost = sanitizeSourceHost(sourceHost) ?: existingEpisode?.sourceHost,
            lastActivityAt = now,
            lastActivitySeq = seq,
        )

        val titles = if (existingTitle != null) {
            data.titles.map { if (it.id == titleId) title else it }
        } else {
            data.titles + title
        }
        val episodes = if (existingEpisode != null) {
            data.episodes.map {
                if (it.titleId == titleId && it.key == existingEpisode.key) episode else it
            }
        } else {
            data.episodes + episode
        }
        return data.copy(
            revision = data.revision + 1,
            nextSequence = seq + 1,
            titles = titles,
            episodes = episodes,
        )
    }

    private fun findEpisodeIn(
        data: HistoryData,
        title: HistoryTitle,
        identity: EpisodeIdentity,
    ): HistoryEpisode? {
        val episodes = data.episodes.filter { it.titleId == title.id }
        val id = identity.episodeId?.trim()?.takeIf { it.isNotEmpty() }
        if (id != null) {
            val byId = episodes.filter { id in it.episodeIds }
            if (byId.size == 1) return byId[0]
            if (byId.size > 1) return null
        }
        val baseKey = episodeKey(
            title.kind,
            identity.seasonNumber,
            identity.episodeNumber,
            identity.episodeId,
            identity.episodeTitle,
        )
        val byKey = episodes.filter { it.key == baseKey }
        if (byKey.size == 1) {
            val existing = byKey[0]
            if (!episodeConflict(existing, identity)) return existing
            val alternative = episodes.filter {
                it.key.startsWith("$baseKey#") && !episodeConflict(it, identity)
            }
            return alternative.singleOrNull()
        }
        if (byKey.size > 1) return null
        val alternative = episodes.filter {
            it.key.startsWith("$baseKey#") && !episodeConflict(it, identity)
        }
        if (alternative.size == 1) return alternative[0]
        if (identity.seasonNumber == null && identity.episodeNumber == null) {
            val incomingTitle = normalizeEpisodeTitle(identity.episodeTitle)
            if (incomingTitle.isNotEmpty()) {
                val byTitle = episodes.filter {
                    it.seasonNumber == null && it.episodeNumber == null &&
                        normalizeEpisodeTitle(it.episodeTitle) == incomingTitle
                }
                if (byTitle.size == 1) return byTitle[0]
            }
        }
        return null
    }

    private fun newEpisodeKey(
        kind: HistoryKind,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeId: String?,
        episodeTitle: String?,
        existingEpisodes: List<HistoryEpisode>,
    ): String {
        val base = episodeKey(kind, seasonNumber, episodeNumber, episodeId, episodeTitle)
        if (kind == HistoryKind.MOVIE) return base
        if (existingEpisodes.none { it.key == base }) return base
        val suffix = episodeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: normalizeEpisodeTitle(episodeTitle).ifEmpty { "alt" }
        var candidate = "$base#$suffix"
        var n = 2
        while (existingEpisodes.any { it.key == candidate }) {
            candidate = "$base#$suffix-${n++}"
        }
        return candidate
    }

    private fun findEpisodeForCandidate(
        episodes: List<HistoryEpisode>,
        candidate: EpisodeCandidate,
    ): HistoryEpisode? {
        val id = candidate.episodeId?.trim()?.takeIf { it.isNotEmpty() }
        if (id != null) {
            val byId = episodes.filter { id in it.episodeIds }
            if (byId.size == 1) return byId[0]
        }
        val key = episodeKey(
            HistoryKind.SERIES,
            candidate.seasonNumber,
            candidate.episodeNumber,
            candidate.episodeId,
            candidate.episodeTitle,
        )
        episodes.firstOrNull { it.key == key }?.let { return it }
        val conflict = episodes.filter { it.key.startsWith("$key#") }
        if (conflict.size == 1) {
            val incomingTitle = normalizeEpisodeTitle(candidate.episodeTitle)
            if (incomingTitle.isEmpty() || normalizeEpisodeTitle(conflict[0].episodeTitle) == incomingTitle) {
                return conflict[0]
            }
        }
        if (candidate.seasonNumber == null && candidate.episodeNumber == null) {
            val incomingTitle = normalizeEpisodeTitle(candidate.episodeTitle)
            if (incomingTitle.isNotEmpty()) {
                val byTitle = episodes.filter {
                    it.seasonNumber == null && it.episodeNumber == null &&
                        normalizeEpisodeTitle(it.episodeTitle) == incomingTitle
                }
                if (byTitle.size == 1) return byTitle[0]
            }
        }
        return null
    }

    private fun episodeConflict(existing: HistoryEpisode, identity: EpisodeIdentity): Boolean {
        val a = normalizeEpisodeTitle(existing.episodeTitle)
        val b = normalizeEpisodeTitle(identity.episodeTitle)
        return a.isNotEmpty() && b.isNotEmpty() && a != b
    }

    private fun freshTitleId(data: HistoryData, proposed: String): String {
        if (data.titles.none { it.id == proposed }) return proposed
        var n = 2
        var candidate = "$proposed-$n"
        while (data.titles.any { it.id == candidate }) {
            n++
            candidate = "$proposed-$n"
        }
        return candidate
    }

    private fun normalizeEpisodeTitle(title: String?): String =
        title?.takeIf { it.isNotBlank() }?.let(SeriesGrouping::normalize).orEmpty()

    private fun nextMatches(
        next: HistoryNextEpisode,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeIds: List<String>,
    ): Boolean {
        val id = next.episodeId?.trim().orEmpty()
        if (id.isNotEmpty() && id in episodeIds) return true
        return next.seasonNumber != null && next.episodeNumber != null &&
            next.seasonNumber == seasonNumber && next.episodeNumber == episodeNumber
    }

    private fun mergePosters(current: List<String>, incoming: List<String>): List<String> =
        (current + incoming).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_POSTERS)
}
