package com.xuperclean.core.net

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Resultado por host de comparar DNS del sistema, DNS seguro, TCP y TLS. */
public data class HostDiagnostic(
    public val host: String,
    public val systemIps: List<String>,
    public val dohIps: List<String>,
    public val dnsVerdict: String,
    public val tcpOk: Boolean,
    public val tcpMs: Long,
    public val tlsOk: Boolean,
    public val tlsMs: Long,
    public val verdict: String,
) {
    public fun resumen(): String = buildString {
        append(host).append(" · ").append(verdict)
        append(" · DNS sistema=").append(systemIps.ifEmpty { listOf("—") }.joinToString(","))
        append(" · DoH=").append(dohIps.ifEmpty { listOf("—") }.joinToString(","))
        append(" · DNS=").append(dnsVerdict)
        append(" · TCP443=").append(if (tcpOk) "${tcpMs}ms" else "falla")
        append(" · TLS=").append(if (tlsOk) "${tlsMs}ms" else "falla")
    }
}

/**
 * Diagnóstico de red por capas, portado del cliente webOS:
 *
 * 1. Resolución del DNS del operador frente a DNS-over-HTTPS (detecta DNS
 *    envenenado o bloqueado).
 * 2. Conexión TCP al puerto 443.
 * 3. Handshake TLS con validación de certificado y SNI real del host.
 *
 * Cada capa se prueba por separado para saber si el fallo es de DNS, de red o
 * de TLS, en vez de mostrar solo «sin conexión».
 */
public object NetworkDiagnostics {

    public fun classifyDns(systemIps: List<String>, dohIps: List<String>): String {
        val sis = systemIps.filter { it.isNotBlank() }.toSet()
        val doh = dohIps.filter { it.isNotBlank() }.toSet()
        return when {
            sis.isEmpty() && doh.isEmpty() -> "sin-resolucion"
            sis.isEmpty() -> "dns-operador-bloqueado"
            doh.isEmpty() -> "doh-bloqueado"
            sis.intersect(doh).isNotEmpty() -> "correcto"
            else -> "dns-alterado"
        }
    }

    public fun verdict(dnsVerdict: String, tcpOk: Boolean, tlsOk: Boolean): String = when {
        !tcpOk && dnsVerdict == "sin-resolucion" -> "sin-resolucion"
        !tcpOk -> "sin-tcp"
        !tlsOk -> "tls-falla"
        else -> dnsVerdict
    }

    /** Versión inyectable para pruebas: todas las capas son funciones. */
    public fun diagnoseHost(
        host: String,
        systemLookup: (String) -> List<String>,
        dohLookup: (String) -> List<String>,
        tcpProbe: (List<String>, Int) -> Boolean,
        tlsProbe: (String, List<String>, Int) -> Boolean,
        port: Int = 443,
    ): HostDiagnostic {
        val sistema = runCatching { systemLookup(host) }.getOrDefault(emptyList())
        val doh = runCatching { dohLookup(host) }.getOrDefault(emptyList())
        val dnsVeredicto = classifyDns(sistema, doh)
        val candidatas = (doh + sistema).distinct().filter { it.isNotBlank() }
        val t0 = System.currentTimeMillis()
        val tcp = candidatas.isNotEmpty() && runCatching { tcpProbe(candidatas, port) }.getOrDefault(false)
        val tcpMs = System.currentTimeMillis() - t0
        val t1 = System.currentTimeMillis()
        val tls = tcp && runCatching { tlsProbe(host, candidatas, port) }.getOrDefault(false)
        val tlsMs = System.currentTimeMillis() - t1
        return HostDiagnostic(
            host = host,
            systemIps = sistema,
            dohIps = doh,
            dnsVerdict = dnsVeredicto,
            tcpOk = tcp,
            tcpMs = tcpMs,
            tlsOk = tls,
            tlsMs = tlsMs,
            verdict = verdict(dnsVeredicto, tcp, tls),
        )
    }

    /** Diagnóstico real de una lista de hosts usando el DoH de la app. */
    public fun diagnose(hosts: List<String>, dns: DohDns, port: Int = 443): List<HostDiagnostic> =
        hosts.distinct().map { host ->
            diagnoseHost(
                host = host,
                systemLookup = { h -> InetAddress.getAllByName(h).mapNotNull { it.hostAddress }.filter { ip -> !ip.startsWith("127.") && ip != "0.0.0.0" } },
                dohLookup = { h -> dns.lookupOverDoH(h) },
                tcpProbe = { ips, p -> tcpConnect(ips, p) },
                tlsProbe = { h, ips, p -> tlsHandshake(h, ips, p) },
                port = port,
            )
        }

    private fun tcpConnect(ips: List<String>, port: Int): Boolean {
        for (ip in ips) {
            val ok = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(ip, port), 4_000)
                    true
                }
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    private fun tlsHandshake(host: String, ips: List<String>, port: Int): Boolean {
        for (ip in ips) {
            val ok = runCatching {
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val socket = factory.createSocket() as SSLSocket
                socket.use { s ->
                    s.connect(InetSocketAddress(ip, port), 4_000)
                    s.soTimeout = 4_000
                    val params = s.sslParameters
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    params.serverNames = listOf(SNIHostName(host))
                    s.sslParameters = params
                    s.startHandshake()
                    true
                }
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }
}
