package com.xuperclean.desktop.net

import com.xuperclean.core.net.DohDns
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.NetClient
import com.xuperclean.core.net.OkHttpEngine
import okhttp3.OkHttpClient

/**
 * Proveedor único de red de la app: un solo OkHttpClient con DNS resiliente (DoH),
 * compartido por el portal (core), las imágenes (Coil) y el reproductor (mpv vía
 * la URL del stream). Un solo pool de conexiones = menos memoria y sockets.
 *
 * La construcción vive en el core (`NetClient`/`OkHttpEngine`/`DohDns` compartidos);
 * en desktop no hace falta el TLS heredado (la JVM moderna ya confía en el portal).
 */
object NetProvider {

    val dns: DohDns by lazy { DohDns(useLegacyTls = false) }

    val okHttpClient: OkHttpClient by lazy {
        NetClient.create(dns = dns, useLegacyTls = false)
    }

    /** Motor para el core (portal). */
    val httpEngine: HttpEngine by lazy { OkHttpEngine(okHttpClient) }
}
