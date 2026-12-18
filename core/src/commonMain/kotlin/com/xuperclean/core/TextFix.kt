package com.xuperclean.core

fun String.fixDisplayText(): String {
    if (isEmpty()) return this
    var out = this
    val replacements = listOf(
        "PelÃ­culas" to "Películas",
        "PelÃ­cula" to "Película",
        "AnimaciÃ³n" to "Animación",
        "AcciÃ³n" to "Acción",
        "Ciencia ficciÃ³n" to "Ciencia ficción",
        "MÃºsica" to "Música",
        "ClÃ¡sicos" to "Clásicos",
        "EspaÃ±ol" to "Español",
        "NiÃ±os" to "Niños",
        "Mas " to "Más ",
        "M�s " to "Más ",
    )
    for ((a, b) in replacements) out = out.replace(a, b)

    // Fix common broken "Pelicula(s)" variants (encoding/casing glitches)
    out = out.replace(Regex("(?i)pel[aáÃ]culas?")) { m ->
        val lower = m.value.lowercase()
        if (lower.endsWith("s")) "Películas" else "Película"
    }
    // Specific broken form seen in UI: PelAcula / PelAculas
    out = out.replace("PelAculas", "Películas")
    out = out.replace("PelAcula", "Película")
    out = out.replace("pelAculas", "Películas")
    out = out.replace("pelAcula", "Película")
    return out
}
