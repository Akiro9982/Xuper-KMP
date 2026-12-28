package com.xuperclean.core.history

internal actual class HistoryMutex actual constructor() {
    private val lock = Any()

    actual fun <T> withLock(block: () -> T): T = synchronized(lock) { block() }
}

internal actual fun currentEpochMs(): Long = System.currentTimeMillis()
