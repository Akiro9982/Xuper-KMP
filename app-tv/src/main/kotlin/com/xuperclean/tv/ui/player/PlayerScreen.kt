package com.xuperclean.tv.ui.player

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface as TvSurface
import com.xuperclean.core.SubtitleTrack
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.history.EpisodeIdentity
import com.xuperclean.core.history.HistoryPlayback
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.tv.data.VodStream
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.tv.net.NetProvider
import com.xuperclean.tv.ui.common.LoadingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Qué reproducir: la resolución del stream es diferida al abrir el player (los tickets
 * de sesión caducan; se pide el stream fresco en ese momento).
 */
sealed interface PlayerPayload {
    val title: String

    data class Live(val channel: com.xuperclean.core.model.Channel) : PlayerPayload {
        override val title: String get() = channel.alias ?: channel.name
    }

    data class Vod(val asset: VodAsset) : PlayerPayload {
        override val title: String get() = asset.name
    }

    data class Episode(
        val asset: VodAsset,
        val episode: EpisodeInfo,
        /** Nombre visible de la serie; el episodio puede venir de una copia con otro título. */
        val tituloSerie: String? = null,
        /** Temporada según la ficha; el asset de la copia no siempre la lleva en el nombre. */
        val temporada: Int? = null,
        /** Título original de la serie: una sola tarjeta en «Continuar viendo». */
        val serieKey: String? = null,
        /** El siguiente episodio ofrecido al terminar empieza siempre en 0:00. */
        val startFromZero: Boolean = false,
    ) : PlayerPayload {
        override val title: String
            get() = buildString {
                append(tituloSerie ?: com.xuperclean.core.SeriesGrouping.searchTitle(asset.name))
                append(" · T")
                append(
                    temporada
                        ?: com.xuperclean.core.SeriesGrouping.seasonNumber(asset.name),
                )
                episode.seriesNumber?.takeIf { it > 0 }?.let { append(" · E").append(it) }
            }
    }
}

/**
 * Reproductor a pantalla completa (Media3/ExoPlayer).
 *
 * Gama baja: SurfaceView directo (PlayerView), overlay solo al interactuar (se oculta a
 * los 3,5 s), un solo reproductor por pantalla, liberación garantizada al salir.
 *
 * D-pad: centro = play/pausa · izquierda/derecha = ±10 s (solo VOD) · atrás = salir.
 */
