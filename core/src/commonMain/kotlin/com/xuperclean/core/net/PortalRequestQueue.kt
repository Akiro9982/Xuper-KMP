package com.xuperclean.core.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** La petición superó el watchdog de la cola sin obtener respuesta. */
public class RequestWatchdogException(
    message: String,
) : Exception(message)

/**
 * Cola de peticiones al portal con tres garantías:
 *
 * - **Ritmo**: una petición cada [rateMs] (450 ms por defecto, como el cliente
 *   original). Evita ráfagas que el portal puede castigar con rechazos.
 * - **Vía urgente**: las peticiones de sesión, SLB y reproducción entran antes
 *   que las de catálogo cuando la cola está ocupada.
 * - **Watchdog**: si una petición no termina en [watchdogMs] (12 s), libera el
 *   turno y falla con [RequestWatchdogException] para que el cliente pruebe el
 *   siguiente host en vez de dejar toda la app bloqueada.
 *
 * [shared] además agrupa peticiones idénticas en vuelo: dos pantallas que piden
 * lo mismo a la vez comparten una sola llamada al portal.
 */
public class PortalRequestQueue(
    private val rateMs: Long = 450L,
    private val watchdogMs: Long = 12_000L,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private val gate = Mutex()
    private var busy: Boolean = false
    private val urgentWaiters = ArrayDeque<CompletableDeferred<Unit>>()
    private val normalWaiters = ArrayDeque<CompletableDeferred<Unit>>()
    private var lastSlot: TimeMark? = null

    private val dedupeMutex = Mutex()
    private val inflight = HashMap<String, CompletableDeferred<Result<Any?>>>()

    /** Ejecuta [block] con turno, ritmo y watchdog. */
    public suspend fun <T> execute(urgent: Boolean = false, block: suspend () -> T): T {
        acquire(urgent)
        try {
            val last = lastSlot
            if (last != null) {
                val missing = rateMs - last.elapsedNow().inWholeMilliseconds
                if (missing > 0) delay(missing)
            }
            lastSlot = timeSource.markNow()
            val result = withTimeoutOrNull(watchdogMs) { block() }
            if (result == null) {
                throw RequestWatchdogException("petición sin respuesta tras ${watchdogMs} ms")
            }
            return result
        } finally {
            release()
        }
    }

    /**
     * Agrupa llamadas idénticas por [key]: mientras una está en vuelo, las demás
     * esperan su resultado (o su error) sin repetir la petición. No aplica
     * turno ni watchdog por sí sola: el bloque del dueño debe pasar por
     * [execute] para cada intento HTTP (así un reintento de host no se bloquea
     * contra su propio turno).
     */
    @Suppress("UNCHECKED_CAST")
    public suspend fun <T> shared(
        key: String,
        block: suspend () -> T,
    ): T {
        var owner: CompletableDeferred<Result<Any?>>? = null
        val deferred: CompletableDeferred<Result<Any?>> = dedupeMutex.withLock {
            val existing = inflight[key]
            if (existing != null) {
                existing
            } else {
                CompletableDeferred<Result<Any?>>().also {
                    inflight[key] = it
                    owner = it
                }
            }
        }
        val mine = owner
        if (mine != null) {
            val result = try {
                Result.success(block())
            } catch (t: Throwable) {
                Result.failure(t)
            }
            dedupeMutex.withLock { inflight.remove(key) }
            mine.complete(result)
            return result.getOrThrow() as T
        }
        return deferred.await().getOrThrow() as T
    }

    private suspend fun acquire(urgent: Boolean) {
        val wait: CompletableDeferred<Unit>? = gate.withLock {
            if (!busy) {
                busy = true
                null
            } else {
                CompletableDeferred<Unit>().also { if (urgent) urgentWaiters.addLast(it) else normalWaiters.addLast(it) }
            }
        }
        wait?.await()
    }

    private suspend fun release() {
        gate.withLock {
            val next = urgentWaiters.removeFirstOrNull() ?: normalWaiters.removeFirstOrNull()
            if (next != null) next.complete(Unit) else busy = false
        }
    }
}
