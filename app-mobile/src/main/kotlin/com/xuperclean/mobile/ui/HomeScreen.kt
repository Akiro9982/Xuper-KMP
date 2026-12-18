package com.xuperclean.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.heroDestacado
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperContinueCard
import com.xuperclean.core.ui.design.XuperHero
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.WatchStore
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.rememberAsync

@Composable
fun HomeScreen(
    onOpenAsset: (VodAsset) -> Unit,
    onResume: (WatchProgress) -> Unit = { onOpenAsset(it.toVodAsset()) },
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
        is UiState.Ready -> HomeContent(state.value, onOpenAsset, onResume)
    }
}

@Composable
private fun HomeContent(
    data: NextColumnsData,
    onOpenAsset: (VodAsset) -> Unit,
    onResume: (WatchProgress) -> Unit,
) {
    val filas = remember(data) { data.recommendList.filter { it.assetList.isNotEmpty() } }
    val hero = remember(data) {
        data.recommendList.asSequence().flatMap { it.assetList.asSequence() }.toList().heroDestacado()
    }
    val continuar = remember { WatchStore.resumable() }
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
            if (continuar.isNotEmpty()) {
                item(key = "continue", contentType = "continue-row") {
                    XuperSectionTitle(
                        title = "Continuar viendo",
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
                        items(continuar, key = { it.assetId }, contentType = { "continue-card" }) { item ->
                            val asset = remember(item) { item.toVodAsset() }
                            val subtitulo = listOfNotNull(
                                item.episodeLabel,
                                if (item.remainingMinutes > 0) "Restan ${item.remainingMinutes} min" else null,
                            ).joinToString(" · ").ifBlank { null }
                            XuperContinueCard(
                                asset = asset,
                                title = asset.name.fixDisplayText(),
                                progress = item.fraction.toFloat().coerceIn(0.02f, 1f),
                                subtitle = subtitulo,
                                onClick = { onResume(item) },
                                modifier = Modifier.width(continuarAncho),
                            )
                        }
                    }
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
