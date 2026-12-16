package com.xuperclean.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.xuperclean.core.model.VodAsset
import com.xuperclean.desktop.data.XuperRepository
import androidx.compose.runtime.mutableIntStateOf
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.ui.common.EmptyState
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.desktop.ui.common.rememberAsync

enum class CatalogKind(val title: String, val matches: (VodAsset) -> Boolean) {
    Pelicula("Películas", { it.type == "1" || it.programType.equals("movie", ignoreCase = true) }),
    Series("Series", { it.isSeries }),
    Kids("Kids", { it.hasAnyTag("family", "kids", "infantil", "cartoon") }),
    Anime("Anime", { it.hasAnyTag("anime", "animation") }),
}

/** Compara contra los tags del portal, que es el único clasificador real del catálogo free. */
private fun VodAsset.hasAnyTag(vararg wanted: String): Boolean {
    val list = tags?.lowercase()?.split(',')?.map { it.trim() } ?: return false
    return wanted.any { w -> list.any { it == w } }
}

@Composable
internal fun CatalogHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 32.dp, top = 20.dp, bottom = 12.dp),
    )
}

internal val HeroScrim = androidx.compose.ui.graphics.Brush.verticalGradient(
    0f to Color.Transparent,
    0.5f to Color.Black.copy(alpha = 0.25f),
    1f to Color.Black.copy(alpha = 0.85f),
)

@Composable
fun CatalogScreen(kind: CatalogKind, onOpenAsset: (VodAsset) -> Unit) {
    // Contador de reintentos: al cambiar, la clave de rememberAsync recarga.
    var intento by remember { mutableIntStateOf(0) }
    when (val state = rememberAsync("catalog-${kind.name}-$intento") { XuperRepository.homeAssets() }) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize())
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        is UiState.Ready -> {
            val assets = remember(state.value, kind) { state.value.filter(kind.matches) }
            Column(Modifier.fillMaxSize()) {
                CatalogHeader(if (assets.isEmpty()) kind.title else "${kind.title} · ${assets.size}")
                if (assets.isEmpty()) {
                    EmptyState(
                        "Tu plan no incluye títulos de ${kind.title.lowercase()} por ahora.\n" +
                            "Prueba en Destacados o en la búsqueda.",
                        Modifier.fillMaxSize(),
                    )
                } else {
                    AssetGrid(assets, onOpenAsset)
                }
            }
        }
    }
}

@Composable
internal fun AssetGrid(
    assets: List<VodAsset>,
    onOpenAsset: (VodAsset) -> Unit,
    subtitleOf: (VodAsset) -> String? = { null },
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(210.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 32.dp, end = 32.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(assets, key = { it.contentId }, contentType = { "poster" }) { asset ->
            Card(
                onClick = { onOpenAsset(asset) },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Box {
                    PosterImage(
                        asset = asset,
                        modifier = Modifier.fillMaxSize(),
                        showTitle = true,
                        light = false, // tarjeta 16:9 → usar el backdrop "stage", no el póster 2:3
                        subtitle = subtitleOf(asset),
                    )
                }
            }
        }
    }
}
