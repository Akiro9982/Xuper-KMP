package com.xuperclean.core.tmdb

import com.xuperclean.core.net.HttpEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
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
 * Orden de resolución (ver [TmdbEnricher]): build, perfil remoto y, si faltan, el
 * archivo local `~/.xuper/tmdb.json`: `{ "apiKey": "...", "accessToken": "...", "language": "es-MX" }`.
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
 * Cliente de lectura de TMDB (`api.themoviedb.org/3`). Solo GET.
 *
 * - Pide `es-MX` (o `en-US` si la config pide inglés) y completa con el otro idioma
 *   cuando falta un texto o un campo.
 * - Reintenta 429 y 5xx con espera; corta por timeout; limita la concurrencia a
 *   [MAX_CONCURRENT] y agrupa peticiones idénticas en vuelo.
 * - Cachea por id de TMDB, idioma y temporada mediante [TmdbCache].
 * Nunca lanza: cualquier fallo devuelve null y la app conserva los datos del portal.
 */
public class TmdbClient(
    private val http: HttpEngine,
    public val creds: TmdbCredentials,
    private val cache: TmdbCache? = null,
    private val retryDelayMs: Long = 200L,
    private val maxAttempts: Int = 3,
    private val timeoutMs: Long = 8_000L,
) {
    public companion object {
        public const val MAX_CONCURRENT: Int = 3
        private const val BASE = "https://api.themoviedb.org/3"
        private const val IMG = "https://image.tmdb.org/t/p"
    }

    private val idiomaPrincipal: String = TmdbCache.idiomaBase(creds.language)
    private val idiomaRespaldo: String = TmdbCache.idiomaRespaldo(idiomaPrincipal)
    private val limite = Semaphore(MAX_CONCURRENT)
    private val vueloMutex = Mutex()
    private val enVuelo = HashMap<String, CompletableDeferred<JsonObject?>>()

    // ------------------------------------------------------------ transporte

    private suspend fun obtenerJson(
        claveCache: String,
        ruta: String,
        params: Map<String, String>,
        ttlMs: Long,
        idioma: String = idiomaPrincipal,
    ): JsonObject? {
        cache?.obtener(claveCache, ttlMs)?.let { texto ->
            runCatching { Json.parseToJsonElement(texto) as? JsonObject }.getOrNull()?.let { return it }
        }
        val firma = "$ruta|$idioma|${params.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }}"
        var propio = false
        val deferred: CompletableDeferred<JsonObject?>
        vueloMutex.withLock {
            val existente = enVuelo[firma]
            if (existente != null) {
                deferred = existente
            } else {
                val nuevo = CompletableDeferred<JsonObject?>()
                enVuelo[firma] = nuevo
                deferred = nuevo
                propio = true
            }
        }
        if (!propio) return runCatching { deferred.await() }.getOrNull()
        val resultado = runCatching { consultarConReintentos(ruta, params, idioma) }.getOrNull()
        if (resultado != null) {
            runCatching { cache?.guardar(claveCache, resultado.toString()) }
        }
        deferred.complete(resultado)
        vueloMutex.withLock {
            if (enVuelo[firma] === deferred) enVuelo.remove(firma)
        }
        return resultado
    }

    private suspend fun consultarConReintentos(
        ruta: String,
        params: Map<String, String>,
        idioma: String,
    ): JsonObject? {
        val url = buildString {
            append(BASE).append(ruta).append('?')
            val todos = LinkedHashMap<String, String>()
            todos.putAll(params)
            todos["language"] = idioma
            if (creds.accessToken.isBlank() && creds.apiKey.isNotBlank()) {
                todos["api_key"] = creds.apiKey
            }
            append(todos.entries.joinToString("&") { (k, v) -> "$k=${encode(v)}" })
        }
        val cabeceras = buildMap {
            put("Accept", "application/json")
            if (creds.accessToken.isNotBlank()) put("Authorization", "Bearer ${creds.accessToken}")
        }
        val intentos = maxAttempts.coerceAtLeast(1)
        for (intento in 1..intentos) {
            val respuesta = limite.withPermit {
                withTimeoutOrNull(timeoutMs) {
                    runCatching { http.get(url, cabeceras) }.getOrNull()
                }
            } ?: return null
            if (respuesta.status in 200..299) {
                return runCatching {
                    Json.parseToJsonElement(respuesta.bodyText) as? JsonObject
                }.getOrNull()
            }
            val reintentable = respuesta.status == 429 || respuesta.status in 500..599
            if (!reintentable) return null
            if (intento < intentos) {
                val retryAfterMs = respuesta.header("Retry-After")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.let { it * 1000L }
                    ?.coerceIn(0L, 2_000L)
                val espera = retryAfterMs ?: (retryDelayMs * (1L shl (intento - 1)))
                if (espera > 0L) delay(espera)
            }
        }
        return null
    }

    private fun encode(v: String): String =
        java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    private suspend fun conRespaldo(
        clavePrincipal: String,
        claveRespaldo: String,
        ruta: String,
        params: Map<String, String>,
        ttlMs: Long,
        falta: (JsonObject) -> Boolean,
    ): Pair<JsonObject, JsonObject?>? {
        val principal = obtenerJson(clavePrincipal, ruta, params, ttlMs) ?: return null
        if (!falta(principal)) return principal to null
        val respaldo = obtenerJson(claveRespaldo, ruta, params, ttlMs, idiomaRespaldo)
        return principal to respaldo
    }

    // ------------------------------------------------------------ búsqueda

    /** Busca en `/search/movie` o `/search/tv` según [serie]; [anio] acota la fecha. */
    public suspend fun buscar(query: String, serie: Boolean, anio: Int?): List<CandidatoTmdb> {
        val ruta = if (serie) "/search/tv" else "/search/movie"
        val claveAnio = if (serie) "first_air_date_year" else "release_date"
        val params = mutableMapOf("query" to query)
        if (anio != null) params[claveAnio] = anio.toString()
        val clave = TmdbCache.claveBusqueda(serie, query, anio, idiomaPrincipal)
        var raiz = obtenerJson(clave, ruta, params, TmdbCache.TTL_BUSQUEDA_MS)
        var resultados = leerCandidatos(raiz)
        if (resultados.isEmpty()) {
            val respaldo = obtenerJson(
                TmdbCache.claveBusqueda(serie, query, anio, idiomaRespaldo),
                ruta,
                params,
                TmdbCache.TTL_BUSQUEDA_MS,
                idiomaRespaldo,
            )
            if (respaldo != null) {
                raiz = respaldo
                resultados = leerCandidatos(raiz)
            }
        }
        return resultados
    }

    private fun leerCandidatos(raiz: JsonObject?): List<CandidatoTmdb> =
        (raiz?.get("results") as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull(::mapearCandidato)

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
        val ruta = "/movie/$id"
        val (json, respaldo) = conRespaldo(
            clavePrincipal = TmdbCache.claveDetalle(false, id, idiomaPrincipal),
            claveRespaldo = TmdbCache.claveDetalle(false, id, idiomaRespaldo),
            ruta = ruta,
            params = emptyMap(),
            ttlMs = TmdbCache.TTL_DETALLE_MS,
            falta = { faltaTexto(it, "title", "overview") },
        ) ?: return null
        fun campo(nombre: String): String? = json.campo(nombre) ?: respaldo?.campo(nombre)
        fun poster(): String? = imagen(json.campo("poster_path"), "w500")
            ?: imagen(respaldo?.campo("poster_path"), "w500")
        fun backdrop(): String? = imagen(json.campo("backdrop_path"), "w1280")
            ?: imagen(respaldo?.campo("backdrop_path"), "w1280")
        TmdbInfo(
            tmdbId = id,
            serie = false,
            titulo = campo("title").orEmpty(),
            tituloOriginal = campo("original_title"),
            anio = campo("release_date")?.take(4)?.toIntOrNull(),
            sinopsis = campo("overview"),
            evaluacion = json.doble("vote_average") ?: respaldo?.doble("vote_average"),
            generos = json.lista("genres") { it.campo("name") ?: "" }.filter { it.isNotBlank() }
                .ifEmpty {
                    respaldo?.lista("genres") { it.campo("name") ?: "" }.orEmpty().filter { it.isNotBlank() }
                },
            posterUrl = poster(),
            backdropUrl = backdrop(),
        )
    }.getOrNull()

    /** Detalle de una serie (sin episodios: la temporada va aparte con [temporada]). */
    public suspend fun serie(id: Int): TmdbInfo? = runCatching {
        val ruta = "/tv/$id"
        val (json, respaldo) = conRespaldo(
            clavePrincipal = TmdbCache.claveDetalle(true, id, idiomaPrincipal),
            claveRespaldo = TmdbCache.claveDetalle(true, id, idiomaRespaldo),
            ruta = ruta,
            params = emptyMap(),
            ttlMs = TmdbCache.TTL_DETALLE_MS,
            falta = { faltaTexto(it, "name", "overview") },
        ) ?: return null
        fun campo(nombre: String): String? = json.campo(nombre) ?: respaldo?.campo(nombre)
        fun poster(): String? = imagen(json.campo("poster_path"), "w500")
            ?: imagen(respaldo?.campo("poster_path"), "w500")
        fun backdrop(): String? = imagen(json.campo("backdrop_path"), "w1280")
            ?: imagen(respaldo?.campo("backdrop_path"), "w1280")
        TmdbInfo(
            tmdbId = id,
            serie = true,
            titulo = campo("name").orEmpty(),
            tituloOriginal = campo("original_name"),
            anio = campo("first_air_date")?.take(4)?.toIntOrNull(),
            sinopsis = campo("overview"),
            evaluacion = json.doble("vote_average") ?: respaldo?.doble("vote_average"),
            generos = json.lista("genres") { it.campo("name") ?: "" }.filter { it.isNotBlank() }
                .ifEmpty {
                    respaldo?.lista("genres") { it.campo("name") ?: "" }.orEmpty().filter { it.isNotBlank() }
                },
            posterUrl = poster(),
            backdropUrl = backdrop(),
            temporadas = json.entero("number_of_seasons") ?: respaldo?.entero("number_of_seasons"),
        )
    }.getOrNull()

    /**
     * Títulos alternativos de una serie (`/tv/{id}/alternative_titles`): incluye los
     * nombres originales (p. ej. romaji `Ijiranaide, Nagatoro-san`) que no salen en
     * `name`/`original_name`, que TMDB traduce o guarda en otro idioma. Best-effort.
     */
    public suspend fun titulosAlternativos(idSerie: Int): List<String> = runCatching {
        val ruta = "/tv/$idSerie/alternative_titles"
        val clave = TmdbCache.claveAlternativos(idSerie, idiomaPrincipal)
        val principal = obtenerJson(clave, ruta, emptyMap(), TmdbCache.TTL_DETALLE_MS)
        val lista = leerAlternativos(principal)
        if (lista.isNotEmpty()) return@runCatching lista
        val respaldo = obtenerJson(
            TmdbCache.claveAlternativos(idSerie, idiomaRespaldo),
            ruta,
            emptyMap(),
            TmdbCache.TTL_DETALLE_MS,
            idiomaRespaldo,
        )
        leerAlternativos(respaldo)
    }.getOrDefault(emptyList())

    private fun leerAlternativos(json: JsonObject?): List<String> =
        (json?.get("results") as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { it.campo("title")?.trim()?.takeIf { t -> t.isNotEmpty() } }
            .distinct()

    /**
     * Temporada completa con sus episodios (nombre, sinopsis, captura, fecha y nota).
     * Las especiales (season 0) suelen traerse sin episodios reales: se conservan tal
     * cual y la ficha decide.
     */
    public suspend fun temporada(idSerie: Int, numero: Int): TmdbSeason? = runCatching {
        val ruta = "/tv/$idSerie/season/$numero"
        val (json, respaldo) = conRespaldo(
            clavePrincipal = TmdbCache.claveTemporada(idSerie, numero, idiomaPrincipal),
            claveRespaldo = TmdbCache.claveTemporada(idSerie, numero, idiomaRespaldo),
            ruta = ruta,
            params = emptyMap(),
            ttlMs = TmdbCache.TTL_TEMPORADA_MS,
            falta = ::faltaTemporada,
        ) ?: return null
        val episodiosRespaldo = (respaldo?.get("episodes") as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { ep -> ep.entero("episode_number")?.let { it to ep } }
            .toMap()
        val episodios = (json.get("episodes") as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { ep ->
                val num = ep.entero("episode_number") ?: return@mapNotNull null
                val alt = episodiosRespaldo[num]
                TmdbEpisode(
                    numero = num,
                    titulo = ep.campo("name") ?: alt?.campo("name"),
                    sinopsis = ep.campo("overview") ?: alt?.campo("overview"),
                    imagenUrl = imagen(ep.campo("still_path"), "w300")
                        ?: imagen(alt?.campo("still_path"), "w300"),
                    fecha = ep.campo("air_date") ?: alt?.campo("air_date"),
                    evaluacion = ep.doble("vote_average") ?: alt?.doble("vote_average"),
                )
            }
        TmdbSeason(
            numero = numero,
            titulo = json.campo("name") ?: respaldo?.campo("name"),
            sinopsis = json.campo("overview") ?: respaldo?.campo("overview"),
            posterUrl = imagen(json.campo("poster_path"), "w500")
                ?: imagen(respaldo?.campo("poster_path"), "w500"),
            episodios = episodios,
        )
    }.getOrNull()

    private fun faltaTexto(json: JsonObject, vararg campos: String): Boolean =
        campos.any { json.campo(it).isNullOrBlank() }

    private fun faltaTemporada(json: JsonObject): Boolean {
        val episodios = json["episodes"] as? JsonArray ?: return true
        if (episodios.isEmpty()) return true
        return episodios.any { item ->
            val ep = item as? JsonObject ?: return@any true
            ep.campo("name").isNullOrBlank() || ep.campo("overview").isNullOrBlank()
        }
    }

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
