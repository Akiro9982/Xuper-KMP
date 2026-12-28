package com.xuperclean.core.history

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

public enum class HistoryLoadOutcome {
    /** No había historial ni datos antiguos. */
    EMPTY,
    /** Se cargó el archivo principal válido. */
    LOADED,
    /** El principal no servía; se recuperó la copia `.bak`, `.tmp` o una anterior. */
    RECOVERED,
    /** No había archivo nuevo; se importó el JSON antiguo. */
    MIGRATED,
    /** Había archivos pero ninguno era válido; se apartaron sin borrarlos. */
    DAMAGED,
    /** Hay un archivo de una versión más nueva; se conserva intacto y no se escribe. */
    FUTURE_VERSION,
}

/**
 * Único punto de entrada al historial local. Mantiene el estado observable, ordena
 * los cambios con un cerrojo y guarda cada cambio de forma atómica. `flush()` se puede
 * llamar desde el ciclo de vida (ON_STOP, cierre de ventana) porque no es suspensible.
 *
 * Si la escritura falla, el estado en memoria sigue disponible y queda pendiente; el
 * siguiente cambio o `flush()` reintenta guardar el archivo completo.
 *
 * Ante un archivo de una versión más nueva o una copia en disco con más revisión que
 * la cargada, el repositorio se bloquea en solo lectura: nunca sobrescribe ni reinicia
 * el historial de otra versión o instancia.
 */
