package com.xuperclean.core

import com.xuperclean.core.net.HttpEngine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Valores de conexión que el proveedor puede rotar (build aceptado, clave del portal,
 * `reserve1`, hosts). Se pueden sobreescribir sin recompilar: perfil remoto o almacén local.
 *
 * Cualquier campo nulo conserva el valor por defecto del cliente.
 */

@Serializable

public data class PortalProfile(
    val apkVer: String? = null,
    val apkVersion: String? = null,
    val portalKey: String? = null,
    /**
     * Claves candidatas (rotación de PORTAL_KEY): la primera que supere la sonda
     * `active` se adopta. Permite publicar la clave actual junto con las anteriores
     * para cubrir el caso en que el cliente todavía no recibió la última.
     */
    val portalKeys: List<String> = emptyList(),
    val reserve1: String? = null,
    // appId del cliente (el portal valida el grupo: movil usa com.msandroid.mobile).
    val appId: String? = null,
    // Cabecera spkgVer: en el build 5.2.0 es un contador corto (9), no una fecha.
    val spkgVer: String? = null,
    // sysVersion declarado en los bodies.
    val sysVersion: String? = null,
    /** Clave del host de registro, si también se movió. */
    val registrationKey: String? = null,
    val registrationHost: String? = null,
    val hosts: List<String> = emptyList(),
    /**
     * Identificadores de columnas del portal. El proveedor los renumera sin avisar
     * (el árbol VOD cambió de 87026 a 77030); publicarlos aquí evita que una sección
     * siga con el valor viejo mientras otras ya usan el nuevo.
     */
    val liveColumnId: Long? = null,
    val liveTreeColumnId: Long? = null,
    val vodRootColumnId: Long? = null,
    val vodRootColumnIds: List<Long> = emptyList(),
    val homeColumnCode: String? = null,
    val columnRootSelector: Long? = null,
    /** Credenciales de TMDB para el enriquecimiento (opcional). */
    val tmdbApiKey: String? = null,
    val tmdbAccessToken: String? = null,
    /** Idioma de títulos/sinopsis de TMDB (por defecto es-MX). */
    val tmdbLanguage: String? = null,
    val note: String? = null,
) {
    public fun applyTo(config: XuperConfig) {
        apkVer?.takeIf { it.isNotBlank() }?.let { config.apkVerHeader = it }
        apkVersion?.takeIf { it.isNotBlank() }?.let { config.apkVersion = it }
        (portalKey ?: portalKeys.firstOrNull())?.takeIf { it.isNotBlank() }?.let { config.portalKey = it }
        reserve1?.takeIf { it.isNotBlank() }?.let { config.reserve1 = it }
        appId?.takeIf { it.isNotBlank() }?.let { config.appId = it }
        spkgVer?.takeIf { it.isNotBlank() }?.let { config.spkgVer = it }
        sysVersion?.takeIf { it.isNotBlank() }?.let { config.sysVersion = it }
        registrationKey?.takeIf { it.isNotBlank() }?.let { config.registrationKey = it }
        registrationHost?.takeIf { it.isNotBlank() }?.let { config.registrationHost = it }
        if (hosts.isNotEmpty()) {
            config.portalHosts = hosts
            // Sin host de registro explícito, el registro (v3/snToken) va al host del portal:
            // son el mismo servicio y un perfil clásico/móvil los comparte. Antes el registro
            // conservaba el build viejo (p. ej. 60291) y moría con portal200001 antes de que
            // la recuperación de la sesión pudiera sondear nada.
            if (registrationHost.isNullOrBlank()) config.registrationHost = hosts.first()
        }
        // El registro declara el MISMO build/app que la sesión (mismo cliente): si el perfil
        // rota build/appId/spkg/sys, también rotan los del registro. Sin esto, una instalación
        // nueva nunca llega a registrarse tras una rotación (snToken sale con el build retirado).
        appId?.takeIf { it.isNotBlank() }?.let { config.registrationAppId = it }
        // Ojo: el registro pone este valor en la cabecera apkVer, así que manda `apkVer`
        // (en el portal clásico cabecera y cuerpo difieren: 43404 frente a 49902).
        (apkVer ?: apkVersion)?.takeIf { it.isNotBlank() }?.let { config.registrationApkVersion = it }
        spkgVer?.takeIf { it.isNotBlank() }?.let { config.registrationSpkgVer = it }
        sysVersion?.takeIf { it.isNotBlank() }?.let { config.registrationSysVersion = it }
        liveColumnId?.takeIf { it > 0 }?.let { config.liveColumnId = it }
        liveTreeColumnId?.takeIf { it > 0 }?.let { config.liveTreeColumnId = it }
        vodRootColumnId?.takeIf { it > 0 }?.let { config.vodRootColumnId = it }
        if (vodRootColumnIds.isNotEmpty()) {
            config.vodRootColumnIds = vodRootColumnIds.filter { it > 0 }.distinct()
        }
        homeColumnCode?.takeIf { it.isNotBlank() }?.let { config.homeColumnCode = it }
        columnRootSelector?.let { config.columnRootSelector = it }
        tmdbApiKey?.takeIf { it.isNotBlank() }?.let { config.tmdbApiKey = it }
        tmdbAccessToken?.takeIf { it.isNotBlank() }?.let { config.tmdbAccessToken = it }
        tmdbLanguage?.takeIf { it.isNotBlank() }?.let { config.tmdbLanguage = it }
    }

    /** Claves candidatas en orden de prioridad (la principal primero), sin duplicados. */
    public fun keyCandidates(): List<String> =
        (listOfNotNull(portalKey?.takeIf { it.isNotBlank() }) + portalKeys)
            .filter { it.isNotBlank() }
            .distinct()

    /** Combina este perfil con el anterior: los campos nulos heredan del guardado. */
    public fun mergedWith(previous: PortalProfile?): PortalProfile = PortalProfile(
        apkVer = apkVer ?: previous?.apkVer,
        apkVersion = apkVersion ?: previous?.apkVersion,
        portalKey = portalKey ?: previous?.portalKey,
        portalKeys = (portalKeys + (previous?.portalKeys ?: emptyList())).distinct(),
        reserve1 = reserve1 ?: previous?.reserve1,
        appId = appId ?: previous?.appId,
        spkgVer = spkgVer ?: previous?.spkgVer,
        sysVersion = sysVersion ?: previous?.sysVersion,
        registrationKey = registrationKey ?: previous?.registrationKey,
        registrationHost = registrationHost ?: previous?.registrationHost,
        hosts = hosts.ifEmpty { previous?.hosts ?: emptyList() },
        liveColumnId = liveColumnId ?: previous?.liveColumnId,
        liveTreeColumnId = liveTreeColumnId ?: previous?.liveTreeColumnId,
        vodRootColumnId = vodRootColumnId ?: previous?.vodRootColumnId,
        vodRootColumnIds = (vodRootColumnIds + (previous?.vodRootColumnIds ?: emptyList())).distinct(),
        homeColumnCode = homeColumnCode ?: previous?.homeColumnCode,
        columnRootSelector = columnRootSelector ?: previous?.columnRootSelector,
        tmdbApiKey = tmdbApiKey ?: previous?.tmdbApiKey,
        tmdbAccessToken = tmdbAccessToken ?: previous?.tmdbAccessToken,
        tmdbLanguage = tmdbLanguage ?: previous?.tmdbLanguage,
        note = note ?: previous?.note,
    )

    public companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            explicitNulls = false
        }

        /** Lee un perfil de un JSON; devuelve null si no es válido. */
        public fun parse(text: String): PortalProfile? =
            runCatching { json.decodeFromString(serializer(), text) }.getOrNull()

        /** Descarga un perfil remoto. Nunca lanza: si falla devuelve null. */
        public suspend fun fetch(http: HttpEngine, url: String): PortalProfile? {
            if (url.isBlank()) return null
            return runCatching {
                val r = http.get(url, mapOf("Cache-Control" to "no-cache"))
                if (r.status in 200..299) parse(r.bodyText) else null
            }.getOrNull()
        }

        public fun encode(profile: PortalProfile): String =
            json.encodeToString(serializer(), profile)

        public fun empty(): PortalProfile = PortalProfile()
    }
}

