package com.xuperclean.tv.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Surface
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.OutlinedButton
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperMeta
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.tituloLimpio
import com.xuperclean.core.tmdb.TmdbEpisode
import com.xuperclean.core.tmdb.TmdbEpisodeMap
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.ui.XuperDetailScrim
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.core.fixDisplayText
import com.xuperclean.tv.data.WatchStore
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.tv.ui.CatalogHeader
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.tv.ui.common.PosterImage
import com.xuperclean.core.ui.ImagenRemote
import com.xuperclean.core.ui.UiState
import com.xuperclean.tv.ui.common.rememberAsync
import com.xuperclean.tv.ui.player.PlayerPayload
import com.xuperclean.tv.ui.theme.tvCardColors
import com.xuperclean.tv.ui.theme.tvFocusBorder
import com.xuperclean.tv.ui.theme.tvChipColors


@Composable
fun DetailScreen(
    asset: VodAsset,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
    onClose: () -> Unit,
    /**
     * Temporada jugada dentro del reproductor (contentId de su asset): al saltar
     * episodios y cruzar de temporada, al volver la ficha se coloca en la que se
     * estaba viendo, no en la que se abrió (#3 de la ronda de feedback).
     */
    jugadaTemporadaId: String? = null,
) {
    // La temporada elegida se guarda por id: al abrir el reproductor la ficha sale de
    // la composición y con un `remember` simple se perdía, así que al volver se caía a
    // T1 (feedback de usuario: «poco intuitivo»). Con el id guardable se vuelve a la
    // misma temporada en la que estaba el usuario.
    var temporadaSelId by rememberSaveable(asset.contentId) { mutableStateOf(asset.contentId) }

    val temporadas = rememberAsync("seasons-${asset.contentId}", inicial = {
        if (asset.isSeries) XuperRepository.seasonsForCachedPeek(asset) else null
    }) {
        if (asset.isSeries) XuperRepository.seasonsFor(asset) else emptyList()
    }

    // La temporada jugada en el reproductor manda sobre la abierta: se aplica una
    // sola vez por jugada, así una selección manual posterior no se pisa.
    var jugadaAplicada by rememberSaveable(asset.contentId) { mutableStateOf<String?>(null) }
    LaunchedEffect(jugadaTemporadaId, temporadas) {
        val id = jugadaTemporadaId ?: return@LaunchedEffect
        if (id == jugadaAplicada) return@LaunchedEffect
        val lista = (temporadas as? UiState.Ready)?.value.orEmpty()
        val mia = id == asset.contentId || lista.any { e ->
            e.asset.contentId == id || e.variantes.any { v -> v.contentId == id }
        }
        if (mia) {
            temporadaSelId = id
            jugadaAplicada = id
        }
    }

    // La temporada real: la entrada guardada (o alguna de sus copias); el asset
    // original mientras las temporadas aún no se conocen.
    val actual = remember(asset, temporadas, temporadaSelId) {
        val lista = (temporadas as? UiState.Ready)?.value.orEmpty()
        val sel = lista.firstOrNull { entrada ->
            entrada.asset.contentId == temporadaSelId ||
                entrada.variantes.any { it.contentId == temporadaSelId }
        }
        sel?.asset ?: asset
    }
    val isSeries = actual.isSeries
    val type = if (isSeries) "0" else "1"

    // Contador de reintentos: al cambiar, la clave de rememberAsync recarga la ficha.
    var intento by remember { mutableIntStateOf(0) }
    when (val state = rememberAsync(
        "detail-${actual.contentId}-$intento",
        inicial = { XuperRepository.itemDataCachedPeek(actual.contentId, type) },
    ) {
        XuperRepository.itemData(actual.contentId, type)
    }) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Detail)
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        is UiState.Ready -> {
            val full = state.value
            // Memoizado: `toVodAsset()` crea una instancia nueva en cada recomposición
            // y rompía el skip de los hijos que reciben el asset.
            val data = remember(full, asset.posterList) {
                full.toVodAsset().let { base ->
                    // completar con lo que ya sabíamos del catálogo (posters, tags)
                    if (base.posterList.isEmpty()) base.copy(posterList = asset.posterList) else base
                }
            }
            val listaTemporadas = (temporadas as? UiState.Ready)?.value.orEmpty()
            // Copias de la temporada abierta: la entrada del grupo y sus variantes.
            val copias = remember(listaTemporadas, actual.contentId) {
                listaTemporadas.firstOrNull { entrada ->
                    entrada.asset.contentId == actual.contentId ||
                        entrada.variantes.any { it.contentId == actual.contentId }
                }.let { entrada ->
                    entrada?.let { listOf(it.asset) + it.variantes }.orEmpty()
                        .filter { it.contentId != actual.contentId }
                }
            }
            val fusion = rememberAsync(
                "episodes-${actual.contentId}-${copias.joinToString(",") { it.contentId }}",
            ) {
                XuperRepository.episodiosDeTemporada(full, copias)
            }
            // Mientras se fusionan las copias se pinta la temporada abierta tal cual: el
            // recuento solo puede crecer, así que no hay saltos ni episodios que se pierdan.
            val episodios = (fusion as? UiState.Ready)?.value
                ?: full.simpleProgramList.map { SeasonEpisode(it, actual) }
            // TMDB: título/sinopsis en español, póster y episodios con captura.
            // Best-effort: mientras carga (o sin credencial) se ve la ficha del portal.
            val tmdbState = rememberAsync(
                "tmdb-${actual.contentId}",
                inicial = { XuperRepository.enrichCachedPeek(actual) },
            ) {
                XuperRepository.enrich(actual)
            }
            val tmdb = (tmdbState as? UiState.Ready)?.value
            val tmdbCargando = tmdbState is UiState.Loading
            DetailContent(
                asset = data,
                episodios = episodios,
                isSeries = isSeries,
                temporadas = listaTemporadas,
                tmdb = tmdb,
                tmdbCargando = tmdbCargando,
                onSelectSeason = { temporadaSelId = it.contentId },
                onPlay = onPlay,
                onOpenAsset = onOpenAsset,
            )
        }
    }
}

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun DetailContent(
    asset: VodAsset,
    episodios: List<SeasonEpisode>,
    isSeries: Boolean,
    temporadas: List<SeasonEntry>,
    tmdb: TmdbInfo? = null,
    tmdbCargando: Boolean = false,
    onSelectSeason: (VodAsset) -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
) {
    // El episodio puede venir de la copia original (nombre en otro idioma): el
    // reproductor muestra el nombre de la temporada que ve el usuario.
    // Cada capítulo vive en una copia concreta (la doblada o la original), así que la
    // temporada y el nombre visible se toman de la ficha y no del nombre del asset.
    // El alias identifica la serie aunque cada temporada cambie de doblaje.
    val serieKey = remember(temporadas) {
        temporadas.firstNotNullOfOrNull { entrada ->
            entrada.asset.alias?.takeIf { it.isNotBlank() }
        }?.let { SeriesGrouping.baseName(it) }
    }
    val temporadaPorCopia = remember(temporadas) {
        buildMap {
            temporadas.forEach { entrada ->
                put(entrada.asset.contentId, entrada)
                entrada.variantes.forEach { put(it.contentId, entrada) }
            }
        }
    }
    // La ficha manda: la copia abierta puede ser la original (nombre en otro idioma) y
    // no llevar la temporada en el nombre.
    val entradaActual = temporadaPorCopia[asset.contentId]
    val nombreVisible = SeriesGrouping.searchTitle(entradaActual?.asset?.name ?: asset.name)
    // TMDB manda cuando coincide: título canónico en español y sin sufijos crudos.
    val tituloVisible = tmdb?.tituloVisible(nombreVisible) ?: nombreVisible
    // Sinopsis: TMDB (siempre español) antes que la del portal; «N/A» = sin sinopsis.
    val sinopsis = tmdb?.sinopsisUtil
        ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
    // Póster de TMDB delante del del portal (mismo mecanismo de candidata fallback).
    val dataHero = remember(asset, tmdb, tmdbCargando) {
        val url = tmdb?.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
        when {
            url != null -> asset.copy(
                posterList = listOf(Poster(fileUrl = url, fileType = "poster")) +
                    asset.posterList.filterNot { it.fileUrl == url },
            )
            tmdbCargando -> asset.copy(posterList = emptyList())
            else -> asset
        }
    }
    // Capturas, títulos y sinopsis de episodios por número (TMDB).
    val episodiosTmdb = remember(tmdb) { TmdbEpisodeMap.from(tmdb) }
    val temporadaActual = entradaActual?.number
        ?: SeriesGrouping.seasonOf(asset)
    val reproducir: (PlayerPayload) -> Unit = { destino ->
        onPlay(
            when (destino) {
                is PlayerPayload.Episode -> {
                    val entrada = temporadaPorCopia[destino.asset.contentId]
                    destino.copy(
                        tituloSerie = tituloVisible,
                        temporada = entrada?.number,
                        serieKey = serieKey,
                    )
                }
                else -> destino
            },
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val separacionEp = 12.dp
    // Tarjetas más anchas (3 columnas en TV): la captura 16:9 y la sinopsis caben
    // legibles; antes la rejilla de 130 dp dejaba la imagen en 0 px y solo cabía texto.
    val columnasEp = ((maxWidth - 64.dp + separacionEp) / (200.dp + separacionEp)).toInt().coerceAtLeast(2)
    val anchoEp = (maxWidth - 64.dp - separacionEp * (columnasEp - 1)) / columnasEp
    val filasEp = remember(episodios, columnasEp) { episodios.chunked(columnasEp) }
    // Progreso por episodio en una sola lectura del historial (sin releer por tarjeta):
    // alimenta la barrita de avance, la marca de visto y el «siguiente episodio».
    val progresoEps = remember(episodios, WatchStore.version) {
        if (isSeries) WatchStore.porEpisodio() else emptyMap()
    }
    val siguienteId = remember(episodios, progresoEps) {
        WatchHistory.siguienteSinVer(episodios.map { it.episode.contentId }, progresoEps)
    }
    val siguienteEpisodio = remember(episodios, siguienteId) {
        episodios.firstOrNull { it.episode.contentId == siguienteId } ?: episodios.firstOrNull()
    }
    val chipColors = tvChipColors()
    // Scroll guardable (vuelve a la misma posición al volver del reproductor) y foco
    // inicial en «Reproducir»: sin peticiones, el foco caería en orden de composición.
    val listState = rememberLazyListState()
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    // Fila de episodios con el foco y si el foco está en los chips de temporada:
    // alimentan la salida «arriba» de abajo (ver onPreviewKeyEvent en LazyColumn).
    val alcanceArriba = rememberCoroutineScope()
    var filaFoco by remember { mutableIntStateOf(-1) }
    var enChips by remember { mutableStateOf(false) }
    val chipsFocus = remember { FocusRequester() }
    // Índice del item de temporadas en la columna (header=0, sinopsis?, temporadas).
    val indiceTemporadas = if (sinopsis.isNullOrEmpty()) 1 else 2
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            // Salida hacia arriba desde la primera fila de episodios (o desde los chips):
            // el hero/chips están fuera de pantalla y la LazyColumn ni los compone, así
            // que la búsqueda de foco no tiene a dónde ir. Subimos la lista al destino
            // y pedimos el foco cuando su nodo vuelva a existir. Desde filas inferiores
            // el movimiento normal entre filas no se toca.
            if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) {
                val destino: Pair<Int, FocusRequester>? = when {
                    enChips -> 0 to playFocus
                    filaFoco == 0 && temporadas.size > 1 -> indiceTemporadas to chipsFocus
                    filaFoco == 0 -> 0 to playFocus
                    else -> null
                }
                if (destino != null) {
                    alcanceArriba.launch {
                        listState.scrollToItem(destino.first)
                        repeat(40) {
                            if (runCatching { destino.second.requestFocus() }.isSuccess) return@launch
                            delay(16)
                        }
                    }
                    true
                } else {
                    false
                }
            } else {
                false
            }
        },
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "header", contentType = "detail-header") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(320.dp),
            ) {
                PosterImage(asset = dataHero, modifier = Modifier.fillMaxSize(), light = false)
                Box(Modifier.matchParentSize().background(XuperDetailScrim))
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(32.dp),
                ) {
                    Text(
                        text = tituloVisible,
                        style = xuperType().heroSmall,
                        color = XuperColors.Texto,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    MetaLine(asset, tmdb)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val primero = siguienteEpisodio
                        Button(
                            modifier = Modifier.focusRequester(playFocus),
                            colors = ButtonDefaults.colors(
                                containerColor = XuperColors.Marfil,
                                contentColor = XuperColors.SobreMarfil,
                                focusedContainerColor = XuperColors.Marfil,
                                focusedContentColor = XuperColors.SobreMarfil,
                                pressedContainerColor = XuperColors.Marfil,
                                pressedContentColor = XuperColors.SobreMarfil,
                            ),
                            onClick = {
                                if (isSeries) {
                                    primero?.let {
                                        reproducir(PlayerPayload.Episode(it.season, it.episode))
                                    }
                                } else {
                                    onPlay(PlayerPayload.Vod(dataHero.copy(name = tituloVisible)))
                                }
                            },
                            enabled = !isSeries || primero != null,
                        ) {
                            Text(
                                if (isSeries) {
                                    "Reproducir T${temporadaActual ?: 1} " +
                                        "E${primero?.episode?.seriesNumber ?: 1}"
                                } else {
                                    "Reproducir"
                                },
                            )
                        }
                    }
                }
            }
        }

        // Sinopsis junto al hero, antes de temporadas y episodios: es lo primero que
        // se lee al decidir si merece la pena darle al play (TMDB si hay match).
        if (!sinopsis.isNullOrEmpty()) {
            item(key = "sinopsis", contentType = "synopsis") {
                Column(Modifier.padding(horizontal = 32.dp)) {
                    val t = xuperType()
                    Text(
                        "Sinopsis",
                        style = t.section,
                        color = XuperColors.Texto,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        sinopsis,
                        style = t.body,
                        color = XuperColors.TextoSecundario,
                    )
                }
            }
        }

        if (isSeries && temporadas.size > 1) {
            item(key = "temporadas", contentType = "seasons-row") {
                Column {
                    CatalogHeader("Temporadas")
                    LazyRow(
                        modifier = Modifier
                            .focusRequester(chipsFocus)
                            .onFocusChanged { if (it.hasFocus) enChips = true },
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(temporadas, key = { it.asset.contentId }, contentType = { "season-chip" }) { temporada ->
                            FilterChip(
                                selected = temporada.number == (temporadaActual ?: 1),
                                onClick = { onSelectSeason(temporada.asset) },
                                colors = chipColors,
                                content = { TvText(temporada.label) },
                            )
                        }
                    }
                }
            }
        }

        if (isSeries && episodios.isNotEmpty()) {
            item(key = "episodes-header", contentType = "section-header") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CatalogHeader("Episodios")
                    Text(
                        "T${temporadaActual ?: 1} · ${episodios.size} episodios",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            itemsIndexed(
                filasEp,
                key = { _, eps -> eps.firstOrNull()?.episode?.contentId ?: "ep-row" },
                contentType = { _, _ -> "ep-row" },
            ) { fila, eps ->
                // Al enfocar cualquier tarjeta se asegura de que la fila quede a la vista,
                // también al subir con el D-pad desde filas inferiores.
                val bring = remember(fila) { BringIntoViewRequester() }
                val alcance = rememberCoroutineScope()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bring)
                        .padding(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(separacionEp),
                ) {
                    eps.forEachIndexed { columna, ep ->
                        Box(Modifier.width(anchoEp)) {
                            EpisodeCard(
                                ep = ep,
                                indice = fila * columnasEp + columna + 1,
                                progreso = progresoEps[ep.episode.contentId],
                                esSiguiente = ep.episode.contentId == siguienteId,
                                enriquecido = episodiosTmdb.buscar(
                                    ep.episode.seriesNumber,
                                    fila * columnasEp + columna + 1,
                                ),
                                onPlay = reproducir,
                                modifier = Modifier.onFocusChanged { foco ->
                                    if (foco.isFocused) {
                                        filaFoco = fila
                                        enChips = false
                                        alcance.launch { bring.bringIntoView() }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }


        item(key = "relacionados", contentType = "related-row") {
            RelatedRow(asset, onOpenAsset, reproducir)
        }
    }
    }
}

@Composable
private fun MetaLine(asset: VodAsset, tmdb: TmdbInfo? = null) {
    // Formatear una sola vez por asset (la línea se recompone con el foco y el scroll).
    // TMDB manda en nota y año cuando hay match; el resto sale del portal.
    val partes = remember(asset, tmdb) { XuperMeta.partesFicha(asset, tmdb) }
    if (partes.isNotEmpty()) {
        Text(
            text = partes.joinToString("  ·  "),
            style = xuperType().meta,
            color = XuperColors.TextoSecundario,
        )
    }
}

/**
 * Tarjeta de episodio: número fiable (`seriesNumber`); título solo si el portal trae
 * uno limpio (`tituloLimpio`, el nombre crudo tipo `Serie T1_1` se descarta). Debajo,
 * barrita de avance si hay progreso; «Visto» si está terminado y chip «Siguiente» en
 * el primer episodio sin ver.
 */
@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun EpisodeCard(
    ep: SeasonEpisode,
    indice: Int,
    progreso: WatchProgress?,
    esSiguiente: Boolean,
    enriquecido: TmdbEpisode? = null,
    onPlay: (PlayerPayload) -> Unit,
    modifier: Modifier = Modifier,
) {
    val numero = ep.episode.seriesNumber?.takeIf { it > 0 } ?: indice
    val titulo = enriquecido?.titulo?.trim()?.takeIf { it.isNotEmpty() }
        ?: ep.episode.tituloLimpio
    val sinopsis = enriquecido?.sinopsisUtil
    val imagen = enriquecido?.imagenUrl?.takeIf { it.isNotBlank() }
    val visto = WatchHistory.isWatched(progreso)
    val fraccion = progreso?.fraction?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    Surface(
        onClick = {
            onPlay(PlayerPayload.Episode(ep.season, ep.episode))
        },
        colors = tvCardColors(),
        shape = ClickableSurfaceDefaults.shape(shape = MaterialTheme.shapes.medium),
        border = tvFocusBorder(),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(
                min = when {
                    imagen != null -> 204.dp
                    sinopsis != null -> 112.dp
                    else -> 84.dp
                },
            ),
    ) {
        Box(Modifier.fillMaxWidth()) {
            // Sin weight/fillMaxSize: la tarjeta vive en FlowRow con altura no acotada y
            // el texto quedaba con altura 0 debajo de la captura (invisible en pantalla).
            Column(Modifier.fillMaxWidth()) {
                if (imagen != null) {
                    ImagenRemote(
                        url = imagen,
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentDescription = "Captura del episodio $numero",
                        shape = RoundedCornerShape(0.dp),
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        "Episodio $numero",
                        style = MaterialTheme.typography.labelMedium,
                        color = XuperColors.TextoApagado,
                        maxLines = 1,
                    )
                    Text(
                        titulo ?: numero.toString(),
                        style = if (titulo != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
                        color = XuperColors.Texto,
                        maxLines = 1,
                    )
                    if (sinopsis != null) {
                        Text(
                            sinopsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = XuperColors.TextoSecundario,
                            maxLines = 2,
                        )
                    }
                }
            }
            // Insignias arriba a la derecha: siguiente o visto (excluyentes).
            when {
                esSiguiente -> Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        "Siguiente",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                visto -> Text(
                    "Visto ✓",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .semantics { contentDescription = "Visto" },
                )
            }
            if (fraccion > 0f && !visto) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraccion)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

/** "Relacionados": searchByContent con el contentId del título. */
@Composable
private fun RelatedRow(asset: VodAsset, onOpenAsset: (VodAsset) -> Unit, onPlay: (PlayerPayload) -> Unit) {
    when (val state = rememberAsync("related-${asset.contentId}") {
        XuperRepository.related(asset.contentId)
    }) {
        is UiState.Ready -> {
            val items = remember(state.value, asset.contentId) {
                SeriesGrouping.searchResults(
                    state.value.searchItemList.flatMap { it.itemList }
                        .map { it.toVodAsset() },
                ).map { it.cardAsset }
                    .filter { rel ->
                        rel.contentId != asset.contentId &&
                            !(asset.isSeries && rel.isSeries && SeriesGrouping.sameSeries(asset, rel))
                    }
                    .take(12)
            }
            if (items.isNotEmpty()) {
                CatalogHeader("Relacionados")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.contentId }, contentType = { "related" }) { rel ->
                        Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                onClick = { onOpenAsset(rel) },
                                modifier = Modifier.fillMaxWidth().aspectRatio(2f/3f),
                                border = tvFocusBorder(),
                            ) {
                                PosterImage(asset = rel, modifier = Modifier.fillMaxSize(), showTitle = false, light = true)
                            }
                            Text(rel.name.fixDisplayText(), style = MaterialTheme.typography.bodyMedium, color = XuperColors.Texto, maxLines = 2)
                        }
                    }
                }
            }
        }
        else -> Unit // relacionados son best-effort: sin estado visible
    }
}
