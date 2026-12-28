package com.xuperclean.desktop.data

import com.xuperclean.core.AudioTrack
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SubtitleTrack
import com.xuperclean.core.data.PortalStore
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
import com.xuperclean.desktop.net.NetProvider

/** Tipos del core bajo el paquete histÃ³rico de la app (los imports no cambian). */
typealias VodStream = com.xuperclean.core.data.VodStream
typealias LiveStream = com.xuperclean.core.data.LiveStream

/** Adaptador del almacÃ©n de la app al puerto del repositorio comÃºn. */
private object DesktopPortalStore : PortalStore {
    override fun portalProfile(): String? = DesktopWatchStore.portalProfile()
    override fun savePortalProfile(json: String) = DesktopWatchStore.savePortalProfile(json)
    override fun identity(): String? = DesktopWatchStore.identity()
    override fun saveIdentity(json: String) = DesktopWatchStore.saveIdentity(json)
    override fun tmdbCache(): String? = DesktopWatchStore.tmdbCache()
    override fun saveTmdbCache(json: String) = DesktopWatchStore.saveTmdbCache(json)
}

/**
 * Credenciales TMDB embebidas en el build: las genera `generarTmdbRecursos`
 * (desktop/build.gradle.kts) desde `tmdb.properties` de la raÃ­z (gitignoreado)
 * o los `-PtmdbApiKey/-PtmdbAccessToken` del workflow de release. Viajan dentro
 * del app-image/MSI: la app funciona sin configurar nada.
 */
internal fun leerTmdbDelBuild(entrada: java.io.InputStream?): Triple<String, String, String> =
    runCatching {
        entrada?.use { stream ->
            val props = java.util.Properties().apply { load(stream) }
            Triple(
                props.getProperty("tmdb.apiKey").orEmpty(),
                props.getProperty("tmdb.accessToken").orEmpty(),
                props.getProperty("tmdb.language").orEmpty().ifBlank { "es-MX" },
            )
        } ?: Triple("", "", "es-MX")
    }.getOrDefault(Triple("", "", "es-MX"))

private val tmdbDelBuild: Triple<String, String, String> by lazy {
    leerTmdbDelBuild(object {}.javaClass.classLoader?.getResourceAsStream("tmdb_credentials.properties"))
}

/**
 * Repositorio de la app: delega en el repositorio Ãºnico del core con el motor HTTP,
 * el cliente de sondeos y el almacÃ©n de escritorio. Una sola sesiÃ³n compartida por pantallas.
 */
object XuperRepository {

    private val impl = com.xuperclean.core.data.XuperRepository(
        httpEngine = NetProvider.httpEngine,
        probeClient = NetProvider.okHttpClient,
        store = DesktopPortalStore,
        tmdbApiKeyBuild = tmdbDelBuild.first,
        tmdbAccessTokenBuild = tmdbDelBuild.second,
        tmdbLanguageBuild = tmdbDelBuild.third,
        tmdbCacheFile = java.io.File(
            java.io.File(System.getProperty("user.home"), ".xuper"),
            "tmdb-cache.json",
        ),
    ).apply {
        // La config (perfil remoto) puede sobrescribir las del build al cargarse; el
        // enricher lazily se reconstruye cuando eso ocurra.
    }

    suspend fun session(): ActiveData = impl.session()

    suspend fun liveChannels(): List<Channel> = impl.liveChannels()

    suspend fun liveCategories(): List<ColumnInfo> = impl.liveCategories()

    suspend fun liveChannelsPorColumna(columnId: Long): List<Channel> =
        impl.liveChannelsPorColumna(columnId)

    suspend fun nextColumnsPorCodigo(code: String, pageNum: Int = 1, pageSize: Int = 30) =
        impl.nextColumnsPorCodigo(code, pageNum, pageSize)

    suspend fun homeRows(): NextColumnsData = impl.homeRows()

    suspend fun assetsByProgramType(vararg types: String): List<VodAsset> =
        impl.assetsByProgramType(*types)

    suspend fun homeAssets(): List<VodAsset> = impl.homeAssets()
    suspend fun catalogAssets(): List<VodAsset> = impl.catalogAssets()

    suspend fun seasonsFor(asset: VodAsset): List<SeasonEntry> = impl.seasonsFor(asset)

    /** Copia fresca de las temporadas si existe (sin peticiÃ³n al portal). */
    fun seasonsForCachedPeek(asset: VodAsset) = impl.seasonsForCachedPeek(asset)

    /** Ãndice plano de TODA la serie (para anterior/siguiente del reproductor). */
    suspend fun episodiosSerie(
        asset: VodAsset,
    ): List<com.xuperclean.core.EpisodioSerie> = impl.episodiosSerie(asset)

    suspend fun episodiosDeTemporada(
        principal: AssetData,
        copias: List<VodAsset>,
    ): List<SeasonEpisode> = impl.episodiosDeTemporada(principal, copias)

    suspend fun itemData(contentId: String, type: String) = impl.itemData(contentId, type)

    /** Copia fresca de la ficha si existe (sin peticiÃ³n al portal). */
    fun itemDataCachedPeek(contentId: String, type: String) = impl.itemDataCachedPeek(contentId, type)

    /** Enriquecimiento TMDB: tÃ­tulo/sinopsis en espaÃ±ol, episodios con captura (best-effort). */
    suspend fun enrich(asset: VodAsset) = impl.enrich(asset)

    /** Copia fresca del enriquecimiento TMDB, sin peticiÃ³n. */
    fun enrichCachedPeek(asset: VodAsset) = impl.enrichCachedPeek(asset)

    /** Estado visible de TMDB: activo o «TMDB desactivado». */
    fun tmdbStatus(): com.xuperclean.core.tmdb.TmdbStatus = impl.tmdbStatus()

    suspend fun playTicket(asset: VodAsset, episode: EpisodeInfo? = null): PlayTicket =
        impl.playTicket(asset, episode)

    suspend fun startPlayVod(
        contentId: String,
        type: String,
        columnId: Long = 0,
        seriesContentId: String = "",
        episodeNumbers: List<Int> = emptyList(),
    ): PlayTicket = impl.startPlayVod(contentId, type, columnId, seriesContentId, episodeNumbers)

    suspend fun search(value: String, pageNum: Int = 1, pageSize: Int = 20): SearchData =
        impl.search(value, pageNum, pageSize)

    /** Búsqueda unificada: paginación, agrupación de series y relleno TMDB. */
    suspend fun searchPage(
        query: String,
        pageSize: Int = 50,
        enrichTmdb: Boolean = true,
    ): com.xuperclean.core.presentation.SearchPage =
        impl.searchPage(query, pageSize = pageSize, enrichTmdb = enrichTmdb)

    suspend fun related(contentId: String): SearchData = impl.related(contentId)

    suspend fun slbInfo(): SlbInfo = impl.slbInfo()

    suspend fun columnTree(columnId: Long) = impl.columnTree(columnId)

    suspend fun liveStreams(channel: Channel): List<LiveStream> = impl.liveStreams(channel)

    suspend fun liveStream(channel: Channel): LiveStream? = impl.liveStream(channel)

    suspend fun vodStream(variant: MovieVariant, title: String): VodStream? =
        impl.vodStream(variant, title)

    suspend fun vodStreams(ticket: PlayTicket, title: String): List<VodStream> =
        impl.vodStreams(ticket, title)

    fun subtitles(ticket: PlayTicket): List<SubtitleTrack> = impl.subtitles(ticket)

    fun audio(ticket: PlayTicket): List<AudioTrack> = impl.audio(ticket)
}
