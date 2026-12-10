package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.JvmHttpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

// Recuperación de versión contra el portal real (red).
//
// El portal 5.x exige snToken en v8/active, así que primero se registra un terminal y
// luego se simula un build retirado cercano (60290) para comprobar que el sondeo lo
// resuelve con el build vigente (60291).
class RealVersionRecoveryTest {

    @Test
    fun `recupera el build retirado desde uno falso`() = runBlocking {
        val http = JvmHttpEngine()
        suspend fun post(
            host: String, ruta: String, cuerpo: String, clave: String,
            apk: String, version: String, spkg: String,
        ): String {
            val r = http.post(
                "https://$host$ruta",
                mapOf(
                    "apk" to apk, "apkVer" to version, "spkgVer" to spkg,
                    "user-agent" to "okhttp/4.9.3",
                    "content-type" to "application/json;charset=utf-8",
                    "cache-control" to "no-store",
                ),
                cuerpo.encodeToByteArray(),
            )
            val datos = Regex("\"data\"\\s*:\\s*\"([0-9a-fA-F]+)\"").find(r.bodyText)?.groupValues?.get(1)
                ?: return "{}"
            return XuperCrypto.decryptResponse(datos, clave)
        }

        val config = XuperConfig(sn = "").apply { profileUrl = "" }
        var identidad: PortalIdentity? = null
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) { identidad = identity }
        }
        NexusPortal(config, store) { h, r, c, k, a, v, s -> post(h, r, c, k, a, v, s) }.ensureRegistered()
        delay(2_000)

        config.apkVerHeader = "60290"
        config.versionRecoveryProbes = 8
        val cliente = XuperPortalClient(config, http)
        assertTrue(cliente.recoverVersion(), "no encontró ningún build aceptado")
        assertTrue(config.apkVerHeader == "60291", "build recuperado inesperado: " + config.apkVerHeader)
        println("build recuperado: " + config.apkVerHeader)
    }
}