package com.xuperclean.core.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * Un proveedor de DNS-over-HTTPS. [urlTemplate] lleva `%s` para el nombre a
 * resolver; [bootstrapIps] son direcciones fijas del proveedor para no depender
 * del DNS del operador ni para resolver el propio nombre del proveedor.
 */
public data class DohProvider(
    public val name: String,
    public val urlTemplate: String,
    public val hostName: String = "",
    public val bootstrapIps: List<String> = emptyList(),
)

/**
 * DNS resiliente con **DoH primero**:
 *
 * 1. Caché de respuestas recientes (5 min).
 * 2. DoH contra varios proveedores por turnos (Cloudflare, Google, AdGuard),
 *    conectando por IP fija con el certificado validado contra el nombre real.
 *    No se usa el DNS del operador para resolver el proveedor.
 * 3. Solo si todos los DoH fallan, se recurre al DNS del sistema como respaldo
 *    (con caché corta de 1 min).
 *
 * Nació del problema de operadores que envenenan el DNS: el sistema responde
 * una IP «válida» pero muerta, así que preguntar primero al sistema y solo usar
 * DoH cuando lanza error no basta. Aquí DoH tiene prioridad.
 */
class DohDns(
    private val useLegacyTls: Boolean = true,
    private val providers: List<DohProvider> = DEFAULT_PROVIDERS,
    private val systemLookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val callTimeoutMs: Long = 4_000,
) : Dns {

    private val cache = HashMap<String, Cached>()
    private val lock = Any()
    private val ttlMs = 300_000L
    private val systemTtlMs = 60_000L

    private data class Cached(val ips: List<InetAddress>, val at: Long, val ttlMs: Long)

    /** DNS propio del cliente DoH: resuelve el host del proveedor con sus IP fijas. */
    private val bootstrapDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val fijos = providers.firstOrNull { it.hostName == hostname }?.bootstrapIps.orEmpty()
            return if (fijos.isNotEmpty()) {
                fijos.mapNotNull { ip -> runCatching { InetAddress.getByName(ip) }.getOrNull() }
            } else {
                InetAddress.getAllByName(hostname).toList()
            }
        }
    }

    private val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .dns(bootstrapDns)
            .connectTimeout(3_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(callTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(callTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (useLegacyTls) {
            val tls = LegacyTls.config
            builder.sslSocketFactory(tls.socketFactory, tls.trustManager)
        }
        builder.build()
    }

    private val dataRegex = Regex("""data"\s*:\s*"([0-9a-fA-F.:]+)"""")

    override fun lookup(hostname: String): List<InetAddress> {
        if (isIpLiteral(hostname)) {
            return listOf(InetAddress.getByName(hostname))
        }
        val now = System.currentTimeMillis()
        synchronized(lock) {
            cache[hostname]?.let { c ->
                if (now - c.at < c.ttlMs) return c.ips
                cache.remove(hostname)
            }
        }

        // 1) DoH preferente: varios proveedores hasta que uno conteste.
        val dohIps = lookupOverDoH(hostname).filter { isValidIpv4(it) }
            .mapNotNull { ip -> runCatching { InetAddress.getByName(ip) }.getOrNull() }
        if (dohIps.isNotEmpty()) {
            synchronized(lock) { cache[hostname] = Cached(dohIps, now, ttlMs) }
            return dohIps
        }

        // 2) Respaldo: DNS del sistema, solo si ningún DoH respondió.
        try {
            val sistema = systemLookup(hostname).filter { isValid(it) }
            if (sistema.isNotEmpty()) {
                synchronized(lock) { cache[hostname] = Cached(sistema, now, systemTtlMs) }
                return sistema
            }
        } catch (_: UnknownHostException) {
            // se informa abajo
        }
        throw UnknownHostException("No se pudo resolver $hostname (DoH ni DNS del sistema)")
    }

    /**
     * Consulta a los proveedores DoH en orden y devuelve las IPv4 de la primera
     * respuesta válida. Para diagnóstico; [lookup] usa caché.
     */
    fun lookupOverDoH(hostname: String, ahoraMs: Long = System.currentTimeMillis()): List<String> {
        val encoded = URLEncoder.encode(hostname, "UTF-8")
        for (provider in providers) {
            val ips = runCatching { queryProvider(provider, encoded) }.getOrNull().orEmpty()
            if (ips.isNotEmpty()) return ips
        }
        return emptyList()
    }

    private fun queryProvider(provider: DohProvider, encodedHost: String): List<String> {
        val url = provider.urlTemplate.replace("%s", encodedHost)
        val req = Request.Builder()
            .url(url)
            .header("accept", "application/dns-json")
            .header("user-agent", "Xuper-KMP-DNS")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            if (body.contains("\"Status\":") && !body.contains("\"Status\":0")) {
                // Respuesta DNS válida sin registros (NXDOMAIN/SERVFAIL): el
                // proveedor está sano pero este nombre no existe allí.
                return emptyList()
            }
            return dataRegex.findAll(body)
                .map { it.groupValues[1] }
                .filter { isValidIpv4(it) }
                .toList()
        }
    }

    private fun isIpLiteral(host: String): Boolean =
        host == "localhost" || IPv4.matches(host) || host.contains(':')

    private fun isValidIpv4(value: String): Boolean {
        if (!IPv4.matches(value)) return false
        val partes = value.split('.').mapNotNull { it.toIntOrNull() }
        if (partes.size != 4 || partes.any { it !in 0..255 }) return false
        // Descarta any-local/loopback/broadcast: un portal o CDN nunca apunta ahí.
        if (partes.all { it == 0 }) return false
        if (partes[0] == 127) return false
        if (partes[0] == 169 && partes[1] == 254) return false
        return true
    }

    private fun isValid(addr: InetAddress): Boolean {
        val s = addr.hostAddress ?: return false
        if (s.isEmpty() || s == "::" || s == "0.0.0.0") return false
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress) return false
        return true
    }

    public companion object {
        private val IPv4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

        /** Proveedores por defecto: tres redes distintas para no depender de una sola. */
        public val DEFAULT_PROVIDERS: List<DohProvider> = listOf(
            DohProvider(
                name = "cloudflare",
                urlTemplate = "https://cloudflare-dns.com/dns-query?name=%s&type=A",
                hostName = "cloudflare-dns.com",
                bootstrapIps = listOf("1.1.1.1", "1.0.0.1"),
            ),
            DohProvider(
                name = "google",
                urlTemplate = "https://dns.google/resolve?name=%s&type=A",
                hostName = "dns.google",
                bootstrapIps = listOf("8.8.8.8", "8.8.4.4"),
            ),
            DohProvider(
                name = "adguard",
                urlTemplate = "https://dns.adguard-dns.com/resolve?name=%s&type=A",
                hostName = "dns.adguard-dns.com",
                bootstrapIps = listOf("94.140.14.14", "94.140.15.15"),
            ),
        )
    }
}
