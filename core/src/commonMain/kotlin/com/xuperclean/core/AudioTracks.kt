package com.xuperclean.core

import com.xuperclean.core.model.MovieVariant

/**
 * Pista de audio disponible en un título VOD.
 *
 * El portal no publica pistas separadas: `MovieVariant.audioInfo` es una lista ISO de los
 * idiomas que trae el mismo `_media.ts` (`spa,eng`, `spa,spa,eng`, `eng,lat`). Aquí se
 * deduplica y se traduce a una etiqueta legible; el reproductor elige la pista real.
 */
public data class AudioTrack(
    /** Código canónico (`spa`, `lat`, `eng`…). */
    val code: String,
    /** Nombre para la UI (Latino, Español, Inglés…). */
    val label: String,
)

/**
 * Idiomas de audio del VOD.
 *
 * `lat` (latino) se distingue de `spa` (español de España): el contenedor suele etiquetar
 * las dos como `spa`, así que "latino" se resuelve prefiriendo la primera pista `spa`
 * (verificado con `ffprobe`, iptv-api.md §15.9).
 */
public object AudioTracks {

    /** Código de audio latino que usa el portal. */
    public const val LATINO: String = "lat"

    /** Código de audio español de España. */
    public const val ESPANOL: String = "spa"

    /** Preferencia guardada por defecto (pedido del usuario). */
    public const val PREFERENCIA_POR_DEFECTO: String = LATINO

    private val Nombres: Map<String, String> = mapOf(
        "lat" to "Latino",
        "spa" to "Español",
        "eng" to "Inglés",
        "por" to "Portugués",
        "fra" to "Francés",
        "deu" to "Alemán",
        "ita" to "Italiano",
        "jpn" to "Japonés",
        "kor" to "Coreano",
        "zho" to "Chino",
        "cmn" to "Chino",
        "yue" to "Cantonés",
        "hin" to "Hindi",
        "rus" to "Ruso",
        "ara" to "Árabe",
        "tur" to "Turco",
        "pol" to "Polaco",
        "nld" to "Neerlandés",
        "swe" to "Sueco",
        "nor" to "Noruego",
        "dan" to "Danés",
        "fin" to "Finés",
        "ell" to "Griego",
        "heb" to "Hebreo",
        "tha" to "Tailandés",
        "vie" to "Vietnamita",
        "ind" to "Indonesio",
        "msa" to "Malayo",
        "ron" to "Rumano",
        "hun" to "Húngaro",
        "ces" to "Checo",
        "ukr" to "Ucraniano",
        "cat" to "Catalán",
        "eus" to "Euskera",
        "glg" to "Gallego",
        "tam" to "Tamil",
        "tel" to "Telugu",
        "fil" to "Filipino",
        "tl" to "Filipino",
        "und" to "Desconocido",
    )

    private val Alias: Map<String, String> = mapOf(
        "es" to ESPANOL,
        "es-es" to ESPANOL,
        "es-es_tradnl" to ESPANOL,
        "spa-es" to ESPANOL,
        "castellano" to ESPANOL,
        "es-mx" to LATINO,
        "es-419" to LATINO,
        "es-la" to LATINO,
        "spa-la" to LATINO,
        "spa-mx" to LATINO,
        "latino" to LATINO,
        "la" to LATINO,
        "en" to "eng",
        "en-us" to "eng",
        "en-gb" to "eng",
        "pt" to "por",
        "pt-br" to "por",
        "pt-pt" to "por",
        "fr" to "fra",
        "de" to "deu",
        "it" to "ita",
        "ja" to "jpn",
        "ko" to "kor",
        "zh" to "zho",
        "zh-cn" to "cmn",
        "zh-hans" to "cmn",
        "zh-tw" to "zho",
        "zh-hant" to "zho",
        "hi" to "hin",
        "ru" to "rus",
        "ar" to "ara",
        "tr" to "tur",
        "pl" to "pol",
        "nl" to "nld",
        "sv" to "swe",
        "no" to "nor",
        "nb" to "nor",
        "da" to "dan",
        "fi" to "fin",
        "el" to "ell",
        "he" to "heb",
        "iw" to "heb",
        "th" to "tha",
        "vi" to "vie",
        "id" to "ind",
        "ms" to "msa",
        "ro" to "ron",
        "hu" to "hun",
        "cs" to "ces",
        "uk" to "ukr",
        "ca" to "cat",
        "eu" to "eus",
        "gl" to "glg",
        "unknown" to "und",
        "unk" to "und",
    )

    /** Código canónico en minúsculas: `es-MX` -> `lat`, `en` -> `eng`, `SPA` -> `spa`. */
    public fun normalize(code: String?): String? {
        val limpio = code?.trim()?.lowercase()?.replace('_', '-') ?: return null
        if (limpio.isEmpty()) return null
        Alias[limpio]?.let { return it }
        // variantes regionales: es-ar/es-cl/... se tratan como latino salvo es-es.
        if (limpio.startsWith("es-") && limpio != "es-es") return LATINO
        if (limpio.startsWith("pt-")) return "por"
        if (limpio.startsWith("en-")) return "eng"
        return limpio
    }

