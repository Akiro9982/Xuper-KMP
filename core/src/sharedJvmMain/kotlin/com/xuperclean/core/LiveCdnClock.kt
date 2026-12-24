package com.xuperclean.core

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Reloj del CDN para firmar `start_moment`/`sign2`.
 *
 * El CDN valida la firma con la hora de su borde. Si el reloj del equipo está
 * adelantado o atrasado, responde 409/403 aunque la firma sea correcta. La
 * diferencia se toma del header `Date` de la primera respuesta y se aplica a
 * las peticiones siguientes al mismo host.
 */
public object LiveCdnClock {
    private val FORMATS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEEE, dd-MMM-yy HH:mm:ss zzz",
        "EEE MMM d HH:mm:ss yyyy",
    )

    /** Convierte el header `Date` (RFC 7231) a milisegundos; null si no se entiende. */
    public fun parseServerDate(value: String?): Long? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        for (pattern in FORMATS) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                    isLenient = false
                }.parse(text)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    /** Diferencia que hay que sumar al reloj local para firmar como el CDN. */
    public fun skewMs(serverDateMs: Long, localNowMs: Long): Long = serverDateMs - localNowMs

    /** Momento de firma corregido para un host concreto. */
    public fun signMoment(localNowMs: Long, skewMs: Long): Long = localNowMs + skewMs
}
