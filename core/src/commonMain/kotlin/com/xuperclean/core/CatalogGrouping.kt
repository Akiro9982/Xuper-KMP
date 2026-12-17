package com.xuperclean.core

import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset

/**
 * Normaliza los catálogos que llegan del portal para que cada serie y cada película
 * se muestren una sola vez.
 *
 * El portal publica cada temporada como un asset independiente y, en películas, repite
 * la misma obra con otro `contentId` (a veces con el título en portugués y otra en
 * español). Las series se agrupan por nombre/alias; las películas por título/alias
 * **y año** (para no mezclar remakes como *Dune* 1984/2021 o *Sicario* 1996/2015).
 */
public object CatalogGrouping {

    /** Año de estreno de 4 dígitos si el portal lo trae, o cadena vacía. */
    private fun yearOf(asset: VodAsset): String {
        val y = asset.releaseTime?.trim()?.take(4).orEmpty()
        return if (y.length == 4 && y.all(Char::isDigit)) y else ""
    }

    /** Clave legible de una película (título/alias normalizado + año). */
    public fun movieKey(asset: VodAsset): String {
        val base = SeriesGrouping.normalize(asset.alias?.takeIf { it.isNotBlank() } ?: asset.name)
        return "$base|${yearOf(asset)}"
    }

    /**
     * Agrupa películas duplicadas: dos assets son la misma película si comparten alias
     * o nombre normalizado **con el mismo año**. Devuelve contentId -> raíz de grupo.
     * Las películas sin título ni alias quedan aisladas por contentId.
     */
    internal fun clavesPeliculas(movies: List<VodAsset>): Map<String, String> {
        if (movies.isEmpty()) return emptyMap()
        val padre = HashMap<String, String>()
        fun raizDe(x: String): String {
            var raiz = x
            while (padre[raiz] != raiz) raiz = padre.getValue(raiz)
            var actual = x
            while (padre[actual] != actual) {
                val sig = padre.getValue(actual)
                padre[actual] = raiz
                actual = sig
            }
            return raiz
        }
        fun registrar(x: String) {
            if (x !in padre) padre[x] = x
        }
        fun unir(a: String, b: String) {
            val ra = raizDe(a)
            val rb = raizDe(b)
            if (ra != rb) padre[rb] = ra
        }

        val tokensPorId = HashMap<String, List<String>>(movies.size)
        for (movie in movies) {
            val anio = yearOf(movie)
            val tokens: List<String> = buildList {
                movie.alias?.takeIf { it.isNotBlank() }?.let {
                    add("a:${SeriesGrouping.normalize(it)}|$anio")
                }
                movie.name.takeIf { it.isNotBlank() }?.let {
                    add("n:${SeriesGrouping.normalize(it)}|$anio")
                }
            }.distinct()
            tokens.forEach(::registrar)
            tokens.drop(1).forEach { unir(tokens.first(), it) }
            tokensPorId[movie.contentId] = tokens
        }
        return movies.associate { movie ->
            val tokens = tokensPorId[movie.contentId].orEmpty()
            movie.contentId to (tokens.firstOrNull()?.let(::raizDe) ?: "id:${movie.contentId}")
        }
    }

    /** Una ficha por serie (agrupada) y una por película (sin duplicados), en orden. */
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
        val peliculaPorId = clavesPeliculas(unicos.filter { !it.isSeries })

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
            } else if (vistos.add("p:${peliculaPorId[asset.contentId] ?: asset.contentId}")) {
                salida += asset
            }
        }
        return salida
    }

    /**
     * Limpia las filas del home: agrupa las temporadas de cada serie en una sola
     * tarjeta y elimina un contenido/película ya mostrado antes (unicidad global).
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
        val peliculaPorId = clavesPeliculas(todos.filter { !it.isSeries })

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
                } else if (vistos.add("p:${peliculaPorId[asset.contentId] ?: asset.contentId}")) {
                    salida += asset
                }
            }
            if (salida.isNotEmpty()) filas += fila.copy(assetList = salida)
        }
        return data.copy(recommendList = filas)
    }
}
