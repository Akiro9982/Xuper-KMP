package com.xuperclean.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Surface
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.history.HistoryContinueView
import com.xuperclean.core.history.HistoryData
import com.xuperclean.core.history.HistoryKind
import com.xuperclean.core.history.HistoryPlaybackResolver
import com.xuperclean.core.history.HistoryPresentation
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.core.history.HistoryTarget
import com.xuperclean.core.history.HistoryTitle
import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.heroDestacado
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperMeta
import com.xuperclean.core.ui.design.XuperPlayIcon
import com.xuperclean.core.ui.design.XuperProgressBar
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.rememberTmdbInfo
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.core.ui.XuperBackdrop
import com.xuperclean.core.ui.XuperDetailScrim
import com.xuperclean.core.ui.XuperHeroScrim
import com.xuperclean.core.ui.XuperHeroScrimLateral
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.tv.ui.player.PlayerPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.tv.ui.common.PosterImage
import com.xuperclean.tv.ui.common.rememberAsync
import com.xuperclean.tv.ui.theme.tvFocusBorder

@Composable
fun DestacadosScreen(
    onOpenAsset: (VodAsset) -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onAbrirHistorial: () -> Unit = {},
    alIrAVivo: () -> Unit = {},
) {
    var intento by remember { mutableIntStateOf(0) }
    when (val state = rememberAsync("home-rows-$intento") { XuperRepository.homeRows() }) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize())
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
            accionSecundaria = "Ir a TV en vivo",
            onAccionSecundaria = alIrAVivo,
        )
        is UiState.Ready -> HomeContent(state.value, onOpenAsset, onPlay, onAbrirHistorial)
    }
}

@Composable
private fun HomeContent(
    data: NextColumnsData,
    onOpenAsset: (VodAsset) -> Unit,
    onPlay: (PlayerPayload) -> Unit,
    onAbrirHistorial: () -> Unit,
) {
    val filas = remember(data) { data.recommendList.filter { it.assetList.isNotEmpty() } }
    val hero = remember(data) { data.recommendList.asSequence().flatMap { it.assetList.asSequence() }.toList().heroDestacado() }
    val repoHistorial = HistoryRuntime.repositoryOrNull()
    val vacio = remember { MutableStateFlow(HistoryData()) }
    val history by (repoHistorial?.state ?: vacio).collectAsState()
    val continuar = remember(history) { HistoryPresentation.continueEntries(history) }
    var errorHistorial by remember { mutableStateOf<String?>(null) }
    var resolviendoHistorial by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun reanudar(title: HistoryTitle, target: HistoryTarget?) {
        if (target == null || resolviendoHistorial) return
        resolviendoHistorial = true
        errorHistorial = null
        scope.launch {
            val resuelto = HistoryPlaybackResolver.resolve(title, target) { id, tipo ->
                XuperRepository.itemData(id, tipo)
            }
            resolviendoHistorial = false
            val ep = resuelto?.episode
            if (resuelto == null || (title.kind == HistoryKind.SERIES && ep == null)) {
                errorHistorial = HistoryPresentation.unavailableMessage(title.title)
                return@launch
            }
            val payload = if (title.kind == HistoryKind.SERIES) {
                PlayerPayload.Episode(
                    asset = resuelto.asset,
                    episode = ep!!,
                    tituloSerie = resuelto.tituloSerie,
                    temporada = resuelto.temporada,
                    serieKey = resuelto.serieKey,
                    startFromZero = resuelto.startsFromZero,
                )
            } else {
                PlayerPayload.Vod(resuelto.asset)
            }
            onPlay(payload)
        }
    }
    val listState = rememberLazyListState()
    var focoGuardado by rememberSaveable { mutableStateOf<String?>(null) }
    var focoPendiente by remember { mutableStateOf(true) }
    val consumirFoco: () -> Boolean = { if (focoPendiente) { focoPendiente = false; true } else false }
    val alEnfocar: (String) -> Unit = { focoGuardado = it }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(XuperColors.Fondo),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (hero != null) {
            item(key = "hero", contentType = "hero") {
                HeroCard(hero, onOpenAsset, focoGuardado, consumirFoco, alEnfocar)
            }
        }
        item(key = "continue", contentType = "continue-row") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    XuperSectionTitle(
                        title = HistoryPresentation.SECTION_CONTINUE,
                        modifier = Modifier.weight(1f),
                    )
                    androidx.tv.material3.Button(onClick = onAbrirHistorial) {
                        Text(HistoryPresentation.ACTION_VIEW_ALL)
                    }
                }
                if (continuar.isEmpty()) {
                    Text(
                        HistoryPresentation.CONTINUE_EMPTY,
                        style = xuperType().body,
                        color = XuperColors.TextoSecundario,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(continuar, key = { it.title.id }, contentType = { "continue-card" }) { item ->
                            ContinueCard(
                                item = item,
                                onResume = { reanudar(item.title, item.target) },
                                resolviendo = resolviendoHistorial,
                                focoGuardado = focoGuardado,
                                consumirFoco = consumirFoco,
                                alEnfocar = alEnfocar,
                            )
                        }
                    }
                }
                val textoError = errorHistorial
                if (!textoError.isNullOrBlank()) {
                    Text(
                        textoError,
                        style = xuperType().bodySmall,
                        color = XuperColors.Error,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            }
        }
        filas.forEach { fila ->
            item(key = "row-${fila.id}", contentType = "poster-row") {
                RowSection(title = (fila.name ?: "").fixDisplayText()) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(fila.assetList, key = { it.contentId }, contentType = { "poster" }) { asset ->
                            RowCard(asset, onOpenAsset, focoGuardado, consumirFoco, alEnfocar)
                        }
                    }
                }
            }
        }
        item(key = "spacer") { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun RowSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        XuperSectionTitle(
            title = title,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        content()
    }
}

