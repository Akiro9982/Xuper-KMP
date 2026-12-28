package com.xuperclean.core.ui.design

import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.tmdb.TmdbInfo

/**
 * Formato de metadatos para pantalla, común a las tres apps:
 *  - nota con coma decimal («5,5»);
 *  - duración legible («1 h 25 min» a partir de «01:25:00» del portal);
 *  - país en español cuando el portal lo entrega en inglés.
 * Los fragmentos se unen con «·» en el mismo orden en todas las pantallas.
 */
public object XuperMeta {
    private val HORA = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$")
    private val SOLO_MINUTOS = Regex("^(\\d{1,4})\\s*(min|m|mins|minutos)?$", RegexOption.IGNORE_CASE)

    private val PAISES = mapOf(
        "united states of america" to "EE. UU.",
        "united states" to "EE. UU.",
        "usa" to "EE. UU.",
        "united kingdom" to "Reino Unido",
        "mexico" to "México",
        "brazil" to "Brasil",
        "spain" to "España",
        "japan" to "Japón",
        "south korea" to "Corea del Sur",
        "korea" to "Corea",
        "france" to "Francia",
        "germany" to "Alemania",
        "italy" to "Italia",
        "canada" to "Canadá",
        "australia" to "Australia",
        "china" to "China",
        "india" to "India",
        "argentina" to "Argentina",
        "colombia" to "Colombia",
        "chile" to "Chile",
        "peru" to "Perú",
        "venezuela" to "Venezuela",
        "portugal" to "Portugal",
        "russia" to "Rusia",
        "sweden" to "Suecia",
        "denmark" to "Dinamarca",
        "netherlands" to "Países Bajos",
        "ireland" to "Irlanda",
        "new zealand" to "Nueva Zelanda",
        "thailand" to "Tailandia",
    )

    public fun nota(valor: Double?): String? {
        if (valor == null || valor <= 0.0) return null
        val decimas = kotlin.math.round(valor * 10.0).toLong()
        val entero = decimas / 10
        val resto = kotlin.math.abs(decimas % 10)
        return "$entero,$resto"
    }

    public fun duracion(texto: String?): String? {
        val limpio = texto?.trim().orEmpty()
        if (limpio.isEmpty()) return null
        HORA.matchEntire(limpio)?.let { m ->
            val primero = m.groupValues[1].toInt()
            val segundo = m.groupValues[2].toInt()
            val tercero = m.groupValues[3]
            val minutos = if (tercero.isEmpty()) {
                // «1:25» o «85:00»: se interpreta como horas:minutos solo si tiene sentido.
                when {
                    primero >= 10 -> primero
                    else -> primero * 60 + segundo
                }
            } else {
                primero * 60 + segundo + (if (tercero.toInt() >= 30) 1 else 0)
            }
            return formatoMinutos(minutos)
        }
        SOLO_MINUTOS.matchEntire(limpio)?.let { m ->
            return formatoMinutos(m.groupValues[1].toInt())
        }
        return null
    }

    private fun formatoMinutos(total: Int): String? {
        if (total <= 0) return null
        val h = total / 60
        val m = total % 60
        return when {
            h > 0 && m > 0 -> "$h h $m min"
            h > 0 -> "$h h"
            else -> "$m min"
        }
    }

    public fun pais(nombre: String?): String? {
        val limpio = nombre?.trim().orEmpty()
        if (limpio.isEmpty()) return null
        return PAISES[limpio.lowercase()] ?: limpio
    }

    /** Fragmentos ordenados para la ficha: nota · año · duración · género/país. */
    public fun partesFicha(asset: VodAsset, tmdb: TmdbInfo? = null): List<String> = buildList {
        nota(tmdb?.evaluacion ?: asset.score)?.let(::add)
        (tmdb?.anio?.toString() ?: asset.releaseTime?.take(4)?.takeIf { it.all(Char::isDigit) })?.let(::add)
        duracion(asset.duration)?.let(::add)
        val generos = tmdb?.generos.orEmpty().take(2)
        if (generos.isNotEmpty()) add(generos.joinToString(" / "))
        else pais(asset.originalCountry)?.let(::add)
    }

    /** Fragmentos cortos para el billboard: nota · año · tipo. */
    public fun partesHero(asset: VodAsset, tmdb: TmdbInfo? = null): List<String> = buildList {
        val generos = tmdb?.generos.orEmpty().take(2)
        if (generos.isNotEmpty()) add(generos.joinToString(" / "))
        else asset.tags?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        (tmdb?.anio?.toString() ?: asset.releaseTime?.take(4)?.takeIf { it.all(Char::isDigit) })?.let(::add)
        nota(tmdb?.evaluacion ?: asset.score)?.let(::add)
        add(if (asset.isSeries) "Serie" else "Película")
    }
}
