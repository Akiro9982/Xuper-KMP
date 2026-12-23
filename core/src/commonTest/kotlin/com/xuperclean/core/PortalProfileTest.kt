package com.xuperclean.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortalProfileTest {

    @Test
    fun parsea_json_valido() {
        val p = PortalProfile.parse("""{"apkVer":"50001","note":"nuevo"}""")
        assertEquals("50001", p?.apkVer)
        assertNull(p?.portalKey)
    }

    @Test
    fun json_invalido_devuelve_null() {
        assertNull(PortalProfile.parse("no soy json"))
    }

    @Test
    fun aplica_solo_los_campos_presentes() {
        val config = XuperConfig(sn = "x")
        PortalProfile(apkVer = "60000").applyTo(config)
        assertEquals("60000", config.apkVerHeader)
        // Sin clave en el perfil se conserva la por defecto (la del build vigente).
        assertEquals("db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b", config.portalKey)
    }

    @Test
    fun no_aplica_campos_vacios() {
        val config = XuperConfig(sn = "x")
        PortalProfile(apkVer = "  ", hosts = emptyList()).applyTo(config)
        assertEquals("49920", config.apkVerHeader)
        // Los hosts por defecto del build vigente se conservan.
        assertEquals(XuperConfig(sn = "x").portalHosts, config.portalHosts)
    }

    @Test
    fun mezcla_conserva_lo_anterior() {
        val previo = PortalProfile(apkVer = "50001", portalKey = "clave")
        val nuevo = PortalProfile(reserve1 = "abc")
        val mezcla = nuevo.mergedWith(previo)
        assertEquals("50001", mezcla.apkVer)
        assertEquals("clave", mezcla.portalKey)
        assertEquals("abc", mezcla.reserve1)
    }

    @Test
    fun el_anterior_puede_ser_null() {
        assertEquals("1", PortalProfile(apkVer = "1").mergedWith(null).apkVer)
    }

    @Test
    fun solo_cuenta_como_util_si_trae_algo() {
        assertFalse(PortalProfile(note = "x").updatesAnything())
        assertTrue(PortalProfile(apkVer = "1").updatesAnything())
    }

    @Test
    fun aplica_el_bloque_del_portal_movil() {
        val config = XuperConfig(sn = "x")
        PortalProfile(
            apkVer = "60291",
            apkVersion = "60291",
            appId = "com.msandroid.mobile",
            spkgVer = "9",
            sysVersion = "9",
            hosts = listOf("eaeylu.bvsvfb8c.com"),
        ).applyTo(config)
        assertEquals("com.msandroid.mobile", config.appId)
        assertEquals("9", config.spkgVer)
        assertEquals("9", config.sysVersion)
        assertEquals(listOf("eaeylu.bvsvfb8c.com"), config.portalHosts)
        assertTrue(PortalProfile(appId = "x").updatesAnything())
    }

    @Test
    fun aplica_columnas_del_portal_y_las_hereda() {
        val config = XuperConfig(sn = "x")
        PortalProfile(
            vodRootColumnId = 77030,
            vodRootColumnIds = listOf(77041, 87030),
            liveColumnId = 77040,
            liveTreeColumnId = 77030,
            homeColumnCode = "masmobile_vod",
            columnRootSelector = -1,
        ).applyTo(config)

        assertEquals(77030, config.vodRootColumnId)
        assertEquals(listOf(77041L, 87030L), config.vodRootColumnIds)
        assertEquals(77040, config.liveColumnId)
        assertEquals(77030, config.liveTreeColumnId)
        assertEquals("masmobile_vod", config.homeColumnCode)
        assertEquals(-1, config.columnRootSelector)

        val nuevo = PortalProfile(apkVer = "60801")
        val mezcla = nuevo.mergedWith(
            PortalProfile(vodRootColumnId = 77030, homeColumnCode = "masmobile_vod"),
        )
        assertEquals(77030, mezcla.vodRootColumnId)
        assertEquals("masmobile_vod", mezcla.homeColumnCode)
        assertTrue(PortalProfile(vodRootColumnId = 77030).updatesAnything())
    }

    @Test
    fun ida_y_vuelta_json() {
        val p = PortalProfile(apkVer = "1", hosts = listOf("a.com"))
        assertEquals(p, PortalProfile.parse(PortalProfile.encode(p)))
    }
}
