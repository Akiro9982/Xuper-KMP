package com.xuperclean.core

/**
 * ConfiguraciÃ³n del cliente portal. Valores por defecto = los observados y verificados
 * (config.json del bridge / iptv-api.md Â§2).
 */
public data class XuperConfig(
    /** Serial number del dispositivo: LA credencial (la fija la identidad registrada). */
    var sn: String,
    // Token de registro del terminal (v3/snToken). Desde el portal 5.x v8/active lo exige:
    // sin el la respuesta llega sin data y no hay sesion.
    var snToken: String = "",
    /** Hosts del portal (rotan por DCS; el cliente prueba en orden). */
    var portalHosts: List<String> = listOf(
        "eaeylu.bvsvfb8c.com",
    ),
    /** build interno del APK en la cabecera apkVer (NO el versionCode). */
    var apkVerHeader: String = "60291",
    /** Versión APK declarada en los bodies (la que usa el build aceptado). */
    var apkVersion: String = "60291",
    /** appId de la app móvil 5.2.0 (`com.msandroid.mobile`); el perfil puede cambiarlo. */
    var appId: String = "com.msandroid.mobile",
    val language: String = "es",
    /**
     * Identificadores de columnas del portal. Son `var` y viajan en el perfil remoto:
     * cuando el proveedor renumera el árbol (pasó con VOD: 87026 -> 77030) el perfil
     * puede corregirlos sin recompilar y **todas** las pantallas usan el mismo valor.
     */
    var liveColumnId: Long = 76182,
    var liveTreeColumnId: Long = 76175,
    var vodRootColumnId: Long = 87026,
    /** Columnas VOD candidatas adicionales, por si el portal publica varios nodos raíz. */
    var vodRootColumnIds: List<Long> = emptyList(),
    /** Código del home VOD (`getNextColumns`); el proveedor puede renombrarlo. */
    var homeColumnCode: String = "masnew_featured",
    /** Selector especial del árbol de columnas (`-1` = raíz del portal móvil). */
    var columnRootSelector: Long = -1L,
    var reserve1: String = "583442714b345572434a4d5769637461545a735936413d3d",
    var macAddr: String = "02:00:00:00:00:00",
    /** `sysVersion` del build móvil 5.2.0: el portal acepta el release de Android. */
    var sysVersion: String = "9",
    val hardwareInfo: String = "Samsung",
    val model: String = "SM-S908N",
    val product: String = "b0qksx",
    val cpu: String = "arm64-v8a",
    var sdkVer: Int = 28,
    /** Minutos entre refrescos preventivos de sesiÃ³n (los tokens viven ~4 h). */
    val refreshMinutes: Long = 30,

    /** JSON remoto con valores de conexiÃ³n si el portal rota algo (vacÃ­o = desactivado). */
    /** Perfil remoto (GitHub Pages): permite corregir build/clave sin actualizar la app. */
    var profileUrl: String = "https://akiro9982.github.io/xuper-profile/profile.json",

    // ---- Identidad/sesión por terminal (sistema del cliente NetXus) ----
    /** Clave del build aceptado en hex crudo (24 bytes): no exige descargar APKs. */
    var portalKey: String = "e9c7f6e7cf5bfdddb57bfe1f6dfffc6dfdbf777e3adfae1b",
    /** Registro de terminal: otro host/app/clave del propio proveedor. */
    var registrationHost: String = "eaeylu.bvsvfb8c.com",
    var registrationKey: String = "e9c7f6e7cf5bfdddb57bfe1f6dfffc6dfdbf777e3adfae1b",
    var registrationAppId: String = "com.msandroid.mobile",
    var registrationApkVersion: String = "60291",
    var registrationSpkgVer: String = "9",
    var registrationSysVersion: String = "9",
    /** Cabecera `spkgVer` de las peticiones al portal (build 5.2.0 → 9). */
    var spkgVer: String = "9",
    /** `openNum` inicial del terminal (el cliente oficial arranca en 600). */
    var openNumInicial: Int = 600,

    /** Sondas mÃ¡ximas de la primera pasada (la segunda multiplica por RECOVERY_SEGUNDA_PASADA). */
    var versionRecoveryProbes: Int = 1200,

    /**
     * Sondas de la pasada CORTA de recuperación (Vía C): se intenta antes de tocar el
     * perfil remoto y antes del barrido largo, para resolver en pocas peticiones la
     * puerta de versión normal (build retirado cerca del actual).
     */
    var versionRecoveryShortProbes: Int = 64,

    // ---- Enriquecimiento TMDB (títulos/sinopsis en español, pósters y episodios) ----
    /**
     * Credenciales de TMDB. Las claves NO viven en el repo: se fijan desde el perfil
     * remoto (campos `tmdbApiKey`/`tmdbAccessToken`) o del archivo local
     * `~/.xuper/tmdb.json` (ver [com.xuperclean.core.tmdb.TmdbEnricher.credenciales]).
     */
    var tmdbApiKey: String = "",
    var tmdbAccessToken: String = "",
    /** Idioma de títulos y sinopsis de TMDB (es-MX, es-ES…). */
    var tmdbLanguage: String = "es-MX",
) {
    public companion object {
        /** Sign key del manifest usada para derivar PORTAL_KEY (referencia). */
        public const val SIGN_KEY: String = "*&@!6d5d-c483-4720-bb29-785b8f321c^%"
    }
}


