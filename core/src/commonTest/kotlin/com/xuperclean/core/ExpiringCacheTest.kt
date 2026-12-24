package com.xuperclean.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExpiringCacheTest {

    @Test
    fun `un valor caduca cuando pasa su ttl`() {
        var ahora = 1_000L
        val cache = ExpiringCache<String, String>(ttlMs = 500, maxEntries = 2, nowMs = { ahora })
        cache.put("slb", "valor")
        assertEquals("valor", cache.get("slb"))
        ahora += 499
        assertEquals("valor", cache.get("slb"))
        ahora += 1
        assertNull(cache.get("slb"))
    }

    @Test
    fun `respeta el maximo de entradas y desaloja la menos usada`() {
        var ahora = 0L
        val cache = ExpiringCache<String, Int>(ttlMs = 10_000, maxEntries = 2, nowMs = { ahora })
        cache.put("a", 1)
        cache.put("b", 2)
        // Leer "a" la vuelve la más reciente; "b" queda como candidata a salir.
        assertEquals(1, cache.get("a"))
        ahora += 10
        cache.put("c", 3)
        assertEquals(1, cache.get("a"))
        assertNull(cache.get("b"))
        assertEquals(3, cache.get("c"))
    }

    @Test
    fun `clear vacia la cache`() {
        val cache = ExpiringCache<String, String>(ttlMs = 10_000, maxEntries = 4, nowMs = { 0L })
        cache.put("x", "1")
        cache.clear()
        assertNull(cache.get("x"))
        assertTrue(true)
    }
}