@Composable
private fun HeroCard(
    asset: VodAsset,
    onOpenAsset: (VodAsset) -> Unit,
    focoGuardado: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
) {
    val tmdb = rememberTmdbInfo(asset)
    val titulo = tmdb?.tituloVisible(asset.name)?.takeIf { it.isNotBlank() } ?: asset.name.fixDisplayText()
    val meta = remember(asset, tmdb) { XuperMeta.partesHero(asset, tmdb) }
    val sinopsis = tmdb?.sinopsisUtil
        ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
    val t = xuperType()
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if ((focoGuardado == null || focoGuardado == asset.contentId) && consumirFoco()) {
            runCatching { foco.requestFocus() }
        }
    }
    Surface(
        onClick = { onOpenAsset(asset) },
        modifier = Modifier
            .padding(horizontal = 32.dp)
            .fillMaxWidth()
            .height(420.dp)
            .focusRequester(foco)
            .onFocusChanged { if (it.isFocused) alEnfocar(asset.contentId) }
            .semantics { contentDescription = "Ver ahora: $titulo" },
        border = tvFocusBorder(grosor = 4.dp),
    ) {
        Box {
            XuperBackdrop(asset = asset, modifier = Modifier.fillMaxSize())
            Box(Modifier.matchParentSize().background(XuperHeroScrim))
            Box(Modifier.matchParentSize().background(XuperHeroScrimLateral))
            Column(
                Modifier.align(Alignment.BottomStart).padding(32.dp).fillMaxWidth(0.52f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString(" · "), style = t.meta, color = XuperColors.TextoSecundario, maxLines = 1)
                }
                Text(titulo, style = t.heroSmall, color = XuperColors.Texto, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!sinopsis.isNullOrBlank()) {
                    Text(sinopsis, style = t.bodySmall, color = XuperColors.TextoSecundario, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .background(XuperColors.Marfil, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    XuperPlayIcon(Modifier.size(15.dp), XuperColors.SobreMarfil)
                    Text("Reproducir", style = t.label, color = XuperColors.SobreMarfil)
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(
    item: HistoryContinueView,
    onResume: () -> Unit,
    resolviendo: Boolean,
    focoGuardado: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focoGuardado == item.title.id && consumirFoco()) runCatching { foco.requestFocus() } }
    val t = xuperType()

    Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            onClick = onResume,
            modifier = Modifier.fillMaxWidth().height(168.dp).focusRequester(foco).onFocusChanged { if (it.isFocused) alEnfocar(item.title.id) },
            border = tvFocusBorder(),
        ) {
            Box {
                PosterImage(asset = item.posterAsset, modifier = Modifier.fillMaxSize(), showTitle = false, light = true)
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 0.dp)) {
                    XuperProgressBar(
                        progress = item.progressFraction.coerceIn(0.02f, 1f),
                        alto = 4.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Text(item.title.title.fixDisplayText(), style = t.titleSmall, color = XuperColors.Texto, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.subtitle.fixDisplayText(), style = t.meta, color = XuperColors.TextoSecundario, maxLines = 1, overflow = TextOverflow.Ellipsis)
        androidx.tv.material3.Button(
            onClick = onResume,
            enabled = item.target != null && !resolviendo,
        ) {
            Text(HistoryPresentation.ACTION_RESUME, style = t.label)
        }
    }
}

@Composable
private fun RowCard(
    asset: VodAsset,
    onOpenAsset: (VodAsset) -> Unit,
    focoGuardado: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focoGuardado == asset.contentId && consumirFoco()) runCatching { foco.requestFocus() } }
    val t = xuperType()
    Column(Modifier.width(170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            onClick = { onOpenAsset(asset) },
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusRequester(foco).onFocusChanged { if (it.isFocused) alEnfocar(asset.contentId) },
            border = tvFocusBorder(),
        ) {
            PosterImage(asset = asset, modifier = Modifier.fillMaxSize(), showTitle = false, light = true)
        }
        Text(asset.name.fixDisplayText(), style = t.bodySmall, color = XuperColors.Texto, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
