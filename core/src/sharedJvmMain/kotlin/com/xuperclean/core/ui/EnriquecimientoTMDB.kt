package com.xuperclean.core.ui

import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.tmdb.TmdbInfo

/**
 * Puente entre la UI compartida ([PosterImage]) y el enriquecimiento TMDB del
 * repositorio. El repositorio común registra sus accessores al construirse; sin
 * registro (o sin credenciales) las tarjetas muestran los datos del portal tal cual.
 */
public object EnriquecimientoTMDB {
    /** Copia fresca de la caché, sin petición (nula si aún no se ha consultado). */
    public var peek: ((VodAsset) -> TmdbInfo?)? = null

    /** Consulta best-effort (nunca lanza); null si no hay match o no hay credencial. */
    public var fetch: (suspend (VodAsset) -> TmdbInfo?)? = null
}