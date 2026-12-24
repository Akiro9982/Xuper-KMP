package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.HttpResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Failover de hosts: se recuerda el que respondió y los rechazos no se reintentan. */
class HostFailoverTest {

    private companion object {
        const val KEY = "568e194f-d170-4369-96e8-4a457f641880"

        fun activeRoot(token: String): String {
            val data = XuperCrypto.encryptRequest(
                buildJsonObject {
                    put("userId", "1")
                    put("userToken", token)
                    put("hasPay", "0")
                    put("userIdentity", "1")
                    put("portalCodeList", Json.parseToJsonElement("""[{"portalCode":"masnew","type":"1"}]"""))
                }.toString(),
                KEY,
            )
            return """{"returnCode":"0","errorMessage":"ok","data":"$data"}"""
        }
    }

    private class Engine(
        private val caidos: Set<String>,
        private val respuestas: (String) -> String,
    ) : HttpEngine {
        val hosts = mutableListOf<String>()

        override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult {
            val host = url.substringAfter("https://").substringBefore('/')
            hosts += host
            if (host in caidos) throw RuntimeException("timeout simulado en $host")
            return HttpResult(200, emptyMap(), respuestas(url).encodeToByteArray())
        }

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult =
            throw IllegalStateException("no GET")
    }

    @Test
    fun `se recuerda el ultimo host bueno y se prueba primero`() = runTest {
        val engine = Engine(caidos = setOf("h1.test")) { activeRoot("tok") }
        val config = XuperConfig(sn = "S").apply {
            portalKey = KEY
            portalHosts = listOf("h1.test", "h2.test")
        }
        val client = XuperPortalClient(config, engine)

        client.active()
        assertEquals(listOf("h1.test", "h2.test"), engine.hosts)

        client.active()
        // Segunda vez va directo al host bueno: no vuelve a pagar el fallo de h1.
        assertEquals(listOf("h1.test", "h2.test", "h2.test"), engine.hosts)
    }

    @Test
    fun `un rechazo del portal no se reintenta en otro host`() = runTest {
        val engine = Engine(caidos = emptySet()) {
            """{"returnCode":"aaa100028","errorMessage":"no logueado"}"""
        }
        val config = XuperConfig(sn = "S").apply {
            portalKey = KEY
            portalHosts = listOf("h1.test", "h2.test")
        }
        val client = XuperPortalClient(config, engine)

        val r = runCatching { client.active() }
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull() is XuperException.Kick)
        assertEquals(listOf("h1.test"), engine.hosts)
    }

    @Test
    fun `el registro hace failover si el host de registro esta caido`() = runTest {
        val guardadas = mutableListOf<PortalIdentity>()
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = guardadas.lastOrNull()
            override fun save(identity: PortalIdentity) { guardadas += identity }
        }
        val config = XuperConfig(sn = "").apply {
            portalHosts = listOf("h1.test", "h2.test")
            registrationHost = "h1.test"
        }
        val hostsUsados = mutableListOf<String>()
        val portal = NexusPortal(
            config, store,
            post = { host, ruta, _, _, _, _, _ ->
                hostsUsados += host
                if (host == "h1.test") throw RuntimeException("caido")
                when {
                    "snToken" in ruta -> """{"snToken":"tok123"}"""
                    "active" in ruta -> """{"userId":"u1","userToken":"t1"}"""
                    else -> "{}"
                }
            },
            hostsFor = { host -> (listOf(host) + config.portalHosts).distinct() },
        )

        val identidad = portal.ensureRegistered()
        assertTrue(identidad.registered)
        // snToken y active intentan primero el host de registro (caído) y luego el respaldo.
        assertEquals(listOf("h1.test", "h2.test", "h1.test", "h2.test"), hostsUsados)
        // La identidad queda marcada con el host de registro configurado (grupo del portal).
        assertEquals("h1.test", identidad.registrationHost)
    }
}
