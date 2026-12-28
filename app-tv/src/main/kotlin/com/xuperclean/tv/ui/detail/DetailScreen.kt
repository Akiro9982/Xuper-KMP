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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Surface
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.xuperType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.presentation.mediaDetail
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.ui.detail.XuperEpisodeCard
import com.xuperclean.core.ui.detail.XuperMetaLine
import com.xuperclean.core.ui.detail.XuperSeasonSelector
import com.xuperclean.core.ui.detail.XuperSynopsis
import com.xuperclean.core.ui.XuperDetailScrim
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.core.fixDisplayText
import com.xuperclean.tv.data.WatchStore
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.tv.ui.CatalogHeader
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.tv.ui.common.PosterImage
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
                "episodes-${actual.contentId}-${full.contentId}-${copias.joinToString(",") { it.contentId }}",
            ) {
                if (full.contentId == actual.contentId) {
                    XuperRepository.episodiosDeTemporada(full, copias)
                } else {
                    emptyList()
                }
            }
            // Mientras se fusionan las copias se pinta la temporada abierta tal cual: el
            // recuento solo puede crecer, así que no hay saltos ni episodios que se pierdan.
            val episodios = (fusion as? UiState.Ready)?.value?.takeIf { it.isNotEmpty() }
                ?: full.simpleProgramList.map { SeasonEpisode(it, data) }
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
    temporadas: List<SeasonEntry>,
    tmdb: TmdbInfo? = null,
    tmdbCargando: Boolean = false,
    onSelectSeason: (VodAsset) -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val separacionEp = 12.dp
    // Tarjetas más anchas (3 columnas en TV): la captura 16:9 y la sinopsis caben
    // legibles; antes la rejilla de 130 dp dejaba la imagen en 0 px y solo cabía texto.
    val columnasEp = ((maxWidth - 64.dp + separacionEp) / (200.dp + separacionEp)).toInt().coerceAtLeast(2)
    val anchoEp = (maxWidth - 64.dp - separacionEp * (columnasEp - 1)) / columnasEp
    // Progreso local y ficha común: título, sinopsis, póster, temporadas y episodios.
    val progresoEps = remember(episodios, WatchStore.version) {
        if (asset.isSeries) WatchStore.porEpisodio() else emptyMap()
    }
    val detalle = remember(asset, tmdb, tmdbCargando, episodios, temporadas, progresoEps) {
        mediaDetail(
            asset = asset,
            tmdb = tmdb,
            episodios = episodios,
            temporadas = temporadas,
            progreso = progresoEps,
            tmdbCargando = tmdbCargando,
        )
    }
    val filasEp = remember(detalle.episodeItems, columnasEp) {
        detalle.episodeItems.chunked(columnasEp)
    }
    val tituloVisible = detalle.title
    val sinopsis = detalle.synopsis
    val temporadaActual = detalle.currentSeason
    val siguienteEpisodio = detalle.nextEpisode?.episode
    val reproducir: (PlayerPayload) -> Unit = { destino ->
        onPlay(
            when (destino) {
                is PlayerPayload.Episode -> destino.copy(
                    tituloSerie = detalle.title,
                    temporada = detalle.seasonNumbers[destino.asset.contentId],
                    serieKey = detalle.seriesKey,
                )
                else -> destino
            },
        )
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
                    filaFoco == 0 && detalle.seasons.size > 1 -> indiceTemporadas to chipsFocus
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
                PosterImage(asset = detalle.hero, modifier = Modifier.fillMaxSize(), light = false)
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
                    XuperMetaLine(detalle, separador = "  ·  ")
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
                                if (detalle.isSeries) {
                                    primero?.let {
                                        reproducir(PlayerPayload.Episode(it.season, it.episode))
                                    }
                                } else {
                                    onPlay(PlayerPayload.Vod(detalle.hero.copy(name = detalle.title)))
                                }
                            },
                            enabled = !detalle.isSeries || primero != null,
                        ) {
                            Text(
                                if (detalle.isSeries) {
                                    "Reproducir T${temporadaActual} " +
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
        if (!detalle.synopsis.isNullOrEmpty()) {
            item(key = "sinopsis", contentType = "synopsis") {
                XuperSynopsis(
                    detalle = detalle,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }

        if (detalle.isSeries && detalle.seasons.size > 1) {
            item(key = "temporadas", contentType = "seasons-row") {
                Column {
                    CatalogHeader("Temporadas")
                    XuperSeasonSelector(
                        temporadas = detalle.seasons,
                        temporadaActual = temporadaActual,
                        onSelectSeason = onSelectSeason,
                        modifier = Modifier
                            .focusRequester(chipsFocus)
                            .onFocusChanged { if (it.hasFocus) enChips = true },
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        chip = { temporada, seleccionada, onClick ->
                            FilterChip(
                                selected = seleccionada,
                                onClick = onClick,
                                colors = chipColors,
                                content = { TvText(temporada.label) },
                            )
                        },
                    )
                }
            }
        }

        if (detalle.isSeries && detalle.episodeItems.isNotEmpty()) {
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
                        "T${temporadaActual} · ${detalle.episodeItems.size} episodios",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            itemsIndexed(
                filasEp,
                key = { _, eps -> eps.firstOrNull()?.episode?.episode?.contentId ?: "ep-row" },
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
                    eps.forEach { item ->
                        Box(Modifier.width(anchoEp)) {
                            XuperEpisodeCard(
                                item = item,
                                onClick = {
                                    reproducir(
                                        PlayerPayload.Episode(item.episode.season, item.episode.episode),
                                    )
                                },
                                modifier = Modifier.onFocusChanged { foco ->
                                    if (foco.isFocused) {
                                        filaFoco = fila
                                        enChips = false
                                        alcance.launch { bring.bringIntoView() }
                                    }
                                },
                                container = { click, mod, _, content ->
                                    Surface(
                                        onClick = click,
                                        colors = tvCardColors(),
                                        shape = ClickableSurfaceDefaults.shape(shape = MaterialTheme.shapes.medium),
                                        border = tvFocusBorder(),
                                        modifier = mod.fillMaxWidth(),
                                    ) { content() }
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
