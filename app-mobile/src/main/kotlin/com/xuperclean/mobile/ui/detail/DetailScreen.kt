package com.xuperclean.mobile.ui.detail

import com.xuperclean.core.fixDisplayText

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.xuperclean.core.ui.design.XuperButton
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperPlayIcon
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.WatchStore
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.PosterImage
import com.xuperclean.core.ui.ImagenRemote
import com.xuperclean.core.ui.UiState
import com.xuperclean.mobile.ui.common.rememberAsync
import com.xuperclean.mobile.ui.player.PlayerPayload


@Composable
fun DetailScreen(
    asset: VodAsset,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
    /**
     * Temporada jugada dentro del reproductor (contentId de su asset): al saltar
     * episodios y cruzar de temporada, al volver la ficha se coloca en la que se
     * estaba viendo, no en la que se abriÃ³ (#3 de la ronda de feedback).
     */
    jugadaTemporadaId: String? = null,
) {
    // La temporada elegida se guarda por id: al abrir el reproductor la ficha sale de
    // la composiciÃ³n y con un `remember` simple se perdÃ­a, asÃ­ que al volver se caÃ­a a
    // T1. Con el id guardable se vuelve a la misma temporada en la que estaba.
    var temporadaSelId by rememberSaveable(asset.contentId) { mutableStateOf(asset.contentId) }

    val temporadas = rememberAsync("seasons-${asset.contentId}", inicial = {
        if (asset.isSeries) XuperRepository.seasonsForCachedPeek(asset) else null
    }) {
        if (asset.isSeries) XuperRepository.seasonsFor(asset) else emptyList()
    }

    // La temporada jugada en el reproductor manda sobre la abierta: se aplica una
    // sola vez por jugada, asÃ­ una selecciÃ³n manual posterior no se pisa.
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
    // original mientras las temporadas aÃºn no se conocen.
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
    val state = rememberAsync(
        "detail-${actual.contentId}-$intento",
        inicial = { XuperRepository.itemDataCachedPeek(actual.contentId, type) },
    ) {
        XuperRepository.itemData(actual.contentId, type)
    }
    // Mantiene la ficha visible al cambiar de temporada (evita "recarga" de pantalla).
    val ultimaFicha = remember(asset.contentId) { mutableStateOf<com.xuperclean.core.model.AssetData?>(null) }
    val ultimaFichaId = remember(asset.contentId) { mutableStateOf<String?>(null) }
    if (state is UiState.Ready) {
        ultimaFicha.value = state.value
        ultimaFichaId.value = actual.contentId
    }
    val fullParaMostrar = (state as? UiState.Ready)?.value ?: ultimaFicha.value
    val cargandoTemporada = state is UiState.Loading && fullParaMostrar != null
    when {
        fullParaMostrar == null && state is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Detail)
        fullParaMostrar == null && state is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        fullParaMostrar != null -> {
            val full = fullParaMostrar
            // Memoizado: `toVodAsset()` crea una instancia nueva en cada recomposiciÃ³n
            // y rompÃ­a el skip de los hijos que reciben el asset.
            val data = remember(full, asset.posterList) {
                full.toVodAsset().let { base ->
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
            // recuento solo puede crecer, asÃ­ que no hay saltos ni episodios que se pierdan.
            // Los episodios siempre llevan el asset de la ficha visible (data), nunca el
            // de una temporada anterior que haya quedado en pantalla mientras carga.
            val episodios = (fusion as? UiState.Ready)?.value?.takeIf { it.isNotEmpty() }
                ?: full.simpleProgramList.map { SeasonEpisode(it, data) }
            // TMDB: tÃ­tulo/sinopsis en espaÃ±ol, pÃ³ster y episodios con captura.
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
                cargandoTemporada = cargandoTemporada,
                onSelectSeason = { temporadaSelId = it.contentId },
                onPlay = onPlay,
                onOpenAsset = onOpenAsset,
            )
        }
        state is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun DetailContent(
    asset: VodAsset,
    episodios: List<SeasonEpisode>,
    temporadas: List<SeasonEntry>,
    tmdb: TmdbInfo? = null,
    tmdbCargando: Boolean = false,
    cargandoTemporada: Boolean = false,
    onSelectSeason: (VodAsset) -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
    // Tira horizontal de episodios: tarjetas compactas con aire entre ellas
    // (scroll lateral) en vez de una rejilla apretada de 6 columnas.
    // Con TMDB las tarjetas crecen para llevar captura, tÃ­tulo y sinopsis del episodio.
    // Progreso por episodio en una sola lectura del historial: avance, Â«vistoÂ» y Â«siguienteÂ».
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
    val conTmdb = detalle.hasTmdbEpisodes
    val separacionEp = 12.dp
    val altoFilaEp = if (conTmdb) 176.dp else 92.dp
    val anchoTarjeta = if (conTmdb) 164.dp else 118.dp
    val tituloVisible = detalle.title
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
    // Scroll guardable: volver del reproductor devuelve a la misma posiciÃ³n.
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "header", contentType = "detail-header") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(290.dp),
            ) {
                if (detalle.backdropUrl != null) {
                    ImagenRemote(
                        url = detalle.backdropUrl!!,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    PosterImage(asset = detalle.hero, modifier = Modifier.fillMaxSize(), light = false)
                }
                Box(Modifier.matchParentSize().background(XuperDetailScrim))
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tituloVisible,
                        style = xuperType().heroSmall,
                        color = XuperColors.Texto,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    XuperMetaLine(detalle)
                    val primero = siguienteEpisodio
                    XuperButton(
                        text = if (detalle.isSeries) {
                            "Reproducir T${temporadaActual} · E${primero?.episode?.seriesNumber ?: 1}"
                        } else {
                            "Reproducir"
                        },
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
                        primary = true,
                        icon = { XuperPlayIcon(Modifier.size(15.dp), XuperColors.SobreMarfil) },
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // Sinopsis: TMDB (siempre espaÃ±ol) antes que la del portal; el literal
        // Â«N/AÂ» del portal cuenta como Â«sin sinopsisÂ».
        if (!detalle.synopsis.isNullOrEmpty()) {
            item(key = "sinopsis", contentType = "synopsis") {
                XuperSynopsis(
                    detalle = detalle,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        }

        if (detalle.isSeries && detalle.seasons.size > 1) {
            item(key = "temporadas", contentType = "seasons-row") {
                Column {
                    XuperSectionTitle(
                        title = "Temporadas",
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
                    )
                    XuperSeasonSelector(
                        temporadas = detalle.seasons,
                        temporadaActual = temporadaActual,
                        onSelectSeason = onSelectSeason,
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    )
                }
            }
        }

        if (detalle.isSeries && detalle.episodeItems.isNotEmpty()) {
            // Cabecera con aire debajo para no pisar las tarjetas.
            item(key = "episodes-header", contentType = "section-header") {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 0.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Episodios",
                            style = xuperType().section,
                            color = XuperColors.Texto,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (cargandoTemporada) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.width(14.dp).height(14.dp),
                                    strokeWidth = 2.dp,
                                    color = XuperColors.TextoSecundario,
                                )
                            }
                            Text(
                                "${detalle.episodeItems.size} episodios",
                                style = xuperType().meta,
                                color = XuperColors.TextoSecundario,
                            )
                        }
                    }
                }
            }
            item(key = "episodes-row", contentType = "episodes-row") {
                androidx.compose.animation.AnimatedContent(
                    targetState = temporadaActual,
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(animationSpec = androidx.compose.animation.core.tween(180)) +
                            androidx.compose.animation.slideInHorizontally(animationSpec = androidx.compose.animation.core.tween(180)) { it / 8 }) togetherWith
                            (androidx.compose.animation.fadeOut(animationSpec = androidx.compose.animation.core.tween(120)) +
                                androidx.compose.animation.slideOutHorizontally(animationSpec = androidx.compose.animation.core.tween(120)) { -it / 8 })
                    },
                    label = "season-episodes",
                ) { temporada ->
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(separacionEp),
                        modifier = Modifier.heightIn(min = altoFilaEp).fillMaxWidth(),
                    ) {
                        items(
                            detalle.episodeItems,
                            // La temporada forma parte de la clave: al cambiar de temporada
                            // el estado de la fila no se reutiliza con otras tarjetas.
                            key = { item -> "$temporada-${item.episode.episode.contentId}" },
                            contentType = { "ep-card" },
                        ) { item ->
                            XuperEpisodeCard(
                                item = item,
                                onClick = {
                                    reproducir(
                                        PlayerPayload.Episode(item.episode.season, item.episode.episode),
                                    )
                                },
                                modifier = Modifier.width(anchoTarjeta),
                                imagenAlto = 92.dp,
                            )
                        }
                    }
                }
            }
        }

        item(key = "relacionados", contentType = "related-row") { RelatedSection(asset, onOpenAsset) }
    }
    }
}

/** "QuizÃ¡s te guste" (best-effort: sin estado visible si falla). */
@Composable
private fun RelatedSection(asset: VodAsset, onOpenAsset: (VodAsset) -> Unit) {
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
                XuperSectionTitle(
                    title = "Relacionados",
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.contentId }, contentType = { "related" }) { rel ->
                        XuperPosterCard(
                            asset = rel,
                            title = rel.name.fixDisplayText(),
                            onClick = { onOpenAsset(rel) },
                            modifier = Modifier.width(120.dp),
                        )
                    }
                }
            }
        }
        else -> Unit
    }
}

