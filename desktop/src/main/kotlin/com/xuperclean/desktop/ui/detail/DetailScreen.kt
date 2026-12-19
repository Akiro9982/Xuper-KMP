package com.xuperclean.desktop.ui.detail

import com.xuperclean.core.fixDisplayText

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
import com.xuperclean.core.ui.design.XuperBadge
import com.xuperclean.core.ui.design.XuperButton
import com.xuperclean.core.ui.design.XuperChip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperMeta
import com.xuperclean.core.ui.design.XuperPlayIcon
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperProgressBar
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.data.DesktopWatchStore
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.CatalogHeader
import androidx.compose.ui.draw.clip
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
                temporadas = temporadas,
                tmdb = tmdb,
                tmdbCargando = tmdbCargando,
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
    tmdb: TmdbInfo? = null,
    tmdbCargando: Boolean = false,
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
    // TMDB manda cuando coincide: título canónico en español y sin sufijos crudos.
    val tituloVisible = tmdb?.tituloVisible(nombreVisible) ?: nombreVisible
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
    // Progreso por episodio en una sola lectura del historial: avance, «visto» y «siguiente».
    val progresoEps = remember(episodios, DesktopWatchStore.version) {
        if (isSeries) DesktopWatchStore.porEpisodio() else emptyMap()
    }
    // Capturas, títulos y sinopsis de episodios por número (TMDB).
    val episodiosTmdb = remember(tmdb) { TmdbEpisodeMap.from(tmdb) }
    val siguienteId = remember(episodios, progresoEps) {
        WatchHistory.siguienteSinVer(episodios.map { it.episode.contentId }, progresoEps)
    }
    val siguienteEpisodio = remember(episodios, siguienteId) {
        episodios.firstOrNull { it.episode.contentId == siguienteId } ?: episodios.firstOrNull()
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
                val backdrop = tmdb?.backdropUrl?.trim()?.takeIf { it.isNotEmpty() }
                if (backdrop != null) {
                    ImagenRemote(url = backdrop, contentDescription = null, modifier = Modifier.fillMaxSize())
                } else {
                    PosterImage(asset = dataHero, modifier = Modifier.fillMaxSize(), light = false)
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
                    MetaLine(asset, tmdb)
                    Spacer(Modifier.height(14.dp))
                    val primero = siguienteEpisodio
                    XuperButton(
                        text = if (isSeries) {
                            "Reproducir T${temporadaActual ?: 1} · E${primero?.episode?.seriesNumber ?: 1}"
                        } else {
                            "Reproducir"
                        },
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
                        primary = true,
                        icon = { XuperPlayIcon(Modifier.size(15.dp), XuperColors.SobreMarfil) },
                    )
                }
            }
        }

        // Sinopsis junto al hero: TMDB (siempre español) antes que la del portal,
        // descartando el literal «N/A» que el portal usa como sin datos.
        val sinopsis = tmdb?.sinopsisUtil
            ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
        if (!sinopsis.isNullOrEmpty()) {
            item("sinopsis", contentType = "synopsis") {
                Column(Modifier.padding(horizontal = 32.dp)) {
                    Text("Sinopsis", style = xuperType().section, color = XuperColors.Texto)
                    Spacer(Modifier.height(6.dp))
                    Text(sinopsis, style = xuperType().body, color = XuperColors.TextoSecundario)
                }
            }
        }

        if (isSeries && temporadas.size > 1) {
            item("temporadas", contentType = "seasons-row") {
                Column {
                    XuperSectionTitle(
                        title = "Temporadas",
                        modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 10.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(temporadas, key = { it.asset.contentId }, contentType = { "season-chip" }) { temporada ->
                            XuperChip(
                                label = temporada.label,
                                selected = temporada.number == (temporadaActual ?: 1),
                                onClick = { onSelectSeason(temporada.asset) },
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
                        style = xuperType().section,
                        color = XuperColors.Texto,
                    )
                    Text(
                        "T${temporadaActual ?: 1} · ${episodios.size} episodios",
                        style = xuperType().meta,
                        color = XuperColors.TextoSecundario,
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
                        enriquecido = episodiosTmdb.buscar(
                            ep.episode.seriesNumber,
                            indice,
                        ),
                    )
                }
            }
        }

        item("relacionados", contentType = "related-row") { RelatedSection(asset, onOpenAsset) }
    }
}

