package com.xuperclean.desktop.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.common.rememberAsync

/** Secciones de catálogo: filtros reales sobre el pool del home (type/tags del portal). */
enum class CatalogKind(val title: String, val matches: (VodAsset) -> Boolean) {
    Pelicula("Películas", { it.type == "1" || it.programType.equals("movie", ignoreCase = true) }),
    Series("Series", { it.isSeries }),
    Kids("Kids", { it.hasAnyTag("family", "kids", "infantil", "cartoon") }),
    Anime("Anime", { it.hasAnyTag("anime", "animation") }),
}

internal fun VodAsset.hasAnyTag(vararg wanted: String): Boolean {
    val list = tags?.lowercase()?.split(',')?.map { it.trim() } ?: return false
    return wanted.any { w -> list.any { it == w } }
}

@Composable
fun CatalogScreen(kind: CatalogKind, onOpenAsset: (VodAsset) -> Unit) {
    var intento by remember { mutableIntStateOf(0) }
    when (val state = rememberAsync("catalog-${kind.name}-$intento") { XuperRepository.catalogAssets() }) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Grid)
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        is UiState.Ready -> {
            val assets = remember(state.value, kind) { state.value.filter(kind.matches) }
            Column(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
                CatalogHeader(kind.title, conteo = if (assets.isEmpty()) null else "${assets.size} títulos")
                if (assets.isEmpty()) {
                    XuperEmptyState(
                        title = "Sin contenido",
                        message = "Todavía no hay títulos disponibles en esta sección.",
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AssetGrid(assets, onOpenAsset)
                }
            }
        }
    }
}

@Composable
internal fun CatalogHeader(title: String, conteo: String? = null) {
    val t = xuperType()
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 26.dp, bottom = 18.dp),
    ) {
        Text(title, style = t.display, color = XuperColors.Texto)
        if (conteo != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                conteo,
                style = t.meta,
                color = XuperColors.TextoSecundario,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
internal fun AssetGrid(
    assets: List<VodAsset>,
    onOpenAsset: (VodAsset) -> Unit,
    subtitleOf: (VodAsset) -> String? = { null },
    titleOf: (VodAsset) -> String = { it.name.fixDisplayText() },
) {
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(assets, key = { it.contentId }, contentType = { "poster" }) { asset ->
            XuperPosterCard(
                asset = asset,
                title = titleOf(asset),
                subtitle = subtitleOf(asset),
                onClick = { onOpenAsset(asset) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
