package com.xuperclean.core.net

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Fábrica del OkHttpClient compartido de cada app (pool único para portal, Coil y
 * reproductor). Los perfiles difieren solo en timeouts/TLS; el DNS resiliente es
 * el mismo [DohDns] en las tres plataformas.
 */
public object NetClient {

    /**
     * @param useLegacyTls raíces TLS empaquetadas para Android antiguo (desktop: false).
     * @param writeTimeoutSec null = no tocar el timeout de escritura por defecto de OkHttp.
     */
    public fun create(
        dns: DohDns,
        useLegacyTls: Boolean = true,
        readTimeoutSec: Long = 25,
        writeTimeoutSec: Long? = null,
        // true es el defecto de OkHttp (y el comportamiento histórico de TV/desktop).
        retryOnConnectionFailure: Boolean = true,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .retryOnConnectionFailure(retryOnConnectionFailure)
            .followRedirects(true)
        if (writeTimeoutSec != null) {
            builder.writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
        }
        if (useLegacyTls) {
            val tls = LegacyTls.config
            builder.sslSocketFactory(tls.socketFactory, tls.trustManager)
        }
        return builder.build()
    }
}
