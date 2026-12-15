package com.xuperclean.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** El perfil remoto es la vía de auto-recuperación: debe poder cambiar clave y registro. */
class PerfilRemotoTest {

    @Test
    fun elPerfilPorDefectoApuntaAPages() {
        val config = XuperConfig(sn = "x")
        assertTrue(config.profileUrl.startsWith("https://") && config.profileUrl.endsWith(".json"))
        assertEquals(
            "https://akiro9982.github.io/xuper-profile/profile.json",
            config.profileUrl,
        )
    }

    @Test
    fun elPerfilAplicaClaveBuildYRegistro() {
        val config = XuperConfig(sn = "x")
        val perfil = PortalProfile.parse(
            """{"apkVer":"44000","portalKey":"aaaa","registrationKey":"bbbb","reserve1":"cccc"}""",
        )!!
        perfil.applyTo(config)
        assertEquals("44000", config.apkVerHeader)
        assertEquals("aaaa", config.portalKey)
        assertEquals("bbbb", config.registrationKey)
        assertEquals("cccc", config.reserve1)
        assertTrue(perfil.updatesAnything())
    }

    @Test
    fun elPerfilClasicoSincronizaElRegistro() {
        // El registro (v3/snToken) declara el mismo build/app que la sesión: la cabecera
        // apkVer del registro es `apkVer` (43404), NO el apkVersion del cuerpo (49902).
        val config = XuperConfig(sn = "x")
        val perfil = PortalProfile.parse(
            """{"apkVer":"43404","apkVersion":"49902","portalKey":"aaaa","appId":"com.android.msandroid","spkgVer":"sp","sysVersion":"sy","hosts":["brkhzs.udigkkrc.com"]}""",
        )!!
        perfil.applyTo(config)
        assertEquals("43404", config.apkVerHeader)
        assertEquals("49902", config.apkVersion)
        assertEquals("43404", config.registrationApkVersion)
        assertEquals("com.android.msandroid", config.registrationAppId)
        assertEquals("sp", config.registrationSpkgVer)
        assertEquals("sy", config.registrationSysVersion)
        // Sin registrationHost explícito, el registro va al primer host del perfil.
        assertEquals("brkhzs.udigkkrc.com", config.registrationHost)
    }

    @Test
    fun elPerfilVacioNoPisaNada() {
        val config = XuperConfig(sn = "x")
        val antes = config.portalKey to config.apkVerHeader
        PortalProfile.parse("{}")!!.applyTo(config)
        assertEquals(antes, config.portalKey to config.apkVerHeader)
    }
}
