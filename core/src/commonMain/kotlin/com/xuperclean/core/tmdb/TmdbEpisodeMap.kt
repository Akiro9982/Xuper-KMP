package com.xuperclean.core.tmdb

/**
 * Mapa de episodios de TMDB indexado por número de episodio para lookup rápido.
 * También permite fallback por posición (índice 1-based) cuando el portal no
 * expone seriesNumber o usa numeración distinta.
 */
public class TmdbEpisodeMap(private val porNumero: Map<Int, TmdbEpisode>) {
    public val isNotEmpty: Boolean get() = porNumero.isNotEmpty()
    public val size: Int get() = porNumero.size

    /** Busca por número de episodio del portal; si no hay, por índice 1-based. */
    public fun buscar(seriesNumber: Int?, indice1Based: Int): TmdbEpisode? {
        val porNum = seriesNumber?.takeIf { it > 0 }?.let { porNumero[it] }
        if (porNum != null) return porNum
        return porNumero[indice1Based]
    }

    public companion object {
        public fun from(info: TmdbInfo?): TmdbEpisodeMap =
            TmdbEpisodeMap(info?.temporada?.episodios?.associateBy { it.numero }.orEmpty())
    }
}
