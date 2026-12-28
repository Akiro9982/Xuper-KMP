package com.xuperclean.mobile.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress

/**
 * Historial de "Continuar viendo" local del dispositivo (#8).
 *
 * SharedPreferences: sin base de datos ni dependencias; una sola lectura al abrir
 * el inicio y escrituras puntuales al salir del reproductor.
 */
object WatchStore {

    /** Versión observable del historial: sube al guardar/borrar para refrescar la UI. */
    var version by mutableStateOf(0)

    private const val PREFS = "xuper-watch"
    private const val KEY = "continue_watching"

    private var prefs: SharedPreferences? = null
    private var tmdbCacheFile: java.io.File? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            tmdbCacheFile = java.io.File(context.applicationContext.filesDir, "tmdb-cache.json")
        }
    }

    /** Caché del enriquecimiento TMDB (fuera de SharedPreferences: puede crecer). */
    fun tmdbCache(): String? =
        runCatching { tmdbCacheFile?.takeIf { it.exists() }?.readText() }.getOrNull()

    fun saveTmdbCache(json: String) {
        runCatching { tmdbCacheFile?.writeText(json) }
    }

    private fun leer(): List<WatchProgress> =
        WatchHistory.decode(prefs?.getString(KEY, null))

    fun resumable(): List<WatchProgress> = WatchHistory.resumable(leer())

    fun save(progress: WatchProgress) {
        val p = prefs ?: return
        val lista = WatchHistory.upsert(leer(), progress)
        p.edit().putString(KEY, WatchHistory.encode(lista)).apply()
        version++
    }

    /** Borra la entrada de la serie (por su clave) o de la película (por id). */
    fun remove(clave: String) {
        val p = prefs ?: return
        val lista = WatchHistory.remove(leer(), clave)
        p.edit().putString(KEY, WatchHistory.encode(lista)).apply()
        version++
    }

    /** JSON antiguo de «Continuar viendo»; solo lo usa la migración al historial nuevo. */
    fun legacyHistoryJson(): String? = prefs?.getString(KEY, null)

    fun find(assetId: String): WatchProgress? = WatchHistory.find(leer(), assetId)

    fun findEpisode(episodeId: String): WatchProgress? =
        WatchHistory.findEpisode(leer(), episodeId)

    /** Progreso de todos los episodios en una sola lectura (para la ficha de detalle). */
    fun porEpisodio(): Map<String, WatchProgress> =
        WatchHistory.episodeProgress(leer())

    // ------------------------------------------------- preferencias de reproducción

    private const val KEY_AUDIO = "audio_language"
    private const val KEY_SUB_SCALE = "subtitle_scale"

    /**
     * Pista de audio elegida a mano para un título (-1 = automática).
     *
     * Hace falta porque el contenedor puede traer dos pistas `spa` (latino y
     * castellano) sin nada que las distinga: solo la posición de la pista permite
     * recordar cuál suena como el usuario quiere.
     */
    fun audioIndex(assetId: String): Int {
        if (assetId.isEmpty()) return -1
        return prefs?.getInt("audio_index_$assetId", -1) ?: -1
    }

    fun saveAudioIndex(assetId: String, indice: Int) {
        if (assetId.isEmpty()) return
        prefs?.edit()?.putInt("audio_index_$assetId", indice)?.apply()
    }

    /** Idioma de audio preferido (por defecto latino). */
    var audioLanguage: String
        get() = prefs?.getString(KEY_AUDIO, com.xuperclean.core.AudioTracks.PREFERENCIA_POR_DEFECTO)
            ?: com.xuperclean.core.AudioTracks.PREFERENCIA_POR_DEFECTO
        set(value) {
            prefs?.edit()?.putString(KEY_AUDIO, value)?.apply()
        }

    /** Tamaño de subtítulos (escala 0.7–1.8 sobre la base del reproductor); se aplica al reproducir. */
    var subtitleScale: Float
        get() = prefs?.getFloat(KEY_SUB_SCALE, 1f)?.coerceIn(0.7f, 1.8f) ?: 1f
        set(value) {
            prefs?.edit()?.putFloat(KEY_SUB_SCALE, value.coerceIn(0.7f, 1.8f))?.apply()
        }

    // ------------------------------------------------- conexión del portal

    private const val KEY_PORTAL = "portal_profile"
private const val KEY_IDENTITY = "portal_identity"

    /** Valores de conexión aprendidos (build aceptado, clave…), en JSON. */
    fun portalProfile(): String? = prefs?.getString(KEY_PORTAL, null)

    fun savePortalProfile(json: String) {
        prefs?.edit()?.putString(KEY_PORTAL, json)?.apply()
    }

    fun identity(): String? = prefs?.getString(KEY_IDENTITY, null)

    fun saveIdentity(json: String) {
        prefs?.edit()?.putString(KEY_IDENTITY, json)?.apply()
    }
}
