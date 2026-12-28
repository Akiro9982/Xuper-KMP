package com.xuperclean.core.tmdb

/** Estado visible del enriquecimiento TMDB (credenciales resueltas o no). */
public enum class TmdbStatus(public val label: String) {
    ACTIVO("TMDB activo"),
    DESACTIVADO("TMDB desactivado"),
}
