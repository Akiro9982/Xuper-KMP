package com.xuperclean.desktop.ui.detail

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.tituloLimpio
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.data.DesktopWatchStore
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.CatalogHeader
import androidx.compose.ui.draw.clip
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.desktop.ui.common.rememberAsync
import com.xuperclean.desktop.ui.player.PlayerPayload

private val DetailScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.10f),
    0.55f to Color.Black.copy(alpha = 0.45f),
    1f to Color.Black.copy(alpha = 0.92f),
)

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
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), "Cargando ficha")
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
                "episodes-${actual.contentId}-${copias.joinToString(",") { it.contentId }}",
            ) {
                XuperRepository.episodiosDeTemporada(full, copias)
            }
            // Mientras se fusionan las copias se pinta la temporada abierta tal cual: el
            // recuento solo puede crecer, así que no hay saltos ni episodios que se pierdan.
            val episodios = (fusion as? UiState.Ready)?.value
                ?: full.simpleProgramList.map { SeasonEpisode(it, actual) }
            DetailContent(
                asset = data,
                episodios = episodios,
                isSeries = isSeries,
                temporadas = temporadas,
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
    isSeries: Boolean,
    temporadas: List<SeasonEntry>,
    onSelectSeason: (VodAsset) -> Unit,
    onBack: () -> Unit,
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
    val temporadaActual = entradaActual?.number
        ?: SeriesGrouping.seasonOrNull(asset.name)
    val reproducir: (PlayerPayload) -> Unit = { destino ->
        onPlay(
            when (destino) {
                is PlayerPayload.Episode -> {
                    val entrada = temporadaPorCopia[destino.asset.contentId]
                    destino.copy(
                        tituloSerie = entrada?.let { SeriesGrouping.searchTitle(it.asset.name) }
                            ?: nombreVisible,
                        temporada = entrada?.number,
                        serieKey = serieKey,
                    )
                }
                else -> destino
            },
        )
    }
    // Progreso por episodio en una sola lectura del historial: avance, «visto» y «siguiente».
    val progresoEps = remember(episodios) {
        if (isSeries) DesktopWatchStore.porEpisodio() else emptyMap()
    }
    val siguienteId = remember(episodios, progresoEps) {
        WatchHistory.siguienteSinVer(episodios.map { it.episode.contentId }, progresoEps)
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
                PosterImage(asset = asset, modifier = Modifier.fillMaxSize(), light = false)
                Box(Modifier.matchParentSize().background(DetailScrim))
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
                        nombreVisible,
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    MetaLine(asset)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val primero = episodios.firstOrNull()
                        Button(
                            onClick = {
                                if (isSeries) {
                                    primero?.let {
                                        reproducir(PlayerPayload.Episode(it.season, it.episode))
                                    }
                                } else {
                                    onPlay(PlayerPayload.Vod(asset))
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

        // Sinopsis junto al hero, antes de temporadas y episodios.
        val sinopsis = asset.description
        if (!sinopsis.isNullOrEmpty()) {
            item("sinopsis", contentType = "synopsis") {
                Column(Modifier.padding(horizontal = 32.dp)) {
                    Text("Sinopsis", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(sinopsis, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (isSeries && temporadas.size > 1) {
            item("temporadas", contentType = "seasons-row") {
                Column {
                    Text(
                        "Temporadas",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 32.dp, bottom = 8.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(temporadas, key = { it.asset.contentId }, contentType = { "season-chip" }) { temporada ->
                            FilterChip(
                                selected = temporada.number == (temporadaActual ?: 1),
                                onClick = { onSelectSeason(temporada.asset) },
                                label = { Text(temporada.label) },
                            )
                        }
                    }
                }
            }
        }


        if (isSeries && episodios.isNotEmpty()) {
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
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "T${temporadaActual ?: 1} · ${episodios.size} episodios",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item("episodes", contentType = "episodes") {
                EpisodeGrid(episodios) { indice, ep ->
                    EpisodeCard(
                        ep,
                        indice,
                        reproducir,
                        progreso = progresoEps[ep.episode.contentId],
                        esSiguiente = ep.episode.contentId == siguienteId,
                    )
                }
            }
        }

        item("relacionados", contentType = "related-row") { RelatedSection(asset, onOpenAsset) }
    }
}

@Composable
private fun MetaLine(asset: VodAsset) {
    // Formatear una sola vez por asset (la línea se recompone con el scroll).
    val partes = remember(asset) {
        buildList {
            asset.score?.let { add("%.1f".format(it)) }
            asset.releaseTime?.take(4)?.let { add(it) }
            asset.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
            asset.originalCountry?.let { add(it) }
        }
    }
    if (partes.isNotEmpty()) {
        Text(
            partes.joinToString("  ·  "),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
        )
    }
}

/**
 * Rejilla de episodios que crece en vertical: el ancho disponible decide cuántas tarjetas
 * caben por fila, así la temporada completa queda a la vista y la página se desplaza.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeGrid(
    episodios: List<SeasonEpisode>,
    content: @Composable (indice: Int, ep: SeasonEpisode) -> Unit,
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
            episodios.forEachIndexed { indice, ep ->
                Box(Modifier.width(ancho)) { content(indice + 1, ep) }
            }
        }
    }
}

/**
 * Tarjeta de episodio: número fiable (`seriesNumber`); título solo si el portal trae
 * uno limpio (`tituloLimpio`). Barrita de avance si hay progreso; «Visto» si está
 * terminado y chip «Siguiente» en el primer episodio sin ver.
 */
@Composable
private fun EpisodeCard(
    ep: SeasonEpisode,
    indice: Int,
    onPlay: (PlayerPayload) -> Unit,
    progreso: WatchProgress? = null,
    esSiguiente: Boolean = false,
) {
    val numero = ep.episode.seriesNumber?.takeIf { it > 0 } ?: indice
    val titulo = ep.episode.tituloLimpio
    val visto = WatchHistory.isWatched(progreso)
    val fraccion = progreso?.fraction?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    Card(
        onClick = { onPlay(PlayerPayload.Episode(ep.season, ep.episode)) },
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    if (titulo != null) "Episodio $numero" else "Episodio",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    titulo ?: numero.toString(),
                    style = if (titulo != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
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
                        .padding(top = 12.dp, end = 12.dp),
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

@Composable
private fun RelatedSection(asset: VodAsset, onOpenAsset: (VodAsset) -> Unit) {
    when (val state = rememberAsync("related-${asset.contentId}") {
        XuperRepository.related(asset.contentId)
    }) {
        is UiState.Ready -> {
            val items = remember(state.value, asset.contentId) {
                state.value.searchItemList.flatMap { it.itemList }
                    .map { it.toVodAsset() }
                    .filter { it.contentId != asset.contentId }
                    .take(12)
            }
            if (items.isNotEmpty()) {
                CatalogHeader("Quizás te guste")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.contentId }, contentType = { "related" }) { rel ->
                        Card(
                            onClick = { onOpenAsset(rel) },
                            modifier = Modifier.width(220.dp).height(124.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            Box { PosterImage(asset = rel, modifier = Modifier.fillMaxSize(), showTitle = true) }
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}