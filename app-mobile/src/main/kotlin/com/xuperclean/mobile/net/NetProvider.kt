package com.xuperclean.mobile.net

import android.util.Log
import com.xuperclean.core.net.DohDns
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.NetClient
import com.xuperclean.core.net.OkHttpEngine
import com.xuperclean.mobile.BuildConfig
import okhttp3.OkHttpClient

/**
 * Proveedor único de red de la app: un solo OkHttpClient con DNS resiliente (DoH),
 * compartido por el portal (core), las imágenes (Coil) y el reproductor (media3).
 * Un solo pool de conexiones = menos memoria y sockets.
 *
 * La construcción vive en el core (`NetClient`/`OkHttpEngine`/`DohDns` compartidos);
 * aquí solo queda el perfil propio del móvil: timeouts más cortos porque un socket
 * muerto se detecta antes y el reintento automático del reproductor reabre la
 * descarga en la posición actual (antes se esperaban 25 s).
 */
object NetProvider {

    val dns: DohDns by lazy { DohDns() }

    val okHttpClient: OkHttpClient by lazy {
        NetClient.create(
            dns = dns,
            readTimeoutSec = 15,
            writeTimeoutSec = 15,
            retryOnConnectionFailure = true,
        )
    }

    /** Motor para el core (portal). */
    val httpEngine: HttpEngine by lazy {
        OkHttpEngine(okHttpClient) { mensaje ->
            if (BuildConfig.DEBUG) Log.d("XuperNet", mensaje)
        }
    }
}
