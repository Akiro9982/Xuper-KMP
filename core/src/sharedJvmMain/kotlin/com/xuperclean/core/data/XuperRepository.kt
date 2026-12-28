package com.xuperclean.core.data

import com.xuperclean.core.ExpiringCache
import com.xuperclean.core.NexusPortal
import com.xuperclean.core.PortalProfile
import com.xuperclean.core.TextIdentityStore
import com.xuperclean.core.XuperException
import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.SessionManager
import com.xuperclean.core.SeasonCopy
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.EpisodioSerie
import com.xuperclean.core.SeasonMerge
import com.xuperclean.core.CatalogGrouping
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.StreamBuilder
import com.xuperclean.core.SubtitleTrack
import com.xuperclean.core.SubtitleTracks
import com.xuperclean.core.XuperConfig
import com.xuperclean.core.XuperPortalClient
import com.xuperclean.core.model.ActiveData
import com.xuperclean.core.model.AssetData
import com.xuperclean.core.model.Channel
import com.xuperclean.core.model.ColumnInfo
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.MovieVariant
import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.PlayTicket
import com.xuperclean.core.model.SearchData
import com.xuperclean.core.model.SlbInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.PortalRequestQueue
import com.xuperclean.core.net.portalTraceHeaders
import okhttp3.OkHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/**
 * Persistencia mínima que el repositorio necesita de cada app (perfil del portal e
 * identidad del terminal). Cada app la implementa sobre su almacén (SharedPreferences
 * en Android, archivo en desktop) en unas pocas líneas.
 */
public interface PortalStore {
    public fun portalProfile(): String?
    public fun savePortalProfile(json: String)
    public fun identity(): String?
    public fun saveIdentity(json: String)

    /**
     * Caché del enriquecimiento TMDB (JSON persistido). Opcional: sin implementación,
     * el enriquecimiento funciona pero se rehace en cada arranque.
     */
    public fun tmdbCache(): String? = null
    public fun saveTmdbCache(json: String) {}
}

/**
 * Repositorio único para las tres apps: una sola sesión compartida por todas las
 * pantallas. Envuelve el core; las llamadas al portal van protegidas con
 * recuperación de kick. Cada app conserva un objeto homónimo que delega aquí con
 * su motor HTTP, su cliente para sondeos y su [PortalStore].
 *
 * El SN no vive aquí: la única fuente es el `IdentityStore` (persistido por la app);
 * [asegurarIdentidad] lo replica en la config tras registrar/renovar el terminal.
 * No queda ningún SN fijo en producción (el histórico solo sobrevive en fixtures
 * de test, que son vectores del protocolo).
 */
