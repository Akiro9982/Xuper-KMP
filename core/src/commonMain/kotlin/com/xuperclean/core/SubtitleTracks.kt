package com.xuperclean.core

import com.xuperclean.core.model.Subtitle

/**
 * Pista de subtítulo lista para el reproductor.
 */
public data class SubtitleTrack(
    val language: String,
    val label: String,
    val url: String,
    val mimeType: String,
)

public object SubtitleTracks {

    private val Nombres = mapOf(
        "es" to "Español",
        "spa" to "Español",
        "es-419" to "Español (Latino)",
        "es-la" to "Español (Latino)",
        "es-mx" to "Español (Latino)",
        "lat" to "Español (Latino)",
        "es-es" to "Español (España)",
        "en" to "Inglés",
        "eng" to "Inglés",
        "pt" to "Portugués",
        "por" to "Portugués",
        "pt-br" to "Portugués (Brasil)",
        "pt-pt" to "Portugués (Portugal)",
        "fr" to "Francés",
        "fra" to "Francés",
        "de" to "Alemán",
        "deu" to "Alemán",
        "it" to "Italiano",
        "ita" to "Italiano",
        "ja" to "Japonés",
        "jpn" to "Japonés",
        "ko" to "Coreano",
        "kor" to "Coreano",
        "zh" to "Chino",
        "zho" to "Chino",
        "ru" to "Ruso",
        "rus" to "Ruso",
        "ar" to "Árabe",
        "ara" to "Árabe",
        "hi" to "Hindi",
        "hin" to "Hindi",
        "tr" to "Turco",
        "tur" to "Turco",
        "pl" to "Polaco",
        "pol" to "Polaco",
        "nl" to "Neerlandés",
        "nld" to "Neerlandés",
        "sv" to "Sueco",
        "swe" to "Sueco",
    )

    /** Nombre legible del idioma; el código se muestra tal cual si no se conoce. */
    public fun languageLabel(code: String?): String {
        val raw = code?.trim().orEmpty()
        if (raw.isEmpty()) return "Desconocido"
        val limpio = raw.lowercase().replace('_', '-')
        Nombres[limpio]?.let { return it }
        val base = limpio.substringBefore('-')
        if (limpio.startsWith("es-") && limpio != "es-es") return "Español (Latino)"
        Nombres[base]?.let { return it }
        return AudioTracks.label(raw)
    }

    public fun normalize(code: String?): String {
        val limpio = code?.trim()?.lowercase()?.replace('_', '-') ?: return ""
        if (limpio.isEmpty()) return ""
        return when {
            limpio == "es" || limpio == "spa" -> "es"
            limpio.startsWith("es-419") || limpio.startsWith("es-la") || limpio.startsWith("es-mx") || limpio == "lat" -> "es-419"
            limpio == "es-es" -> "es-es"
            limpio.startsWith("es-") -> "es-419"
            limpio.startsWith("pt-br") -> "pt-br"
            limpio.startsWith("pt") -> "pt"
            limpio.startsWith("en") -> "en"
            else -> limpio.substringBefore('-')
        }
    }

    public fun prioridad(code: String?): Int = when (normalize(code)) {
        "es-419" -> 0
        "es" -> 1
        "es-es" -> 2
        "en" -> 3
        "pt-br" -> 4
        "pt" -> 5
        else -> 20
    }

    /** MIME a partir del tipo declarado o de la extensión de la URL. */
    public fun mimeOf(hint: String?): String? {
        val valor = hint?.lowercase()?.substringAfterLast('.') ?: return null
        return when {
            "vtt" in valor || valor == "webvtt" -> "text/vtt"
            "srt" in valor || "subrip" in valor -> "application/x-subrip"
            valor == "ass" || valor == "ssa" -> "text/x-ssa"
            "ttml" in valor || valor == "dfxp" -> "application/ttml+xml"
            else -> null
        }
    }

    /** Aplana la lista del portal, prefiere vtt > srt > ass y descarta duplicados. */
    public fun from(subtitles: List<Subtitle>): List<SubtitleTrack> {
        val preferencia = listOf("text/vtt", "application/x-subrip", "text/x-ssa", "application/ttml+xml")
        return subtitles.mapNotNull { sub ->
            val elegido = sub.file
                .mapNotNull { f ->
                    val mime = mimeOf(f.fileType) ?: mimeOf(f.url) ?: return@mapNotNull null
                    Triple(mime, f.url, preferencia.indexOf(mime).let { if (it < 0) 99 else it })
                }
                .minByOrNull { it.third }
                ?: return@mapNotNull null
            val code = sub.language?.trim().orEmpty()
            SubtitleTrack(
                language = code,
                label = languageLabel(code),
                url = elegido.second,
                mimeType = elegido.first,
            )
        }
            .distinctBy { normalize(it.language) to it.url }
            .sortedWith(compareBy({ prioridad(it.language) }, { it.label }))
    }
}