@OptIn(
    androidx.tv.material3.ExperimentalTvMaterial3Api::class,
    androidx.media3.common.util.UnstableApi::class,
)
@Composable
fun PlayerScreen(
    payload: PlayerPayload,
    onClose: () -> Unit,
    /** Reproduce otro capítulo de la misma serie (anterior/siguiente del overlay). */
    onCambiarEpisodio: (PlayerPayload.Episode) -> Unit,
) {
    val context = LocalContext.current
    var resolviendo by remember(payload) { mutableStateOf(true) }
    var intentoResolucion by remember(payload) { mutableIntStateOf(0) }
    var errorMsg by remember(payload) { mutableStateOf<String?>(null) }
    var streamUrl by remember(payload) { mutableStateOf<String?>(null) }
    var isLive by remember(payload) { mutableStateOf(false) }
    // Cabeceras de sesión por fuente. El data source las copia al crearse, así que la
    // fábrica las lee en cada createDataSource(): cambiar de fuente no recrea el
    // reproductor (no se pierde la posición) y las cabeceras siguen siendo válidas.
    val cabeceras = remember(payload) { java.util.HashMap<String, String>() }
    val fuenteDeDatos = remember(payload) {
        object : androidx.media3.datasource.DataSource.Factory {
            override fun createDataSource(): androidx.media3.datasource.DataSource =
                OkHttpDataSource.Factory(NetProvider.okHttpClient)
                    .setDefaultRequestProperties(cabeceras)
                    .createDataSource()
        }
    }

    var alternativas by remember(payload) {
        mutableStateOf<List<Pair<String, Map<String, String>>>>(emptyList())
    }
    var fuentes by remember(payload) { mutableStateOf<List<VodStream>>(emptyList()) }
    var fuenteActual by remember(payload) { mutableIntStateOf(0) }
    var audios by remember(payload) {
        mutableStateOf<List<com.xuperclean.core.AudioTrack>>(emptyList())
    }
    var idiomaAudio by remember(payload) {
        mutableStateOf(com.xuperclean.tv.data.WatchStore.audioLanguage)
    }
    // Pistas de audio reales del contenedor. El portal solo publica códigos ISO por
    // pista (`audioInfo`), así que la lista buena sale del propio stream al abrirlo.
    var pistasAudio by remember(payload) { mutableStateOf<List<PistaAudio>>(emptyList()) }
    // Códigos ISO en el MISMO orden que las pistas del contenedor (sin deduplicar).
    var codigosAudio by remember(payload) { mutableStateOf<List<String>>(emptyList()) }
    // Pista elegida a mano (-1 = automática). Se recuerda por título: cuando el
    // contenedor trae dos pistas `spa` no hay etiqueta que distinga latino de castellano.
    var audioElegido by remember(payload) { mutableIntStateOf(-1) }
    val idContenido = remember(payload) {
        when (val k = payload) {
            is PlayerPayload.Vod -> k.asset.contentId
            is PlayerPayload.Episode -> k.asset.contentId
            is PlayerPayload.Live -> ""
        }
    }
    var subtitulos by remember(payload) { mutableStateOf<List<SubtitleTrack>>(emptyList()) }
    var pistaSub by remember(payload) { mutableStateOf<String?>(null) }
    var escalaSub by remember(payload) { mutableFloatStateOf(com.xuperclean.tv.data.WatchStore.subtitleScale) }
    var verAjustes by remember { mutableStateOf(false) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var reanudarEn by remember(payload) { mutableLongStateOf(0L) }
    var posicionActual by remember { mutableLongStateOf(0L) }
    var ultimaPosicionValida by remember { mutableLongStateOf(0L) }
    var duracionActual by remember { mutableLongStateOf(0L) }
    var episodioActual by remember(payload) {
        mutableStateOf<com.xuperclean.core.model.EpisodeInfo?>(null)
    }
    var ultimoGuardado by remember(payload) { mutableLongStateOf(0L) }
    var finGestionado by remember(payload) { mutableStateOf(false) }
    var siguientePendiente by remember(payload) { mutableStateOf<PlayerPayload.Episode?>(null) }
    var cuentaAtras by remember(payload) { mutableIntStateOf(0) }
    var focoFin by remember(payload) { mutableIntStateOf(0) }

    // Saltar de episodio dentro del reproductor (#feedback): índice plano de TODA la
    // serie, construido de forma perezosa la primera vez que se pulsa anterior/siguiente
    // y cacheado por serie (sobrevive a cada cambio de payload dentro de esta sesión).
    val claveSerie = remember(payload) {
        when (val k = payload) {
            is PlayerPayload.Episode -> k.serieKey ?: k.asset.alias
            is PlayerPayload.Vod -> k.asset.alias.takeIf { k.asset.isSeries }
            is PlayerPayload.Live -> null
        }
    }
    val esEpisodio = payload is PlayerPayload.Episode ||
        (payload is PlayerPayload.Vod && payload.asset.isSeries)
    var indiceSerie by remember(claveSerie) {
        mutableStateOf<List<com.xuperclean.core.EpisodioSerie>?>(null)
    }
    var saltando by remember { mutableStateOf(false) }
    val alcanceEpisodios = rememberCoroutineScope()

    suspend fun resolverCapitulo(delta: Int, desdeCero: Boolean): PlayerPayload.Episode? {
        if (!esEpisodio) return null
        val capituloActual = payload as? PlayerPayload.Episode
        val ep = episodioActual ?: capituloActual?.episode
        val base = when (val k = payload) {
            is PlayerPayload.Episode -> k.asset
            is PlayerPayload.Vod -> k.asset
            is PlayerPayload.Live -> null
        } ?: return null
        val lista = indiceSerie
            ?: XuperRepository.episodiosSerie(base).also { indiceSerie = it }
        val temporadaRef = capituloActual?.temporada
            ?: com.xuperclean.core.SeriesGrouping.seasonNumber(base.name)
        val idx = com.xuperclean.core.indiceEpisodio(
            lista, ep?.contentId, temporadaRef, ep?.seriesNumber,
        )
        if (idx < 0) return null
        val destino = lista.getOrNull(idx + delta) ?: return null
        return PlayerPayload.Episode(
            asset = destino.season,
            episode = destino.episode,
            tituloSerie = capituloActual?.tituloSerie ?: payload.title,
            temporada = destino.temporada,
            serieKey = capituloActual?.serieKey ?: claveSerie,
            startFromZero = desdeCero,
        )
    }

    fun saltarEpisodio(delta: Int) {
        if (!esEpisodio || saltando) return
        saltando = true
        alcanceEpisodios.launch {
            try {
                resolverCapitulo(delta, desdeCero = false)?.let(onCambiarEpisodio)
            } finally {
                saltando = false
            }
        }
    }

    fun identidadHistorial(asset: VodAsset, ep: EpisodeInfo?): EpisodeIdentity {
        val capitulo = payload as? PlayerPayload.Episode
        return HistoryPlayback.identity(
            isSeries = asset.isSeries,
            title = capitulo?.tituloSerie ?: asset.name,
            originalTitle = capitulo?.serieKey ?: asset.alias,
            assetId = asset.contentId,
            posterUrls = asset.posterList.mapNotNull { it.fileUrl },
            seasonNumber = if (asset.isSeries) {
                capitulo?.temporada ?: com.xuperclean.core.SeriesGrouping.seasonNumber(asset.name)
            } else {
                null
            },
            episodeNumber = ep?.seriesNumber,
            episodeId = ep?.contentId,
            episodeTitle = ep?.name,
        )
    }

    fun posicionGuardada(asset: VodAsset, ep: EpisodeInfo?): Long =
        HistoryRuntime.repositoryOrNull()?.resumePositionMs(identidadHistorial(asset, ep)) ?: 0L

    /** Guarda el avance local en el historial nuevo (solo VOD, nunca live). */
    fun guardarProgreso(posMs: Long, durMs: Long, reachedEnd: Boolean = false) {
        if (isLive) return
        if (!reachedEnd && durMs <= 0) return
        val asset = when (val k = payload) {
            is PlayerPayload.Vod -> k.asset
            is PlayerPayload.Episode -> k.asset
            is PlayerPayload.Live -> return
        } ?: return
        val ep = episodioActual ?: (payload as? PlayerPayload.Episode)?.episode
        val repo = HistoryRuntime.repositoryOrNull() ?: return
        repo.recordProgress(
            identity = identidadHistorial(asset, ep),
            positionMs = posMs.coerceAtLeast(0L),
            durationMs = durMs.coerceAtLeast(0L),
            reachedEnd = reachedEnd,
            sourceHost = streamUrl,
        )
    }

    fun cancelarSiguiente() {
        siguientePendiente = null
        cuentaAtras = 0
        focoFin = 0
    }

    fun iniciarSiguiente() {
        val siguiente = siguientePendiente ?: return
        siguientePendiente = null
        cuentaAtras = 0
        focoFin = 0
        onCambiarEpisodio(siguiente)
    }

    /** Fin de episodio: guarda como visto, resuelve el siguiente y lanza la cuenta atrás. */
    fun gestionarFin() {
        if (isLive || finGestionado) return
        finGestionado = true
        guardarProgreso(posicionActual, duracionActual, reachedEnd = true)
        if (!esEpisodio) return
        alcanceEpisodios.launch {
            val resultado = runCatching { resolverCapitulo(1, desdeCero = true) }
            if (resultado.isFailure) return@launch
            val siguiente = resultado.getOrNull()
            val asset = when (val k = payload) {
                is PlayerPayload.Episode -> k.asset
                is PlayerPayload.Vod -> k.asset
                is PlayerPayload.Live -> null
            } ?: return@launch
            val epActual = episodioActual ?: (payload as? PlayerPayload.Episode)?.episode
            val repo = HistoryRuntime.repositoryOrNull()
            if (repo != null) {
                val ident = identidadHistorial(asset, epActual)
                if (siguiente == null) {
                    repo.setUpNext(ident, null)
                } else {
                    repo.setUpNext(
                        ident,
                        HistoryPlayback.nextEpisode(
                            seasonNumber = siguiente.temporada,
                            episodeNumber = siguiente.episode.seriesNumber,
                            episodeId = siguiente.episode.contentId,
                            episodeTitle = siguiente.episode.name,
                            assetId = siguiente.asset.contentId,
                        ),
                    )
                }
            }
            if (siguiente != null) {
                siguientePendiente = siguiente
                cuentaAtras = 10
                focoFin = 0
            }
        }
    }

    /** Fija URL + cabeceras sin recrear el reproductor. */
    fun usarFuente(url: String, headers: Map<String, String>) {
        cabeceras.clear()
        cabeceras.putAll(headers)
        // Al cambiar de fuente el motor resuelve pistas nuevas y los índices de audio
        // viejos dejan de valer: se vuelven a leer del stream y se reaplica la elección.
        pistasAudio = emptyList()
        streamUrl = url
    }

    fun usarSiguiente(): Boolean {
        val siguiente = alternativas.firstOrNull() ?: return false
        alternativas = alternativas.drop(1)
        // Un fallo de CDN no debe reiniciar la película: se retoma donde iba (#1).
        if (!isLive) reanudarEn = maxOf(posicionActual, ultimaPosicionValida)
        usarFuente(siguiente.first, siguiente.second)
        fuenteActual = fuentes.indexOfFirst { it.url == siguiente.first }.coerceAtLeast(0)
        return true
    }

    fun aplicarFuente(indice: Int) {
        val fuente = fuentes.getOrNull(indice) ?: return
        reanudarEn = maxOf(posicionActual, ultimaPosicionValida)
        usarFuente(fuente.url, fuente.headers)
        fuenteActual = indice
        alternativas = fuentes.filterIndexed { i, _ -> i != indice }.map { it.url to it.headers }
    }

    // Reintento del bloque de error: otra fuente si la hay; si no, se resuelve de nuevo.
    // Lo comparten el botón visible y la tecla central del mando (ver onPreviewKeyEvent).
    fun reintentar() {
        errorMsg = null
        if (!isLive) reanudarEn = maxOf(reanudarEn, posicionActual, ultimaPosicionValida)
        if (streamUrl == null || !usarSiguiente()) {
            resolviendo = true
            intentoResolucion++
        }
    }

    // 1) resolver el stream (live: m3u8 + cabeceras; VOD: ticket + _media.ts)
    LaunchedEffect(payload, intentoResolucion) {
        try {
            when (val kind = payload) {
                is PlayerPayload.Live -> {
                    val opciones = XuperRepository.liveStreams(kind.channel)
                    val primera = opciones.firstOrNull()
                    if (primera == null) errorMsg = "Canal no disponible"
                    else {
                        usarFuente(primera.url, primera.headers)
                        alternativas = opciones.drop(1).map { it.url to it.headers }
                        isLive = true
                    }
                }
                is PlayerPayload.Vod -> {
                    // Una serie nunca se reproduce por el path de película (#2).
                    val ticket = if (kind.asset.isSeries) {
                        val full = XuperRepository.itemData(kind.asset.contentId, "0")
                        val repo = HistoryRuntime.repositoryOrNull()
                        val titulo = repo?.findTitle(identidadHistorial(kind.asset, null))
                        val enCurso = if (repo != null && titulo != null) {
                            repo.lastInProgress(titulo.id)
                        } else {
                            null
                        }
                        val siguiente = titulo?.upNext
                        fun buscarEpisodio(season: Int?, numero: Int?, id: String?): EpisodeInfo? {
                            if (!id.isNullOrBlank()) {
                                full.simpleProgramList.firstOrNull { it.contentId == id }?.let { return it }
                            }
                            if (numero != null && numero > 0) {
                                val temporadaActual =
                                    com.xuperclean.core.SeriesGrouping.seasonNumber(kind.asset.name)
                                if (season == null || temporadaActual == null || season == temporadaActual) {
                                    full.simpleProgramList.firstOrNull { it.seriesNumber == numero }
                                        ?.let { return it }
                                }
                            }
                            return null
                        }
                        val porEnCurso = enCurso?.let {
                            buscarEpisodio(it.seasonNumber, it.episodeNumber, it.episodeIds.firstOrNull())
                        }
                        val porSiguiente = if (porEnCurso == null) {
                            siguiente?.let {
                                buscarEpisodio(it.seasonNumber, it.episodeNumber, it.episodeId)
                            }
                        } else {
                            null
                        }
                        val primero = porEnCurso ?: porSiguiente
                            ?: full.simpleProgramList.firstOrNull()
                            ?: error("La serie no tiene episodios")
                        episodioActual = primero
                        val objetivo = when {
                            porEnCurso != null -> posicionGuardada(kind.asset, primero)
                            porSiguiente != null -> 0L
                            else -> posicionGuardada(kind.asset, primero)
                        }
                        reanudarEn = maxOf(reanudarEn, objetivo)
                        XuperRepository.playTicket(kind.asset, primero)
                    } else {
                        val objetivo = posicionGuardada(kind.asset, null)
                        reanudarEn = maxOf(reanudarEn, objetivo)
                        XuperRepository.playTicket(kind.asset)
                    }
                    val opciones = XuperRepository.vodStreams(ticket, payload.title)
                    val primera = opciones.firstOrNull()
                    if (primera == null) errorMsg = "Contenido no disponible"
                    else {
                        fuentes = opciones
                        audios = XuperRepository.audio(ticket)
                        codigosAudio = codigosDeAudio(primera.variant.audioInfo)
                        audioElegido = com.xuperclean.tv.data.WatchStore.audioIndex(idContenido)
                        subtitulos = XuperRepository.subtitles(ticket)
                        usarFuente(primera.url, primera.headers)
                        alternativas = opciones.drop(1).map { it.url to it.headers }
                    }
                }
                is PlayerPayload.Episode -> {
                    episodioActual = kind.episode
                    val objetivo = if (kind.startFromZero) {
                        0L
                    } else {
                        posicionGuardada(kind.asset, kind.episode)
                    }
                    reanudarEn = maxOf(reanudarEn, objetivo)
                    val ticket = XuperRepository.playTicket(kind.asset, kind.episode)
                    val opciones = XuperRepository.vodStreams(ticket, payload.title)
                    val primera = opciones.firstOrNull()
                    if (primera == null) errorMsg = "Episodio no disponible"
                    else {
                        fuentes = opciones
                        audios = XuperRepository.audio(ticket)
                        codigosAudio = codigosDeAudio(primera.variant.audioInfo)
                        audioElegido = com.xuperclean.tv.data.WatchStore.audioIndex(idContenido)
                        subtitulos = XuperRepository.subtitles(ticket)
                        usarFuente(primera.url, primera.headers)
                        alternativas = opciones.drop(1).map { it.url to it.headers }
                    }
                }
            }
        } catch (e: Exception) {
            errorMsg = textoErrorAmable(e.message)
        } finally {
            resolviendo = false
        }
    }

    // 2) el player se crea UNA vez, con la fábrica HTTP que lleva las cabeceras de sesión.
    //    Las cabeceras se conocen antes de crear el player porque el item se adjunta después.
    var pendingUrl by remember(payload) { mutableStateOf<String?>(null) }
    LaunchedEffect(streamUrl) {
        // pequeña transición: primero cabeceras, luego item
        pendingUrl = streamUrl
    }

    val player = remember(payload) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                // OkHttpDataSource: mismo pool + DNS resiliente DoH que el resto de la app
                DefaultMediaSourceFactory(fuenteDeDatos)
            )
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // Buffer acotado: los CDN del portal entregan segmentos irregulares (#1).
                    // 60 s (antes 120 s) bastan ante cortes y recortan la RAM en boxes gama baja.
                    .setBufferDurationsMs(15_000, 60_000, 2_500, 5_000)
                    .build()
            )
            .build()
            .apply {
                // Tope de resolución: un box/TV gama baja no debe decodificar 4K aunque el
                // manifiesto ofrezca variantes mayores (el panel no aprovecha más de 1080p aquí).
                trackSelectionParameters =
                    androidx.media3.common.TrackSelectionParameters.Builder()
                        .setMaxVideoSize(1920, 1080)
                        .build()
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        // Corte de CDN: pasar a la siguiente fuente antes de rendirse.
                        if (!usarSiguiente()) {
                            errorMsg = "El stream se detuvo o no está disponible."
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        // Reanudar una sola vez cuando el timeline ya está listo: en MPEG-TS
                        // progresivo un seek antes de preparar se descarta (#8).
                        if (playbackState == Player.STATE_READY && !isLive && reanudarEn > 0L) {
                            seekTo(reanudarEn)
                            reanudarEn = 0L
                        }
                        if (playbackState == Player.STATE_ENDED) {
                            posicionActual = currentPosition.coerceAtLeast(0L)
                            duracionActual = duration.coerceAtLeast(duracionActual)
                            gestionarFin()
                        }
                    }

                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                        // El contenedor ya publicó sus pistas: la lista real sustituye a
                        // los códigos del portal para que la elección sea por posición.
                        pistasAudio = pistasDeAudio(tracks, codigosAudio)
                    }
                })
            }
    }

    DisposableEffect(player) {
        onDispose {
            val pos = maxOf(player.currentPosition, posicionActual, ultimaPosicionValida)
            val dur = maxOf(player.duration, duracionActual)
            guardarProgreso(pos, dur)
            player.stop()
            player.release()
        }
    }

    LaunchedEffect(player, pendingUrl) {
        val url = pendingUrl ?: return@LaunchedEffect
        val item = MediaItem.Builder()
            .setUri(url)
            .apply {
                if (subtitulos.isNotEmpty()) {
                    setSubtitleConfigurations(
                        subtitulos.map { t ->
                            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(t.url))
                                .setMimeType(t.mimeType)
                                .setLanguage(t.language)
                                .setLabel(t.label)
                                .build()
                        },
                    )
                }
            }
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
        // La búsqueda inicial se hace una sola vez en STATE_READY (nunca antes de tiempo).
    }

    // Se reaplica al cambiar de fuente: setMediaItem vuelve a resolver las pistas.
    LaunchedEffect(player, pistaSub, pendingUrl) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, pistaSub == null)
            .setPreferredTextLanguage(pistaSub.orEmpty())
            .build()
    }

    /**
     * Audio: el contenedor no marca ninguna pista como predeterminada y a veces trae dos
     * `spa` (latino y castellano) sin etiqueta que las distinga. La elección se hace por
     * POSICIÓN: la guardada a mano manda; si no hay, la primera pista española es latino.
     * Se reaplica al cambiar de fuente y al llegar la lista real de pistas.
     */
    LaunchedEffect(player, pendingUrl, pistasAudio, audioElegido, idiomaAudio) {
        if (pendingUrl == null) return@LaunchedEffect
        val lista = pistasAudio
        if (lista.isEmpty()) return@LaunchedEffect
        val indice = if (audioElegido in lista.indices) {
            audioElegido
        } else {
            indiceAudioAuto(lista, codigosAudio, idiomaAudio)
        }
        val pista = lista.getOrNull(indice) ?: return@LaunchedEffect
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, false)
            .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO)
            .addOverride(
                androidx.media3.common.TrackSelectionOverride(pista.grupo, listOf(pista.indice)),
            )
            .build()
    }

    // Respaldo cuando el extractor solo expone una pista (o ninguna): se pide el idioma
    // y deja decidir a Media3, como se hacía antes del arreglo por posición.
    LaunchedEffect(player, idiomaAudio, pendingUrl, pistasAudio) {
        if (pendingUrl == null) return@LaunchedEffect
        if (pistasAudio.size > 1 || audios.size <= 1) return@LaunchedEffect
        val cadena = com.xuperclean.core.AudioTracks.preferenceChain(idiomaAudio)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, false)
            .setPreferredAudioLanguages(*cadena.toTypedArray())
            .build()
    }

    // En TV se lee a distancia: base 22 sp (el 100 % del ajuste).
    LaunchedEffect(playerView, escalaSub) {
        playerView?.subtitleView?.setFixedTextSize(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            22f * escalaSub,
        )
    }

    // 3) overlay y progreso
    var overlayVisible by remember { mutableStateOf(true) }
    var overlayTick by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    // Tramo ya descargado (búfer). Se dibuja en gris detrás de lo reproducido.
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    // Encuadre del vídeo y zona del mando que tiene el indicador de foco.
    var ajusteImagen by remember { mutableStateOf(AjusteImagen.AJUSTAR) }
    var zonaOverlay by remember {
        mutableStateOf(if (isLive) ZonaOverlay.AJUSTES else ZonaOverlay.PROGRESO)
    }

    LaunchedEffect(player) {
        while (true) {
            delay(500)
            positionMs = player.currentPosition.coerceAtLeast(0L)
            posicionActual = positionMs
            if (positionMs > 0L) ultimaPosicionValida = positionMs
            durationMs = player.duration.coerceAtLeast(0L)
            duracionActual = durationMs
            bufferedMs = player.bufferedPosition.coerceAtLeast(positionMs)
            if (!isLive && durationMs > 0 &&
                kotlin.math.abs(positionMs - ultimoGuardado) >= 5_000
            ) {
                ultimoGuardado = positionMs
                guardarProgreso(positionMs, durationMs)
            }
        }
    }

    // `isPlaying` por listener, no por sondeo: el sondeo de 500 ms ya no invalida
    // el árbol por este estado (solo cambia en play/pausa reales).
    DisposableEffect(player) {
        var reproducia = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                if (reproducia && !playing && !isLive) {
                    guardarProgreso(
                        player.currentPosition.coerceAtLeast(posicionActual),
                        player.duration.coerceAtLeast(duracionActual),
                    )
                }
                reproducia = playing
                isPlaying = playing
            }
        }
        player.addListener(listener)
        isPlaying = player.isPlaying
        onDispose { player.removeListener(listener) }
    }

    // Cuenta atrás de 10 s para pasar al siguiente episodio; «Cancelar» la detiene.
    LaunchedEffect(siguientePendiente) {
        val siguiente = siguientePendiente ?: return@LaunchedEffect
        while (cuentaAtras > 0) {
            delay(1_000)
            cuentaAtras -= 1
        }
        if (siguientePendiente == siguiente) {
            siguientePendiente = null
            onCambiarEpisodio(siguiente)
        }
    }

    // Autoocultado durante la reproducción (también en directo). Al pausar, abrir
    // ajustes o navegar por los botones, el overlay permanece visible.
    LaunchedEffect(overlayVisible, overlayTick, zonaOverlay, isPlaying, verAjustes, errorMsg, isLive) {
        if (!isPlaying || verAjustes || errorMsg != null) {
            overlayVisible = true
            return@LaunchedEffect
        }
        if (!overlayVisible) return@LaunchedEffect
        delay(6000)
        if (zonaOverlay == ZonaOverlay.PROGRESO || isLive) overlayVisible = false
    }

    // En directo no hay barra que enfocar: el mando empieza en «Ajustes».
    LaunchedEffect(isLive) {
        if (isLive) zonaOverlay = ZonaOverlay.AJUSTES
    }

    fun showOverlay() {
        overlayVisible = true
        overlayTick++
    }

    // El foco vive en el Box del reproductor para que el D-pad controle la reproducción.
    val playerFocus = remember { FocusRequester() }
    val reintentarFoco = remember { FocusRequester() }
    LaunchedEffect(playerFocus) { playerFocus.requestFocus() }
    LaunchedEffect(verAjustes) { if (!verAjustes) playerFocus.requestFocus() }
    LaunchedEffect(errorMsg) {
        if (errorMsg != null) runCatching { reintentarFoco.requestFocus() }
    }

    BackHandler {
        when {
            siguientePendiente != null -> cancelarSiguiente()
            verAjustes -> verAjustes = false
            overlayVisible && isPlaying -> overlayVisible = false
            else -> onClose()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(XuperColors.Fondo)
            .focusRequester(playerFocus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                // Con el error visible, el centro del mando reintenta: el botón «Reintentar»
                // no recibiría la tecla porque este handler la consume en fase preview.
                if (errorMsg != null && !resolviendo &&
                    (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.Spacebar)
                ) {
                    reintentar()
                    return@onPreviewKeyEvent true
                }
                val pendienteFin = siguientePendiente
                if (pendienteFin != null && !verAjustes) {
                    return@onPreviewKeyEvent when (e.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            focoFin = if (focoFin == 0) 1 else 0
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            if (focoFin == 0) iniciarSiguiente() else cancelarSiguiente()
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                }
                val abierto = overlayVisible
                when (e.key) {
                    // Arriba/abajo mueven el foco entre la barra y los botones: así se
                    // ve claramente sobre qué control está el usuario.
                    Key.DirectionUp -> {
                        if (!abierto || !isLive) {
                            showOverlay()
                            // Con episodios, la barra superior empieza en «anterior»:
                            // izquierda/derecha recorren la fila entera.
                            zonaOverlay =
                                if (esEpisodio) ZonaOverlay.EP_ANTERIOR
                                else ZonaOverlay.AJUSTES
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        showOverlay()
                        if (!isLive) zonaOverlay = ZonaOverlay.PROGRESO
                        true
                    }
                    Key.DirectionLeft -> {
                        if (!abierto) {
                            showOverlay()
                            if (!isLive) zonaOverlay = ZonaOverlay.PROGRESO
                            if (durationMs > 0) player.seekTo(player.currentPosition - 10_000)
                        } else when (zonaOverlay) {
                            ZonaOverlay.AJUSTES -> zonaOverlay = ZonaOverlay.IMAGEN
                            ZonaOverlay.IMAGEN ->
                                if (esEpisodio) zonaOverlay = ZonaOverlay.EP_SIGUIENTE
                            ZonaOverlay.EP_SIGUIENTE -> zonaOverlay = ZonaOverlay.EP_ANTERIOR
                            ZonaOverlay.EP_ANTERIOR -> Unit
                            ZonaOverlay.PROGRESO ->
                                if (durationMs > 0) player.seekTo(player.currentPosition - 10_000)
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        if (!abierto) {
                            showOverlay()
                            if (!isLive) zonaOverlay = ZonaOverlay.PROGRESO
                            if (durationMs > 0) player.seekTo(player.currentPosition + 10_000)
                        } else when (zonaOverlay) {
                            ZonaOverlay.EP_ANTERIOR -> zonaOverlay = ZonaOverlay.EP_SIGUIENTE
                            ZonaOverlay.EP_SIGUIENTE -> zonaOverlay = ZonaOverlay.IMAGEN
                            ZonaOverlay.IMAGEN -> zonaOverlay = ZonaOverlay.AJUSTES
                            ZonaOverlay.AJUSTES -> Unit
                            ZonaOverlay.PROGRESO ->
                                if (durationMs > 0) player.seekTo(player.currentPosition + 10_000)
                        }
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                        if (!abierto) {
                            showOverlay()
                            if (!isLive) zonaOverlay = ZonaOverlay.PROGRESO
                            if (player.isPlaying) player.pause() else player.play()
                        } else when (zonaOverlay) {
                            ZonaOverlay.EP_ANTERIOR -> saltarEpisodio(-1)
                            ZonaOverlay.EP_SIGUIENTE -> saltarEpisodio(1)
                            ZonaOverlay.AJUSTES -> verAjustes = true
                            ZonaOverlay.IMAGEN -> {
                                val siguiente = ajusteImagen.siguiente()
                                ajusteImagen = siguiente
                                playerView?.aplicarImagen(siguiente)
                            }
                            ZonaOverlay.PROGRESO ->
                                if (player.isPlaying) player.pause() else player.play()
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        if (streamUrl != null) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        useController = false
                        // El PlayerView no debe robar el foco del D-pad: si se queda con
                        // él, los controles Compose (pausa/seek/ajustes) no reciben teclas.
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        playerView = this
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (resolviendo) {
            LoadingState(Modifier.align(Alignment.Center), "Conectando", compact = true)
        }

        // Índice de la serie en construcción (primera vez que se pulsa anterior/
        // siguiente): se avisa para que el pulsamiento no parezca muerto.
        if (saltando) {
            LoadingState(
                Modifier.align(Alignment.Center),
                "Cambiando de episodio",
                compact = true,
            )
        }

        // Error único (resolución o reproducción): bloque centrado sobre fondo negro.
        if (!resolviendo && errorMsg != null) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .background(XuperColors.Superficie.copy(alpha = 0.96f), XuperShapes.Panel)
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "No se pudo reproducir",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    errorMsg ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                TvButton(
                    onClick = { reintentar() },
                    modifier = Modifier.focusRequester(reintentarFoco),
                ) {
                    Text("Reintentar")
                }
            }
        }

        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn() + slideInVertically { it / 4 },
            exit = fadeOut() + slideOutVertically { it / 4 },
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                                        .background(XuperColors.Fondo.copy(alpha = 0.94f))
                .padding(horizontal = 32.dp, vertical = 16.dp),
            ) {
                // Fila superior: título y acciones compactas alineadas a la derecha.
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = payload.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = XuperColors.Texto,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    if (esEpisodio) {
                        // «Anterior»/«siguiente» con foco visible; cruzan de temporada
                        // sola: el índice es plano y está ordenado por temporada.
                        BotonOverlay(
                            enfocado = zonaOverlay == ZonaOverlay.EP_ANTERIOR,
                            onClick = {
                                zonaOverlay = ZonaOverlay.EP_ANTERIOR
                                saltarEpisodio(-1)
                            },
                            icono = Icons.Filled.SkipPrevious,
                            descripcion = "Episodio anterior",
                            etiqueta = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        BotonOverlay(
                            enfocado = zonaOverlay == ZonaOverlay.EP_SIGUIENTE,
                            onClick = {
                                zonaOverlay = ZonaOverlay.EP_SIGUIENTE
                                saltarEpisodio(1)
                            },
                            icono = Icons.Filled.SkipNext,
                            descripcion = "Episodio siguiente",
                            etiqueta = null,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    BotonOverlay(
                        enfocado = zonaOverlay == ZonaOverlay.IMAGEN,
                        onClick = {
                            zonaOverlay = ZonaOverlay.IMAGEN
                            val siguiente = ajusteImagen.siguiente()
                            ajusteImagen = siguiente
                            playerView?.aplicarImagen(siguiente)
                        },
                        icono = Icons.Filled.AspectRatio,
                        descripcion = "Ajuste de imagen: ${ajusteImagen.etiqueta}",
                        etiqueta = ajusteImagen.etiqueta,
                    )
                    Spacer(Modifier.width(8.dp))
                    BotonOverlay(
                        enfocado = zonaOverlay == ZonaOverlay.AJUSTES,
                        onClick = {
                            zonaOverlay = ZonaOverlay.AJUSTES
                            verAjustes = true
                        },
                        icono = Icons.Filled.Settings,
                        descripcion = "Ajustes de reproducción",
                        etiqueta = null,
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (isLive) {
                    // Estado en palabras, no una barra que nunca progresa: punto + texto.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .size(8.dp) // unslop-anything-ignore status-dot
                                .background(
                                    MaterialTheme.colorScheme.error,
                                    androidx.compose.foundation.shape.CircleShape,
                                ),
                        )
                        Text(
                            "En vivo",
                            style = MaterialTheme.typography.labelLarge,
                            color = XuperColors.TelonClaro,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                } else {
                    // Los estados de progreso se leen dentro de esta sección (vía lambdas):
                    // el sondeo de 500 ms solo recompone la barra, no todo el reproductor.
                    PlayerProgressSection(
                        positionMs = { positionMs },
                        durationMs = { durationMs },
                        bufferedMs = { bufferedMs },
                        isPlaying = { isPlaying },
                        enfocada = zonaOverlay == ZonaOverlay.PROGRESO,
                    )
                }
            }
        }
        siguientePendiente?.let { siguiente ->
            Column(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.68f)
                    .background(XuperColors.Superficie.copy(alpha = 0.96f), XuperShapes.Panel)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Siguiente episodio",
                    style = MaterialTheme.typography.titleLarge,
                    color = XuperColors.Texto,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    siguiente.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = XuperColors.TextoSecundario,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Empieza en $cuentaAtras s",
                    style = MaterialTheme.typography.titleMedium,
                    color = XuperColors.Texto,
                )
                Spacer(Modifier.height(16.dp))
                val coloresVerAhora = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                    containerColor = if (focoFin == 0) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.White.copy(alpha = 0.12f)
                    },
                    contentColor = if (focoFin == 0) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        Color.White
                    },
                    focusedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    focusedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                val coloresCancelar = androidx.tv.material3.ClickableSurfaceDefaults.colors(
                    containerColor = if (focoFin == 1) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.White.copy(alpha = 0.12f)
                    },
                    contentColor = if (focoFin == 1) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        Color.White
                    },
                    focusedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    focusedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvSurface(
                        onClick = {
                            focoFin = 0
                            iniciarSiguiente()
                        },
                        colors = coloresVerAhora,
                    ) {
                        Text(
                            "Ver ahora",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (focoFin == 0) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                Color.White
                            },
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                    TvSurface(
                        onClick = { cancelarSiguiente() },
                        colors = coloresCancelar,
                    ) {
                        Text(
                            "Cancelar",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (focoFin == 1) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                Color.White
                            },
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }

    if (verAjustes) {
        TvSettingsOverlay(
            audios = audios,
            idiomaAudio = idiomaAudio,
            pistasAudio = pistasAudio,
            // Un índice guardado de otra variante puede no existir: se muestra como auto.
            audioElegido = if (audioElegido in pistasAudio.indices) audioElegido else -1,
            audioAuto = indiceAudioAuto(pistasAudio, codigosAudio, idiomaAudio),
            subtitulos = subtitulos,
            pistaSub = pistaSub,
            escalaSub = escalaSub,
            ajusteImagen = ajusteImagen,
            onAudioPista = { pista ->
                audioElegido = pista.posicion
                com.xuperclean.tv.data.WatchStore.saveAudioIndex(idContenido, pista.posicion)
            },
            onAudio = {
                idiomaAudio = it
                com.xuperclean.tv.data.WatchStore.audioLanguage = it
            },
            onSubtitulo = { pistaSub = it },
            onEscala = {
                escalaSub = it
                com.xuperclean.tv.data.WatchStore.subtitleScale = it
            },
            onAjusteImagen = {
                ajusteImagen = it
                playerView?.aplicarImagen(it)
            },
            onDismiss = { verAjustes = false },
        )
    }
}

/** Barra + tiempos del overlay: lee los estados dentro para confinar la recomposición del sondeo. */
@Composable
private fun PlayerProgressSection(
    positionMs: () -> Long,
    durationMs: () -> Long,
    bufferedMs: () -> Long,
    isPlaying: () -> Boolean,
    enfocada: Boolean,
) {
    val pos = positionMs()
    val dur = durationMs()
    val buf = bufferedMs()
    val playing = isPlaying()
    BarraProgreso(
        fraccion = if (dur > 0) pos.toFloat() / dur else 0f,
        fraccionBuffer = if (dur > 0) buf.toFloat() / dur else 0f,
        enfocada = enfocada,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(2.dp))
    Row(Modifier.fillMaxWidth()) {
        Text(
            "${formatTime(pos)} / " + if (dur > 0) formatTime(dur) else "--:--",
            style = MaterialTheme.typography.labelMedium,
            color = XuperColors.TextoSecundario,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (enfocada) {
                if (playing) "OK pausar · ◀ ▶ buscar · ↑ ajustes" else "OK reproducir · ◀ ▶ buscar"
            } else {
                "OK elegir · ↓ barra"
            },
            style = MaterialTheme.typography.labelSmall,
            color = XuperColors.TextoApagado,
        )
    }
}

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** Ajustes de reproducción navegables con el mando: audio, subtítulos e imagen. */
@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun TvSettingsOverlay(
    audios: List<com.xuperclean.core.AudioTrack>,
    idiomaAudio: String,
    pistasAudio: List<PistaAudio>,
    audioElegido: Int,
    audioAuto: Int,
    subtitulos: List<SubtitleTrack>,
    pistaSub: String?,
    escalaSub: Float,
    ajusteImagen: AjusteImagen,
    onAudioPista: (PistaAudio) -> Unit,
    onAudio: (String) -> Unit,
    onSubtitulo: (String?) -> Unit,
    onEscala: (Float) -> Unit,
    onAjusteImagen: (AjusteImagen) -> Unit,
    onDismiss: () -> Unit,
) {
    val primerFoco = remember { androidx.compose.ui.focus.FocusRequester() }
    val settingsColors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
        containerColor = XuperColors.SuperficieAlta,
        contentColor = XuperColors.Texto,
        focusedContainerColor = XuperColors.SuperficieMax,
        focusedContentColor = XuperColors.Texto,
    )
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching { primerFoco.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(XuperColors.Fondo.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.6f)
                .fillMaxHeight(0.94f)
                // Panel opaco: sin él el vídeo se ve a través y los textos pierden legibilidad.
                .background(
                    XuperColors.Superficie,
                    XuperShapes.Panel,
                )
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Reproducción",
                style = MaterialTheme.typography.headlineSmall,
                color = XuperColors.Texto,
            )
            // Título y «Cerrar» fijos; solo la lista se desplaza con el foco.
            // unslop-anything-ignore unvirtualized-list
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            val hayPistas = pistasAudio.isNotEmpty()
            if (hayPistas) {
                Text("Audio", style = MaterialTheme.typography.titleSmall, color = XuperColors.Texto)
                pistasAudio.forEachIndexed { i, pista ->
                    val activa = if (audioElegido >= 0) audioElegido == i else i == audioAuto
                    val enfocar = if (i == 0) Modifier.focusRequester(primerFoco) else Modifier
                    TvSurface(
                        onClick = { onAudioPista(pista) },
                        colors = settingsColors,
                        modifier = enfocar.fillMaxWidth(),
                    ) {
                        Text(
                            text = pista.etiqueta,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (activa) XuperColors.Texto else XuperColors.TextoSecundario,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            } else if (audios.size > 1) {
                Text("Audio", style = MaterialTheme.typography.titleSmall, color = XuperColors.Texto)
                audios.forEachIndexed { i, pista ->
                    val enfocar = if (i == 0) Modifier.focusRequester(primerFoco) else Modifier
                    TvSurface(
                        onClick = { onAudio(pista.code) },
                        colors = settingsColors,
                        modifier = enfocar.fillMaxWidth(),
                    ) {
                        Text(
                            text = pista.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (pista.code == idiomaAudio) XuperColors.Texto else XuperColors.TextoSecundario,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            // Encuadre del vídeo: los modos habituales de cualquier reproductor.
            Text("Imagen", style = MaterialTheme.typography.titleSmall, color = XuperColors.Texto)
            AjusteImagen.entries.forEachIndexed { i, modo ->
                // Si no hay idiomas que listar, el foco inicial cae aquí.
                val enfocar = if (i == 0 && !hayPistas && audios.size <= 1) Modifier.focusRequester(primerFoco) else Modifier
                TvSurface(
                    onClick = { onAjusteImagen(modo) },
                    colors = settingsColors,
                    modifier = enfocar.fillMaxWidth(),
                ) {
                    Text(
                        text = modo.etiqueta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (modo == ajusteImagen) XuperColors.Texto else XuperColors.TextoSecundario,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            if (subtitulos.isNotEmpty()) {
                Text("Subtítulos", style = MaterialTheme.typography.titleSmall, color = XuperColors.Texto)
                TvSurface(onClick = { onSubtitulo(null) }, colors = settingsColors, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Desactivados",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (pistaSub == null) XuperColors.Texto else XuperColors.TextoSecundario,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                subtitulos.forEach { t ->
                    TvSurface(
                        onClick = { onSubtitulo(t.language) },
                        colors = settingsColors,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = t.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (pistaSub == t.language) XuperColors.Texto else XuperColors.TextoSecundario,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvButton(onClick = { onEscala((escalaSub - 0.1f).coerceAtLeast(0.7f)) }) {
                        Text("A−")
                    }
                    Text(
                        "Tamaño ${(escalaSub * 100).toInt()} %",
                        style = MaterialTheme.typography.bodyMedium,
                        color = XuperColors.Texto,
                    )
                    TvButton(onClick = { onEscala((escalaSub + 0.1f).coerceAtMost(1.8f)) }) {
                        Text("A+")
                    }
                }
            }
                Spacer(Modifier.height(8.dp))
            }
            TvButton(onClick = onDismiss) { Text("Cerrar") }
        }
    }
}

/** Zona del overlay que tiene el indicador de foco del mando. */
private enum class ZonaOverlay { PROGRESO, IMAGEN, AJUSTES, EP_ANTERIOR, EP_SIGUIENTE }

/** Modos de encuadre del vídeo, de los habituales en un reproductor. */
private enum class AjusteImagen(val etiqueta: String) {
    AJUSTAR("Ajustar"),
    PANTALLA_COMPLETA("Pantalla completa"),
    ESTIRAR("Estirar"),
    DIECISEIS_NUEVE("16:9"),
    CUATRO_TRES("4:3");

    fun siguiente(): AjusteImagen = entries[(ordinal + 1) % entries.size]
}

/** Aplica el encuadre al PlayerView (incluido el formato forzado 16:9 / 4:3). */
@OptIn(androidx.media3.common.util.UnstableApi::class)
private fun PlayerView.aplicarImagen(modo: AjusteImagen) {
    resizeMode = when (modo) {
        AjusteImagen.AJUSTAR,
        AjusteImagen.DIECISEIS_NUEVE,
        AjusteImagen.CUATRO_TRES -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AjusteImagen.PANTALLA_COMPLETA -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        AjusteImagen.ESTIRAR -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    // `exo_content_frame` es el AspectRatioFrameLayout interno de PlayerView.
    val frame = findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame)
        as? AspectRatioFrameLayout
    frame?.setAspectRatio(
        when (modo) {
            AjusteImagen.DIECISEIS_NUEVE -> 16f / 9f
            AjusteImagen.CUATRO_TRES -> 4f / 3f
            else -> 0f // 0 = usar el formato del vídeo
        }
    )
}

/** Botón compacto con foco violeta de alto contraste, visible a distancia. */
@Composable
private fun BotonOverlay(
    enfocado: Boolean,
    onClick: () -> Unit,
    icono: ImageVector,
    descripcion: String,
    etiqueta: String?,
) {
    val contenedor by animateColorAsState(
        targetValue = if (enfocado) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.White.copy(alpha = 0.10f)
        },
        label = "boton-fondo",
    )
    val contenido by animateColorAsState(
        targetValue = if (enfocado) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            Color.White
        },
        label = "boton-contenido",
    )
    Row(
        modifier = Modifier
            .height(42.dp)
            .background(contenedor, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = if (etiqueta == null) 8.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icono,
            contentDescription = descripcion,
            tint = contenido,
            modifier = Modifier.size(20.dp),
        )
        if (etiqueta != null) {
            Text(
                text = etiqueta,
                style = MaterialTheme.typography.labelLarge,
                color = contenido,
                maxLines = 1,
            )
        }
    }
}

/**
 * Barra de progreso con indicador de foco y tramo descargado.
 *
 * Al estar seleccionada se engrosa, se enmarca con el color primario y muestra un
 * pulgar en la posición actual. El búfer (lo ya descargado) va en gris por detrás
 * del tramo reproducido, para saber cuánto se puede avanzar sin cortes.
 */
@Composable
private fun BarraProgreso(
    fraccion: Float,
    fraccionBuffer: Float = 0f,
    enfocada: Boolean,
    modifier: Modifier = Modifier,
) {
    val primario = XuperColors.Telon
    val grosor = 4.dp
    val pista = XuperColors.Hairline
    val grisBuffer = XuperColors.HairlineFuerte
    val f = fraccion.coerceIn(0f, 1f)
    val fb = fraccionBuffer.coerceIn(0f, 1f).coerceAtLeast(f)
    Canvas(modifier.height(24.dp)) {
        val alto = grosor.toPx()
        val y = (size.height - alto) / 2f
        val radio = alto / 2f
        if (enfocada) {
            drawRoundRect(
                color = XuperColors.Marfil.copy(alpha = 0.55f),
                topLeft = Offset(0f, y - 4.dp.toPx()),
                size = Size(size.width, alto + 8.dp.toPx()),
                cornerRadius = CornerRadius(radio + 4.dp.toPx()),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        drawRoundRect(
            color = pista,
            topLeft = Offset(0f, y),
            size = Size(size.width, alto),
            cornerRadius = CornerRadius(radio),
        )
        if (fb > 0f) {
            // Tramo en memoria: gris opaco, por debajo del avance real.
            drawRoundRect(
                color = grisBuffer,
                topLeft = Offset(0f, y),
                size = Size(size.width * fb, alto),
                cornerRadius = CornerRadius(radio),
            )
        }
        if (f > 0f) {
            drawRoundRect(
                color = primario,
                topLeft = Offset(0f, y),
                size = Size(size.width * f, alto),
                cornerRadius = CornerRadius(radio),
            )
        }
        if (enfocada) {
            drawCircle(color = primario, radius = 7.dp.toPx(), center = Offset(size.width * f, size.height / 2f))
            drawCircle(color = Color.White, radius = 3.dp.toPx(), center = Offset(size.width * f, size.height / 2f))
        }
    }

}

/**
 * Una pista de audio real del contenedor.
 *
 * Media3 publica un grupo por PID de audio del TS, casi siempre de un solo índice, así
 * que la pista se identifica por [grupo] + [indice] y se ordena con [posicion].
 */
private data class PistaAudio(
    val grupo: androidx.media3.common.TrackGroup,
    val indice: Int,
    val posicion: Int,
    val etiqueta: String,
)

/** Códigos del `audioInfo` en orden y SIN deduplicar: cada uno es una pista del TS. */
private fun codigosDeAudio(audioInfo: String?): List<String> {
    if (audioInfo.isNullOrBlank()) return emptyList()
    return audioInfo.split(',', ';', '/', '|')
        .mapNotNull { com.xuperclean.core.AudioTracks.normalize(it) }
}

/**
 * Pistas de audio que el extractor encontró en el `_media.ts`.
 *
 * El contenedor etiqueta las pistas `spa`/`eng`, pero cuando hay dos `spa` (latino y
 * castellano) no las distingue. La etiqueta se completa con la POSICIÓN dentro del
 * `audioInfo`, que es el mismo orden del PMT y lo único que permite separarlas.
 */
private fun pistasDeAudio(
    tracks: androidx.media3.common.Tracks,
    codigos: List<String>,
): List<PistaAudio> {
    val grupos = tracks.groups.filter {
        it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO
    }
    if (grupos.isEmpty()) return emptyList()
    val normalizados = codigos.mapNotNull { com.xuperclean.core.AudioTracks.normalize(it) }
    val lista = ArrayList<PistaAudio>()
    for (grupo in grupos) {
        for (i in 0 until grupo.length) {
            if (!grupo.isTrackSupported(i)) continue
            val formato = grupo.getTrackFormat(i)
            val posicion = lista.size
            val codigo = normalizados.getOrNull(posicion) ?: com.xuperclean.core.AudioTracks.normalize(formato.language)
            val ocurrenciasMismoCodigo = normalizados.count { it == codigo && codigo != null }.let { if (it == 0) 1 else it }
            val ocurrencia = normalizados.take(posicion + 1).count { it == codigo && codigo != null }.let { if (it == 0) 1 else it }
            val etiqueta = when {
                codigo != null -> com.xuperclean.core.AudioTracks.labelForTrack(normalizados, posicion, ocurrenciasMismoCodigo, ocurrencia)
                !formato.label.isNullOrBlank() -> formato.label!!.trim()
                else -> "Pista ${posicion + 1}"
            }
            lista += PistaAudio(
                grupo = grupo.mediaTrackGroup,
                indice = i,
                posicion = posicion,
                etiqueta = etiqueta,
            )
        }
    }
    return lista
}

/**
 * Índice de audio de la preferencia guardada, leído del `audioInfo` del título.
 *
 * El portal publica los códigos en el mismo orden que las pistas del `_media.ts`, así
 * que la posición es la única información fiable para el latino. Sin coincidencia se
 * usa la primera pista, igual que la app original.
 */
private fun indiceAudioAuto(
    pistas: List<PistaAudio>,
    codigos: List<String>,
    idioma: String,
): Int {
    if (pistas.isEmpty()) return 0
    for (codigo in com.xuperclean.core.AudioTracks.preferenceChain(idioma)) {
        val i = codigos.indexOf(codigo)
        if (i >= 0 && i < pistas.size) return i
    }
    return 0
}
