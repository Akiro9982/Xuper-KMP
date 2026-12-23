package com.xuperclean.mobile.ui.detail

import com.xuperclean.core.fixDisplayText

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.Role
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
                "episodes-${actual.contentId}-${copias.joinToString(",") { it.contentId }}",
            ) {
                XuperRepository.episodiosDeTemporada(full, copias)
            }
            // Mientras se fusionan las copias se pinta la temporada abierta tal cual: el
            // recuento solo puede crecer, asÃ­ que no hay saltos ni episodios que se pierdan.
            val episodios = (fusion as? UiState.Ready)?.value
                ?: full.simpleProgramList.map { SeasonEpisode(it, actual) }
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
                isSeries = isSeries,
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
    isSeries: Boolean,
    temporadas: List<SeasonEntry>,
    tmdb: TmdbInfo? = null,
    tmdbCargando: Boolean = false,
    cargandoTemporada: Boolean = false,
    onSelectSeason: (VodAsset) -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onOpenAsset: (VodAsset) -> Unit,
) {
    // El episodio puede venir de la copia original (nombre en otro idioma): el
    // reproductor muestra el nombre de la temporada que ve el usuario.
    // Cada capÃ­tulo vive en una copia concreta (la doblada o la original), asÃ­ que la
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
    // TMDB manda cuando coincide: tÃ­tulo canÃ³nico en espaÃ±ol y sin sufijos crudos.
    val tituloVisible = tmdb?.tituloVisible(nombreVisible) ?: nombreVisible
    // PÃ³ster de TMDB delante del del portal (mismo mecanismo de candidata fallback).
    // Mientras TMDB resuelve no se dispara el pÃ³ster lento del portal.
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
    // Con TMDB las tarjetas crecen para llevar captura, tÃ­tulo y sinopsis del episodio.
    val episodiosTmdb = remember(tmdb) { TmdbEpisodeMap.from(tmdb) }
    val conTmdb = episodiosTmdb.isNotEmpty
    val separacionEp = 12.dp
    val altoFilaEp = if (conTmdb) 176.dp else 92.dp
    val anchoTarjeta = if (conTmdb) 164.dp else 118.dp
    // Progreso por episodio en una sola lectura del historial: avance, Â«vistoÂ» y Â«siguienteÂ».
    val progresoEps = remember(episodios, WatchStore.version) {
        if (isSeries) WatchStore.porEpisodio() else emptyMap()
    }
    val siguienteId = remember(episodios, progresoEps) {
        WatchHistory.siguienteSinVer(episodios.map { it.episode.contentId }, progresoEps)
    }
    val siguienteEpisodio = remember(episodios, siguienteId) {
        episodios.firstOrNull { it.episode.contentId == siguienteId } ?: episodios.firstOrNull()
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
                val backdrop = tmdb?.backdropUrl?.trim()?.takeIf { it.isNotEmpty() }
                if (backdrop != null) {
                    ImagenRemote(
                        url = backdrop,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    PosterImage(asset = dataHero, modifier = Modifier.fillMaxSize(), light = false)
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
                    MetaLine(asset, tmdb)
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
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // Sinopsis: TMDB (siempre espaÃ±ol) antes que la del portal; el literal
        // Â«N/AÂ» del portal cuenta como Â«sin sinopsisÂ».
        val sinopsis = tmdb?.sinopsisUtil
            ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
        if (!sinopsis.isNullOrEmpty()) {
            item(key = "sinopsis", contentType = "synopsis") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        "Sinopsis",
                        style = xuperType().section,
                        color = XuperColors.Texto,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        sinopsis,
                        style = xuperType().body,
                        color = XuperColors.TextoSecundario,
                    )
                }
            }
        }

        if (isSeries && temporadas.size > 1) {
            item(key = "temporadas", contentType = "seasons-row") {
                Column {
                    XuperSectionTitle(
                        title = "Temporadas",
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                                "${episodios.size} episodios",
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
                        itemsIndexed(
                            episodios,
                            // La temporada forma parte de la clave: al cambiar de temporada
                            // el estado de la fila no se reutiliza con otras tarjetas.
                            key = { _, ep -> "$temporada-${ep.episode.contentId}" },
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
                                enriquecido = episodiosTmdb.buscar(
                                    ep.episode.seriesNumber,
                                    indice + 1,
                                ),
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

@Composable
private fun MetaLine(asset: VodAsset, tmdb: TmdbInfo? = null) {
    // Formatear una sola vez por asset (la lÃ­nea se recompone con el scroll).
    // TMDB manda en nota y aÃ±o cuando hay match; el resto sale del portal.
    val partes = remember(asset, tmdb) { XuperMeta.partesFicha(asset, tmdb) }
    if (partes.isNotEmpty()) {
        Text(
            text = partes.joinToString(" · "),
            style = xuperType().meta,
            color = XuperColors.TextoSecundario,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Tarjeta de episodio: nÃºmero fiable (`seriesNumber`); tÃ­tulo solo si el portal trae
 * uno limpio (`tituloLimpio`). Barrita de avance si hay progreso; Â«VistoÂ» si estÃ¡
 * terminado y borde Â«SiguienteÂ» en el primer episodio sin ver.
 *
 * DiseÃ±o vertical (nÃºmero grande arriba, tÃ­tulo debajo) con aire entre tarjetas:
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
    Column(
        modifier = Modifier
            .width(ancho)
            .heightIn(min = alto)
            .clip(XuperShapes.Card)
            .background(XuperColors.SuperficieAlta)
            .border(
                width = if (esSiguiente) 1.5.dp else 1.dp,
                color = if (esSiguiente) XuperColors.Telon else XuperColors.Hairline,
                shape = XuperShapes.Card,
            )
            .clickable(role = Role.Button) { onPlay(PlayerPayload.Episode(ep.season, ep.episode)) },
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
                            // Radio anidado: esquinas superiores al radio de la tarjeta (12dp), inferiores rectas.
                            shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 0.dp, bottomEnd = 0.dp),
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            "Episodio $numero",
                            style = xuperType().labelSmall,
                            color = XuperColors.TextoApagado,
                            maxLines = 1,
                        )
                        Text(
                            titulo ?: numero.toString(),
                            style = xuperType().titleSmall,
                            color = XuperColors.Texto,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (sinopsis != null) {
                            Text(
                                sinopsis,
                                style = xuperType().labelSmall,
                                color = XuperColors.TextoSecundario,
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
                    "Episodio",
                    style = xuperType().labelSmall,
                    color = XuperColors.TextoApagado,
                )
                Text(
                    numero.toString(),
                    style = xuperType().section,
                    color = XuperColors.Texto,
                    maxLines = 1,
                )
                if (titulo != null) {
                    Text(
                        titulo,
                        style = xuperType().labelSmall,
                        color = XuperColors.TextoSecundario,
                        maxLines = 2,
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
                visto -> Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .semantics { contentDescription = "Visto" },
                ) {
                    Text(
                        "âœ“",
                        style = xuperType().labelSmall,
                        color = XuperColors.TextoApagado,
                    )
                }
            }
            if (fraccion > 0f && !visto) {
                XuperProgressBar(
                    progress = fraccion,
                    alto = 3.dp,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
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

