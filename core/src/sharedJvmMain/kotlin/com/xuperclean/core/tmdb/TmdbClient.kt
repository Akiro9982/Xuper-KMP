package com.xuperclean.core.tmdb

import com.xuperclean.core.net.HttpEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Credenciales de TMDB resueltas para la sesión.
 *
 * Orden de resolución (ver [TmdbEnricher]): las de la config (que el perfil remoto
 * puede fijar) y, si faltan, el archivo local `~/.xuper/tmdb.json`:
 * `{ "apiKey": "...", "accessToken": "...", "language": "es-MX" }`.
 */
public data class TmdbCredentials(
    val apiKey: String = "",
    /** Access Token (read) v4: va como `Authorization: Bearer`. */
    val accessToken: String = "",
    /** Idioma de títulos/sinopsis (es-MX, es-ES…). */
    val language: String = "es-MX",
) {
    public val habilitado: Boolean get() = apiKey.isNotBlank() || accessToken.isNotBlank()

    public companion object {
        public val JSON: Json = Json { ignoreUnknownKeys = true }

        /** Lee credenciales de un archivo JSON; null si no existe o no es válido. */
        public fun desdeTexto(texto: String): TmdbCredentials? = runCatching {
            val raiz = JSON.parseToJsonElement(texto) as? JsonObject ?: return null
            val apiKey = raiz.campo("apiKey").orEmpty()
            val token = raiz.campo("accessToken").orEmpty()
            if (apiKey.isBlank() && token.isBlank()) return null
            TmdbCredentials(
                apiKey = apiKey,
                accessToken = token,
                language = raiz.campo("language")?.takeIf { it.isNotBlank() } ?: "es-MX",
            )
        }.getOrNull()
    }
}

/** Un candidato del buscador de TMDB (lo mínimo para puntuar y elegir). */
public data class CandidatoTmdb(
    val id: Int,
    val nombre: String,
    val nombreOriginal: String,
    val anio: Int?,
)

/**
 * Cliente de lectura de TMDB (`api.themoviedb.org/3`). Solo GET, siempre en el idioma
 * configurado. Nunca lanza: cualquier fallo devuelve null y la app conserva los datos
 * del portal.
 */
