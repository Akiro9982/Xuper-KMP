package com.xuperclean.core.tmdb

import kotlinx.serialization.Serializable
import com.xuperclean.core.SeriesGrouping

/**
 * Metadata enriquecida traída de TMDB para un contenido del portal.
 *
 * El portal (backend brasileño) publica títulos y sinopsis en idiomas mezclados y no
 * tiene metadata de episodios (ni nombre, ni sinopsis, ni imagen). TMDB aporta lo que
 * falta en el idioma configurado (`tmdbLanguage`, español por defecto): título canónico,
 * sinopsis, valoración, póster/backdrop y, para series, la temporada con cada episodio
 * (nombre, sinopsis y captura/still). Todo es best-effort: si TMDB no coincide con el
 * contenido o falla la red, la app sigue mostrando los datos del portal.
 */
@Serializable
public data class TmdbInfo(
    val tmdbId: Int,
    /** true = serie (teleplay), false = película. */
    val serie: Boolean,
    /** Título en el idioma configurado (es-*), o el original si TMDB no lo traduce. */
    val titulo: String,
    val tituloOriginal: String? = null,
    val anio: Int? = null,
    /** Sinopsis en el idioma configurado. */
    val sinopsis: String? = null,
    /** Valoración TMDB (0-10). */
    val evaluacion: Double? = null,
    val generos: List<String> = emptyList(),
    /** URL completa del póster (image.tmdb.org) o null. */
    val posterUrl: String? = null,
    /** URL completa del backdrop horizontal o null. */
    val backdropUrl: String? = null,
    /** Cantidad de temporadas declaradas por TMDB (solo series). */
    val temporadas: Int? = null,
    /** Datos de la temporada abierta en la ficha (solo series); null si no se cargó. */
    val temporada: TmdbSeason? = null,
) {
    /** Sinopsis utilizable para pintar (descarta vacíos y el literal «N/A» del portal). */
    public val sinopsisUtil: String?
        get() = sinopsis?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }

    /**
     * Título a mostrar en la interfaz dado el nombre del portal:
     *  - si TMDB trae una traducción real (distinta del título original), manda TMDB;
     *  - si TMDB devolvió el mismo título original (no hay traducción en es-*), se
     *    conserva el nombre del portal cuando aporta una versión localizada distinta
     *    (p. ej. «Navidad con pastel de cerezas» frente a un original en inglés);
     *  - el nombre del portal se limpia de sufijos de temporada antes de comparar.
     */
    public fun tituloVisible(portal: String?): String {
        val tmdbTitulo = titulo.trim()
        val portalLimpio = portal?.trim()?.let { SeriesGrouping.searchTitle(it) }.orEmpty()
        if (tmdbTitulo.isEmpty()) return portalLimpio
        if (portalLimpio.isEmpty()) return tmdbTitulo
        val original = tituloOriginal?.trim().orEmpty()
        val sinTraduccion = original.isNotEmpty() && tmdbTitulo.equals(original, ignoreCase = true)
        return if (sinTraduccion && !portalLimpio.equals(tmdbTitulo, ignoreCase = true)) {
            portalLimpio
        } else {
            tmdbTitulo
        }
    }
}

/** Una temporada de TMDB con sus episodios (nombre, sinopsis y captura en es-*). */
@Serializable
public data class TmdbSeason(
    val numero: Int,
    val titulo: String? = null,
    val sinopsis: String? = null,
    val posterUrl: String? = null,
    val episodios: List<TmdbEpisode> = emptyList(),
)

/**
 * Un episodio de TMDB. [numero] es `episode_number` (1..N por temporada): es la clave
 * con la que se engancha al episodio del portal (`seriesNumber`).
 */
@Serializable
public data class TmdbEpisode(
    val numero: Int,
    /** Nombre del episodio en es-* (o el original si no hay traducción). */
    val titulo: String? = null,
    val sinopsis: String? = null,
    /** Captura (still) del episodio en image.tmdb.org, o null si TMDB no la tiene. */
    val imagenUrl: String? = null,
    val fecha: String? = null,
    val evaluacion: Double? = null,
) {
    public val sinopsisUtil: String?
        get() = sinopsis?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
}