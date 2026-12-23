package com.xuperclean.core.net

import com.xuperclean.core.hex
import com.xuperclean.core.md5
import kotlin.random.Random

/**
 * Cabeceras de traza que el portal Xuper exige en **todas** las peticiones desde
 * el 2026-12-23:
 *
 * - `X-Request-Trace`: UUID v4 aleatorio, uno nuevo por petición.
 * - `X-Client-Meta`: `md5(traceId + [PORTAL_CLIENT_META_SALT])` en hexadecimal
 *   minúscula (constante del framework, como `SN_SALT`).
 *
 * Sin ellas el portal responde `portal200001` («版本已停止使用») aunque la clave
 * y el build sean válidos. Verificado con `scripts/portal_client.py` de
 * xuper-profile.
 */

/** Sal del cliente para `X-Client-Meta` (constante del framework). */
public const val PORTAL_CLIENT_META_SALT: String = "213f24ac-14b7-4c03-a209-383ead1b014f"

/** UUID v4 nuevo (8-4-4-4-12, versión 4 y variante RFC 4122). */
public fun portalTraceId(random: Random = Random.Default): String {
    val bytes = random.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
    val h = bytes.hex()
    return buildString(36) {
        append(h, 0, 8); append('-')
        append(h, 8, 12); append('-')
        append(h, 12, 16); append('-')
        append(h, 16, 20); append('-')
        append(h, 20, 32)
    }
}

/** `X-Client-Meta` para un traceId: md5(traceId + sal) en hexadecimal minúscula. */
public fun portalClientMeta(traceId: String): String =
    md5((traceId + PORTAL_CLIENT_META_SALT).encodeToByteArray()).hex()

/**
 * Cabeceras de traza listas para añadir al mapa de una petición al portal.
 * Cada llamada genera un `traceId` nuevo; nunca se reutiliza entre peticiones.
 */
public fun portalTraceHeaders(traceId: String = portalTraceId()): Map<String, String> =
    mapOf(
        "X-Request-Trace" to traceId,
        "X-Client-Meta" to portalClientMeta(traceId),
    )