@Composable
private fun MetaLine(asset: VodAsset, tmdb: TmdbInfo? = null) {
    // Formatear una sola vez por asset (la línea se recompone con el scroll).
    // TMDB manda en nota y año cuando hay match; el resto sale del portal.
    val partes = remember(asset, tmdb) { XuperMeta.partesFicha(asset, tmdb) }
    if (partes.isNotEmpty()) {
        Text(
            text = partes.joinToString(" · "),
            style = xuperType().meta,
            color = XuperColors.TextoSecundario,
            maxLines = 1,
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
 * Tarjeta de episodio: número fiable (`seriesNumber`); título y sinopsis de TMDB
 * cuando hay match (con su captura 16:9), si no el título limpio del portal o el
 * número. Barrita de avance si hay progreso; «Visto» si está terminado y chip
 * «Siguiente» en el primer episodio sin ver.
 */
@Composable
private fun EpisodeCard(
    ep: SeasonEpisode,
    indice: Int,
    onPlay: (PlayerPayload) -> Unit,
    progreso: WatchProgress? = null,
    esSiguiente: Boolean = false,
    enriquecido: TmdbEpisode? = null,
) {
    val numero = ep.episode.seriesNumber?.takeIf { it > 0 } ?: indice
    val titulo = enriquecido?.titulo?.trim()?.takeIf { it.isNotEmpty() }
        ?: ep.episode.tituloLimpio
    val sinopsis = enriquecido?.sinopsisUtil
    val imagen = enriquecido?.imagenUrl?.takeIf { it.isNotBlank() }
    val visto = WatchHistory.isWatched(progreso)
    val fraccion = progreso?.fraction?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    // Altura mínima según lo que traiga la tarjeta: con captura 16:9 (120dp) + texto,
    // con sinopsis, o solo texto. Sin datos (ni captura ni título del portal) se
    // mantiene una tarjeta de respaldo con número y etiqueta, nunca un hueco vacío.
    val altoMinimo = when {
        imagen != null && sinopsis != null -> 236.dp
        imagen != null -> 204.dp
        sinopsis != null -> 112.dp
        titulo != null -> 96.dp
        else -> 88.dp
    }
    Card(
        onClick = { onPlay(PlayerPayload.Episode(ep.season, ep.episode)) },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = altoMinimo),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = XuperColors.SuperficieAlta),
        border = if (esSiguiente) {
            androidx.compose.foundation.BorderStroke(1.5.dp, XuperColors.Telon)
        } else {
            androidx.compose.foundation.BorderStroke(1.dp, XuperColors.Hairline)
        },
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                if (imagen != null) {
                    ImagenRemote(
                        url = imagen,
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentDescription = "Captura del episodio $numero",
                        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 0.dp, bottomEnd = 0.dp),
                    )
                }
                // Como en móvil/TV: captura arriba y, debajo, etiqueta, título y sinopsis.
                // Si TMDB no trae título (o no hay match), se muestra el respaldo del
                // portal (`tituloLimpio`) o el número grande, para que la tarjeta no
                // parezca vacía cuando el portal entrega nombres crudos (`Serie T1_n`).
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = if (titulo != null) 8.dp else 10.dp, bottom = 8.dp),
                ) {
                    Text(
                        "Episodio $numero",
                        style = xuperType().labelSmall,
                        color = XuperColors.TextoApagado,
                        maxLines = 1,
                    )
                    if (titulo != null) {
                        Text(
                            titulo,
                            style = xuperType().titleSmall,
                            color = XuperColors.Texto,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        // Respaldo sin título del portal ni TMDB: el número en grande.
                        Text(
                            numero.toString(),
                            style = xuperType().section,
                            color = XuperColors.Texto,
                            maxLines = 1,
                        )
                    }
                    if (sinopsis != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            sinopsis,
                            style = xuperType().labelSmall,
                            color = XuperColors.TextoSecundario,
                            maxLines = if (imagen != null) 2 else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            when {
                esSiguiente -> XuperBadge(
                    text = "Siguiente",
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                )
                visto -> Text(
                    "Visto",
                    style = xuperType().labelSmall,
                    color = XuperColors.TextoApagado,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp)
                        .semantics { contentDescription = "Visto" },
                )
            }
            if (fraccion > 0f && !visto) {
                XuperProgressBar(
                    progress = fraccion,
                    alto = 3.dp,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                )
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