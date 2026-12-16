package com.xuperclean.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Motor HTTP para el core basado en OkHttp (con DNS resiliente DoH).
 * Reutiliza el cliente compartido de la app (mismo pool de conexiones).
 *
 * [debugLog] solo recibe la línea de estado (`POST url -> 200`) y solo si la app
 * decide registrarla (en Android, solo en build debug); nunca cabeceras ni cuerpos.
 */
public class OkHttpEngine(
    private val client: OkHttpClient,
    private val debugLog: ((String) -> Unit)? = null,
) : HttpEngine {

    override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult =
        request("POST", url, headers, body.toRequestBody("application/json;charset=utf-8".toMediaTypeOrNull()))

    override suspend fun get(url: String, headers: Map<String, String>): HttpResult =
        request("GET", url, headers, null)

    private suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: okhttp3.RequestBody?,
    ): HttpResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (body != null) builder.post(body) else builder.get()
        // Sin logs de cabeceras ni cuerpos en release: llevan licencias/tokens y
        // allocan en cada petición. Solo el código HTTP, y solo si hay debugLog.
        client.newCall(builder.build()).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            debugLog?.invoke("$method $url -> ${resp.code}")
            HttpResult(
                status = resp.code,
                headers = resp.headers.toMap(),
                body = bytes,
            )
        }
    }
}
