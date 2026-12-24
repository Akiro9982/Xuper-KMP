package com.xuperclean.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkDiagnosticsTest {

    @Test
    fun `clasifica el DNS del operador frente a DoH`() {
        assertEquals("correcto", NetworkDiagnostics.classifyDns(listOf("1.2.3.4"), listOf("1.2.3.4", "5.6.7.8")))
        assertEquals("dns-alterado", NetworkDiagnostics.classifyDns(listOf("10.0.0.1"), listOf("1.2.3.4")))
        assertEquals("dns-operador-bloqueado", NetworkDiagnostics.classifyDns(emptyList(), listOf("1.2.3.4")))
        assertEquals("doh-bloqueado", NetworkDiagnostics.classifyDns(listOf("1.2.3.4"), emptyList()))
        assertEquals("sin-resolucion", NetworkDiagnostics.classifyDns(emptyList(), emptyList()))
    }

    @Test
    fun `distingue fallo de DNS, TCP y TLS por capas`() {
        assertEquals("correcto", NetworkDiagnostics.verdict("correcto", tcpOk = true, tlsOk = true))
        assertEquals("dns-alterado", NetworkDiagnostics.verdict("dns-alterado", tcpOk = true, tlsOk = true))
        assertEquals("sin-tcp", NetworkDiagnostics.verdict("dns-alterado", tcpOk = false, tlsOk = false))
        assertEquals("sin-resolucion", NetworkDiagnostics.verdict("sin-resolucion", tcpOk = false, tlsOk = false))
        assertEquals("tls-falla", NetworkDiagnostics.verdict("correcto", tcpOk = true, tlsOk = false))
    }

    @Test
    fun `diagnostica un host envenenado que igualmente conecta por la IP de DoH`() {
        var usadasTcp: List<String> = emptyList()
        val r = NetworkDiagnostics.diagnoseHost(
            host = "portal.test",
            systemLookup = { listOf("10.0.0.1") },
            dohLookup = { listOf("203.0.113.5") },
            tcpProbe = { ips, _ -> usadasTcp = ips; true },
            tlsProbe = { _, _, _ -> true },
        )
        assertEquals("dns-alterado", r.dnsVerdict)
        assertEquals("dns-alterado", r.verdict)
        assertTrue(r.tcpOk && r.tlsOk)
        // Prueba primero la IP de DoH, no la del operador.
        assertEquals("203.0.113.5", usadasTcp.first())
    }

    @Test
    fun `un host sin resolucion no intenta TCP ni TLS`() {
        var tcpLlamado = false
        var tlsLlamado = false
        val r = NetworkDiagnostics.diagnoseHost(
            host = "portal.test",
            systemLookup = { emptyList() },
            dohLookup = { emptyList() },
            tcpProbe = { _, _ -> tcpLlamado = true; true },
            tlsProbe = { _, _, _ -> tlsLlamado = true; true },
        )
        assertEquals("sin-resolucion", r.verdict)
        assertFalse(r.tcpOk)
        assertFalse(r.tlsOk)
        assertFalse(tcpLlamado)
        assertFalse(tlsLlamado)
    }
}
