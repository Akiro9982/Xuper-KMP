package com.xuperclean.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveCdnClockTest {

    @Test
    fun `lee el header Date RFC 1123 y calcula el desfase`() {
        val serverMs = LiveCdnClock.parseServerDate("Thu, 24 Dec 2026 22:00:00 GMT")
        assertEquals(1_798_149_600_000L, serverMs)
        // El equipo va 30 s adelantado: el desfase que se suma es -30 s.
        val skew = LiveCdnClock.skewMs(serverMs!!, serverMs + 30_000)
        assertEquals(-30_000L, skew)
        assertEquals(serverMs, LiveCdnClock.signMoment(serverMs + 30_000, skew))
    }

    @Test
    fun `un Date invalido o vacio devuelve null`() {
        assertNull(LiveCdnClock.parseServerDate(null))
        assertNull(LiveCdnClock.parseServerDate(""))
        assertNull(LiveCdnClock.parseServerDate("no es una fecha"))
    }
}
