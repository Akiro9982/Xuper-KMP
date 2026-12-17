package com.xuperclean.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.VodAsset
import com.xuperclean.desktop.data.DesktopWatchStore
import com.xuperclean.desktop.data.XuperRepository
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableIntStateOf
import com.xuperclean.core.model.heroDestacado
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.rememberAssetEnriquecido
import com.xuperclean.desktop.ui.common.rememberAsync

@Composable
fun DestacadosScreen(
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
        is UiState.Ready -> {
            val filas = remember(state.value) {
                state.value.recommendList.filter { it.assetList.isNotEmpty() }
            }
            val hero = remember(state.value) {
                state.value.recommendList.asSequence()
                    .flatMap { it.assetList.asSequence() }
                    .toList()
                    .heroDestacado()
            }
            val continuar = remember { DesktopWatchStore.resumable() }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (hero != null) item("hero", contentType = "hero") {
                    val heroVisible = rememberAssetEnriquecido(hero)
                    // Toda la tarjeta es pulsable (el botón conserva su clic propio).
                    Box(
                        Modifier
                            .padding(horizontal = 32.dp)
                            .fillMaxWidth()
                            .height(300.dp)
                            .clickable { onOpenAsset(hero) },
                    ) {
                        PosterImage(asset = heroVisible, modifier = Modifier.fillMaxSize(), light = false)
                        Box(Modifier.matchParentSize().background(HeroScrim))
                        Column(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(24.dp),
                        ) {
                            Text(heroVisible.name, style = MaterialTheme.typography.displaySmall, color = Color.White, maxLines = 2)
                            val tags = heroVisible.tags
                            if (!tags.isNullOrEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(tags.replace(",", " · "), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.75f))
                            }
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { onOpenAsset(hero) }) { Text("Ver ahora") }
                        }
                    }
                }
                if (continuar.isNotEmpty()) {
                    item("continue", contentType = "continue-row") {
                        Column {
                            Text(
                                "Continuar viendo",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(start = 32.dp, bottom = 10.dp),
                            )
                            LazyRow(
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(continuar, key = { it.assetId }, contentType = { "continue-card" }) { item ->
                                    ContinueCard(item, onResume)
                                }
                            }
                        }
                    }
                }
                filas.forEach { fila ->
                    item("row-${fila.id}", contentType = "poster-row") {
                        Column {
                            Text(
                                fila.name ?: "",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(start = 32.dp, bottom = 10.dp),
                            )
                            LazyRow(
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(fila.assetList, key = { it.contentId }, contentType = { "poster" }) { asset ->
                                    Card(
                                        onClick = { onOpenAsset(asset) },
                                        modifier = Modifier.width(266.dp).height(150.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ) {
                                        Box { PosterImage(asset = asset, modifier = Modifier.fillMaxSize(), showTitle = true, light = false) }
                                    }
                                }
                            }
                        }
                    }
                }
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

    Card(
        onClick = { onResume(item) },
        modifier = Modifier.width(266.dp).height(150.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box {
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
}
