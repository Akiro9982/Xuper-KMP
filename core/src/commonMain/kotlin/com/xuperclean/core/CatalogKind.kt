package com.xuperclean.core

import com.xuperclean.core.model.VodAsset

/** Secciones de catálogo: filtros reales sobre el pool del home (type/tags del portal). */
public enum class CatalogKind(public val title: String, public val matches: (VodAsset) -> Boolean) {
    Pelicula("Películas", { it.type == "1" || it.programType.equals("movie", ignoreCase = true) }),
    Series("Series", { it.isSeries }),
    Kids("Kids", { it.hasAnyTag("family", "kids", "infantil", "cartoon") }),
    Anime("Anime", { it.hasAnyTag("anime", "animation") }),
}

/** Compara contra los tags del portal, el único clasificador real del catálogo free. */
public fun VodAsset.hasAnyTag(vararg wanted: String): Boolean {
    val list = tags?.lowercase()?.split(',')?.map { it.trim() } ?: return false
    return wanted.any { w -> list.any { it == w } }
}
