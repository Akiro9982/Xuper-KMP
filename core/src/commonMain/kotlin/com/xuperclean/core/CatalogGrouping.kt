package com.xuperclean.core

import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset

/**
 * Normaliza los catálogos que llegan del portal para que una serie se muestre una sola
 * vez (agrupando sus temporadas) y cada película no se repita entre filas.
 *
 * El portal publica cada temporada como un asset independiente; sin esto, una serie
 * como *Star vs. the Forces of Evil* aparece varias veces en una misma fila o categoría.
 * El representante visible de cada serie es `SeriesGroup.cover` (la temporada 1 con su
 * nombre localizado preferido), y al abrir la ficha `seasonsOf` reúne todas las
 * temporadas para navegar entre ellas.
 */
public object CatalogGrouping {

    /** Una ficha por serie (agrupada) y una por película, conservando el orden recibido. */
    public fun normalizeAssets(assets: List<VodAsset>): List<VodAsset> {
        val unicos = assets.distinctBy { it.contentId }
        if (unicos.isEmpty()) return emptyList()
        val grupos = SeriesGrouping.group(unicos.filter { it.isSeries })
        val grupoPorId = HashMap<String, SeriesGroup>(unicos.size)
        grupos.forEach { grupo ->
            grupo.seasons.forEach { temporada ->
                grupoPorId[temporada.asset.contentId] = grupo
                temporada.variantes.forEach { grupoPorId[it.contentId] = grupo }
            }
        }

        val vistos = HashSet<String>(unicos.size)
        val salida = ArrayList<VodAsset>(unicos.size)
        for (asset in unicos) {
            if (asset.isSeries) {
                val grupo = grupoPorId[asset.contentId]
                val clave = when {
                    grupo != null -> "g:${grupo.key}"
                    else -> "s:${SeriesGrouping.baseName(asset.name)}|${asset.alias?.let(SeriesGrouping::baseName).orEmpty()}"
                }
                if (vistos.add(clave)) {
                    salida += grupo?.cover ?: asset
                }
            } else if (vistos.add("m:${asset.contentId}")) {
                salida += asset
            }
        }
        return salida
    }

    /**
     * Limpia las filas del home: agrupa las temporadas de cada serie en una sola
     * tarjeta y elimina un contenido ya mostrado en una fila anterior (unicidad global).
     */
    public fun normalizeHome(data: NextColumnsData): NextColumnsData {
        val todos = data.recommendList.flatMap { it.assetList }.distinctBy { it.contentId }
        if (todos.isEmpty()) return data
        val grupos = SeriesGrouping.group(todos.filter { it.isSeries })
        val grupoPorId = HashMap<String, SeriesGroup>(todos.size)
        grupos.forEach { grupo ->
            grupo.seasons.forEach { temporada ->
                grupoPorId[temporada.asset.contentId] = grupo
                temporada.variantes.forEach { grupoPorId[it.contentId] = grupo }
            }
        }

        val vistos = HashSet<String>(todos.size)
        val filas = ArrayList<com.xuperclean.core.model.ColumnRow>(data.recommendList.size)
        for (fila in data.recommendList) {
            val salida = ArrayList<VodAsset>(fila.assetList.size)
            for (asset in fila.assetList) {
                if (asset.isSeries) {
                    val grupo = grupoPorId[asset.contentId]
                    val clave = when {
                        grupo != null -> "g:${grupo.key}"
                        else -> "s:${SeriesGrouping.baseName(asset.name)}|${asset.alias?.let(SeriesGrouping::baseName).orEmpty()}"
                    }
                    if (vistos.add(clave)) {
                        salida += grupo?.cover ?: asset
                    }
                } else if (vistos.add("m:${asset.contentId}")) {
                    salida += asset
                }
            }
            if (salida.isNotEmpty()) filas += fila.copy(assetList = salida)
        }
        return data.copy(recommendList = filas)
    }
}
