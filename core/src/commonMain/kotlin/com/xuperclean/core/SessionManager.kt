package com.xuperclean.core

import com.xuperclean.core.model.ActiveData
import com.xuperclean.core.model.SlbInfo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Estado de sesión completo: cuenta + CDNs.
 */
public class Session(
    public val account: ActiveData,
    public val slb: SlbInfo,
    public val refreshedAtMs: Long,
    /** Momento (ms) en que el SLB/token deja de valer; antes de esto la sesión se refresca. */
    public val expiresAtMs: Long = Long.MAX_VALUE,
)

/**
 * Gestión de sesión con refresco preventivo (30 min) y recuperación de kick
 * (iptv-api.md §9.1 y §14.3): si el portal/CDN rechaza por sesión sustituida
 * o token caducado, refresca y reintenta una vez.
 */
public class SessionManager(
    private val client: XuperPortalClient,
    private val config: XuperConfig,
    private val nowMs: () -> Long,
    /** Se invoca tras cada refresh (persistencia de la app, métricas...). */
    private val onRefreshed: (Session) -> Unit = {},
    /**
     * Prepara el terminal antes de cada refresh (registro de identidad, perfil…).
     * Se ejecuta dentro del mutex y ANTES de `active`, para que `sn` nunca vaya vacío.
     */
    private val preparar: suspend () -> Unit = {},
) {
    private val mutex = Mutex()
    private var session: Session? = null

    public val current: Session?
        get() = session

    /** Sesión válida, refrescando si es antigua o no existe. */
    public suspend fun ensureValid(): Session = mutex.withLock {
        val s = session
        if (s == null || isStale(s)) {
            refreshLocked()
        } else {
            s
        }
    }

    /** Fuerza un refresco (nueva llamada active + getSlbInfo). */
    public suspend fun refresh(): Session = mutex.withLock { refreshLocked() }

    /**
     * Ejecuta [block] con la sesión válida; si el portal lanza [XuperException.Kick],
     * refresca y reintenta una vez (debounce: máximo un kick cada [KICK_DEBOUNCE_MS]).
     */
    public suspend fun <T> withKickRetry(block: suspend (Session) -> T): T {
        var s = ensureValid()
        try {
            return block(s)
        } catch (e: XuperException) {
            // Un kick, o un error de portal que puede ser una sesión expulsada con código
            // desconocido: se refresca una vez y se reintenta. Errores de contenido no.
            if (!e.esReintentableTrasRefresco) throw e
            val now = nowMs()
            require(now - lastKickAt >= KICK_DEBOUNCE_MS || lastKickAt == 0L) {
                "kick reiterado: posible problema de sesión subyacente"
            }
            lastKickAt = now
            s = refresh()
            return block(s)
        }
    }

    private var lastKickAt: Long = 0

    private fun isStale(s: Session): Boolean =
        nowMs() - s.refreshedAtMs >= config.refreshMinutes * 60_000 || nowMs() >= s.expiresAtMs

    private suspend fun refreshLocked(): Session {
        preparar()
        client.refreshProfileIfNeeded()
        val account = client.active()
        require(account.portalCode.isNotEmpty()) { "active no devolvió portalCode" }
        val slb = client.slbInfo(account)
        val now = nowMs()
        val s = Session(
            account = account,
            slb = slb,
            refreshedAtMs = now,
            expiresAtMs = now + slbLifetimeMs(slb, now, config.refreshMinutes),
        )
        session = s
        onRefreshed(s)
        return s
    }

    public companion object {
        public const val KICK_DEBOUNCE_MS: Long = 60_000

        /** Margen antes del vencimiento real del token (ms). */
        public const val TOKEN_MARGIN_MS: Long = 5 * 60_000L

        /** Refresco mínimo aunque el token ya esté vencido: evita bucles de refresco. */
        public const val MIN_LIFETIME_MS: Long = 30_000L

        /**
         * Cuánto vale el SLB: el menor entre el refresco preventivo, el `invalidTime`
         * que declara el portal y el `expired=` de cada `Content-Auth`, con 5 minutos
         * de margen.
         */
        public fun slbLifetimeMs(slb: SlbInfo, nowMs: Long, refreshMinutes: Long): Long {
            val configurado = refreshMinutes * 60_000L
            val declarado = slb.invalidTime?.trim()?.toLongOrNull()
                ?.takeIf { it > 0 }?.times(1000L) ?: configurado
            val vencimientos = slb.cdnList
                .flatMap { it.urlList }
                .mapNotNull { url -> EXPIRED.find(url.url)?.groupValues?.get(1)?.toLongOrNull() }
                .map { segundos -> segundos * 1000L - nowMs - TOKEN_MARGIN_MS }
            val minimo = (listOf(configurado, declarado) + vencimientos).min()
            return minimo.coerceAtLeast(MIN_LIFETIME_MS)
        }

        private val EXPIRED = Regex("""(?:^|[&?])expired=(\d+)""")
    }
}
