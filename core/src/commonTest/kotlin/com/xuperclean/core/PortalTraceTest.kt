package com.xuperclean.core

import com.xuperclean.core.net.PORTAL_CLIENT_META_SALT
import com.xuperclean.core.net.portalClientMeta
import com.xuperclean.core.net.portalTraceHeaders
import com.xuperclean.core.net.portalTraceId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Cabeceras de traza que el portal exige desde 2026-12-23. Sin ellas responde
 * `portal200001` aunque la clave y el build sean válidos (ver `docs/portal.md`
 * de xuper-profile y `scripts/portal_client.py`).
 */
class PortalTraceTest {

    @Test
    fun elTraceIdEsUnUuidV4Valido() {
        val id = portalTraceId()
        assertTrue(UUID_V4.matches(id), "no es UUID v4: $id")
        // Sin repetir: cada petición lleva uno nuevo.
        val muchos = List(200) { portalTraceId() }
        assertEquals(muchos.size, muchos.toSet().size, "traceId repetido")
    }

    @Test
    fun elClientMetaEsMd5DelTraceIdYLaSal() {
        // Vector fijo: md5("0f0e0d0c-0b0a-4908-8706-050403020100" + sal).
        val trace = "0f0e0d0c-0b0a-4908-8706-050403020100"
        assertEquals("dd473e160f7e3091f2cf38b46a470da9", portalClientMeta(trace))
        // Y cambia con el traceId: no es una constante.
        assertNotEquals(portalClientMeta(trace), portalClientMeta(portalTraceId()))
    }

    @Test
    fun lasCabecerasLlevanTraceNuevoYMetaCorrespondiente() {
        val a = portalTraceHeaders()
        val b = portalTraceHeaders()
        assertEquals(setOf("X-Request-Trace", "X-Client-Meta"), a.keys)
        assertNotEquals(a["X-Request-Trace"], b["X-Request-Trace"], "traceId reutilizado")
        val trace = a.getValue("X-Request-Trace")
        assertEquals(portalClientMeta(trace), a.getValue("X-Client-Meta"))
        assertEquals("213f24ac-14b7-4c03-a209-383ead1b014f", PORTAL_CLIENT_META_SALT)
    }

    private companion object {
        val UUID_V4 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    }
}
