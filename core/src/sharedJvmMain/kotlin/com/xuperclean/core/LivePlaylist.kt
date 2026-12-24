package com.xuperclean.core

import java.net.URL
import java.net.URLEncoder

/**
 * Política del directo HLS: qué hacer con las URIs del `#EXTM3U` y cómo responder
 * cuando el CDN falla un segmento.
 *
 * El reproductor no debe recibir un 200 con el cuerpo vacío si el CDN devolvió error:
 * eso se ve como fin de emisión. Un segmento que el borde todavía no publicó (404) se
 * reintenta; cualquier otro fallo se presenta como 502 para que el reproductor
 * vuelva a intentar.
 */
public object LivePlaylistPolicy {

    /** Intentos por segmento antes de pasar a otro CDN. */
    public const val SEGMENT_ATTEMPTS: Int = 3

    /** Espera entre intentos del mismo segmento (el borde publica cada pocos segundos). */
    public const val SEGMENT_WAIT_MS: Long = 350L

    /** Códigos del CDN que conviene reintentar sobre el mismo host. */
    public fun shouldRetrySegment(status: Int): Boolean =
        status == 404 || status == 408 || status == 429 || status in 500..599

    /**
     * Rechazo por firma/reloj: 401, 403, 409 o 451. Primero se recalibra el
     * reloj con el `Date` de la respuesta y se re-firma; si insiste, se renueva
     * el token/sesión del directo y se reintenta.
     */
    public fun isAuthRejection(status: Int): Boolean =
        status == 401 || status == 403 || status == 409 || status == 451

    /** Código que se entrega al reproductor: 200 si hay segmento, 502 en cualquier otro caso. */
    public fun statusForPlayer(status: Int): Int = if (status in 200..299) 200 else 502

    /**
     * Reescribe la playlist para que cada segmento (y la clave `#EXT-X-KEY`, si existe)
     * pase por [proxyBase] con su URL original en el parámetro `u`.
     *
     * Acepta URIs absolutas, relativas y protocolo-relativas resolviéndolas contra
     * [playlistUrl] igual que haría el reproductor.
     */
    public fun proxify(
        playlist: String,
        playlistUrl: String,
        proxyBase: String,
        token: String? = null,
        insertDiscontinuity: Boolean = false,
    ): String {
        val base = runCatching { URL(playlistUrl) }.getOrNull() ?: return playlist
        val sufijo = if (token.isNullOrEmpty()) "" else "&t=$token"
        val keyUri = Regex("""URI="([^"]*)"""")
        var discontinuidadPuesta = !insertDiscontinuity
        return playlist.lineSequence().joinToString("\n") { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> raw
                line.startsWith("#EXT-X-KEY") && line.contains("URI=\"") -> {
                    val match = keyUri.find(raw)
                    val uri = match?.groupValues?.get(1)
                    if (match == null || uri == null) raw
                    else {
                        val absolute = runCatching { URL(base, uri).toString() }.getOrNull()
                        if (absolute == null) raw
                        else raw.replaceRange(
                            match.groups[1]!!.range,
                            "$proxyBase/seg?u=${URLEncoder.encode(absolute, "UTF-8")}$sufijo",
                        )
                    }
                }
                line.startsWith("#") -> raw
                else -> {
                    val absolute = runCatching { URL(base, line).toString() }.getOrNull()
                    if (absolute == null) raw
                    else {
                        val proxificada = "$proxyBase/seg?u=${URLEncoder.encode(absolute, "UTF-8")}$sufijo"
                        // Tras rotar de CDN el reproductor debe reiniciar PTS/PCR:
                        // se marca con DISCONTINUITY el primer segmento servido.
                        if (!discontinuidadPuesta) {
                            discontinuidadPuesta = true
                            "#EXT-X-DISCONTINUITY\n$proxificada"
                        } else {
                            proxificada
                        }
                    }
                }
            }
        }
    }
}
