package com.xuperclean.desktop.ui.detail

import com.xuperclean.core.fixDisplayText

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.presentation.EpisodeItem
import com.xuperclean.core.presentation.mediaDetail
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.ui.XuperDetailScrim
import com.xuperclean.core.ui.design.XuperButton
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperPlayIcon
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.detail.XuperEpisodeCard
import com.xuperclean.core.ui.detail.XuperMetaLine
import com.xuperclean.core.ui.detail.XuperSeasonSelector
import com.xuperclean.core.ui.detail.XuperSynopsis
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.data.DesktopWatchStore
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.common.PosterImage
import com.xuperclean.core.ui.ImagenRemote
import com.xuperclean.core.ui.UiState
import com.xuperclean.desktop.ui.common.rememberAsync
import com.xuperclean.desktop.ui.player.PlayerPayload


@Composable
fun DetailScreen(
    asset: VodAsset,
    onBack: () -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
    /**
     * Temporada jugada dentro del reproductor (contentId de su asset): al saltar
     * episodios y cruzar de temporada, al volver la ficha se coloca en la que se
     * estaba viendo, no en la que se abrió (#3 de la ronda de feedback).
     */
    jugadaTemporadaId: String? = null,
) {
    // La temporada elegida se guarda por id: al abrir el reproductor la ficha sale de
    // la composición y con un `remember` simple se perdía, así que al volver se caía a
    // T1. Con el id guardable se vuelve a la misma temporada en la que estaba.
    var temporadaSelId by rememberSaveable(asset.contentId) { mutableStateOf(asset.contentId) }

    // Temporadas hermanas: el portal las devuelve como assets sueltos en la búsqueda.
    // Cada temporada puede estar publicada dos veces (original y doblada); la ficha
    // muestra una sola, con los episodios de ambas.
    val estadoTemporadas = rememberAsync("seasons-${asset.contentId}", inicial = {
        if (asset.isSeries) XuperRepository.seasonsForCachedPeek(asset) else null
    }) {
        if (asset.isSeries) XuperRepository.seasonsFor(asset) else emptyList()
    }
    val temporadas = (estadoTemporadas as? UiState.Ready)?.value.orEmpty()

    // La temporada jugada en el reproductor manda sobre la abierta: se aplica una
    // sola vez por jugada, así una selección manual posterior no se pisa.
    var jugadaAplicada by rememberSaveable(asset.contentId) { mutableStateOf<String?>(null) }
    LaunchedEffect(jugadaTemporadaId, estadoTemporadas) {
        val id = jugadaTemporadaId ?: return@LaunchedEffect
        if (id == jugadaAplicada) return@LaunchedEffect
        val mia = id == asset.contentId || temporadas.any { e ->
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
        val sel = temporadas.firstOrNull { entrada ->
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
                    if (base.posterList.isEmpty()) base.copy(posterList = asset.posterList) else base
                }
            }
            // Copias de la temporada abierta: la propia entrada del grupo y sus variantes.
            val copias = remember(temporadas, actual.contentId) {
                temporadas.firstOrNull { entrada ->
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
                temporadas = temporadas,
                tmdb = tmdb,
                tmdbCargando = tmdbCargando,
                tmdbDesactivado = tmdb == null && !tmdbCargando &&
                    XuperRepository.tmdbStatus() == com.xuperclean.core.tmdb.TmdbStatus.DESACTIVADO,
                onSelectSeason = { temporadaSelId = it.contentId },
                onBack = onBack,
                onPlay = onPlay,
                onOpenAsset = onOpenAsset,
            )
        }
    }
}

