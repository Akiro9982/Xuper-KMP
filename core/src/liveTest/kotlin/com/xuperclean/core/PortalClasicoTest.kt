package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.JvmHttpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Verificación real contra el portal CLÁSICO (TV, build 49920) — requiere red.
//
// El perfil móvil 5.2.0 (build 60291) fue retirado por el portal (portal200001 en
// v3/snToken). El cliente clásico sigue aceptado hoy: verificado el 2026-12-15 con
// este mismo combo (cabecera apkVer 43404, apkVersion de cuerpo 49902, clave e7af…
// derivada del PORTAL_KEY del manifest de un APK en funcionamiento, host
// brkhzs.udigkkrc.com). Esta prueba aplica EXACTAMENTE el JSON que se publica en
// el repo de perfiles y recorre la cadena completa:
// registro v3/snToken -> v8/active -> v15/getSlbInfo -> v6/getLiveData -> VOD.
class PortalClasicoTest {

    private val http: HttpEngine = JvmHttpEngine()

    // El mismo JSON que va al repo de perfiles (profile.json).
    private val perfilPublicado = """
        {
          "apkVer": "43404",
          "apkVersion": "49902",
          "portalKey": "e7af1ed7de1ffddd7bd3fe37ebdffde9ef3fe1ae39edfeb8",
          "reserve1": "583442714b345572434a4d5769637461545a735936413d3d",
          "appId": "com.android.msandroid",
          "spkgVer": "2026-11-18 18:04:33_35_15_6.1.90-perf+",
          "sysVersion": "2026-11-18 18:04:33_35_15_6.1.90-perf+",
          "hosts": ["brkhzs.udigkkrc.com", "fuxok.nguvmqhpk.com"],
          "registrationHost": "brkhzs.udigkkrc.com",
          "registrationKey": "e7af1ed7de1ffddd7bd3fe37ebdffde9ef3fe1ae39edfeb8",
          "note": "perfil clasico TV verificado contra el portal el 2026-12-15: cabecera apkVer 43404 + apkVersion 49902 + clave derivada del PORTAL_KEY de un APK en funcionamiento (host brkhzs.udigkkrc.com): v3/snToken, v8/active, v15/getSlbInfo, v6/getLiveData y VOD responden. El perfil movil 5.2.0 (60291) fue retirado (portal200001)."
        }
    """.trimIndent()

    private fun configDePrueba(): XuperConfig {
        val config = XuperConfig(sn = "").apply { profileUrl = "" }
        PortalProfile.parse(perfilPublicado)!!.applyTo(config)
        return config
    }

    private suspend fun post(
        host: String, ruta: String, cuerpo: String, clave: String,
        apk: String, version: String, spkgVer: String,
    ): String {
        val r = http.post(
            "https://$host$ruta",
            mapOf(
                "apk" to apk,
                "apkVer" to version,
                "spkgVer" to spkgVer,
                "user-agent" to "okhttp/4.9.3",
                "content-type" to "application/json;charset=utf-8",
                "cache-control" to "no-store",
            ),
            cuerpo.encodeToByteArray(),
        )
        val codigo = Regex("\"returnCode\"\\s*:\\s*\"([^\"]*)\"").find(r.bodyText)?.groupValues?.get(1)
        if (codigo != null && codigo != "0") {
            val mensaje = Regex("\"errorMessage\"\\s*:\\s*\"([^\"]*)\"").find(r.bodyText)?.groupValues?.get(1)
            throw XuperException.of(codigo, mensaje)
        }
        val datos = Regex("\"data\"\\s*:\\s*\"([0-9a-fA-F]+)\"").find(r.bodyText)?.groupValues?.get(1)
            ?: return "{}"
        return XuperCrypto.decryptResponse(datos, clave)
    }