/** Código con el que el portal rechaza un build retirado. */
public const val VERSION_RETIRED_CODE: String = "portal200001"

/** Valores del build actual, para diagnósticos. */
public fun XuperConfig.currentBuild(): String = apkVerHeader

/** Extrae los hosts de un `getSlbInfo` si vinieran dentro del perfil (no usado aún). */
public fun PortalProfile.hostListOrNull(): List<String>? = hosts.takeIf { it.isNotEmpty() }

/** Comprueba si un JSON trae algo aplicable. */
public fun PortalProfile.updatesAnything(): Boolean =
    apkVer != null || apkVersion != null || portalKey != null || portalKeys.isNotEmpty() ||
        reserve1 != null || registrationKey != null || registrationHost != null || hosts.isNotEmpty() ||
        appId != null || spkgVer != null || sysVersion != null ||
        liveColumnId != null || liveTreeColumnId != null || vodRootColumnId != null ||
        vodRootColumnIds.isNotEmpty() || homeColumnCode != null || columnRootSelector != null ||
        tmdbApiKey != null || tmdbAccessToken != null || tmdbLanguage != null

/** Vista del perfil para depuración. */
public fun PortalProfile.describe(): String = buildString {
    apkVer?.let { append("build=").append(it).append(' ') }
    portalKey?.let { append("clave=").append(it.take(8)).append("… ") }
    reserve1?.let { append("reserve1=").append(it.take(6)).append("… ") }
    if (hosts.isNotEmpty()) append("hosts=").append(hosts.size).append(' ')
    vodRootColumnId?.let { append("vod=").append(it).append(' ') }
    if (vodRootColumnIds.isNotEmpty()) append("vodCandidatas=").append(vodRootColumnIds.size).append(' ')
    homeColumnCode?.let { append("home=").append(it).append(' ') }
    if (tmdbApiKey != null || tmdbAccessToken != null) append("tmdb=sí ")
}.trim().ifEmpty { "vacío" }

internal fun JsonObject.str(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
