package com.xuperclean.core.tmdb

import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.model.VodAsset
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Empareja cada contenido del portal con su ficha de TMDB y cachea el resultado.
 *
 * El matching usa el **alias** del portal (casi siempre el título original en inglés)
 * y el **nombre** sin sufijo de temporada como términos de búsqueda, y puntúa los
 * candidatos por coincidencia de título (normalizado) y cercanía de año. Solo acepta
 * coincidencias fuertes: es mejor quedarse con los datos del portal que mostrar la
 * ficha equivocada.
 *
 * La caché es un JSON persistido (lo guarda la app vía [TmdbCacheStore]) con dos mapas:
 *  - `items`: contentId del portal → ficha ([TmdbInfo], con `miss` si no hubo match);
 *  - `busquedas`: consulta → id de TMDB, para no repetir la búsqueda al abrir otra
 *    temporada de la misma serie.
 * Las fichas viven 60 días; los «miss», 7 (el portal corrige catálogo y la ficha de
 * TMDB se crea). Todo es best-effort: cualquier fallo devuelve null.
 */
public interface TmdbCacheStore {
    public fun leer(): String?
    public fun guardar(json: String)
}

public class TmdbEnricher(
    private val client: TmdbClient,
    private val cacheStore: TmdbCacheStore?,
) {
    public companion object {
        val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        const val TTL_FICHA_MS = 60L * 24 * 60 * 60 * 1000 // 60 días
        const val TTL_MISS_MS = 7L * 24 * 60 * 60 * 1000 // 7 días
        const val TTL_BUSQUEDA_MS = 60L * 24 * 60 * 60 * 1000
        const val MAX_ITEMS = 150
        const val MAX_BUSQUEDAS = 200
        /**
         * Versión del formato y del criterio de la caché persistida. Al subirla, la
         * caché antigua (fichas, «miss» y búsquedas) se descarta al cargar y todo se
         * vuelve a buscar desde cero; el archivo se reescribe con la versión nueva.
         */
        const val CACHE_VERSION = 2
        /** Umbral mínimo de coincidencia de título para aceptar un candidato. */
        const val UMBRAL = 55

        /**
         * Credenciales para la sesión, en orden de prioridad estricto:
         *  1) las embebidas en el build (las pasan los frontales desde su
         *     `tmdb.properties` / `BuildConfig`: el camino normal en producción);
         *  2) la config (el perfil remoto puede rotarlas sin recompilar);
         *  3) el archivo local `~/.xuper/tmdb.json` (respaldo en escritorio).
         */
        public fun credenciales(
            buildApiKey: String = "",
            buildAccessToken: String = "",
            apiKey: String = "",
            accessToken: String = "",
            language: String = "es-MX",
            archivo: File = File(System.getProperty("user.home"), ".xuper/tmdb.json"),
        ): TmdbCredentials {
            val build = TmdbCredentials(
                apiKey = buildApiKey.trim(),
                accessToken = buildAccessToken.trim(),
                language = language,
            )
            if (build.habilitado) return build
            val perfil = TmdbCredentials(
                apiKey = apiKey.trim(),
                accessToken = accessToken.trim(),
                language = language,
            )
            if (perfil.habilitado) return perfil
            val local = runCatching {
                if (archivo.exists()) TmdbCredentials.desdeTexto(archivo.readText()) else null
            }.getOrNull()
            return if (local?.habilitado == true) {
                local.copy(language = local.language.ifBlank { language })
            } else {
                build
            }
        }
    }

    private val mutex = Mutex()
    private var cargada = false
    private val items = LinkedHashMap<String, EntradaCache>()
    private val busquedas = LinkedHashMap<String, ParId>()

    private data class EntradaCache(val en: Long, val info: TmdbInfo?, val miss: Boolean)
    private data class ParId(val en: Long, val id: Int, val nombre: String)

    /** ¿Hay credenciales? Si no, todo devuelve null sin tocar la red. */
    public val habilitado: Boolean get() = client.creds.habilitado

    /** Estado visible para la interfaz: activo o «TMDB desactivado». */
    public val status: TmdbStatus get() = if (habilitado) TmdbStatus.ACTIVO else TmdbStatus.DESACTIVADO

    /** Copia fresca de la caché sin peticiones (null si no hay nada utilizable). */
    public fun peek(asset: VodAsset): TmdbInfo? = synchronized(this) {
        if (!cargada) return@synchronized null
        items[asset.contentId]
            ?.takeIf { !it.miss && System.currentTimeMillis() - it.en < TTL_FICHA_MS }
            ?.info
    }

    /**
     * Ficha completa del asset (con la temporada indicada si es serie). Nunca lanza.
     * Primero la caché; después TMDB (búsqueda por alias/nombre → detalle → temporada).
     */
    public suspend fun enrich(asset: VodAsset): TmdbInfo? = resolver(asset, conTemporada = true)

    /**
     * Versión ligera para las tarjetas de catálogo/búsqueda: título, póster y
     * metadatos, **sin** los datos de temporada (ni capturas de episodios). La ficha
     * de detalle vuelve a llamar [enrich] y completa la temporada desde la caché.
     */
    public suspend fun enrichTitulo(asset: VodAsset): TmdbInfo? = resolver(asset, conTemporada = false)

    private suspend fun resolver(asset: VodAsset, conTemporada: Boolean): TmdbInfo? =
        resolverSinPermit(asset, conTemporada)

    private suspend fun resolverSinPermit(asset: VodAsset, conTemporada: Boolean): TmdbInfo? {
        if (!habilitado) return null
        cargarCache()
        peek(asset)?.let {
            return if (conTemporada) enriquecerTemporada(asset, it) else it
        }

        // Miss reciente: el portal aún no tiene el contenido en TMDB (o no coincide).
        // Solo aborta si HAY una entrada miss fresca; sin entrada se busca.
        val previa = synchronized(this) { items[asset.contentId] }
        if (previa != null && previa.miss && System.currentTimeMillis() - previa.en < TTL_MISS_MS) {
            return null
        }

        val resultado = runCatching { buscarYDetalle(asset) }.getOrNull()
        guardarEntrada(asset.contentId, resultado)
        return if (resultado != null && conTemporada) enriquecerTemporada(asset, resultado) else resultado
    }

    /** Añade los datos de la temporada abierta si faltan (cambio de temporada). */
    private suspend fun enriquecerTemporada(asset: VodAsset, info: TmdbInfo): TmdbInfo {
        if (!info.serie) return info
        val numero = SeriesGrouping.seasonOf(asset)
        val fueraDeRango = info.temporadas?.let { numero > it } == true
        val fallbackA1 = numero != 1 && (info.temporadas == 1 || fueraDeRango)
        if (info.temporada?.episodios?.isNotEmpty() == true &&
            (info.temporada.numero == numero || fallbackA1)
        ) {
            return info
        }
        var temporada = runCatching { client.temporada(info.tmdbId, numero) }.getOrNull()
        // El portal a veces numera "temporadas" distinto a TMDB (p. ej. un anime partido en
        // arcos como T1..T4 en el portal pero con una sola temporada en TMDB). Si la pedida
        // no existe y TMDB solo tiene una temporada (o el número queda fuera de rango),
        // usar la temporada 1: los números de episodio suelen coincidir.
        if ((temporada == null || temporada.episodios.isEmpty()) && fallbackA1) {
            temporada = runCatching { client.temporada(info.tmdbId, 1) }.getOrNull()
        }
        val actualizado = info.copy(temporada = temporada ?: info.temporada)
        guardarEntrada(asset.contentId, actualizado)
        return actualizado
    }

    private suspend fun buscarYDetalle(asset: VodAsset): TmdbInfo? {
        val serie = asset.isSeries
        val anio = asset.releaseTime?.take(4)?.toIntOrNull()
        val consultas = consultasPara(asset)
        if (consultas.isEmpty()) return null

        for (consulta in consultas) {
            val clave = "${if (serie) "tv" else "mv"}:$consulta"
            // Búsqueda previa (otra temporada de la misma serie ya la resolvió).
            val previa = synchronized(this) {
                busquedas[clave]?.takeIf { System.currentTimeMillis() - it.en < TTL_BUSQUEDA_MS }
            }
            val candidatos = if (previa != null) {
                // Verificar que el id sigue vivo: el detalle cae si TMDB lo borró.
                val detalle = if (serie) client.serie(previa.id) else client.pelicula(previa.id)
                if (detalle != null) {
                    memoriaBusqueda(clave, previa.id, previa.nombre)
                    return detalle
                }
                client.buscar(consulta, serie, null)
            } else {
                client.buscar(consulta, serie, anio).ifEmpty {
                    if (anio != null) client.buscar(consulta, serie, null) else emptyList()
                }
            }
            // Un título alternativo exacto (romaji del portal) gana a una coincidencia
            // parcial por nombre de otro candidato; `elegir` solo desempata si no hay.
            val exacto = elegir(candidatos, consulta, anio)?.takeIf { puntaje(it, SeriesGrouping.normalize(consulta), anio) >= 100 }
            val elegido = exacto
                ?: (if (serie) elegirPorTituloAlternativo(candidatos, consulta) else null)
                ?: elegir(candidatos, consulta, anio)
                ?: continue
            val detalle = if (serie) client.serie(elegido.id) else client.pelicula(elegido.id)
                ?: continue
            memoriaBusqueda(clave, elegido.id, elegido.nombre)
            return detalle
        }
        return null
    }

    /**
     * Fallback para series cuyo título del portal no aparece ni en `name` ni en
     * `original_name` de TMDB (el original_name llega traducido o en japonés): se
     * comparan los títulos alternativos del candidato (`/tv/{id}/alternative_titles`),
     * que suelen traer el romaji del portal (`Ijiranaide, Nagatoro-san`).
     *
     * Exige coincidencia **exacta** normalizada para no aceptar fichas ajenas; el año
     * no cuenta porque TMDB data la serie por su primera temporada y el portal puede
     * publicar una temporada posterior de la misma serie.
     */
    public suspend fun elegirPorTituloAlternativo(
        candidatos: List<CandidatoTmdb>,
        consulta: String,
    ): CandidatoTmdb? {
        val objetivo = SeriesGrouping.normalize(consulta)
        if (objetivo.length < 4) return null
        for (c in candidatos) {
            val alternativos = runCatching { client.titulosAlternativos(c.id) }.getOrDefault(emptyList())
            if (alternativos.any { SeriesGrouping.normalize(it) == objetivo }) return c
        }
        return null
    }

    private fun memoriaBusqueda(clave: String, id: Int, nombre: String) = synchronized(this) {
        busquedas[clave] = ParId(System.currentTimeMillis(), id, nombre)
        while (busquedas.size > MAX_BUSQUEDAS) busquedas.remove(busquedas.keys.first())
        persistir()
    }

    // ------------------------------------------------------------ matching

    /**
     * Términos de búsqueda para un asset, mejores primero: el alias (título original,
     * la clave estable del portal) y el nombre visible, ambos sin sufijo de temporada.
     */
    public fun consultasPara(asset: VodAsset): List<String> = buildList {
        asset.alias?.takeIf { it.isNotBlank() }?.let { add(SeriesGrouping.searchTitle(it.trim())) }
        asset.name.takeIf { it.isNotBlank() }?.let { add(SeriesGrouping.searchTitle(it.trim())) }
        if (asset.alias.isNullOrBlank()) {
            // Sin alias, el nombre puede llevar la temporada pegada sin espacio («La casa de papelT1»).
            asset.name.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
        }
    }.filter { it.length >= 2 }.map { it.trim() }.distinct()

    /**
     * El mejor candidato para [consulta], o null si ninguno pasa el umbral.
     * Puntúa nombre normalizado y original contra la consulta; el año solo desempata
     * (las fechas del portal son poco fiables en series: una T1 puede llevar el año
     * de la re-subida).
     */
    public fun elegir(candidatos: List<CandidatoTmdb>, consulta: String, anioPortal: Int?): CandidatoTmdb? {
        val objetivo = SeriesGrouping.normalize(consulta)
        return candidatos
            .map { it to puntaje(it, objetivo, anioPortal) }
            .filter { it.second >= UMBRAL }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun puntaje(c: CandidatoTmdb, consultaNormalizada: String, anioPortal: Int?): Int {
        val nombre = SeriesGrouping.normalize(c.nombre)
        val original = SeriesGrouping.normalize(c.nombreOriginal)
        var punto = 0
        for (lado in listOf(nombre, original)) {
            when {
                lado == consultaNormalizada -> punto = maxOf(punto, 100)
                lado.startsWith("$consultaNormalizada ") || lado.startsWith("$consultaNormalizada:") ->
                    punto = maxOf(punto, 80)
                lado.contains(consultaNormalizada) -> punto = maxOf(punto, 60)
                consultaNormalizada.contains(lado) && lado.length >= 4 -> punto = maxOf(punto, 58)
            }
        }
        if (punto > 0 && punto < 100 && anioPortal != null && c.anio != null) {
            // Desempate por año solo entre coincidencias parciales.
            punto += (4 - kotlin.math.abs(anioPortal - c.anio)).coerceIn(0, 4)
        }
        return punto
    }

    // ------------------------------------------------------------ caché

    private suspend fun cargarCache() {
        if (cargada) return
        mutex.withLock {
            if (cargada) return@withLock
            cargada = true
            val texto = runCatching { cacheStore?.leer() }.getOrNull() ?: return@withLock
            runCatching {
                val raiz = JSON.parseToJsonElement(texto) as? JsonObject ?: return@runCatching
                val version = (raiz["version"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1
                if (version != CACHE_VERSION) {
                    // Caché de una versión anterior: se descarta entera (también los miss)
                    // y se persiste vacía con la versión actual, sin esperar a la próxima ficha.
                    persistir()
                    return@runCatching
                }
                (raiz["items"] as? JsonObject)?.forEach { (clave, valor) ->
                    val obj = valor as? JsonObject ?: return@forEach
                    val en = (obj["en"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                    val miss = (obj["miss"] as? JsonPrimitive)?.content == "true"
                    val info = if (!miss) {
                        (obj["info"] as? JsonObject)?.let {
                            runCatching { JSON.decodeFromJsonElement(TmdbInfo.serializer(), it) }.getOrNull()
                        }
                    } else null
                    if (info != null || miss) items[clave] = EntradaCache(en, info, miss)
                }
                (raiz["busquedas"] as? JsonObject)?.forEach { (clave, valor) ->
                    val obj = valor as? JsonObject ?: return@forEach
                    val en = (obj["en"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                    val id = (obj["id"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return@forEach
                    val nombre = (obj["nombre"] as? JsonPrimitive)?.content.orEmpty()
                    busquedas[clave] = ParId(en, id, nombre)
                }
            }
        }
    }

    private fun guardarEntrada(contentId: String, info: TmdbInfo?) {
        synchronized(this) {
            items[contentId] = EntradaCache(System.currentTimeMillis(), info, info == null)
            while (items.size > MAX_ITEMS) items.remove(items.keys.first())
            persistir()
        }
    }

    private fun persistir() {
        val store = cacheStore ?: return
        runCatching {
            val itemsJson = buildJsonObject {
                items.forEach { (clave, entrada) ->
                    put(
                        clave,
                        buildJsonObject {
                            put("en", entrada.en.toString())
                            if (entrada.miss) put("miss", true)
                            else entrada.info?.let {
                                // Se guarda el JSON de la ficha desenrollado a mano para
                                // no duplicar serialización anidada.
                                put("info", JSON.encodeToJsonElement(TmdbInfo.serializer(), it))
                            }
                        },
                    )
                }
            }
            val busquedasJson = buildJsonObject {
                busquedas.forEach { (clave, par) ->
                    put(
                        clave,
                        buildJsonObject {
                            put("en", par.en.toString())
                            put("id", par.id)
                            put("nombre", par.nombre)
                        },
                    )
                }
            }
            store.guardar(
                buildJsonObject {
                    put("version", CACHE_VERSION)
                    put("items", itemsJson)
                    put("busquedas", busquedasJson)
                }.toString(),
            )
        }
    }

}