public class TmdbClient(
    private val http: HttpEngine,
    public val creds: TmdbCredentials,
) {
    private companion object {
        const val BASE = "https://api.themoviedb.org/3"
        const val IMG = "https://image.tmdb.org/t/p"
    }

    private suspend fun get(ruta: String, params: MutableMap<String, String>): JsonObject? =
        runCatching {
            val url = StringBuilder(BASE).append(ruta).append('?')
            params["language"] = creds.language
            if (creds.accessToken.isBlank() && creds.apiKey.isNotBlank()) {
                params["api_key"] = creds.apiKey
            }
            url.append(params.entries.joinToString("&") { (k, v) -> "$k=${encode(v)}" })
            val cabeceras = buildMap {
                put("Accept", "application/json")
                if (creds.accessToken.isNotBlank()) put("Authorization", "Bearer ${creds.accessToken}")
            }
            val r = http.get(url.toString(), cabeceras)
            if (r.status !in 200..299) return@runCatching null
            TmdbCredentials.JSON.parseToJsonElement(r.bodyText) as? JsonObject
        }.getOrNull()

    private fun encode(v: String): String =
        java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    // ------------------------------------------------------------ búsqueda

    /** Busca en `/search/movie` o `/search/tv` según [serie]; [anio] acota la fecha. */
    public suspend fun buscar(query: String, serie: Boolean, anio: Int?): List<CandidatoTmdb> {
        val ruta = if (serie) "/search/tv" else "/search/movie"
        val claveAnio = if (serie) "first_air_date_year" else "release_date"
        val params = mutableMapOf("query" to query)
        if (anio != null) params[claveAnio] = anio.toString()
        val raiz = get(ruta, params)
        val resultados = (raiz?.get("results") as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull(::mapearCandidato)
        return resultados
    }

    private fun mapearCandidato(json: JsonObject): CandidatoTmdb? {
        val id = json.entero("id") ?: return null
        val nombre = json.campo("name") ?: json.campo("title") ?: return null
        val original = json.campo("original_name") ?: json.campo("original_title") ?: nombre
        val fecha = json.campo("first_air_date") ?: json.campo("release_date")
        return CandidatoTmdb(id, nombre, original, fecha?.take(4)?.toIntOrNull())
    }

    // ------------------------------------------------------------ detalle

    /** Detalle de una película (con póster y backdrop). */
    public suspend fun pelicula(id: Int): TmdbInfo? = runCatching {
        val json = get("/movie/$id", mutableMapOf()) ?: return null
        TmdbInfo(
            tmdbId = id,
            serie = false,
            titulo = json.campo("title").orEmpty(),
            tituloOriginal = json.campo("original_title"),
            anio = json.campo("release_date")?.take(4)?.toIntOrNull(),
            sinopsis = json.campo("overview"),
            evaluacion = json.doble("vote_average"),
            generos = json.lista("genres") { it.campo("name") ?: "" }.filter { it.isNotBlank() },
            posterUrl = imagen(json.campo("poster_path"), "w500"),
            backdropUrl = imagen(json.campo("backdrop_path"), "w1280"),
        )
    }.getOrNull()

    /** Detalle de una serie (sin episodios: la temporada va aparte con [temporada]). */
    public suspend fun serie(id: Int): TmdbInfo? = runCatching {
        val json = get("/tv/$id", mutableMapOf()) ?: return null
        TmdbInfo(
            tmdbId = id,
            serie = true,
            titulo = json.campo("name").orEmpty(),
            tituloOriginal = json.campo("original_name"),
            anio = json.campo("first_air_date")?.take(4)?.toIntOrNull(),
            sinopsis = json.campo("overview"),
            evaluacion = json.doble("vote_average"),
            generos = json.lista("genres") { it.campo("name") ?: "" }.filter { it.isNotBlank() },
            posterUrl = imagen(json.campo("poster_path"), "w500"),
            backdropUrl = imagen(json.campo("backdrop_path"), "w1280"),
            temporadas = json.entero("number_of_seasons"),
        )
    }.getOrNull()

    /**
     * Títulos alternativos de una serie (`/tv/{id}/alternative_titles`): incluye los
     * nombres originales (p. ej. romaji `Ijiranaide, Nagatoro-san`) que no salen en
     * `name`/`original_name`, que TMDB traduce o guarda en otro idioma. Best-effort.
     */
    public suspend fun titulosAlternativos(idSerie: Int): List<String> = runCatching {
        val json = get("/tv/$idSerie/alternative_titles", mutableMapOf()) ?: return emptyList()
        (json["results"] as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { it.campo("title")?.trim()?.takeIf { t -> t.isNotEmpty() } }
            .distinct()
    }.getOrDefault(emptyList())

    /**
     * Temporada completa con sus episodios (nombre, sinopsis, captura, fecha y nota).
     * Las especiales (season 0) suelen traerse sin episodios reales: se conservan tal
     * cual y la ficha decide.
     */
    public suspend fun temporada(idSerie: Int, numero: Int): TmdbSeason? = runCatching {
        val json = get("/tv/$idSerie/season/$numero", mutableMapOf()) ?: return null
        val episodios = (json["episodes"] as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { ep ->
                val num = ep.entero("episode_number") ?: return@mapNotNull null
                TmdbEpisode(
                    numero = num,
                    titulo = ep.campo("name"),
                    sinopsis = ep.campo("overview"),
                    imagenUrl = imagen(ep.campo("still_path"), "w300"),
                    fecha = ep.campo("air_date"),
                    evaluacion = ep.doble("vote_average"),
                )
            }
        TmdbSeason(
            numero = numero,
            titulo = json.campo("name"),
            sinopsis = json.campo("overview"),
            posterUrl = imagen(json.campo("poster_path"), "w500"),
            episodios = episodios,
        )
    }.getOrNull()

    // ------------------------------------------------------------ utilidades JSON

    private fun imagen(path: String?, tamano: String): String? =
        path?.takeIf { it.isNotBlank() }?.let { "$IMG/$tamano$it" }
}

// Helpers de JSON de solo lectura (archivos privados: uso interno del paquete).

internal fun JsonObject.campo(campos: String): String? =
    (this[campos] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        ?.takeIf { it.isNotEmpty() && it != "null" }

internal fun JsonObject.entero(campo: String): Int? =
    (this[campo] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull

internal fun JsonObject.doble(campo: String): Double? =
    (this[campo] as? kotlinx.serialization.json.JsonPrimitive)?.let {
        it.doubleOrNull ?: it.floatOrNull?.toDouble()
    }

internal fun <T> JsonObject.lista(campo: String, map: (JsonObject) -> T): List<T> =
    (this[campo] as? JsonArray)?.mapNotNull { it as? JsonObject }?.map(map).orEmpty()