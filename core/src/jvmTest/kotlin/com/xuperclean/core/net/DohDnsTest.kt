package com.xuperclean.core.net

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** DoH preferente contra proveedores locales falsos: sin red real. */
class DohDnsTest {

    private class FakeDoh(val respuesta: String?, val status: Int = 200) {
        val hits = AtomicInteger(0)
        val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)

        val template: String get() = "http://127.0.0.1:${server.address.port}/resolve?name=%s&type=A"

        fun start(): FakeDoh {
            server.createContext("/resolve") { ex ->
                hits.incrementAndGet()
                ex.requestURI.query.orEmpty()
                val body = (respuesta ?: "{}").toByteArray()
                ex.responseHeaders.add("Content-Type", "application/dns-json")
                ex.sendResponseHeaders(status, body.size.toLong())
                ex.responseBody.use { if (body.isNotEmpty()) it.write(body) }
            }
            server.start()
            return this
        }
    }

    private fun json(ip: String) =
        """{"Status":0,"Answer":[{"name":"x","type":1,"TTL":60,"data":"$ip"}]}"""

    @Test
    fun `prefiere DoH aunque el DNS del sistema devuelva otra IP`() {
        val doh = FakeDoh(json("203.0.113.10")).start()
        try {
            var sistemaConsultado = false
            val dns = DohDns(
                useLegacyTls = false,
                providers = listOf(DohProvider("fake", doh.template)),
                systemLookup = {
                    sistemaConsultado = true
                    listOf(InetAddress.getByName("198.51.100.1"))
                },
            )
            val ips = dns.lookup("portal.invalid")
            assertEquals(listOf("203.0.113.10"), ips.map { it.hostAddress })
            assertTrue(!sistemaConsultado, "no debe usar el DNS del sistema si DoH responde")
        } finally {
            doh.server.stop(0)
        }
    }

    @Test
    fun `pasa al siguiente proveedor si el primero falla`() {
        val roto = FakeDoh(null, status = 503).start()
        val sano = FakeDoh(json("203.0.113.20")).start()
        try {
            val dns = DohDns(
                useLegacyTls = false,
                providers = listOf(DohProvider("roto", roto.template), DohProvider("sano", sano.template)),
                systemLookup = { error("no debe usarse el sistema") },
            )
            val ips = dns.lookup("portal.invalid")
            assertEquals(listOf("203.0.113.20"), ips.map { it.hostAddress })
            assertEquals(1, roto.hits.get())
            assertTrue(sano.hits.get() >= 1)
        } finally {
            roto.server.stop(0)
            sano.server.stop(0)
        }
    }

    @Test
    fun `cae al DNS del sistema solo si todos los DoH fallan y cachea`() {
        val roto = FakeDoh(null, status = 500).start()
        val sistema = AtomicInteger(0)
        try {
            val dns = DohDns(
                useLegacyTls = false,
                providers = listOf(DohProvider("roto", roto.template)),
                systemLookup = {
                    sistema.incrementAndGet()
                    listOf(InetAddress.getByName("198.51.100.7"))
                },
            )
            val a = dns.lookup("portal.invalid")
            val b = dns.lookup("portal.invalid")
            assertEquals(listOf("198.51.100.7"), a.map { it.hostAddress })
            assertEquals(a, b)
            // La segunda vez sale de caché: ni DoH ni sistema se vuelven a consultar.
            assertEquals(1, sistema.get())
            assertEquals(1, roto.hits.get())
        } finally {
            roto.server.stop(0)
        }
    }

    @Test
    fun `ignora respuestas sin registros A y falla si tampoco hay sistema`() {
        val vacio = FakeDoh("""{"Status":0,"Answer":[]}""").start()
        try {
            val dns = DohDns(
                useLegacyTls = false,
                providers = listOf(DohProvider("vacio", vacio.template)),
                systemLookup = { throw UnknownHostException("sin sistema") },
            )
            assertFailsWith<UnknownHostException> { dns.lookup("portal.invalid") }
        } finally {
            vacio.server.stop(0)
        }
    }
}
