package com.xuperclean.desktop.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xuperclean.core.SubtitleTrack
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.history.EpisodeIdentity
import com.xuperclean.core.history.HistoryPlayback
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.desktop.data.VodStream
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.player.AjusteImagen
import com.xuperclean.desktop.player.DesktopFullscreen
import com.xuperclean.desktop.player.MpvPlayer
import com.xuperclean.desktop.player.MpvSurface
import com.xuperclean.desktop.ui.theme.XuperTheme
import kotlin.math.roundToInt

import java.io.File

/** Qué reproducir (mismo contrato que móvil). */
sealed interface PlayerPayload {    val title: String

    data class Live(val channel: com.xuperclean.core.model.Channel) : PlayerPayload {
        override val title: String get() = channel.alias ?: channel.name
    }

    data class Vod(val asset: VodAsset) : PlayerPayload {
        override val title: String get() = asset.name
    }

    data class Episode(
        val asset: VodAsset,
        val episode: com.xuperclean.core.model.EpisodeInfo,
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
 * Reproductor de escritorio: mpv embebido (HWND) + controles Compose debajo del vídeo.
 *
 * El vídeo es un componente pesado AWT, así que Compose no puede pintar encima:
 * la barra de control vive fuera del área de vídeo (barra superior + barra inferior).
 *
 * Teclado: espacio = pausa · ←/→ = ±10 s (VOD) · Esc = volver.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    payload: PlayerPayload,
    window: java.awt.Window,
    windowState: WindowState,
    onClose: () -> Unit,
    /** Reproduce otro capítulo de la misma serie (anterior/siguiente de la barra). */
    onCambiarEpisodio: (PlayerPayload.Episode) -> Unit,
) {
    var resolviendo by remember(payload) { mutableStateOf(true) }
    var intentoResolucion by remember(payload) { mutableIntStateOf(0) }
    var errorMsg by remember(payload) { mutableStateOf<String?>(null) }
    var streamUrl by remember(payload) { mutableStateOf<String?>(null) }
    var streamHeaders by remember(payload) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var isLive by remember(payload) { mutableStateOf(false) }
    var alternativas by remember(payload) { mutableStateOf<List<Pair<String, Map<String, String>>>>(emptyList()) }
    var fuentes by remember(payload) { mutableStateOf<List<VodStream>>(emptyList()) }
    var fuenteActual by remember(payload) { mutableIntStateOf(0) }
    var audios by remember(payload) {
        mutableStateOf<List<com.xuperclean.core.AudioTrack>>(emptyList())
    }
    var idiomaAudio by remember(payload) {
        mutableStateOf(com.xuperclean.desktop.data.DesktopWatchStore.audioLanguage)
    }
    // Pistas reales que publica mpv (en el orden del contenedor) y códigos ISO del
    // portal (`audioInfo`). El contenedor etiqueta igual las dos pistas `spa`, así que
    // la posición es lo único que distingue latino de castellano.
    var pistasMpv by remember(payload) {
        mutableStateOf<List<com.xuperclean.desktop.player.MpvAudioTrack>>(emptyList())
    }
    var codigosAudio by remember(payload) { mutableStateOf<List<String>>(emptyList()) }
    // Pista elegida a mano (-1 = automática), recordada por título.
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
    var escalaSub by remember(payload) { mutableStateOf(com.xuperclean.desktop.data.DesktopWatchStore.subtitleScale) }
    var verAjustes by remember { mutableStateOf(false) }
    var reanudarEn by remember(payload) { mutableStateOf(0.0) }
    var episodioActual by remember(payload) {
        mutableStateOf<com.xuperclean.core.model.EpisodeInfo?>(null)
    }
    var ultimoGuardado by remember(payload) { mutableStateOf(0.0) }
    var finGestionado by remember(payload) { mutableStateOf(false) }
    var siguientePendiente by remember(payload) { mutableStateOf<PlayerPayload.Episode?>(null) }
    var cuentaAtras by remember(payload) { mutableIntStateOf(0) }

    // Saltar de episodio dentro del reproductor: índice plano de TODA la serie,
    // construido de forma perezosa la primera vez que se pulsa anterior/siguiente y
    // cacheado por serie (sobrevive a cada cambio de payload en esta sesión).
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
        if (!esEpisodio) return
        alcanceEpisodios.launch {
            resolverCapitulo(delta, desdeCero = false)?.let(onCambiarEpisodio)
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

    var posicion by remember(payload) { mutableStateOf(0.0) }
    var duracion by remember(payload) { mutableStateOf(0.0) }
    var ultimaPosicionValida by remember(payload) { mutableStateOf(0.0) }
    // Segundo del stream hasta donde hay datos descargados (franja gris del búfer).
    var bufferedSegundos by remember(payload) { mutableStateOf(0.0) }
    var pausado by remember(payload) { mutableStateOf(false) }
    var arrastrando by remember(payload) { mutableStateOf(false) }
    var volumen by remember { mutableStateOf(100) }
    var ajusteImagen by remember { mutableStateOf(AjusteImagen.AJUSTAR) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastActivity by remember { mutableStateOf(System.nanoTime()) }
    var hoverTop by remember { mutableStateOf(false) }
    var hoverBottom by remember { mutableStateOf(false) }
    var keyboardNavigation by remember { mutableStateOf(false) }
    var previousVolume by remember { mutableStateOf(100) }
    var videoCanvas by remember { mutableStateOf<java.awt.Canvas?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    val densidad = androidx.compose.ui.platform.LocalDensity.current

    fun showControls() {
        lastActivity = System.nanoTime()
        controlsVisible = true
    }

    /** Traza del estado de la ventana visto desde AWT/Compose. */
    fun trazaUi(evento: String) {
        val lienzo = lienzoDeVideo(window)
        val i = window.insets
        DesktopFullscreen.traza(
            "UI $evento placement=${windowState.placement} size=${windowState.size} " +
                "awt=${window.width}x${window.height}@${window.x},${window.y} " +
                "insets=${i.top}/${i.bottom}/${i.left}/${i.right} " +
                "cliente=${window.width - i.left - i.right}x${window.height - i.top - i.bottom} " +
                "canvas=${lienzo?.let { "${it.width}x${it.height}" } ?: "sin canvas"} " +
                "ext=0x${Integer.toHexString((window as? java.awt.Frame)?.extendedState ?: 0)} " +
                "maximizada=${DesktopFullscreen.estaMaximizada(window)} " +
                "activa=${window.isActive}",
        )
    }

    /**
     * La pantalla completa la lleva [DesktopFullscreen] y nadie más.
     *
     * Antes se combinaba con `windowState.placement = Fullscreen`, que en Windows
     * termina en `GraphicsDevice.setFullScreenWindow` guardando el estilo y los
     * límites que dejaba el parche nativo; al salir, AWT restauraba ese estado
     * intermedio y la ventana quedaba sin bordes y a tamaño del monitor (la app
     * «atrapada» en pantalla completa). Además Compose reescribe
     * `windowState.placement` en cada `componentResized`, así que ambos caminos se
     * peleaban. Aquí solo se cambia el estilo nativo.
     */
    fun toggleFullscreen(): Boolean {
        if (fullscreen) {
            DesktopFullscreen.exit(window)
            fullscreen = false
            // Compose tiene que ver el estado real de la ventana. Al quitar y reponer
            // el estilo, AWT puede quedarse creyendo que está «flotante» aunque siga
            // maximizada; en ese caso Compose aplicaría el tamaño de pantalla completa
            // como ventana flotante y la dejaría por debajo de la barra de tareas
            // (había que pulsar maximizar para arreglarlo).
            windowState.placement =
                if (DesktopFullscreen.estaMaximizada(window)) WindowPlacement.Maximized
                else WindowPlacement.Floating
            // El tamaño que Compose tenía era el de pantalla completa; se alinea con
            // la ventana real para que no reaplique el tamaño antiguo.
            windowState.size = with(densidad) {
                androidx.compose.ui.unit.DpSize(window.width.toDp(), window.height.toDp())
            }
            trazaUi("tras salir de pantalla completa")
        } else {
            fullscreen = DesktopFullscreen.enter(window)
            trazaUi("tras entrar en pantalla completa")
        }
        showControls()
        return fullscreen
    }

    /** Cierra el reproductor devolviendo antes la ventana a su estado normal. */
    fun cerrar() {
        if (fullscreen || DesktopFullscreen.isActiveFor(window)) toggleFullscreen()
        onClose()
    }

    fun cancelarSiguiente() {
        siguientePendiente = null
        cuentaAtras = 0
    }

    fun iniciarSiguiente() {
        val siguiente = siguientePendiente ?: return
        siguientePendiente = null
        cuentaAtras = 0
        onCambiarEpisodio(siguiente)
    }

    /** Fin de episodio: guarda como visto, resuelve el siguiente y lanza la cuenta atrás. */
    fun gestionarFin() {
        if (isLive || finGestionado) return
        finGestionado = true
        val posFinal = if (duracion > 0.0) duracion else posicion
        guardarProgreso((posFinal * 1000).toLong(), (duracion * 1000).toLong(), reachedEnd = true)
        if (!esEpisodio) {
            cerrar()
            return
        }
        alcanceEpisodios.launch {
            val resultado = runCatching { resolverCapitulo(1, desdeCero = true) }
            if (resultado.exceptionOrNull() is kotlinx.coroutines.CancellationException) return@launch
            if (resultado.isFailure) {
                cerrar()
                return@launch
            }
            val siguiente = resultado.getOrNull()
            val asset = when (val k = payload) {
                is PlayerPayload.Episode -> k.asset
                is PlayerPayload.Vod -> k.asset
                is PlayerPayload.Live -> null
            }
            val epActual = episodioActual ?: (payload as? PlayerPayload.Episode)?.episode
            val repo = HistoryRuntime.repositoryOrNull()
            if (asset != null && repo != null) {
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
            } else {
                cerrar()
            }
        }
    }

    LaunchedEffect(payload, intentoResolucion) {
        try {
            when (val kind = payload) {
                is PlayerPayload.Live -> {
                    val opciones = XuperRepository.liveStreams(kind.channel)
                    val primera = opciones.firstOrNull()
                    if (primera == null) errorMsg = "Canal no disponible"
                    else {
                        streamUrl = primera.url
                        streamHeaders = primera.headers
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
                        reanudarEn = maxOf(
                            reanudarEn,
                            when {
                                porEnCurso != null -> posicionGuardada(kind.asset, primero) / 1000.0
                                porSiguiente != null -> 0.0
                                else -> posicionGuardada(kind.asset, primero) / 1000.0
                            },
                        )
                        XuperRepository.playTicket(kind.asset, primero)
                    } else {
                        reanudarEn = maxOf(
                            reanudarEn,
                            posicionGuardada(kind.asset, null) / 1000.0,
                        )
                        XuperRepository.playTicket(kind.asset)
                    }
                    val opciones = XuperRepository.vodStreams(ticket, payload.title)
                    val primera = opciones.firstOrNull()
                    if (primera == null) errorMsg = "Contenido no disponible"
                    else {
                        fuentes = opciones
                        audios = XuperRepository.audio(ticket)
                        codigosAudio = codigosDeAudio(primera.variant.audioInfo)
                        audioElegido =
                            com.xuperclean.desktop.data.DesktopWatchStore.audioIndex(idContenido)
                        subtitulos = XuperRepository.subtitles(ticket)
                        streamUrl = primera.url
                        streamHeaders = primera.headers
                        alternativas = opciones.drop(1).map { it.url to it.headers }
                    }
                }
                is PlayerPayload.Episode -> {
                    episodioActual = kind.episode
                    reanudarEn = maxOf(
                        reanudarEn,
                        if (kind.startFromZero) 0.0
                        else posicionGuardada(kind.asset, kind.episode) / 1000.0,
                    )
                    val ticket = XuperRepository.playTicket(kind.asset, kind.episode)
                    val opciones = XuperRepository.vodStreams(ticket, payload.title)
                    val primera = opciones.firstOrNull()
                    if (primera == null) errorMsg = "Episodio no disponible"
                    else {
                        fuentes = opciones
                        audios = XuperRepository.audio(ticket)
                        codigosAudio = codigosDeAudio(primera.variant.audioInfo)
                        audioElegido =
                            com.xuperclean.desktop.data.DesktopWatchStore.audioIndex(idContenido)
                        subtitulos = XuperRepository.subtitles(ticket)
                        streamUrl = primera.url
                        streamHeaders = primera.headers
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

    val mpvIntentos = remember { mutableIntStateOf(0) }
    val mpvPath = remember(mpvIntentos.intValue) { MpvPlayer.locate() }
    var mpv by remember { mutableStateOf<MpvPlayer?>(null) }
    var hwnd by remember { mutableStateOf(0L) }
    var terminado by remember(payload) { mutableStateOf(false) }

    fun changeVolume(value: Int) {
        volumen = value.coerceIn(0, 100)
        mpv?.setVolume(volumen)
    }

    /** Cambia el encuadre sin reiniciar la reproducción. */
    fun cambiarImagen(modo: AjusteImagen) {
        ajusteImagen = modo
        mpv?.aplicarImagen(modo)
    }

    /** Aplica la pista de subtítulo elegida (o la apaga) y el tamaño. */
    fun aplicarSubtitulo(p: MpvPlayer) {
        val track = subtitulos.firstOrNull { it.language == pistaSub }
        if (track == null) p.disableSubtitles()
        else p.setSubtitle(track.url, track.language, track.label)
        p.setSubtitleScale(escalaSub)
    }

    /** Aplica el idioma de audio elegido; el contenedor trae todas las pistas. */
    fun aplicarAudio(p: MpvPlayer, codigo: String) {
        p.setAudioLanguage(com.xuperclean.core.AudioTracks.preferenceChain(codigo))
    }

    /**
     * Aplica la pista de audio concreta por su id de mpv.
     *
     * Con dos pistas `spa` mpv no distingue latino de castellano, así que se usa la
     * guardada a mano y, si no hay, la posición del `audioInfo` del portal (la primera
     * pista española es latino, igual que en la app original).
     */
    fun aplicarPistaAudio(p: MpvPlayer) {
        val lista = pistasMpv
        if (lista.isEmpty()) return
        val indice =
            if (audioElegido in lista.indices) audioElegido
            else indiceAudioAuto(lista.size, codigosAudio, idiomaAudio)
        val pista = lista.getOrNull(indice) ?: return
        p.setAudioTrack(pista.id)
    }

    /** Cambia de variante conservando la posición (#7). */
    fun aplicarFuente(indice: Int) {
        val fuente = fuentes.getOrNull(indice) ?: return
        reanudarEn = maxOf(posicion, ultimaPosicionValida)
        mpv?.stop()
        mpv = null
        terminado = false
        resolviendo = true
        errorMsg = null
        // Pistas del archivo anterior: los ids de mpv cambian con cada fuente.
        pistasMpv = emptyList()
        streamUrl = fuente.url
        streamHeaders = fuente.headers
        fuenteActual = indice
        alternativas = fuentes.filterIndexed { i, _ -> i != indice }.map { it.url to it.headers }
    }

    /**
     * Reintento desde el bloque de error: misma secuencia probada de [aplicarFuente]
     * (parar mpv y limpiar estado antes de lanzar la siguiente URL). Sin alternativas,
     * se anula la URL y el efecto de resolución vuelve a pedir ticket/fuentes.
     */
    fun reintentar() {
        errorMsg = null
        val siguiente = alternativas.firstOrNull()
        mpv?.stop()
        mpv = null
        terminado = false
        resolviendo = true
        pistasMpv = emptyList()
        if (!isLive) reanudarEn = maxOf(reanudarEn, posicion, ultimaPosicionValida)
        if (siguiente != null) {
            alternativas = alternativas.drop(1)
            val indice = fuentes.indexOfFirst { it.url == siguiente.first }
            if (indice >= 0) fuenteActual = indice
            streamUrl = siguiente.first
            streamHeaders = siguiente.second
        } else {
            streamUrl = null
            intentoResolucion++
        }
    }

    DisposableEffect(payload) {
        onDispose {
            val pos = maxOf(posicion, ultimaPosicionValida)
            guardarProgreso((pos * 1000).toLong(), (duracion * 1000).toLong())
            mpv?.stop()
        }
    }

    // Cuenta atrás de 10 s para pasar al siguiente episodio; «Cancelar» la detiene.
    LaunchedEffect(siguientePendiente) {
        if (siguientePendiente == null) return@LaunchedEffect
        while (cuentaAtras > 0) {
            delay(1000L)
            cuentaAtras -= 1
        }
        val siguiente = siguientePendiente ?: return@LaunchedEffect
        siguientePendiente = null
        onCambiarEpisodio(siguiente)
    }

    // arrancar mpv cuando haya URL + HWND + binario
    LaunchedEffect(streamUrl, hwnd, mpvPath) {
        if (streamUrl == null || hwnd == 0L || mpvPath == null || terminado) return@LaunchedEffect
        if (mpv?.isRunning == true) return@LaunchedEffect
        val player = MpvPlayer(mpvPath, object : MpvPlayer.HostWindow {
            override fun hwnd(): Long = hwnd
        })
        // El IPC de mpv puede tardar un instante en aceptar órdenes tras cargar:
        // reintentar el salto en segundo plano en vez de perder la posición.
        fun seekConReintento(p: MpvPlayer, objetivo: Double) {
            if (p.seekTo(objetivo)) return
            Thread {
                repeat(12) {
                    try { Thread.sleep(250) } catch (_: InterruptedException) { return@Thread }
                    if (!p.isRunning) return@Thread
                    if (p.seekTo(objetivo)) return@Thread
                }
            }.apply { isDaemon = true; name = "mpv-seek-retry" }.start()
        }
        player.onProgress = { pos, dur ->
            if (!arrastrando) posicion = pos
            if (dur > 0) duracion = dur
            if (pos > 0.0 && dur > 0.0) ultimaPosicionValida = pos
            // Autoguardado cada 5 s para no perder el avance si se cierra de golpe.
            if (!isLive && dur > 0 && kotlin.math.abs(pos - ultimoGuardado) >= 5.0) {
                ultimoGuardado = pos
                guardarProgreso((pos * 1000).toLong(), (dur * 1000).toLong())
            }
        }
        player.onPausedChange = { estaPausado ->
            pausado = estaPausado
            if (estaPausado && !isLive && duracion > 0.0) {
                guardarProgreso(
                    (maxOf(posicion, ultimaPosicionValida) * 1000).toLong(),
                    (duracion * 1000).toLong(),
                )
            }
        }
        player.onBuffer = { fin -> bufferedSegundos = fin }
        // mpv publica las pistas al cargar: con el id real se elige la de latino aunque
        // las dos estén etiquetadas `spa`.
        player.onAudioTracks = { lista ->
            pistasMpv = lista
            aplicarPistaAudio(player)
        }
        player.onLoaded = {
            resolviendo = false
            val objetivo = reanudarEn
            if (objetivo > 0.0) {
                seekConReintento(player, objetivo)
                reanudarEn = 0.0
            }
            aplicarSubtitulo(player)
            // La pista exacta manda; el idioma queda como respaldo si mpv solo ve una.
            if (pistasMpv.size > 1) aplicarPistaAudio(player)
            else aplicarAudio(player, idiomaAudio)
        }
        fun tryNext(): Boolean {
            val siguiente = alternativas.firstOrNull() ?: return false
            alternativas = alternativas.drop(1)
            player.stop()
            mpv = null
            // Un fallo de CDN no debe reiniciar la película: se retoma donde iba (#1).
            // Si la nueva fuente murió antes de cargar (posición 0), se conserva el
            // punto de reanudación que ya teníamos.
            if (!isLive) reanudarEn = maxOf(reanudarEn, posicion, ultimaPosicionValida)
            // La fuente en reproducción puede no ser la elegida: reflejarlo en ajustes.
            val indice = fuentes.indexOfFirst { it.url == siguiente.first }
            if (indice >= 0) fuenteActual = indice
            pistasMpv = emptyList()
            streamUrl = siguiente.first
            streamHeaders = siguiente.second
            resolviendo = true
            errorMsg = null
            return true
        }

        player.onEnd = {
            // En directo un EOF suele ser un corte del CDN: probar la siguiente fuente.
            if (isLive) {
                if (!tryNext()) {
                    terminado = true
                    cerrar()
                }
            } else {
                terminado = true
                if (duracion > 0.0) posicion = duracion
                gestionarFin()
            }
        }
        player.onError = {
            if (!tryNext()) {
                terminado = true
                resolviendo = false
                errorMsg = "El stream se detuvo o no está disponible."
            }
        }
        val desde = reanudarEn
        player.start(
            streamUrl!!,
            streamHeaders,
            payload.title,
            desde,
            ajusteImagen,
            com.xuperclean.core.AudioTracks.preferenceChain(idiomaAudio),
        )
        player.setVolume(volumen)
        mpv = player
    }

    // AWT también recibe teclas con foco en SwingPanel; un único dispatcher evita
    // que Espacio active simultáneamente el botón enfocado y la reproducción.
    val onKey = rememberUpdatedState<(java.awt.event.KeyEvent) -> Boolean> { e ->
        val code = e.keyCode
        val handled = code in setOf(
            java.awt.event.KeyEvent.VK_SPACE, java.awt.event.KeyEvent.VK_F11,
            java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.VK_LEFT,
            java.awt.event.KeyEvent.VK_RIGHT, java.awt.event.KeyEvent.VK_UP,
            java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.VK_M,
        )
        if (verAjustes || !window.isActive || e.isAltDown || e.isControlDown || e.isMetaDown) false
        else if (code == java.awt.event.KeyEvent.VK_TAB) {
            keyboardNavigation = true
            showControls()
            false
        } else if (!handled) false
        else {
            if (e.id == java.awt.event.KeyEvent.KEY_RELEASED) {
                showControls()
                when (code) {
                    java.awt.event.KeyEvent.VK_SPACE -> mpv?.togglePause()
                    java.awt.event.KeyEvent.VK_F11 -> toggleFullscreen()
                    java.awt.event.KeyEvent.VK_ESCAPE -> cerrar()
                    java.awt.event.KeyEvent.VK_LEFT -> if (!isLive) mpv?.seekBy(-10)
                    java.awt.event.KeyEvent.VK_RIGHT -> if (!isLive) mpv?.seekBy(10)
                    java.awt.event.KeyEvent.VK_UP -> changeVolume(volumen + 5)
                    java.awt.event.KeyEvent.VK_DOWN -> changeVolume(volumen - 5)
                    java.awt.event.KeyEvent.VK_M -> {
                        if (volumen > 0) { previousVolume = volumen; changeVolume(0) }
                        else changeVolume(previousVolume.coerceAtLeast(5))
                    }
                }
            }
            true
        }
    }
    DisposableEffect(window) {
        val manager = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
        val dispatcher = java.awt.KeyEventDispatcher { onKey.value(it) }
        manager.addKeyEventDispatcher(dispatcher)
        // En pantalla completa la ventana está por encima de todo: si el foco se va a
        // otra aplicación, se suelta el «siempre visible» para que la barra de tareas
        // y las demás ventanas sigan siendo utilizables.
        val oyenteFoco = object : java.awt.event.WindowAdapter() {
            override fun windowActivated(e: java.awt.event.WindowEvent?) {
                DesktopFullscreen.setTopmost(window, true)
            }

            override fun windowDeactivated(e: java.awt.event.WindowEvent?) {
                DesktopFullscreen.setTopmost(window, false)
                showControls()
            }
        }
        window.addWindowListener(oyenteFoco)
        // Traza de los cambios de tamaño/posición de la ventana mientras se reproduce.
        val oyenteVentana = object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent?) {
                trazaUi("ventana redimensionada")
            }

            override fun componentMoved(e: java.awt.event.ComponentEvent?) {
                trazaUi("ventana movida")
            }
        }
        window.addComponentListener(oyenteVentana)
        onDispose {
            manager.removeKeyEventDispatcher(dispatcher)
            window.removeWindowListener(oyenteFoco)
            window.removeComponentListener(oyenteVentana)
            DesktopFullscreen.release(window)
            window.cursor = java.awt.Cursor.getDefaultCursor()
            videoCanvas?.cursor = java.awt.Cursor.getDefaultCursor()
        }
    }
    // mpv es una ventana nativa hija: sus movimientos de ratón no siempre llegan
    // a Compose/AWT. Consultar el puntero cubre también esa superficie sin hooks OS.
    LaunchedEffect(window) {
        var previousPoint: java.awt.Point? = null
        while (true) {
            val point = java.awt.MouseInfo.getPointerInfo()?.location
            if (point != null && point != previousPoint && window.isActive && window.bounds.contains(point)) {
                keyboardNavigation = false
                showControls()
            }
            previousPoint = point
            // Red de seguridad: si la ventana nativa se recrea o se minimiza con la
            // reproducción en marcha, el estado nativo y el de Compose pueden
            // desincronizarse. Se devuelve la ventana a su tamaño normal en vez de
            // dejar la app atrapada en pantalla completa.
            val minimizada = (window as? java.awt.Frame)
                ?.let { (it.extendedState and java.awt.Frame.ICONIFIED) != 0 } == true
            if (fullscreen && (!DesktopFullscreen.isActiveFor(window) || minimizada || !window.isShowing)) {
                toggleFullscreen()
            }
            // Red de seguridad extra: la pantalla completa exclusiva de AWT
            // (`GraphicsDevice.fullScreenWindow`) es la que deja el escritorio
            // secuestrado. Aquí no se usa nunca, pero si AWT llegara a activarla por
            // cualquier vía, se deshace.
            if (windowState.placement == WindowPlacement.Fullscreen &&
                !DesktopFullscreen.isActiveFor(window)
            ) {
                windowState.placement = WindowPlacement.Floating
                trazaUi("vigilancia: placement Fullscreen -> Floating")
            }
            val ahora = System.nanoTime()
            // Si el usuario navega con TAB y deja de pulsar teclas, la barra vuelve
            // a ocultarse: el autoocultado no debe quedar anulado por el foco.
            if (keyboardNavigation && ahora - lastActivity > 5_000_000_000L) {
                keyboardNavigation = false
            }
            val ocultar = !pausado && !resolviendo && errorMsg == null && !verAjustes &&
                !arrastrando && !hoverTop && !hoverBottom && !keyboardNavigation &&
                ahora - lastActivity > 3_000_000_000L
            if (ocultar) controlsVisible = false
            if (pausado || resolviendo || errorMsg != null || verAjustes) controlsVisible = true
            val cursor = if (!controlsVisible && window.isActive) hiddenPlayerCursor else java.awt.Cursor.getDefaultCursor()
            window.cursor = cursor
            videoCanvas?.cursor = cursor
            delay(100)
        }
    }

    // El teclado solo llega a onPreviewKeyEvent si el foco está dentro de este subárbol:
    // el reproductor se queda con el foco al abrirse.
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }

    Column(
        Modifier
            .fillMaxSize()
            .background(XuperColors.Fondo)
            .focusRequester(foco)
            .focusable(),
    ) {
        // Las barras liberan su espacio al ocultarse: no se superponen al HWND.
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(180)) + expandVertically(tween(220), expandFrom = Alignment.Top),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(220), shrinkTowards = Alignment.Top),
        ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .onPointerEvent(PointerEventType.Enter) { hoverTop = true; showControls() }
                .onPointerEvent(PointerEventType.Exit) { hoverTop = false; lastActivity = System.nanoTime() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { cerrar() }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Volver",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                payload.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { showControls(); verAjustes = true }) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Ajustes de reproducción",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (isLive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(end = 12.dp),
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
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        }

        // Barra de «siguiente episodio» fuera del vídeo: mpv es un HWND nativo y
        // Compose no puede dibujar encima.
        siguientePendiente?.let { pendiente ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Siguiente episodio",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        pendiente.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Empieza en $cuentaAtras s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Button(onClick = { iniciarSiguiente() }) {
                    Text("Ver ahora")
                }
                TextButton(onClick = { cancelarSiguiente() }) { Text("Cancelar") }
            }
        }

        // --- vídeo (componente pesado: sin Compose encima)
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(XuperColors.Fondo),
            contentAlignment = Alignment.Center,
        ) {
            val sinVideo = streamUrl == null || mpvPath == null || errorMsg != null

            if (sinVideo) {
                // Sin superficie pesada todavía: aquí el estado sí se puede dibujar
                if (errorMsg != null) {
                    val mensaje = errorMsg ?: ""
                    Box(
                        Modifier
                            .background(XuperColors.Superficie.copy(alpha = 0.94f), XuperShapes.Panel)
                            .padding(16.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "No se pudo reproducir",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                mensaje,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            androidx.compose.material3.Button(onClick = { reintentar() }) {
                                Text("Reintentar")
                            }
                        }
                    }
                } else if (!resolviendo && mpvPath == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Falta el reproductor mpv",
                            style = MaterialTheme.typography.titleMedium,
                            color = XuperColors.Texto,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Windows usa mpv como motor de vídeo y no se incluye en la app " +
                                "por su tamaño. Descárgalo y coloca mpv.exe en esta carpeta:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 40.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            MpvPlayer.rutaSugerida(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                runCatching {
                                    java.awt.Desktop.getDesktop().browse(
                                        java.net.URI("https://mpv.io/installation/"),
                                    )
                                }
                            }) { Text("Descargar mpv") }
                            TextButton(onClick = { mpvIntentos.intValue++ }) {
                                Text("Ya está instalado, reintentar")
                            }
                            TextButton(onClick = {
                                runCatching {
                                    val base = System.getenv("LOCALAPPDATA")
                                        ?: System.getProperty("user.home")
                                    val carpeta = File(base, "Xuper/mpv")
                                    carpeta.mkdirs()
                                    java.awt.Desktop.getDesktop().open(carpeta)
                                }
                            }) { Text("Abrir carpeta") }
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Conectando…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                MpvSurface(
                    modifier = Modifier.fillMaxSize(),
                    onCanvas = { canvas ->
                        videoCanvas = canvas
                        canvas.isFocusable = false
                        hwnd = MpvPlayer.hwndOf(canvas)
                    },
                )
            }
        }

        // --- barra inferior de control
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(180)) + expandVertically(tween(220), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(220), shrinkTowards = Alignment.Bottom),
        ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 900.dp
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .onPointerEvent(PointerEventType.Enter) { hoverBottom = true; showControls() }
                .onPointerEvent(PointerEventType.Exit) { hoverBottom = false; lastActivity = System.nanoTime() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Saltar de capítulo: cruzan de temporada sola (índice plano ordenado).
            if (esEpisodio && !compact) {
                IconButton(onClick = { saltarEpisodio(-1) }) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Episodio anterior",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (!isLive && !compact) {
                IconButton(onClick = { mpv?.seekBy(-10) }) {
                    Icon(
                        Icons.Filled.Replay10,
                        contentDescription = "Retroceder 10 s (←)",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            FilledIconButton(onClick = { mpv?.togglePause() }) {
                Icon(
                    if (pausado) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = if (pausado) "Reproducir (Espacio)" else "Pausar (Espacio)",
                )
            }
            if (!isLive && !compact) {
                IconButton(onClick = { mpv?.seekBy(10) }) {
                    Icon(
                        Icons.Filled.Forward10,
                        contentDescription = "Avanzar 10 s (→)",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (esEpisodio && !compact) {
                IconButton(onClick = { saltarEpisodio(1) }) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Episodio siguiente",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (!isLive && duracion > 0) {
                // Progreso confinado: los ticks de mpv solo recomponen esta barra.
                PlayerProgressBar(
                    posicion = { posicion },
                    duracion = { duracion },
                    bufferedSegundos = { bufferedSegundos },
                    onScrub = { arrastrando = true; posicion = it },
                    onScrubFinished = {
                        val destino = posicion
                        arrastrando = false
                        mpv?.seekTo(destino)
                    },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    if (isLive) "TV en vivo" else "Cargando…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }

            if (!compact) {
            // El encuadre es independiente de la pantalla completa de la ventana.
            TextButton(onClick = { cambiarImagen(ajusteImagen.siguiente()) }) {
                Icon(
                    Icons.Filled.AspectRatio,
                    contentDescription = "Ajuste de imagen",
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(ajusteImagen.etiqueta, style = MaterialTheme.typography.labelMedium)
            }

            }
            IconButton(onClick = {
                if (volumen > 0) { previousVolume = volumen; changeVolume(0) }
                else changeVolume(previousVolume.coerceAtLeast(5))
            }) {
                Icon(
                    if (volumen == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (volumen == 0) "Activar sonido (M)" else "Silenciar (M)",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            if (!compact) Slider(
                value = volumen.toFloat(),
                onValueChange = {
                    changeVolume(it.roundToInt())
                },
                valueRange = 0f..100f,
                modifier = Modifier.width(90.dp),
            )
            IconButton(onClick = { toggleFullscreen() }) {
                Icon(
                    if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription = if (fullscreen) "Salir de pantalla completa (F11)" else "Pantalla completa (F11)",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (!compact) Text(
            "Espacio: pausa   ·   ← →: 10 s   ·   ↑ ↓: volumen   ·   M: silencio   ·   F11: pantalla completa",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
        )
        }
        }
        }
    }

    if (verAjustes) {
        DesktopSettingsDialog(
            audios = audios,
            idiomaAudio = idiomaAudio,
            pistasAudio = etiquetasDeAudio(codigosAudio, pistasMpv)
                .mapIndexed { i, etiqueta -> i to etiqueta },
            audioAuto = indiceAudioAuto(pistasMpv.size, codigosAudio, idiomaAudio),
            // Un índice guardado de otra variante puede no existir: se muestra como auto.
            audioElegido = if (audioElegido in pistasMpv.indices) audioElegido else -1,
            onAudioPista = { indice ->
                audioElegido = indice
                com.xuperclean.desktop.data.DesktopWatchStore.saveAudioIndex(idContenido, indice)
                mpv?.let { p -> aplicarPistaAudio(p) }
            },
            subtitulos = subtitulos,
            pistaSub = pistaSub,
            escalaSub = escalaSub,
            ajusteImagen = ajusteImagen,
            onAudio = {
                idiomaAudio = it
                com.xuperclean.desktop.data.DesktopWatchStore.audioLanguage = it
                mpv?.let { p -> aplicarAudio(p, it) }
            },
            onSubtitulo = {
                pistaSub = it
                mpv?.let { p -> aplicarSubtitulo(p) }
            },
            onEscala = {
                escalaSub = it
                com.xuperclean.desktop.data.DesktopWatchStore.subtitleScale = it
                mpv?.setSubtitleScale(it)
            },
            onAjusteImagen = { cambiarImagen(it) },
            onDismiss = { verAjustes = false },
        )
    }
}

/** Primer Canvas de la ventana (la superficie del vídeo), para la traza. */
private fun lienzoDeVideo(componente: java.awt.Component): java.awt.Canvas? {
    if (componente is java.awt.Canvas) return componente
    if (componente is java.awt.Container) {
        for (hijo in componente.components) lienzoDeVideo(hijo)?.let { return it }
    }
    return null
}

private val hiddenPlayerCursor: java.awt.Cursor by lazy {
    java.awt.Toolkit.getDefaultToolkit().createCustomCursor(
        java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB),
        java.awt.Point(0, 0),
        "player-hidden",
    )
}

/**
 * Pista de la barra de avance con el tramo ya descargado.
 *
 * El gris representa lo que está en caché (se puede avanzar sin cortes) y el violeta
 * lo reproducido. En VOD largos el tramo gris es fino: es proporcional al búfer real.
 */
/** Barra de progreso: lee posición/duración/búfer dentro para confinar la recomposición de los ticks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerProgressBar(
    posicion: () -> Double,
    duracion: () -> Double,
    bufferedSegundos: () -> Double,
    onScrub: (Double) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dur = duracion()
    val pos = posicion()
    Text(
        formatearTiempo(pos),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Slider(
        value = pos.toFloat().coerceIn(0f, dur.toFloat()),
        onValueChange = { onScrub(it.toDouble()) },
        onValueChangeFinished = onScrubFinished,
        valueRange = 0f..dur.toFloat().coerceAtLeast(1f),
        // Tramo descargado en gris detrás del avance real.
        track = { estado ->
            val rango = estado.valueRange
            val total = (rango.endInclusive - rango.start).coerceAtLeast(1f)
            PistaConBuffer(
                fraccionReproducida = (estado.value - rango.start) / total,
                fraccionBuffer = ((bufferedSegundos() - rango.start) / total).toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        modifier = modifier,
    )
    Text(
        formatearTiempo(dur),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PistaConBuffer(
    fraccionReproducida: Float,
    fraccionBuffer: Float,
    modifier: Modifier = Modifier,
) {
    val primario = XuperColors.Telon
    val grisBuffer = XuperColors.HairlineFuerte
    val pista = XuperColors.Hairline
    val f = fraccionReproducida.coerceIn(0f, 1f)
    val fb = fraccionBuffer.coerceIn(0f, 1f).coerceAtLeast(f)
    Box(
        modifier
            .height(4.dp)
            .clip(XuperShapes.Badge)
            .background(pista),
    ) {
        Box(Modifier.fillMaxWidth(fb).fillMaxHeight().background(grisBuffer))
        Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(primario))
    }
}

private fun formatearTiempo(segundos: Double): String {
    if (segundos <= 0 || segundos.isNaN() || segundos.isInfinite()) return "00:00"
    val total = segundos.toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** Ajustes en reproducción: audio, subtítulos, tamaño e imagen. */
@Composable
private fun DesktopSettingsDialog(
    audios: List<com.xuperclean.core.AudioTrack>,
    idiomaAudio: String,
    pistasAudio: List<Pair<Int, String>>,
    audioAuto: Int,
    audioElegido: Int,
    onAudioPista: (Int) -> Unit,
    subtitulos: List<SubtitleTrack>,
    pistaSub: String?,
    escalaSub: Float,
    ajusteImagen: AjusteImagen,
    onAudio: (String) -> Unit,
    onSubtitulo: (String?) -> Unit,
    onEscala: (Float) -> Unit,
    onAjusteImagen: (AjusteImagen) -> Unit,
    onDismiss: () -> Unit,
) {
    // El vídeo mpv es un componente pesado AWT: cualquier capa Compose dibujada
    // dentro de la ventana principal queda tapada por el vídeo. Por eso los
    // ajustes viven en una ventana propia (hija de la principal) con ComposePanel.
    val audiosS = rememberUpdatedState(audios)
    val idiomaAudioS = rememberUpdatedState(idiomaAudio)
    val pistasAudioS = rememberUpdatedState(pistasAudio)
    val audioAutoS = rememberUpdatedState(audioAuto)
    val audioElegidoS = rememberUpdatedState(audioElegido)
    val onAudioPistaS = rememberUpdatedState(onAudioPista)
    val subtitulosS = rememberUpdatedState(subtitulos)
    val pistaSubS = rememberUpdatedState(pistaSub)
    val escalaSubS = rememberUpdatedState(escalaSub)
    val ajusteImagenS = rememberUpdatedState(ajusteImagen)
    val onAudioS = rememberUpdatedState(onAudio)
    val onSubtituloS = rememberUpdatedState(onSubtitulo)
    val onEscalaS = rememberUpdatedState(onEscala)
    val onAjusteImagenS = rememberUpdatedState(onAjusteImagen)
    val onDismissS = rememberUpdatedState(onDismiss)

    val altoInicial = remember {
        val nAudio = maxOf(pistasAudio.size, audios.size)
        240 + (if (nAudio > 1) 24 + nAudio * 48 + 40 else 0) +
            (if (subtitulos.isNotEmpty()) 120 + subtitulos.size * 48 else 40) +
            24 + AjusteImagen.entries.size * 48
    }.coerceIn(320, 640)

    DisposableEffect(Unit) {
        val owner = java.awt.Window.getWindows()
            .filterIsInstance<java.awt.Frame>()
            .firstOrNull { it.isVisible && it.title == "Xuper" }

        val panel = androidx.compose.ui.awt.ComposePanel().apply {
            preferredSize = java.awt.Dimension(544, altoInicial)
            setContent {
                XuperTheme {
                    SettingsCard(
                        audios = audiosS.value,
                        idiomaAudio = idiomaAudioS.value,
                        pistasAudio = pistasAudioS.value,
                        audioAuto = audioAutoS.value,
                        audioElegido = audioElegidoS.value,
                        onAudioPista = { onAudioPistaS.value(it) },
                        subtitulos = subtitulosS.value,
                        pistaSub = pistaSubS.value,
                        escalaSub = escalaSubS.value,
                        ajusteImagen = ajusteImagenS.value,
                        onAudio = { onAudioS.value(it) },
                        onSubtitulo = { onSubtituloS.value(it) },
                        onEscala = { onEscalaS.value(it) },
                        onAjusteImagen = { onAjusteImagenS.value(it) },
                        onDismiss = { onDismissS.value() },
                    )
                }
            }
        }

        val dialog = javax.swing.JDialog(owner, "Reproducción", false).apply {
            isUndecorated = true
            contentPane = panel
            defaultCloseOperation = javax.swing.WindowConstants.DISPOSE_ON_CLOSE
            addWindowListener(object : java.awt.event.WindowAdapter() {
                override fun windowClosing(e: java.awt.event.WindowEvent?) {
                    onDismissS.value()
                }
            })
            rootPane.registerKeyboardAction(
                { onDismissS.value() },
                javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW,
            )
            pack()
            if (owner != null) {
                setLocation(
                    owner.x + (owner.width - width) / 2,
                    owner.y + (owner.height - height) / 2,
                )
            } else {
                setLocationRelativeTo(null)
            }
            isVisible = true
        }
        onDispose { dialog.dispose() }
    }
}

/** Contenido del panel de ajustes (compartido por la ventana). */
@Composable
private fun SettingsCard(
    audios: List<com.xuperclean.core.AudioTrack>,
    idiomaAudio: String,
    pistasAudio: List<Pair<Int, String>>,
    audioAuto: Int,
    audioElegido: Int,
    onAudioPista: (Int) -> Unit,
    subtitulos: List<SubtitleTrack>,
    pistaSub: String?,
    escalaSub: Float,
    ajusteImagen: AjusteImagen,
    onAudio: (String) -> Unit,
    onSubtitulo: (String?) -> Unit,
    onEscala: (Float) -> Unit,
    onAjusteImagen: (AjusteImagen) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text("Reproducción", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            // unslop-anything-ignore unvirtualized-list
            Column(
                Modifier
                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (pistasAudio.isNotEmpty()) {
                    // Pistas reales del contenedor: dos `spa` solo se distinguen por
                    // posición, así que se numeran en vez de repetir «Español».
                    Text("Audio", style = MaterialTheme.typography.titleSmall)
                    pistasAudio.forEachIndexed { i, (_, etiqueta) ->
                        val activa = if (audioElegido >= 0) audioElegido == i else i == audioAuto
                        androidx.compose.material3.FilterChip(
                            selected = activa,
                            onClick = { onAudioPista(i) },
                            label = { Text(etiqueta) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else if (audios.size > 1) {
                    Text("Audio", style = MaterialTheme.typography.titleSmall)
                    audios.forEach { pista ->
                        androidx.compose.material3.FilterChip(
                            selected = pista.code == idiomaAudio,
                            onClick = { onAudio(pista.code) },
                            label = { Text(pista.label) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                // Encuadre del vídeo: los modos habituales de cualquier reproductor.
                Text("Imagen", style = MaterialTheme.typography.titleSmall)
                AjusteImagen.entries.forEach { modo ->
                    androidx.compose.material3.FilterChip(
                        selected = modo == ajusteImagen,
                        onClick = { onAjusteImagen(modo) },
                        label = { Text(modo.etiqueta) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (subtitulos.isNotEmpty()) {
                    Text("Subtítulos", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.material3.FilterChip(
                        selected = pistaSub == null,
                        onClick = { onSubtitulo(null) },
                        label = { Text("Desactivados") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    subtitulos.forEach { t ->
                        androidx.compose.material3.FilterChip(
                            selected = pistaSub == t.language,
                            onClick = { onSubtitulo(t.language) },
                            label = { Text(t.label) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        "Tamaño · ${(escalaSub * 100).toInt()} %",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Slider(
                        value = escalaSub,
                        onValueChange = onEscala,
                        valueRange = 0.7f..1.8f,
                        steps = 10,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Versión visible: sin ella es imposible saber si se está probando la
                // build recién instalada o una copia antigua de otra carpeta.
                Text(
                    "Xuper " + (System.getProperty("xuper.version") ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cerrar") }
            }
        }
    }
}


/** Códigos del `audioInfo` en orden y SIN deduplicar: cada uno es una pista del TS. */
private fun codigosDeAudio(audioInfo: String?): List<String> {
    if (audioInfo.isNullOrBlank()) return emptyList()
    return audioInfo.split(',', ';', '/', '|')
        .mapNotNull { com.xuperclean.core.AudioTracks.normalize(it) }
}

/**
 * Etiqueta de cada pista de audio de mpv, en el orden del contenedor.
 *
 * El portal publica los códigos ISO en el mismo orden que las pistas del `_media.ts`,
 * así que la posición decide: dos pistas `spa` se muestran como «Español» y
 * «Español 2», igual que en la app móvil.
 */
private fun etiquetasDeAudio(
    codigos: List<String>,
    pistas: List<com.xuperclean.desktop.player.MpvAudioTrack>,
): List<String> {
    val normalizados = codigos.mapNotNull { com.xuperclean.core.AudioTracks.normalize(it) }
    return pistas.mapIndexed { i, pista ->
        val codigo = normalizados.getOrNull(i) ?: com.xuperclean.core.AudioTracks.normalize(pista.lang)
        val total = normalizados.count { it == codigo && codigo != null }.let { if (it == 0) 1 else it }
        val ocurrencia = normalizados.take(i + 1).count { it == codigo && codigo != null }.let { if (it == 0) 1 else it }
        when {
            codigo != null -> com.xuperclean.core.AudioTracks.labelForTrack(normalizados, i, total, ocurrencia)
            !pista.title.isNullOrBlank() -> pista.title!!.trim()
            pista.lang != null -> com.xuperclean.core.AudioTracks.label(pista.lang)
            else -> "Pista ${i + 1}"
        }
    }
}

/**
 * Índice de audio de la preferencia guardada, leído del `audioInfo` del título.
 *
 * Sin coincidencia se usa la primera pista, igual que la app original.
 */
private fun indiceAudioAuto(
    cuantas: Int,
    codigos: List<String>,
    idioma: String,
): Int {
    if (cuantas <= 0) return 0
    for (codigo in com.xuperclean.core.AudioTracks.preferenceChain(idioma)) {
        val i = codigos.indexOf(codigo)
        if (i >= 0 && i < cuantas) return i
    }
    return 0
}
