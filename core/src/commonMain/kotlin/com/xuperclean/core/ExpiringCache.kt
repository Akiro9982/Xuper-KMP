package com.xuperclean.core

/**
 * Caché pequeña con TTL y límite de entradas (LRU por acceso).
 *
 * Sustituye a los campos «para siempre» del repositorio: el SLB, los canales o
 * el home guardaban el primer resultado hasta cerrar la app aunque las IP del
 * portal o los tokens de CDN ya hubieran rotado.
 */
public class ExpiringCache<K, V>(
    private val ttlMs: Long,
    private val maxEntries: Int = 8,
    private val nowMs: () -> Long,
) {
    private class Node<V>(val value: V, val at: Long)

    private val entries = LinkedHashMap<K, Node<V>>(16, 0.75f, true)

    @Synchronized
    public fun get(key: K): V? {
        val node = entries[key] ?: return null
        if (nowMs() - node.at >= ttlMs) {
            entries.remove(key)
            return null
        }
        return node.value
    }

    @Synchronized
    public fun put(key: K, value: V) {
        entries[key] = Node(value, nowMs())
        while (entries.size > maxEntries) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    @Synchronized
    public fun clear() {
        entries.clear()
    }
}
