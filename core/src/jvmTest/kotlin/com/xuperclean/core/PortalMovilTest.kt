package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.JvmHttpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Verificación real contra el portal 5.2.0 (requiere red, sin emulador).
//
// Reproduce la cadena completa del cliente móvil nuevo:
// registro v3/snToken -> v8/active -> v15/getSlbInfo -> v6/getLiveData.
// Sirve para comprobar el perfil publicado (host, clave, appId, build y reserve1)
// después de sacarlo del APK, sin instalar nada.
class PortalMovilTest {

    private val http: HttpEngine = JvmHttpEngine()

    private fun configDePrueba() = XuperConfig(sn = "").apply {
        profileUrl = ""            // el perfil remoto se prueba aparte
        macAddr = "02:11:22:33:44:55"
    }

    // POST crudo con la clave indicada; devuelve el campo data ya descifrado.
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
    fun cadena_completa_del_portal_movil() = runTest {
        val config = configDePrueba()
        var identidad: PortalIdentity? = null
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) { identidad = identity }
        }
        val nexus = NexusPortal(config, store) { host, ruta, cuerpo, clave, apk, version, spkg ->
            post(host, ruta, cuerpo, clave, apk, version, spkg)
        }
        val client = XuperPortalClient(config, http)

        // 1) Registro del terminal: snToken propio y SN derivado (md5 + sal).
        val ident = nexus.ensureRegistered()
        assertTrue(ident.snToken.isNotEmpty(), "snToken vacío")
        assertEquals(32, ident.sn.length, "sn inesperado: " + ident.sn)
        assertEquals(ident.snToken, config.snToken, "snToken no se propagó a la config")

        delay(3_000)

        // 2) Sesión. Desde 5.x active exige snToken.
        val cuenta = client.active()
        assertTrue(cuenta.userId.isNotEmpty(), "userId vacío")
        assertTrue(cuenta.userToken.isNotEmpty(), "userToken vacío")
        assertEquals("masmobile", cuenta.portalCode, "portalCode inesperado")
        assertTrue((cuenta.jwtToken?.length ?: 0) > 100, "jwtToken ausente")

        delay(3_000)

        // 3) CDNs (slb): necesita type=merge y liveCodeList=<portal>_live.
        val slb = client.slbInfo(cuenta)
        assertTrue(slb.cdnList.isNotEmpty(), "slb sin CDNs")
        assertTrue(
            slb.cdnList.any { it.cdnId?.contains("live") == true },
            "slb sin CDN de live: " + slb.cdnList.map { it.cdnId },
        )
        assertTrue((slb.playParams?.length ?: 0) > 0, "slb sin play_params")

        delay(3_000)

        // 4) Catálogo en vivo de la columna plana.
        val canales = client.liveData(cuenta)
        assertTrue(canales.size >= 100, "pocos canales: " + canales.size)
        assertTrue(canales.all { it.channelCode.isNotEmpty() }, "canal sin código")
        val conUrl = canales.firstOrNull { c -> c.liveAddressList.any { a -> a.playCode.isNotEmpty() } }
        assertTrue(conUrl != null, "ningún canal con playCode")
        println(
            "portal OK: userId=" + cuenta.userId + " portalCode=" + cuenta.portalCode +
                " canales=" + canales.size + " cdn=" + slb.cdnList.size +
                " ejemplo=" + conUrl.name + " (" + conUrl.liveAddressList.first().playCode + ")",
        )
    }
}