    @Test
    fun cadena_completa_del_portal_clasico() = runTest {
        val config = configDePrueba()
        // El perfil debe sincronizar también el registro (snToken) con el build clásico.
        assertEquals("43404", config.registrationApkVersion)
        assertEquals("com.android.msandroid", config.registrationAppId)
        assertEquals("brkhzs.udigkkrc.com", config.registrationHost)

        var identidad: PortalIdentity? = null
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) { identidad = identity }
        }
        val nexus = NexusPortal(config, store) { h, r, c, k, a, v, s -> post(h, r, c, k, a, v, s) }
        val client = XuperPortalClient(config, http)

        // 1) Registro del terminal (v3/snToken + active de registro).
        val ident = nexus.ensureRegistered()
        assertTrue(ident.snToken.isNotEmpty(), "snToken vacío")
        delay(2_000)

        // 2) Sesión.
        val cuenta = client.active()
        assertTrue(cuenta.userId.isNotEmpty(), "userId vacío")
        assertTrue(cuenta.userToken.isNotEmpty(), "userToken vacío")
        println("portal clásico OK: portalCode=" + cuenta.portalCode)

        delay(2_000)

        // 3) CDNs.
        val slb = client.slbInfo(cuenta)
        assertTrue(slb.cdnList.isNotEmpty(), "slb sin CDNs")
        assertTrue(
            slb.cdnList.any { it.cdnId?.contains("live") == true },
            "slb sin CDN de live: " + slb.cdnList.map { it.cdnId },
        )

        delay(2_000)

        // 4) Catálogo en vivo.
        val canales = client.liveData(cuenta)
        assertTrue(canales.size >= 500, "pocos canales: " + canales.size)
        val conUrl = canales.firstOrNull { c -> c.liveAddressList.any { a -> a.playCode.isNotEmpty() } }
        assertTrue(conUrl != null, "ningún canal con playCode")
        println(
            "clásico OK: canales=" + canales.size + " cdn=" + slb.cdnList.size +
                " ejemplo=" + conUrl.name,
        )

        delay(2_000)

        // 5) VOD: home y un ticket de reproducción.
        val home = client.nextColumns(cuenta)
        assertTrue(home.recommendList.isNotEmpty(), "VOD: sin filas en el home")
        val asset = home.recommendList.first { it.assetList.isNotEmpty() }.assetList.first()
        delay(2_000)
        val ticket = client.startPlayVod(session = cuenta, contentId = asset.contentId, type = asset.type ?: "1")
        assertTrue(ticket.episodeList.isNotEmpty(), "VOD: ticket sin episodios")
        println("VOD clásico OK: title=" + asset.name)
    }

    // --- Transición de grupo: identidad registrada en otro portal no sirve en este ---

    private fun nexusFalso(config: XuperConfig, identidad: PortalIdentity, pedidos: MutableList<String>): NexusPortal {
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) {}
        }
        return NexusPortal(config, store) { _, ruta, _, _, _, _, _ ->
            pedidos += ruta
            if (ruta.contains("snToken")) """{"snToken":"tokNuevo"}""" else """{"userId":"1","userToken":"2"}"""
        }
    }

    @Test
    fun identidadDeOtroHostSeRegistraDeNuevo() = runTest {
        val config = configDePrueba()
        val pedidos = mutableListOf<String>()
        val vieja = PortalIdentity(
            sn = "snViejo", macAddr = "02:00:00:00:00:01", androidId = "abcd",
            snToken = "tokViejo", registrationHost = "eaeylu.bvsvfb8c.com",
        )
        val ident = nexusFalso(config, vieja, pedidos).ensureRegistered()
        assertEquals("tokNuevo", ident.snToken)
        assertEquals("brkhzs.udigkkrc.com", ident.registrationHost)
        assertEquals("02:00:00:00:00:01", ident.macAddr) // conserva la huella del dispositivo
        assertTrue(pedidos.any { it.contains("snToken") }, "debió llamar a snToken: $pedidos")
    }

    @Test
    fun identidadDelMismoHostNoSeRegistraDeNuevo() = runTest {
        val config = configDePrueba()
        val pedidos = mutableListOf<String>()
        val actual = PortalIdentity(
            sn = "snActual", macAddr = "02:00:00:00:00:02", androidId = "abcde",
            snToken = "tokActual", registrationHost = "brkhzs.udigkkrc.com",
        )
        val ident = nexusFalso(config, actual, pedidos).ensureRegistered()
        assertEquals("tokActual", ident.snToken)
        assertTrue(pedidos.isEmpty(), "no debió hacer peticiones: $pedidos")
    }

    @Test
    fun identidadAntiguaSinHuellaSeRegistraDeNuevo() = runTest {
        val config = configDePrueba()
        val pedidos = mutableListOf<String>()
        val vieja = PortalIdentity(
            sn = "snViejo", macAddr = "02:00:00:00:00:03", androidId = "abcdef",
            snToken = "tokViejo",
        )
        val ident = nexusFalso(config, vieja, pedidos).ensureRegistered()
        assertEquals("tokNuevo", ident.snToken)
        assertEquals("brkhzs.udigkkrc.com", ident.registrationHost)
    }
}
