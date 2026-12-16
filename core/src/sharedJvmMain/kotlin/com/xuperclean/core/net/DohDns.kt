package com.xuperclean.core.net

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * DNS resiliente para gama baja: primero el del sistema; si falla (routers baratos,
 * DNS de operador caído), resuelve por DNS-over-HTTPS contra 1.1.1.1 (IP directa,
 * no necesita DNS) y cachea el resultado.
 *
 * Nació de un diagnóstico real: el DNS virtual del emulador resolvía el portal pero no
 * el CDN de pósters de forma intermitente.
 */
class DohDns(
    private val dohUrl: String = "https://1.1.1.1/dns-query?name=%s&type=A",
    // Android antiguo necesita las raíces empaquetadas (LegacyTls); en desktop la
    // JVM moderna ya confía en el portal y no hacen falta.
    private val useLegacyTls: Boolean = true,
) : Dns {

    // Caché con TTL: las IP de CDN rotan; sin expiración una IP muerta quedaría fijada para siempre.
    private val cache = HashMap<String, Pair<List<InetAddress>, Long>>()
    private val lock = Any()
    private val ttlMs = 300_000L

    // Un solo cliente para todos los lookups: crear uno por consulta dejaba pools e hilos sin cerrar.
    private val client: okhttp3.OkHttpClient by lazy {
        val builder = okhttp3.OkHttpClient.Builder()
            .connectTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (useLegacyTls) {
            val tls = LegacyTls.config
            builder.sslSocketFactory(tls.socketFactory, tls.trustManager)
        }
        builder.build()
    }

    private val dataRegex = Regex(""""data"\s*:\s*"([0-9a-fA-F.:]+)"""")

    override fun lookup(hostname: String): List<InetAddress> {
        // 1) caché exitosa previa
        synchronized(lock) { cache[hostname] }
            ?.takeIf { (System.currentTimeMillis() - it.second) < ttlMs }
            ?.let { return it.first }

        // 2) DNS del sistema (validando: MuMu llegó a devolver "[::]" basura)
        try {
            val addrs = InetAddress.getAllByName(hostname).filter { isValid(it) }
            if (addrs.isNotEmpty()) {
                synchronized(lock) { cache[hostname] = addrs to System.currentTimeMillis() }
                return addrs
            }
        } catch (_: UnknownHostException) {
            // continuar con DoH
        }

        // 3) DoH por IP directa (no requiere DNS): 1.1.1.1 y 8.8.8.8
        for (resolver in listOf("1.1.1.1", "8.8.8.8")) {
            try {
                val ips = dohLookup(hostname, resolver).filter { isValid(it) }
                if (ips.isNotEmpty()) {
                    synchronized(lock) { cache[hostname] = ips to System.currentTimeMillis() }
                    return ips
                }
            } catch (_: Exception) {
                // siguiente resolver
            }
        }
        throw UnknownHostException("No se pudo resolver $hostname (sistema ni DoH)")
    }

    /** Descarta direcciones inútiles: any-local (:: / 0.0.0.0), loopback y vacías. */
    private fun isValid(addr: InetAddress): Boolean {
        val s = addr.hostAddress ?: return false
        if (s.isEmpty() || s == "::" || s == "0.0.0.0") return false
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress) return false
        return true
    }

    private fun dohLookup(host: String, resolver: String): List<InetAddress> {
        // Cliente mínimo SIN DNS compartido (la URL es una IP literal): ver el campo `client`.
        val url = dohUrl.replace("%s", java.net.URLEncoder.encode(host, "UTF-8"))
            .replace("https://1.1.1.1", "https://$resolver")
            .replace("https://8.8.8.8", "https://$resolver")
        val req = okhttp3.Request.Builder()
            .url(url)
            .header("accept", "application/dns-json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            // parseo JSON mínimo sin dependencias: "data":"1.2.3.4"
            return dataRegex.findAll(body)
                .map { it.groupValues[1] }
                .mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                .toList()
        }
    }
}
