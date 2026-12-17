package com.xuperclean.mobile.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.SeasonEpisode
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.tituloLimpio
import com.xuperclean.core.tmdb.TmdbEpisode
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.WatchStore
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.Header
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.PosterImage
import com.xuperclean.core.ui.ImagenRemote
import com.xuperclean.core.ui.UiState
import com.xuperclean.mobile.ui.common.rememberAsync
import com.xuperclean.mobile.ui.player.PlayerPayload

private val DetailScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.10f),
    0.55f to Color.Black.copy(alpha = 0.45f),
    1f to Color.Black.copy(alpha = 0.92f),
)

@Composable
fun DetailScreen(
    asset: VodAsset,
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
    // Póster de TMDB delante del del portal (mismo mecanismo de candidata fallback).
    // Mientras TMDB resuelve no se dispara el póster lento del portal.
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
    Box(Modifier.fillMaxSize()) {
    // Tira horizontal de episodios: tarjetas compactas con aire entre ellas
    // (scroll lateral) en vez de una rejilla apretada de 6 columnas.
    // Con TMDB las tarjetas crecen para llevar captura, título y sinopsis del episodio.
    val episodiosTmdb = remember(tmdb) {
        tmdb?.temporada?.episodios?.associateBy { it.numero }.orEmpty()
    }
    val conTmdb = episodiosTmdb.isNotEmpty()
    val separacionEp = 12.dp
    val altoFilaEp = if (conTmdb) 176.dp else 92.dp
    val anchoTarjeta = if (conTmdb) 164.dp else 118.dp
    // Progreso por episodio en una sola lectura del historial: avance, «visto» y «siguiente».
    val progresoEps = remember(episodios) {
        if (isSeries) WatchStore.porEpisodio() else emptyMap()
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
    ) {
        item(key = "header", contentType = "detail-header") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(260.dp),
            ) {
                PosterImage(asset = dataHero, modifier = Modifier.fillMaxSize(), light = false)
                Box(Modifier.matchParentSize().background(DetailScrim))
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                ) {
                    Text(
                        text = tituloVisible,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(6.dp))
                    MetaLine(asset, tmdb)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val primero = episodios.firstOrNull()
                        Button(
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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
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

        // Sinopsis: TMDB (siempre español) antes que la del portal; el literal
        // «N/A» del portal cuenta como «sin sinopsis».
        val sinopsis = tmdb?.sinopsisUtil
            ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
        if (!sinopsis.isNullOrEmpty()) {
            item(key = "sinopsis", contentType = "synopsis") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        "Sinopsis",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        sinopsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (isSeries && temporadas.size > 1) {
            item(key = "temporadas", contentType = "seasons-row") {
                Column {
                    Header("Temporadas")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(temporadas, key = { it.asset.contentId }, contentType = { "season-chip" }) { temporada ->
                            // Pastilla de temporada con aire: altura generosa, texto
                            // centrado y borde tenue para que las no seleccionadas no
                            // parezcan recortadas.
                            FilterChip(
                                selected = temporada.number == (temporadaActual ?: 1),
                                onClick = { onSelectSeason(temporada.asset) },
                                label = {
                                    Text(
                                        temporada.label,
                                        modifier = Modifier
                                            .widthIn(min = 34.dp)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (temporada.number == (temporadaActual ?: 1)) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (isSeries && episodios.isNotEmpty()) {
            // Cabecera con aire debajo para no pisar las tarjetas.
            item(key = "episodes-header", contentType = "section-header") {
                Column(Modifier.padding(bottom = 10.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Episodios",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "T${temporadaActual ?: 1} · ${episodios.size} episodios",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "episodes-row", contentType = "episodes-row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(separacionEp),
                    modifier = Modifier.height(altoFilaEp),
                ) {
                    itemsIndexed(
                        episodios,
                        key = { _, ep -> ep.episode.contentId },
                        contentType = { _, _ -> "ep-card" },
                    ) { indice, ep ->
                        EpisodeCard(
                            ep,
                            indice + 1,
                            reproducir,
                            progreso = progresoEps[ep.episode.contentId],
                            esSiguiente = ep.episode.contentId == siguienteId,
                            ancho = anchoTarjeta,
                            alto = altoFilaEp,
                            enriquecido = episodiosTmdb[
                                ep.episode.seriesNumber?.takeIf { it > 0 } ?: (indice + 1)
                            ],
                        )
                    }
                }
            }
        }

        item(key = "relacionados", contentType = "related-row") { RelatedSection(asset, onOpenAsset) }
    }
    }
}

@Composable
private fun MetaLine(asset: VodAsset, tmdb: TmdbInfo? = null) {
    // Formatear una sola vez por asset (la línea se recompone con el scroll).
    // TMDB manda en nota y año cuando hay match; el resto sale del portal.
    val partes = remember(asset, tmdb) {
        buildList {
            (tmdb?.evaluacion ?: asset.score)?.let { add("%.1f".format(it)) }
            (tmdb?.anio?.toString() ?: asset.releaseTime?.take(4))?.let { add(it) }
            asset.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
            asset.originalCountry?.let { add(it) }
        }
    }
    if (partes.isNotEmpty()) {
        Text(
            text = partes.joinToString("  ·  "),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
        )
    }
}

/**
 * Tarjeta de episodio: número fiable (`seriesNumber`); título solo si el portal trae
 * uno limpio (`tituloLimpio`). Barrita de avance si hay progreso; «Visto» si está
 * terminado y borde «Siguiente» en el primer episodio sin ver.
 *
 * Diseño vertical (número grande arriba, título debajo) con aire entre tarjetas:
 * cada casilla respira en lugar de quedar pegada a la siguiente.
 */
@Composable
private fun EpisodeCard(
    ep: SeasonEpisode,
    indice: Int,
    onPlay: (PlayerPayload) -> Unit,
    progreso: WatchProgress? = null,
    esSiguiente: Boolean = false,
    ancho: Dp = 118.dp,
    alto: Dp = 92.dp,
    enriquecido: TmdbEpisode? = null,
) {
    val numero = ep.episode.seriesNumber?.takeIf { it > 0 } ?: indice
    val titulo = enriquecido?.titulo?.trim()?.takeIf { it.isNotEmpty() }
        ?: ep.episode.tituloLimpio
    val sinopsis = enriquecido?.sinopsisUtil
    val imagen = enriquecido?.imagenUrl?.takeIf { it.isNotBlank() }
    val visto = WatchHistory.isWatched(progreso)
    val fraccion = progreso?.fraction?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    androidx.compose.material3.Card(
        onClick = { onPlay(PlayerPayload.Episode(ep.season, ep.episode)) },
        modifier = Modifier
            .width(ancho)
            .height(alto),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = if (esSiguiente) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else if (fraccion > 0f && !visto) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        } else {
            null
        },
        shape = RoundedCornerShape(12.dp),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (imagen != null || enriquecido != null) {
                // Tarjeta enriquecida (TMDB): captura arriba y texto debajo.
                Column(Modifier.fillMaxSize()) {
                    if (imagen != null) {
                        ImagenRemote(
                            url = imagen,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(92.dp),
                            contentDescription = null,
                            cornerRadius = 0.dp,
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            "EPISODIO $numero",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            letterSpacing = 1.sp,
                            maxLines = 1,
                        )
                        Text(
                            titulo ?: numero.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (esSiguiente || fraccion > 0f && !visto) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (sinopsis != null) {
                            Text(
                                sinopsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp),
            ) {
                Text(
                    "EPISODIO",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp,
                )
                Text(
                    numero.toString(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (esSiguiente || fraccion > 0f && !visto) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                )
                if (titulo != null) {
                    Text(
                        titulo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            }
            when {
                esSiguiente -> Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        "Siguiente",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                visto -> Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    Text(
                        "✓",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (fraccion > 0f && !visto) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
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

/** "Quizás te guste" (best-effort: sin estado visible si falla). */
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
                Header("Quizás te guste")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.contentId }, contentType = { "related" }) { rel ->
                        androidx.compose.material3.Card(
                            onClick = { onOpenAsset(rel) },
                            modifier = Modifier.width(160.dp),
                            colors = androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(90.dp),
                            ) {
                                PosterImage(asset = rel, modifier = Modifier.fillMaxSize(), showTitle = true, light = false)
                            }
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}
