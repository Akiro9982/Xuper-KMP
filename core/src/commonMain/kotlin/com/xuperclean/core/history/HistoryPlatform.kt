package com.xuperclean.core.history

/**
 * Cerrojo mínimo de la plataforma. El repositorio lo usa para que las lecturas,
 * los cambios y la escritura del archivo sean una sola operación ordenada.
 */
internal expect class HistoryMutex() {
    fun <T> withLock(block: () -> T): T
}

/** Reloj de pared en milisegundos desde 1970 (solo para fechas visibles). */
internal expect fun currentEpochMs(): Long