public class HistoryRepository(
    private val storage: HistoryStorage,
    legacyRaw: String? = null,
    private val clock: () -> Long = { currentEpochMs() },
    private val newTitleId: (Long) -> String = HistoryRules::newTitleId,
) {
    private val lock = HistoryMutex()
    private val _state = MutableStateFlow(HistoryData())
    public val state: StateFlow<HistoryData> = _state.asStateFlow()
    private var dirty: Boolean = false
    private var writeBlocked: Boolean = false

    public var loadOutcome: HistoryLoadOutcome = HistoryLoadOutcome.EMPTY
        private set

    /** `true` si se detectó un formato futuro o una copia más nueva y no se escribe. */
    public val isWriteProtected: Boolean
        get() = lock.withLock { writeBlocked }

    init {
        lock.withLock { loadLocked(legacyRaw) }
    }

    public fun recordProgress(
        identity: EpisodeIdentity,
        positionMs: Long,
        durationMs: Long,
        reachedEnd: Boolean = false,
        sourceHost: String? = null,
    ): Boolean {
        val now = clock()
        return mutate { data ->
            HistoryRules.recordProgress(
                data = data,
                identity = identity,
                positionMs = positionMs,
                durationMs = durationMs,
                reachedEnd = reachedEnd,
                sourceHost = sourceHost,
                nowMs = now,
                newTitleId = newTitleId,
            )
        }
    }

    public fun markWatched(titleId: String, episodeKey: String): Boolean {
        val now = clock()
        return mutate { data ->
            HistoryRules.markWatched(data, titleId, episodeKey, now)
        }
    }

    public fun markWatched(identity: EpisodeIdentity, durationMs: Long): Boolean {
        val now = clock()
        return mutate { data ->
            HistoryRules.markEpisodeWatched(
                data = data,
                identity = identity,
                durationMs = durationMs,
                nowMs = now,
                newTitleId = newTitleId,
            )
        }
    }

    public fun markUnwatched(titleId: String, episodeKey: String): Boolean =
        mutate { data -> HistoryRules.markUnwatched(data, titleId, episodeKey) }

    public fun removeEpisode(titleId: String, episodeKey: String): Boolean =
        mutate { data -> HistoryRules.removeEpisode(data, titleId, episodeKey) }

    public fun removeTitle(titleId: String): Boolean =
        mutate { data -> HistoryRules.removeTitle(data, titleId) }

    public fun setUpNext(titleId: String, next: HistoryNextEpisode?): Boolean {
        val now = clock()
        return mutate { data -> HistoryRules.setUpNext(data, titleId, next, now) }
    }

    /** Guarda el siguiente episodio conocido localizando la ficha por su identidad. */
    public fun setUpNext(identity: EpisodeIdentity, next: HistoryNextEpisode?): Boolean {
        val now = clock()
        return mutate { data ->
            val title = HistoryRules.findTitle(data, identity) ?: return@mutate data
            HistoryRules.setUpNext(data, title.id, next, now)
        }
    }

    /** Ficha guardada que coincide con la identidad del reproductor o de una pantalla. */
    public fun findTitle(identity: EpisodeIdentity): HistoryTitle? =
        HistoryRules.findTitle(_state.value, identity)

    /** Episodio guardado que coincide con la identidad del reproductor. */
    public fun findEpisode(identity: EpisodeIdentity): HistoryEpisode? =
        HistoryRules.findEpisode(_state.value, identity)

    /** Posición para reanudar la identidad: 0 si es nueva, <30 s o ya está vista. */
    public fun resumePositionMs(identity: EpisodeIdentity): Long =
        HistoryRules.resumePositionFor(_state.value, identity)

    /** Reintenta guardar si quedó algún cambio pendiente. Devuelve `true` si está a salvo. */
    public fun flush(): Boolean = lock.withLock {
        if (writeBlocked) return@withLock false
        if (!dirty) return@withLock true
        commitLocked()
    }

    public fun continueWatching(): List<ContinueEntry> =
        HistoryRules.continueWatching(_state.value)

    public fun episodesFor(titleId: String): List<HistoryEpisode> =
        HistoryRules.episodesFor(_state.value, titleId)

    public fun lastInProgress(titleId: String): HistoryEpisode? =
        HistoryRules.lastInProgress(_state.value, titleId)

    public fun resumeEpisode(titleId: String): HistoryEpisode? =
        HistoryRules.resumeEpisode(_state.value, titleId)

    private fun mutate(transform: (HistoryData) -> HistoryData): Boolean = lock.withLock {
        if (writeBlocked) return@withLock false
        if (diskIsNewerLocked()) return@withLock false
        val current = _state.value
        val next = transform(current)
        if (next === current) return@withLock false
        _state.value = next
        dirty = true
        commitLocked()
    }

    private fun loadLocked(legacyRaw: String?) {
        val candidates = runCatching { storage.readCandidates() }.getOrDefault(emptyList())
        if (HistoryCodec.futureVersion(candidates) != null) {
            writeBlocked = true
            loadOutcome = HistoryLoadOutcome.FUTURE_VERSION
            return
        }
        val selected = HistoryCodec.selectBest(candidates)
        if (selected != null) {
            _state.value = selected.data
            if (selected.source == HistoryStorage.MAIN) {
                loadOutcome = HistoryLoadOutcome.LOADED
            } else {
                loadOutcome = HistoryLoadOutcome.RECOVERED
                dirty = true
                commitLocked()
            }
            return
        }

        val damaged = candidates.isNotEmpty()
        if (damaged) {
            runCatching { storage.quarantine() }
        }

        val migrated = runCatching { HistoryMigration.migrate(legacyRaw, { newTitleId(clock()) }) }
            .getOrNull()
        if (migrated != null && migrated.titles.isNotEmpty()) {
            _state.value = migrated
            loadOutcome = HistoryLoadOutcome.MIGRATED
            dirty = true
            commitLocked()
            return
        }
        loadOutcome = if (damaged) HistoryLoadOutcome.DAMAGED else HistoryLoadOutcome.EMPTY
    }

    /**
     * Comprueba el disco antes de escribir. Si hay una versión futura o una copia con
     * más revisión, bloquea la escritura para no destruir datos de otra versión.
     */
    private fun diskIsNewerLocked(): Boolean {
        val candidates = runCatching { storage.readCandidates() }.getOrNull() ?: return false
        if (HistoryCodec.futureVersion(candidates) != null) {
            writeBlocked = true
            return true
        }
        val onDisk = HistoryCodec.selectBest(candidates) ?: return false
        if (onDisk.data.revision > _state.value.revision) {
            writeBlocked = true
            return true
        }
        return false
    }

    private fun commitLocked(): Boolean {
        if (writeBlocked) return false
        if (diskIsNewerLocked()) return false
        val ok = runCatching {
            storage.commit(HistoryCodec.encode(_state.value))
        }.getOrDefault(false)
        dirty = !ok
        return ok
    }
}