public class XuperRepository(
    private val httpEngine: HttpEngine,
    /** Cliente para sondeos de fuentes (Range) derivados del compartido de la app. */
    private val probeClient: OkHttpClient,
    private val store: PortalStore,
    /**
     * Credenciales TMDB embebidas en el build (las apps las pasan desde su
     * `BuildConfig`, alimentado por `tmdb.properties` en la máquina que compila).
     * Vacías: se intenta el perfil remoto y, en desktop, las propiedades del sistema.
     */
    private val tmdbApiKeyBuild: String = "",
    private val tmdbAccessTokenBuild: String = "",
    private val tmdbLanguageBuild: String = "",
    /** Archivo local de respaldo (`~/.xuper/tmdb.json` por defecto); inyectable en pruebas. */
    private val tmdbCredentialsFile: java.io.File? = null,
    /** Archivo de respaldo de la caché TMDB unificada (opcional; inyectable en pruebas). */
    private val tmdbCacheFile: java.io.File? = null,
) {

    private val config: XuperConfig by lazy {
        XuperConfig(sn = "").apply {
            macAddr = identityStore.load()?.macAddr ?: macAddr
            store.portalProfile()?.let { texto -> PortalProfile.parse(texto)?.applyTo(this) }
        }
    }

    private val identityStore = TextIdentityStore(
        read = { store.identity() },
        write = { store.saveIdentity(it) },
    )

    /** Registro del terminal (una sola vez) y sincronización del SN con la identidad. */
    private val nexus by lazy {
        NexusPortal(config, identityStore, post = { host, ruta, cuerpo, clave, apk, version, spkg ->
            portalPost(host, ruta, cuerpo, clave, apk, version, spkg)
        }, hostsFor = { host ->
            // El host pedido primero y el resto de hosts del portal como respaldo:
            // si el de registro está caído, se intenta en los demás.
            (listOf(host) + config.portalHosts).distinct()
        })
    }

    private suspend fun asegurarIdentidad() {
        // Perfil remoto: si el proveedor rotó build/clave, se aplica antes de tocar el portal.
        runCatching { client.refreshProfileIfNeeded() }
        val ident = nexus.ensureRegistered()
        if (config.sn != ident.sn) config.sn = ident.sn
        if (config.macAddr != ident.macAddr) config.macAddr = ident.macAddr
    }
    /** Cola única para portal y registro: ritmo, vía urgente, dedupe y watchdog. */
    private val portalQueue = PortalRequestQueue()

    private val client: XuperPortalClient by lazy {
        XuperPortalClient(config, httpEngine, portalQueue).apply {
            onProfileChanged = { nuevo ->
                val previo = store.portalProfile()?.let(PortalProfile::parse)
                store.savePortalProfile(PortalProfile.encode(nuevo.mergedWith(previo)))
            }
        }
    }
    private val sessionManager: SessionManager by lazy {
        SessionManager(
        client, config, nowMs = { System.currentTimeMillis() },
        preparar = { asegurarIdentidad() },
        // Al renovar la sesión, el SLB cacheado puede traer tokens viejos.
        onRefreshed = { slbCache.clear() },
    )
    }

    // ------------------------------------------------------ enriquecimiento TMDB

    init {
        // La UI compartida (PosterImage) enriquece las tarjetas de catálogo, búsqueda
        // y «quizás te guste» con título/póster de TMDB a través de este puente.
        com.xuperclean.core.ui.EnriquecimientoTMDB.peek = { asset -> enrichCachedPeek(asset) }
        com.xuperclean.core.ui.EnriquecimientoTMDB.fetch = { asset -> enrichTitulo(asset) }
    }

    /**
     * Cliente de enriquecimiento (títulos/sinopsis en español, pósters y episodios).
     * Se (re)construye si cambian las credenciales: el perfil remoto puede fijarlas
     * después del primer arranque, y también se aceptan del archivo local
     * `~/.xuper/tmdb.json` cuando la config no trae ninguna.
     */
    @Volatile private var tmdbClienteClave: String? = null
    @Volatile private var tmdbEnricherRef: com.xuperclean.core.tmdb.TmdbEnricher? = null

    private val tmdbCacheStore = object : com.xuperclean.core.tmdb.TmdbCacheStore {
        override fun leer(): String? = store.tmdbCache()
        override fun guardar(json: String) = store.saveTmdbCache(json)
    }

    /** Caché única de respuestas TMDB (id, idioma y temporada), compartida por enricher y cliente. */
    private val tmdbCache by lazy {
        com.xuperclean.core.tmdb.TmdbCache(
            store = tmdbCacheStore,
            backupFile = tmdbCacheFile,
        )
    }

    private fun tmdbEnricher(): com.xuperclean.core.tmdb.TmdbEnricher? {
        val clave = "${config.tmdbApiKey}|${config.tmdbAccessToken}|${config.tmdbLanguage}|$tmdbApiKeyBuild|$tmdbAccessTokenBuild|$tmdbLanguageBuild"
        val vigente = tmdbEnricherRef
        if (vigente != null && tmdbClienteClave == clave) return vigente
        // Prioridad: las embebidas en el build (tmdbApiKeyBuild/AccessTokenBuild,
        // alimentadas por tmdb.properties en la máquina que compila); si faltan, las
        // del perfil remoto (config). El build manda para que las APK/MSI funcionen
        // sin configuración alguna.
        val creds = com.xuperclean.core.tmdb.TmdbEnricher.credenciales(
            buildApiKey = tmdbApiKeyBuild,
            buildAccessToken = tmdbAccessTokenBuild,
            apiKey = config.tmdbApiKey,
            accessToken = config.tmdbAccessToken,
            language = tmdbLanguageBuild.ifBlank { config.tmdbLanguage },
            archivo = tmdbCredentialsFile
                ?: java.io.File(System.getProperty("user.home"), ".xuper/tmdb.json"),
        )
        if (!creds.habilitado) return null
        val enricher = com.xuperclean.core.tmdb.TmdbEnricher(
            client = com.xuperclean.core.tmdb.TmdbClient(httpEngine, creds, cache = tmdbCache),
            cacheStore = tmdbCacheStore,
        )
        tmdbClienteClave = clave
        tmdbEnricherRef = enricher
        return enricher
    }

    /** Ficha TMDB de un contenido (título/sinopsis en español, temporada con episodios). */
    public suspend fun enrich(asset: VodAsset): com.xuperclean.core.tmdb.TmdbInfo? =
        runCatching { tmdbEnricher()?.enrich(asset) }.getOrNull()

    /** Título/póster ligero para tarjetas de catálogo y búsqueda (sin datos de temporada). */
    public suspend fun enrichTitulo(asset: VodAsset): com.xuperclean.core.tmdb.TmdbInfo? =
        runCatching { tmdbEnricher()?.enrichTitulo(asset) }.getOrNull()

    /** Copia fresca de la caché de enriquecimiento, sin petición (para pintar al instante). */
    public fun enrichCachedPeek(asset: VodAsset): com.xuperclean.core.tmdb.TmdbInfo? =
        runCatching { tmdbEnricher()?.peek(asset) }.getOrNull()

    /** Estado visible de TMDB: activo o «TMDB desactivado» si no hay credenciales. */
    public fun tmdbStatus(): com.xuperclean.core.tmdb.TmdbStatus =
        if (tmdbEnricher() != null) {
            com.xuperclean.core.tmdb.TmdbStatus.ACTIVO
        } else {
            com.xuperclean.core.tmdb.TmdbStatus.DESACTIVADO
        }

    // Regex del sobre de respuesta: compilar una vez, no en cada POST (decenas por sesión).
    private val returnCodeRegex = Regex("\"returnCode\"\\s*:\\s*\"([^\"]*)\"")
    private val errorMessageRegex = Regex("\"errorMessage\"\\s*:\\s*\"([^\"]*)\"")
    private val dataRegex = Regex("\"data\"\\s*:\\s*\"([0-9a-fA-F]+)\"")

    private val stateMutex = Mutex()
    // TTL real para SLB, canales, home y catálogo: antes se guardaban para siempre
    // y los tokens/hosts rotados quedaban fijados hasta cerrar la app.
    private val slbCache = ExpiringCache<String, SlbInfo>(SLB_CACHE_TTL_MS, 1) { System.currentTimeMillis() }
    private val liveChannelsCache = ExpiringCache<String, List<Channel>>(LIVE_CACHE_TTL_MS, 1) { System.currentTimeMillis() }
    private val homeCache = ExpiringCache<String, NextColumnsData>(LIVE_CACHE_TTL_MS, 1) { System.currentTimeMillis() }
    private val catalogCache = ExpiringCache<String, List<VodAsset>>(LIVE_CACHE_TTL_MS, 1) { System.currentTimeMillis() }
    // Cachés del árbol LIVE con TTL y límite: las IP/datos del portal rotan y la
    // guía no debe crecer sin bound en terminales con poca memoria.
    private var liveCategoriesCache: List<ColumnInfo>? = null
    private var liveCategoriesAt = 0L
    private val liveColumnCache = LinkedHashMap<Long, Pair<List<Channel>, Long>>(16, 0.75f, true)

    // Cachés en memoria con TTL para ficha, temporadas y búsqueda: abrir una ficha,
    // volver del reproductor o cambiar de pestaña repetía los mismos POSTs al portal.
    // Con una copia fresca no se dispara ninguna petición y la pantalla aparece al
    // instante (sin destello de «Cargando»). LinkedHashMap con acceso-orden = LRU.
    private val DETAIL_TTL_MS = 5 * 60_000L
    private val SEASONS_TTL_MS = 10 * 60_000L
    private val SEARCH_TTL_MS = 3 * 60_000L
    private val detailCache = LinkedHashMap<String, Pair<AssetData, Long>>(32, 0.75f, true)
    private val seasonsCache = LinkedHashMap<String, Pair<List<SeasonEntry>, Long>>(16, 0.75f, true)
    private val searchCache = LinkedHashMap<String, Pair<SearchData, Long>>(24, 0.75f, true)

    private fun cacheFresh(at: Long, ttlMs: Long): Boolean =
        System.currentTimeMillis() - at < ttlMs

    private fun <K, V> lruPut(
        map: LinkedHashMap<K, V>,
        key: K,
        value: V,
        max: Int,
    ) {
        map[key] = value
        while (map.size > max) map.remove(map.keys.first())
    }

    private fun liveCacheFresh(at: Long): Boolean =
        System.currentTimeMillis() - at < LIVE_CACHE_TTL_MS

    suspend fun session(): ActiveData {
        asegurarIdentidad()
        return sessionManager.ensureValid().account
    }

    /** POST cifrado con la clave/identidad indicadas (registro y renovación de sesión). */
    private suspend fun portalPost(
        host: String, ruta: String, cuerpo: String, clave: String,
        apk: String, version: String, spkgVer: String,
    ): String {
        val resultado = portalQueue.execute(urgent = true) {
            httpEngine.post(
            "https://$host$ruta",
            buildMap {
                put("user-agent", "okhttp/3.12.12")
                put("apkver", version)
                put("apk", apk)
                put("spkgver", spkgVer)
                put("content-type", "application/json;charset=utf-8")
                put("accept-encoding", "identity")
                put("cache-control", "no-store;Content-type:application/json;charset=utf-8")
                // Traza obligatoria desde 2026-12-23 (registro y renovación de sesión):
                // sin ella el portal responde portal200001.
                putAll(portalTraceHeaders())
            },
            cuerpo.encodeToByteArray(),
            )
        }
        val texto = resultado.bodyText
        val codigo = returnCodeRegex.find(texto)?.groupValues?.get(1)
        if (codigo != null && codigo != "0") {
            val mensaje = errorMessageRegex.find(texto)?.groupValues?.get(1)
            throw XuperException.of(codigo, mensaje)
        }
        val datos = dataRegex.find(texto)?.groupValues?.get(1)
            ?: return "{}"
        return XuperCrypto.decryptResponse(datos, clave)
    }

    /** Canales en vivo (cacheados en memoria, con recuperación de kick). */
    suspend fun liveChannels(): List<Channel> = stateMutex.withLock {
        liveChannelsCache.get(CACHE_KEY) ?: sessionManager.withKickRetry { s ->
            client.liveData(s.account).also { liveChannelsCache.put(CACHE_KEY, it) }
        }
    }

    /**
     * Categorías reales del árbol LIVE del portal (#3): 38 nodos, de los que se
     * descarta `ChannelList` (76182), que es la lista plana ya mostrada en «Todos».
     */
    suspend fun liveCategories(): List<ColumnInfo> = stateMutex.withLock {
        if (liveCategoriesCache != null && liveCacheFresh(liveCategoriesAt)) {
            return@withLock liveCategoriesCache!!
        }
        sessionManager.withKickRetry { s ->
            client.columnContents(s.account, config.liveTreeColumnId).childColumnList
                .filterNot { it.id == config.liveColumnId }
                .also {
                    liveCategoriesCache = it
                    liveCategoriesAt = System.currentTimeMillis()
                }
        }
    }

    /**
     * Canales de una categoría concreta del árbol LIVE (#3).
     * Se cachean por columna: volver a una categoría ya vista no repite la petición,
     * que en la TV de gama baja es el tramo más lento al navegar por la guía.
     */
    suspend fun liveChannelsPorColumna(columnId: Long): List<Channel> = stateMutex.withLock {
        liveColumnCache[columnId]
            ?.takeIf { (_, at) -> liveCacheFresh(at) }
            ?.let { return@withLock it.first }
        sessionManager.withKickRetry { s ->
            client.liveData(s.account, columnId = columnId).also {
                liveColumnCache[columnId] = it to System.currentTimeMillis()
                // LRU acotado: fuera las categorías menos recientes si pasa el límite.
                while (liveColumnCache.size > LIVE_COLUMN_CACHE_MAX) {
                    liveColumnCache.remove(liveColumnCache.keys.first())
                }
            }
        }
    }

    /** Filas por columnCode arbitrario, con paginación (diagnóstico de categorías). */
    public suspend fun nextColumnsPorCodigo(code: String, pageNum: Int = 1, pageSize: Int = 30) =
        sessionManager.withKickRetry { s -> client.nextColumns(s.account, code, pageNum, pageSize) }

    /** Filas del home VOD (cacheadas en memoria, con recuperación de kick). */
    suspend fun homeRows(): NextColumnsData = stateMutex.withLock {
        homeCache.get(CACHE_KEY) ?: sessionManager.withKickRetry { s ->
            client.nextColumns(s.account).let { CatalogGrouping.normalizeHome(it) }
        }.also { homeCache.put(CACHE_KEY, it) }
    }

    /** Filtra el pool del home por tipo de programa (movie / teleplay). */
    suspend fun assetsByProgramType(vararg types: String): List<VodAsset> {
        val rows = homeRows()
        return rows.recommendList
            .asSequence()
            .flatMap { it.assetList.asSequence() }
            .filter { asset -> types.any { t -> asset.programType.equals(t, ignoreCase = true) } }
            .distinctBy { it.contentId }
            .toList()
    }

    /** Todos los títulos del home, sin duplicados (base del catálogo free). */
    suspend fun homeAssets(): List<VodAsset> = homeRows().recommendList
        .asSequence()
        .flatMap { it.assetList.asSequence() }
        .distinctBy { it.contentId }
        .toList()

    /**
     * Catálogo ampliado: mezcla home + varias páginas de recomendaciones para que
     * Películas/Series/Kids/Anime tengan más contenido y variedad.
     */
    suspend fun catalogAssets(): List<VodAsset> {
        catalogCache.get(CACHE_KEY)?.let { return it }
        val merged = linkedMapOf<String, VodAsset>()
        homeAssets().forEach { merged[it.contentId] = it }
        for (page in 1..4) {
            val data = runCatching {
                sessionManager.withKickRetry { s -> client.nextColumns(s.account, pageNum = page, pageSize = 30) }
            }.getOrNull() ?: continue
            data.recommendList.asSequence().flatMap { it.assetList.asSequence() }.forEach { merged[it.contentId] = it }
            if ((data.recommendList.size) < 1) break
        }
        return merged.values.toList().also { catalogCache.put(CACHE_KEY, it) }
    }

    /**
     * Temporadas hermanas de una serie (el portal las devuelve como assets sueltos).
     *
     * Se busca por el título visible **y por el alias**: el portal reparte la misma
     * serie entre dos nombres (`Un Show Más` T1/T2 y `Historias corrientes` T3–T8),
     * unidos por el alias (`Regular Show S1` / `Regular Show Season3`). Buscar solo el
     * título deja la mitad de las temporadas fuera.
     */
    /** Copia fresca de las temporadas de una serie, si existe (sin petición al portal). */
    public fun seasonsForCachedPeek(asset: VodAsset): List<SeasonEntry>? = synchronized(seasonsCache) {
        if (!asset.isSeries) return@synchronized null
        seasonsCache[SeriesGrouping.baseName(asset.name)]
            ?.takeIf { (_, at) -> cacheFresh(at, SEASONS_TTL_MS) }
            ?.first
    }

    suspend fun seasonsFor(asset: VodAsset): List<SeasonEntry> {
        if (!asset.isSeries) return emptyList()
        seasonsForCachedPeek(asset)?.let { return it }
        val terminosBuscados = LinkedHashSet<String>()
        val candidatos = ArrayList<VodAsset>()
        suspend fun buscar(termino: String) {
            val encontrados = runCatching {
                search(termino, pageSize = 50).searchItemList
                    .flatMap { it.itemList }
                    .map { it.toVodAsset() }
                    .filter { it.isSeries }
            }.getOrDefault(emptyList())
            candidatos += encontrados
        }

        // El título visible y el alias pueden no bastar: si la ficha llega sin alias
        // (p. ej. desde el «Continuar viendo» antiguo), el primer resultado trae el
        // título original de la serie y con él se buscan las temporadas que el portal
        // publica solo con ese nombre. Las rondas siguientes usan los alias descubiertos
        // y se cortan al agotar términos nuevos o el tope.
        var pendientes = SeriesGrouping.pendingSearchTerms(
            asset = asset,
            maxTerms = SeriesGrouping.MAX_SEARCH_TERMS,
        )
        terminosBuscados += pendientes
        pendientes.forEach { buscar(it) }
        var ronda = 0
        while (ronda < 2 && terminosBuscados.size < SeriesGrouping.MAX_SEARCH_TERMS) {
            val nuevos = SeriesGrouping.pendingSearchTerms(
                asset = asset,
                found = candidatos,
                searched = terminosBuscados,
                maxTerms = SeriesGrouping.MAX_SEARCH_TERMS - terminosBuscados.size,
            )
            if (nuevos.isEmpty()) break
            terminosBuscados += nuevos
            nuevos.forEach { buscar(it) }
            ronda++
        }
        val resultado = SeriesGrouping.seasonsOf(candidatos.distinctBy { it.contentId }, asset)
        synchronized(seasonsCache) {
            lruPut(seasonsCache, SeriesGrouping.baseName(asset.name), resultado to System.currentTimeMillis(), 16)
        }
        return resultado
    }

    /**
     * TODOS los episodios de la serie en orden plano de temporada (para «anterior»/
     * «siguiente» del reproductor). Cada temporada se fusiona con sus copias igual
     * que en la ficha. Lento a propósito perezoso: solo se llama cuando el usuario
     * pide saltar de episodio dentro del reproductor, y quien llama lo cachea.
     */
    suspend fun episodiosSerie(asset: VodAsset): List<EpisodioSerie> {
        val temporadas = seasonsFor(asset)
        if (temporadas.isEmpty()) return emptyList()
        val porTemporada = coroutineScope {
            temporadas.sortedBy { it.number }.map { entrada ->
                async {
                    val full = runCatching { itemData(entrada.asset.contentId, "0") }.getOrNull()
                        ?: return@async emptyList()
                    episodiosDeTemporada(full, entrada.variantes)
                        .map { EpisodioSerie(entrada.number, it.season, it.episode) }
                }
            }.awaitAll()
        }
        return porTemporada.flatten()
    }

/**
 * Episodios de una temporada **fusionando todas sus copias**.
 *
 * El portal publica la misma temporada dos veces: la original (más idiomas y las dos
 * pistas en español) y la doblada (más episodios). La ficha muestra una sola lista: un
 * episodio por número, tomado de la copia con mejor audio, y conserva los números que
 * solo publica una de ellas. [principal] ya está cargada por la ficha.
 */
suspend fun episodiosDeTemporada(
    principal: AssetData,
    copias: List<VodAsset>,
): List<SeasonEpisode> {
    val otras = copias.distinctBy { it.contentId }
        .filter { it.contentId != principal.contentId }
    val detalles = coroutineScope {
        otras.map { copia ->
            async {
                copia to runCatching { itemData(copia.contentId, "0") }.getOrNull()
            }
        }.awaitAll()
    }
    val todas = buildList {
        add(SeasonCopy(principal.toVodAsset(), principal.audioInfo, principal.simpleProgramList))
        detalles.forEach { (asset, detalle) ->
            detalle?.let { add(SeasonCopy(asset, it.audioInfo, it.simpleProgramList)) }
        }
    }
    return SeasonMerge.merge(todas)
}


    /** Copia fresca de la ficha, si existe (sin petición al portal). */
    public fun itemDataCachedPeek(contentId: String, type: String): AssetData? =
        synchronized(detailCache) {
            detailCache["$contentId|$type"]
                ?.takeIf { (_, at) -> cacheFresh(at, DETAIL_TTL_MS) }
                ?.first
        }

    suspend fun itemData(contentId: String, type: String): AssetData {
        itemDataCachedPeek(contentId, type)?.let { return it }
        val value = sessionManager.withKickRetry { s -> client.itemData(s.account, contentId, type) }
        synchronized(detailCache) {
            lruPut(detailCache, "$contentId|$type", value to System.currentTimeMillis(), 48)
        }
        return value
    }

    /** Ticket de reproducción resuelto en el core (columna VOD vigente incluida). */
    suspend fun playTicket(asset: VodAsset, episode: EpisodeInfo? = null): PlayTicket =
        sessionManager.withKickRetry { s -> client.playTicket(s.account, asset, episode) }

    suspend fun startPlayVod(
        contentId: String,
        type: String,
        columnId: Long = 0,
        seriesContentId: String = "",
        episodeNumbers: List<Int> = emptyList(),
    ): PlayTicket = sessionManager.withKickRetry { s ->
        client.startPlayVod(
            session = s.account,
            contentId = contentId,
            type = type,
            columnId = columnId,
            seriesContentId = seriesContentId,
            episodeNumbers = episodeNumbers,
        )
    }

    /** Copia fresca de una búsqueda, si existe (sin petición al portal). */
    public fun searchCachedPeek(value: String, pageNum: Int, pageSize: Int): SearchData? =
        synchronized(searchCache) {
            searchCache["$value|$pageNum|$pageSize"]
                ?.takeIf { (_, at) -> cacheFresh(at, SEARCH_TTL_MS) }
                ?.first
        }

    suspend fun search(value: String, pageNum: Int = 1, pageSize: Int = 20): SearchData {
        searchCachedPeek(value, pageNum, pageSize)?.let { return it }
        val value2 = sessionManager.withKickRetry { s -> client.searchByName(s.account, value, pageNum, pageSize) }
        synchronized(searchCache) {
            lruPut(searchCache, "$value|$pageNum|$pageSize", value2 to System.currentTimeMillis(), 32)
        }
        return value2
    }

    /**
     * Búsqueda unificada para las tres apps: pagina, agrupa series y rellena con TMDB
     * las primeras tarjetas. Las pantallas solo pintan el resultado de esta función.
     */
    public suspend fun searchPage(
        query: String,
        pageSize: Int = 50,
        maxPages: Int = 2,
        enrichTmdb: Boolean = true,
    ): com.xuperclean.core.presentation.SearchPage {
        val limpio = query.trim()
        if (limpio.isEmpty()) return com.xuperclean.core.presentation.SearchPage(query = limpio)
        val vistos = LinkedHashMap<String, VodAsset>()
        var total = 0
        var pagina = 1
        var hasMore = false
        while (pagina <= maxPages) {
            val data = search(limpio, pageNum = pagina, pageSize = pageSize)
            val items = data.searchItemList.flatMap { it.itemList }.map { it.toVodAsset() }
            items.forEach { vistos.putIfAbsent(it.contentId, it) }
            if (data.totalSize > total) total = data.totalSize
            val full = items.size >= pageSize
            val quedanPorTotal = data.totalSize > vistos.size
            hasMore = quedanPorTotal || (full && data.totalSize <= 0)
            if (!full || (data.totalSize in 1..vistos.size)) break
            pagina++
        }
        val agrupados = SeriesGrouping.searchResults(vistos.values.toList())
        val tmdbDisponible = enrichTmdb && tmdbEnricher() != null
        val resultados = if (tmdbDisponible) {
            coroutineScope {
                agrupados.mapIndexed { indice, resultado ->
                    async {
                        if (indice >= MAX_TMDB_SEARCH_FILL) {
                            resultado
                        } else {
                            val info = runCatching { enrichTitulo(resultado.asset) }.getOrNull()
                            if (info != null) {
                                com.xuperclean.core.presentation.enrichSearchResult(resultado, info)
                            } else {
                                resultado
                            }
                        }
                    }
                }.awaitAll()
            }
        } else {
            agrupados
        }
        val tmdbAplicado = tmdbDisponible && resultados.zip(agrupados).any { (nuevo, base) -> nuevo !== base }
        return com.xuperclean.core.presentation.SearchPage(
            query = limpio,
            results = resultados,
            page = 1,
            total = maxOf(total, vistos.size),
            hasMore = hasMore,
            tmdbFallback = tmdbAplicado,
        )
    }

    suspend fun related(contentId: String): SearchData = synchronized(searchCache) {
        searchCache["rel|$contentId"]?.takeIf { (_, at) -> cacheFresh(at, SEARCH_TTL_MS) }?.first
        } ?: sessionManager.withKickRetry { s ->
            client.searchByContent(s.account, contentId).also {
                synchronized(searchCache) {
                    lruPut(searchCache, "rel|$contentId", it to System.currentTimeMillis(), 32)
                }
            }
        }

    // ---------------------------------------------------------------- streams

    /** Acceso al balanceador para diagnóstico de CDNs (no usar desde la UI). */
    public suspend fun slbInfo(): SlbInfo = slb()

    /** Contenido de una columna (árbol de categorías); diagnóstico. */
    public suspend fun columnTree(columnId: Long) =
        sessionManager.withKickRetry { s -> client.columnContents(s.account, columnId) }

    private suspend fun slb(): SlbInfo = stateMutex.withLock {
        slbCache.get(CACHE_KEY) ?: sessionManager.withKickRetry { s ->
            client.slbInfo(s.account).also { slbCache.put(CACHE_KEY, it) }
        }
    }

    /** Una fuente de directo ya resuelta: CDN, URL de playlist, auth y licencia. */
    private data class LiveCandidate(
        val cdnHost: String,
        val playlistUrl: String,
        val authBase: String,
        val license: String,
    )

    /** Resuelve el SLB del canal y arma sus CDN candidatos (cada uno con su authBase). */
    private suspend fun liveCandidates(channel: Channel): Pair<String, List<LiveCandidate>>? {
        val addr = StreamBuilder.pickLiveAddress(channel) ?: return null
        val license = addr.license?.takeIf { it.isNotBlank() } ?: return null
        val tag = addr.tag ?: "free"
        val slbCanal = runCatching {
            sessionManager.withKickRetry { s ->
                client.slbInfo(s.account, liveCodes = listOf(channel.channelCode))
            }
        }.getOrNull() ?: slb()
        val candidatos = StreamBuilder.liveCdnCandidates(slbCanal.cdnList, tag).mapNotNull { cdn ->
            // Cada CDN con SU authBase: primero la entrada cfl del tag pedido, luego la del tag
            // y por último la primera cfl o la primera que haya.
            val auth = cdn.urlList.firstOrNull { it.tag == tag && StreamBuilder.isCflAuth(it.url) }?.url
                ?: cdn.urlList.firstOrNull { it.tag == tag }?.url
                ?: cdn.urlList.firstOrNull { StreamBuilder.isCflAuth(it.url) }?.url
                ?: cdn.urlList.firstOrNull()?.url
                ?: return@mapNotNull null
            LiveCandidate(
                cdnHost = StreamBuilder.liveM3u8Url(cdn, addr.playCode),
                playlistUrl = StreamBuilder.liveM3u8Url(cdn, addr.playCode),
                authBase = auth,
                license = license,
            )
        }.distinctBy { it.cdnHost }
        return (channel.alias ?: channel.name) to candidatos
    }

    /**
     * Streams de un canal en vivo, el primero es el preferido (fallback de CDN).
     *
     * El SLB se pide al abrir con el código del canal (`liveCodeList=[channelCode]`): el
     * portal publica los hosts de ESA señal y la `main_addr` rota; reutilizar el SLB de
     * sesión viejo deja hosts caducados que responden 403. Si la consulta por canal falla,
     * se cae al SLB cacheado de sesión.
     */
    suspend fun liveStreams(channel: Channel): List<LiveStream> {
        val (titulo, candidatos) = liveCandidates(channel) ?: return emptyList()
        val momento = System.currentTimeMillis()
        return candidatos.map { candidato ->
            LiveStream(
                title = titulo,
                url = candidato.playlistUrl,
                headers = StreamBuilder.liveHeaders(
                    candidato.authBase,
                    candidato.license,
                    startMomentMs = momento,
                ),
                isLive = true,
            )
        }
    }

    /** Proxy HLS local (opcional): firma cada segmento y reintenta 404. No cambia `liveStreams`. */
    private val liveHlsProxy: com.xuperclean.core.LiveHlsProxy by lazy { com.xuperclean.core.LiveHlsProxy() }

    /**
     * Variante del directo servida por el proxy local: una sola URL para el reproductor
     * (`http://127.0.0.1:.../live.m3u8`) que refresca la firma de cada segmento.
     */
    suspend fun liveProxyStream(channel: Channel): LiveStream? {
        val (titulo, candidatos) = liveCandidates(channel) ?: return null
        if (candidatos.isEmpty()) return null
        val url = runCatching {
            liveHlsProxy.urlFor(
                candidatos.map {
                    com.xuperclean.core.LiveCdnSource(
                        playlistUrl = it.playlistUrl,
                        authBase = it.authBase,
                        license = it.license,
                    )
                },
            ) {
                // Renovación real si el CDN insiste en 403/409 tras re-firmar.
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        liveCandidates(channel)?.second?.map {
                            com.xuperclean.core.LiveCdnSource(
                                playlistUrl = it.playlistUrl,
                                authBase = it.authBase,
                                license = it.license,
                            )
                        }
                    }
                }.getOrNull()
            }
        }.getOrNull() ?: return null
        return LiveStream(title = titulo, url = url, headers = emptyMap(), isLive = true)
    }

    suspend fun liveStream(channel: Channel): LiveStream? = liveStreams(channel).firstOrNull()

    /** Stream progresivo VOD para una variante. */
    suspend fun vodStream(variant: MovieVariant, title: String): VodStream? {
        val cdn = StreamBuilder.pickVodCdn(slb().cdnList) ?: return null
        return vodStream(variant, cdn, title)
    }

    private fun vodStream(
        variant: MovieVariant,
        cdn: com.xuperclean.core.model.CdnEntry,
        title: String,
    ): VodStream {
        val license = StreamBuilder.pickLicense(variant) ?: ""
        val url = StreamBuilder.vodMediaTsUrl(cdn, variant.contentId, transId(), "")
        val headers = buildMap {
            put("User-Agent", "Ranger/4.9.4-17294ac0")
            put("App", "com.android.msandroid")
            put("App-Version", "49902")
            if (license.isNotEmpty()) put("Content-License", license)
        }
        return VodStream(title = title, url = url, headers = headers, variant = variant, label = etiqueta(variant))
    }

    /** Fuentes VOD (variantes × CDN) con la primera que responde delante. */
    suspend fun vodStreams(ticket: PlayTicket, title: String): List<VodStream> {
        val cdns = StreamBuilder.vodCdnCandidates(slb().cdnList)
        if (cdns.isEmpty()) return emptyList()
        val variantes = ticket.episodeList.flatMap { it.variants }.distinctBy { it.contentId }
        val opciones = variantes.flatMap { v -> cdns.map { cdn -> vodStream(v, cdn, title) } }
        // Sondeo en paralelo con presupuesto total: antes era secuencial (hasta 5 s por
        // fuente muerta) y en gama baja el arranque del VOD podía tardar decenas de segundos.
        val primero = coroutineScope {
            val sondeos = opciones.map { opcion -> async(Dispatchers.IO) { sano(opcion) } }
            var encontrado = -1
            for ((indice, sondeo) in sondeos.withIndex()) {
                if (kotlinx.coroutines.withTimeoutOrNull(2_500) { sondeo.await() } == true) {
                    encontrado = indice
                    break
                }
            }
            sondeos.forEach { it.cancel() }
            encontrado
        }
        val ordenadas = StreamBuilder.h264FirstFallbacks(opciones) { it.variant.encodeFormat }
        return if (primero <= 0) ordenadas else ordenadas.drop(primero) + ordenadas.take(primero)
    }

    /** Pistas de subtítulo del ticket (todos los episodios, sin duplicados). */
    fun subtitles(ticket: PlayTicket): List<SubtitleTrack> =
        SubtitleTracks.from(ticket.episodeList.flatMap { it.subtitleList })

    /** Idiomas de audio del ticket: pistas dentro del mismo stream, no fuentes distintas. */
    fun audio(ticket: PlayTicket): List<com.xuperclean.core.AudioTrack> =
        com.xuperclean.core.AudioTracks.fromVariants(ticket.episodeList.flatMap { it.variants })

    /** Etiqueta humana de la variante: calidad · codec · audio. */
    private fun etiqueta(variant: MovieVariant): String =
        listOfNotNull(
            variant.quality,
            variant.encodeFormat?.uppercase(),
            variant.audioInfo,
        ).joinToString(" · ").ifEmpty { "Fuente" }

    private suspend fun sano(stream: VodStream): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val cliente = probeClient.newBuilder()
                .callTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val req = okhttp3.Request.Builder()
                .url(stream.url)
                .header("Range", "bytes=0-32767")
                .apply { stream.headers.forEach { (k, v) -> header(k, v) } }
                .build()
            runCatching {
                cliente.newCall(req).execute().use { r ->
                    val bytes = r.body?.bytes() ?: ByteArray(0)
                    r.isSuccessful && (bytes.size > 1000) &&
                        bytes.firstOrNull()?.toInt()?.and(0xFF) == 0x47
                }
            }.getOrDefault(false)
        }

    private companion object {
        /** TTL de las cachés del árbol LIVE: 10 min (las IP del portal rotan). */
        const val LIVE_CACHE_TTL_MS = 600_000L
        /** TTL del SLB de sesión: 5 min, como el cliente original. */
        const val SLB_CACHE_TTL_MS = 300_000L
        const val CACHE_KEY = "single"
        /** Máximo de categorías LIVE cacheadas (LRU por acceso). */
        const val LIVE_COLUMN_CACHE_MAX = 24
        /** Tarjetas de búsqueda que se rellenan con TMDB (el resto ya pinta del portal). */
        const val MAX_TMDB_SEARCH_FILL = 24
    }

    private fun transId(): String {
        val allowed = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        fun part() = buildString(12) { repeat(12) { append(allowed[Random.nextInt(allowed.length)]) } }
        return "${part()}_${part()}"
    }
}

/** Stream listo para el player. */
data class LiveStream(
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    val isLive: Boolean,
)

data class VodStream(
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    val variant: MovieVariant,
    val label: String = ""
)