    /** Nombre legible de un código; intenta inferir antes de mostrar código crudo. */
    public fun label(code: String?): String {
        val canon = normalize(code) ?: return "Desconocido"
        Nombres[canon]?.let { return it }
        val raw = code?.trim().orEmpty()
        if (raw.isEmpty()) return "Desconocido"
        // si viene algo tipo "Spanish (Latin America)" ya legible, respétalo limpio
        val limpio = raw.replace('_', ' ').trim()
        return limpio.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    /** Idiomas deduplicados de un `audioInfo` (`spa,spa,eng` -> Español, Inglés). */
    public fun from(audioInfo: String?): List<AudioTrack> {
        if (audioInfo.isNullOrBlank()) return emptyList()
        return audioInfo.split(',', ';', '/', '|')
            .mapNotNull(::normalize)
            .filter { it != "und" }
            .distinct()
            .map { AudioTrack(code = it, label = label(it)) }
    }

    /** Idiomas deduplicados de todas las variantes de un episodio/ticket. */
    public fun fromVariants(variants: List<MovieVariant>): List<AudioTrack> =
        variants
            .asSequence()
            .flatMap { (it.audioInfo ?: "").split(',', ';', '/', '|').asSequence() }
            .mapNotNull(::normalize)
            .filter { it != "und" }
            .distinct()
            .map { AudioTrack(code = it, label = label(it)) }
            .sortedWith(compareBy({ prioridad(it.code) }, { it.label }))
            .toList()

    /** Prioridad de selección UI (menor = primero). Latino siempre primero. */
    public fun prioridad(code: String?): Int = when (normalize(code)) {
        LATINO -> 0
        ESPANOL -> 1
        "eng" -> 2
        "por" -> 3
        "jpn" -> 4
        "kor" -> 5
        "fra" -> 6
        "ita" -> 7
        "deu" -> 8
        "zho", "cmn", "yue" -> 9
        "und", null -> 99
        else -> 20
    }

    /**
     * Cadena de códigos que el reproductor debe aceptar para una preferencia.
     *
     * El contenedor etiqueta el latino como `spa`, así que la preferencia "latino" acepta
     * `lat` y luego `spa`. Sin preferencia se usa la primera pista del título.
     */
    public fun preferenceChain(preferred: String?): List<String> = when (normalize(preferred)) {
        null, LATINO -> listOf("lat", "spa", "es-419", "es-mx", "es")
        ESPANOL -> listOf("spa", "es", "es-es")
        "eng" -> listOf("eng", "en")
        "por" -> listOf("por", "pt", "pt-br")
        else -> listOfNotNull(normalize(preferred), preferred?.trim()?.lowercase()?.takeIf { it.isNotBlank() }).distinct()
    }

    /** Elige la pista que corresponde a [preferred] entre las disponibles. */
    public fun pick(available: List<AudioTrack>, preferred: String?): AudioTrack? {
        if (available.isEmpty()) return null
        val cadena = preferenceChain(preferred)
        return cadena.firstNotNullOfOrNull { buscado ->
            available.firstOrNull { normalize(it.code) == normalize(buscado) }
        } ?: available.minByOrNull { prioridad(it.code) }
    }

    /** Elige dentro de la lista siguiendo un orden de preferencias del usuario. */
    public fun pickOf(available: List<AudioTrack>, preferences: List<String>): AudioTrack? {
        if (available.isEmpty()) return null
        for (pref in preferences) {
            val canon = normalize(pref) ?: continue
            available.firstOrNull { normalize(it.code) == canon }?.let { return it }
        }
        return available.minByOrNull { prioridad(it.code) }
    }

    /** ¿Merece la pena mostrar el selector? Solo con dos o más idiomas distintos. */
    public fun hasChoice(available: List<AudioTrack>): Boolean = available.size > 1

    /**
     * Etiqueta amigable para una pista real del contenedor usando la posición.
     * Si hay varios `spa`, el primero se asume Latino y el segundo Español (España),
     * que coincide con cómo el portal empaqueta dual-español.
     */
    public fun labelForTrack(codes: List<String>, index: Int, totalSameCode: Int, occurrence: Int): String {
        val canon = codes.getOrNull(index)?.let(::normalize)
        if (canon == ESPANOL || canon == LATINO) {
            val spanishCodes = codes.mapNotNull(::normalize).filter { it == ESPANOL || it == LATINO }
            if (spanishCodes.size >= 2) {
                return if (occurrence == 1) "Latino" else "Español"
            }
            // Un solo español: respeta preferencia/metadata latina.
            return if (canon == LATINO) "Latino" else "Español"
        }
        val base = label(canon ?: codes.getOrNull(index))
        return if (totalSameCode > 1) "$base $occurrence" else base
    }
}
