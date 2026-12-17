package com.xuperclean.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.heroDestacado
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.WatchStore
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.rememberAssetEnriquecido
import com.xuperclean.mobile.ui.common.rememberAsync

private val HeroScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.5f to Color.Black.copy(alpha = 0.2f),
    1f to Color.Black.copy(alpha = 0.85f),
)

@Composable
fun HomeScreen(
    onOpenAsset: (VodAsset) -> Unit,
    onResume: (WatchProgress) -> Unit = { onOpenAsset(it.toVodAsset()) },
    alIrAVivo: () -> Unit = {},
) {
    // Contador de reintentos: al cambiar, la clave de rememberAsync recarga.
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
        data.recommendList.asSequence()
            .flatMap { it.assetList.asSequence() }
            .toList()
            .heroDestacado()
    }
    val continuar = remember { WatchStore.resumable() }

    // Scroll guardable: cambiar de pestaña o volver de un detalle conserva la posición.
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (hero != null) {
            item(key = "hero", contentType = "hero") { HeroCard(hero, onOpenAsset) }
        }
        if (continuar.isNotEmpty()) {
            item(key = "continue", contentType = "continue-row") {
                Column(Modifier.padding(top = 14.dp)) {
                    Text(
                        text = "Continuar viendo",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    )
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(continuar, key = { it.assetId }, contentType = { "continue-card" }) { item ->
                            ContinueCard(item, onResume)
                        }
                    }
                }
            }
        }
        filas.forEach { fila ->
            item(key = "row-${fila.id}", contentType = "poster-row") {
                Column(Modifier.padding(top = 14.dp)) {
                    Text(
                        text = fila.name ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    )
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(fila.assetList, key = { it.contentId }, contentType = { "poster" }) { asset ->
                            RowCard(asset, onOpenAsset)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCard(asset: VodAsset, onOpenAsset: (VodAsset) -> Unit) {
    val visible = rememberAssetEnriquecido(asset)
    // Toda la tarjeta es tappable (el botón conserva su toque propio, misma acción).
    Box(
        Modifier
            .fillMaxWidth()
            .height(230.dp)
            .clickable { onOpenAsset(asset) },
    ) {
        PosterImage(asset = visible, modifier = Modifier.fillMaxSize(), light = false)
        Box(Modifier.matchParentSize().background(HeroScrim))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
        ) {
            Text(
                text = visible.name,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                maxLines = 2,
            )
            val tags = visible.tags
            if (!tags.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = tags.replace(",", " · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { onOpenAsset(asset) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text("Ver ahora")
            }
        }
    }
}

/** Tarjeta de «Continuar viendo»: póster, capítulo y barra de avance (#8). */
@Composable
private fun ContinueCard(item: WatchProgress, onResume: (WatchProgress) -> Unit) {
    val asset = remember(item) { item.toVodAsset() }
    val subtitulo = listOfNotNull(
        item.episodeLabel,
        if (item.remainingMinutes > 0) "${item.remainingMinutes} min" else null,
    ).joinToString(" · ").ifBlank { null }

    Box(
        Modifier
            .width(180.dp)
            .height(101.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onResume(item) },
    ) {
        PosterImage(
            asset = asset,
            modifier = Modifier.fillMaxSize(),
            showTitle = true,
            light = false,
            subtitle = subtitulo,
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(3.dp)
                .background(Color.White.copy(alpha = 0.28f)),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(item.fraction.toFloat().takeIf { it > 0f } ?: 0.02f)
                .height(3.dp)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun RowCard(asset: VodAsset, onOpenAsset: (VodAsset) -> Unit) {
    Box(
        Modifier
            .width(160.dp)
            .height(90.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
            .clickable { onOpenAsset(asset) },
    ) {
        PosterImage(asset = asset, modifier = Modifier.fillMaxSize(), showTitle = true, light = false)
    }
}
