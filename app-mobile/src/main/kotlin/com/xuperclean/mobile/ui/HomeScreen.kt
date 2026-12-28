package com.xuperclean.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.fixDisplayText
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
import com.xuperclean.core.ui.design.XuperButton
import com.xuperclean.core.ui.design.XuperContinueCard
import com.xuperclean.core.ui.design.XuperHero
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.player.PlayerPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.rememberAsync

@Composable
fun HomeScreen(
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
    val hero = remember(data) {
        data.recommendList.asSequence().flatMap { it.assetList.asSequence() }.toList().heroDestacado()
    }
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

    BoxWithConstraints(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        val ancho = maxWidth >= 600.dp
        val apaisado = maxHeight < 480.dp
        val padLateral = if (ancho) 28.dp else 20.dp
        val heroAlto = if (apaisado) minOf(420.dp, maxHeight * 0.9f) else if (ancho) 400.dp else 440.dp
        val posterAncho = if (ancho) 142.dp else 124.dp
        val continuarAncho = if (ancho) 288.dp else 236.dp

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            if (hero != null) {
                item(key = "hero", contentType = "hero") {
                    XuperHero(
                        asset = hero,
                        onPlay = { onOpenAsset(hero) },
                        onInfo = { onOpenAsset(hero) },
                        compact = !ancho || apaisado,
                        modifier = Modifier.fillMaxWidth().height(heroAlto),
                    )
                }
            }
            item(key = "continue", contentType = "continue-row") {
                Row(
                    Modifier.fillMaxWidth().padding(
                        start = padLateral,
                        end = padLateral,
                        top = 26.dp,
                        bottom = 6.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    XuperSectionTitle(
                        title = HistoryPresentation.SECTION_CONTINUE,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onAbrirHistorial) {
                        Text(HistoryPresentation.ACTION_VIEW_ALL)
                    }
                }
                if (continuar.isEmpty()) {
                    Text(
                        HistoryPresentation.CONTINUE_EMPTY,
                        style = xuperType().body,
                        color = XuperColors.TextoSecundario,
                        modifier = Modifier.padding(horizontal = padLateral, vertical = 4.dp),
                    )
                } else {
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(horizontal = padLateral),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(continuar, key = { it.title.id }, contentType = { "continue-card" }) { item ->
                            Column(
                                Modifier.width(continuarAncho),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                XuperContinueCard(
                                    asset = item.posterAsset,
                                    title = item.title.title.fixDisplayText(),
                                    progress = item.progressFraction.coerceIn(0.02f, 1f),
                                    subtitle = item.subtitle.fixDisplayText(),
                                    onClick = { reanudar(item.title, item.target) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                XuperButton(
                                    text = HistoryPresentation.ACTION_RESUME,
                                    onClick = { reanudar(item.title, item.target) },
                                    enabled = item.target != null && !resolviendoHistorial,
                                    primary = false,
                                )
                            }
                        }
                    }
                }
                val textoError = errorHistorial
                if (!textoError.isNullOrBlank()) {
                    Text(
                        textoError,
                        style = xuperType().bodySmall,
                        color = XuperColors.Error,
                        modifier = Modifier.padding(horizontal = padLateral, vertical = 4.dp),
                    )
                }
            }
            filas.forEach { fila ->
                item(key = "row-${fila.id}", contentType = "poster-row") {
                    XuperSectionTitle(
                        title = (fila.name ?: "").fixDisplayText(),
                        modifier = Modifier.fillMaxWidth().padding(
                            start = padLateral,
                            end = padLateral,
                            top = 26.dp,
                            bottom = 12.dp,
                        ),
                    )
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(horizontal = padLateral),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(fila.assetList, key = { it.contentId }, contentType = { "poster" }) { asset ->
                            XuperPosterCard(
                                asset = asset,
                                title = asset.name.fixDisplayText(),
                                onClick = { onOpenAsset(asset) },
                                modifier = Modifier.width(posterAncho),
                            )
                        }
                    }
                }
            }
        }
    }
}