@Composable
private fun DetailContent(
    asset: VodAsset,
    episodios: List<SeasonEpisode>,
    temporadas: List<SeasonEntry>,
    tmdb: TmdbInfo? = null,
    tmdbCargando: Boolean = false,
    tmdbDesactivado: Boolean = false,
    onSelectSeason: (VodAsset) -> Unit,
    onBack: () -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
) {
    // El progreso vive en la capa común; aquí solo se lee el historial local.
    val progresoEps = remember(episodios, DesktopWatchStore.version) {
        if (asset.isSeries) DesktopWatchStore.porEpisodio() else emptyMap()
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
    // Scroll guardable: volver del reproductor devuelve a la misma posición.
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item("header", contentType = "detail-header") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(320.dp),
            ) {
                if (detalle.backdropUrl != null) {
                    ImagenRemote(url = detalle.backdropUrl!!, contentDescription = null, modifier = Modifier.fillMaxSize())
                } else {
                    PosterImage(asset = detalle.hero, modifier = Modifier.fillMaxSize(), light = false)
                }
                Box(Modifier.matchParentSize().background(XuperDetailScrim))
                FilledIconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(16.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver",
                    )
                }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(32.dp),
                ) {
                    Text(
                        tituloVisible,
                        style = xuperType().heroSmall,
                        color = XuperColors.Texto,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    XuperMetaLine(detalle)
                    Spacer(Modifier.height(14.dp))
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
                    )
                }
            }
        }

        if (!detalle.synopsis.isNullOrEmpty()) {
            item("sinopsis", contentType = "synopsis") {
                XuperSynopsis(
                    detalle = detalle,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }

        if (tmdbDesactivado) {
            item("tmdb-status", contentType = "tmdb-status") {
                Text(
                    com.xuperclean.core.tmdb.TmdbStatus.DESACTIVADO.label,
                    style = xuperType().meta,
                    color = XuperColors.TextoSecundario,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }

        if (detalle.isSeries && detalle.seasons.size > 1) {
            item("temporadas", contentType = "seasons-row") {
                Column {
                    XuperSectionTitle(
                        title = "Temporadas",
                        modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 10.dp),
                    )
                    XuperSeasonSelector(
                        temporadas = detalle.seasons,
                        temporadaActual = temporadaActual,
                        onSelectSeason = onSelectSeason,
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    )
                }
            }
        }


        if (detalle.isSeries && detalle.episodeItems.isNotEmpty()) {
            item("episodes-header", contentType = "section-header") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Episodios",
                        style = xuperType().section,
                        color = XuperColors.Texto,
                    )
                    Text(
                        "T${temporadaActual} · ${detalle.episodeItems.size} episodios",
                        style = xuperType().meta,
                        color = XuperColors.TextoSecundario,
                    )
                }
            }
            item("episodes", contentType = "episodes") {
                EpisodeGrid(detalle.episodeItems) { item ->
                    XuperEpisodeCard(
                        item = item,
                        onClick = {
                            reproducir(
                                PlayerPayload.Episode(item.episode.season, item.episode.episode),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        imagenAlto = 120.dp,
                    )
                }
            }
        }

        item("relacionados", contentType = "related-row") { RelatedSection(asset, onOpenAsset) }
    }
}

/**
 * Rejilla de episodios que crece en vertical: el ancho disponible decide cuántas tarjetas
 * caben por fila, así la temporada completa queda a la vista y la página se desplaza.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeGrid(
    items: List<EpisodeItem>,
    content: @Composable (EpisodeItem) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp),
    ) {
        val separacion = 12.dp
        val columnas = ((maxWidth + separacion) / (220.dp + separacion)).toInt().coerceAtLeast(2)
        val ancho = (maxWidth - separacion * (columnas - 1)) / columnas
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(separacion),
            verticalArrangement = Arrangement.spacedBy(separacion),
            maxItemsInEachRow = columnas,
        ) {
            items.forEach { item ->
                Box(Modifier.width(ancho)) { content(item) }
            }
        }
    }
}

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
                    modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 10.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(items, key = { it.contentId }, contentType = { "related" }) { rel ->
                        XuperPosterCard(
                            asset = rel,
                            title = rel.name.fixDisplayText(),
                            onClick = { onOpenAsset(rel) },
                            modifier = Modifier.width(150.dp),
                        )
                    }
                }
            }
        }
        else -> Unit
    }
}