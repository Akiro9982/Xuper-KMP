package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.JvmHttpEngine
import com.xuperclean.core.net.portalTraceHeaders
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verificación real contra el portal con el **perfil vigente** (49920) — requiere red.
 *
 * Comprueba lo que rompió el 2026-12-23: el portal ahora exige `X-Request-Trace` y
 * `X-Client-Meta` en todas las peticiones; sin ellas responde `portal200001`.
 * Usa el cliente de producción ([XuperPortalClient], que añade las cabeceras por su
 * cuenta) y la función de producción [portalTraceHeaders] para el registro.
 *
 * Se ejecuta con `./gradlew :core:liveJvmTest --tests "com.xuperclean.core.PortalPerfilVigenteTest"`.
 */
class PortalPerfilVigenteTest {

    private val http: HttpEngine = JvmHttpEngine()

    // El mismo JSON que publica akiro9982.github.io/xuper-profile/profile.json.
    private val perfilPublicado = """
        {
          "apkVer": "49920",
          "apkVersion": "49920",
          "portalKey": "db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b",
          "reserve1": "583442714b345572434a4d5769637461545a735936413d3d",
          "appId": "com.android.msandroid",
          "spkgVer": "2024-12-06 10:43:45_33_13_",
          "sysVersion": "2024-12-06 10:43:45_33_13_",
          "hosts": ["edastu.udigkkrc.com", "brkhzs.udigkkrc.com"],
          "registrationHost": "brkhzs.udigkkrc.com",
          "registrationKey": "db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b"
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
            buildMap {
                put("apk", apk)
                put("apkVer", version)
                put("spkgVer", spkgVer)
                put("user-agent", "okhttp/4.9.3")
                put("content-type", "application/json;charset=utf-8")
                put("cache-control", "no-store")
                putAll(portalTraceHeaders())
            },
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
    fun laCadenaCompletaFuncionaConTrazaYPerfilVigente() = runTest(timeout = 180.seconds) {
        val config = configDePrueba()
        assertEquals("49920", config.apkVerHeader)
        assertEquals("49920", config.registrationApkVersion)
        assertEquals("brkhzs.udigkkrc.com", config.registrationHost)

        var identidad: PortalIdentity? = null
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) { identidad = identity }
        }
        val nexus = NexusPortal(config, store) { h, r, c, k, a, v, s -> post(h, r, c, k, a, v, s) }
        val client = XuperPortalClient(config, http)

        // 1) Registro con traza: v3/snToken + active de registro.
        val ident = nexus.ensureRegistered()
        assertTrue(ident.snToken.isNotEmpty(), "snToken vacío")
        assertEquals(32, ident.sn.length, "sn inesperado: " + ident.sn)
        delay(2_000)

        // 2) Sesión con traza (XuperPortalClient.portalHeaders).
        val cuenta = client.active()
        assertTrue(cuenta.userId.isNotEmpty(), "userId vacío")
        assertTrue(cuenta.userToken.isNotEmpty(), "userToken vacío")
        delay(2_000)

        // 3) CDNs y catálogo en vivo.
        val slb = client.slbInfo(cuenta)
        assertTrue(slb.cdnList.isNotEmpty(), "slb sin CDNs")
        delay(2_000)
        val canales = client.liveData(cuenta)
        assertTrue(canales.size >= 500, "pocos canales: " + canales.size)
        val conUrl = canales.firstOrNull { c -> c.liveAddressList.any { a -> a.playCode.isNotEmpty() } }
        assertTrue(conUrl != null, "ningún canal con playCode")
        println(
            "perfil vigente OK: portalCode=" + cuenta.portalCode + " canales=" + canales.size +
                " cdn=" + slb.cdnList.size + " ejemplo=" + conUrl!!.name,
        )
    }
}
