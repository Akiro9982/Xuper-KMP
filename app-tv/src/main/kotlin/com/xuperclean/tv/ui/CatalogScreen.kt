package com.xuperclean.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.xuperclean.core.model.VodAsset
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.tv.ui.common.EmptyState
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.tv.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.tv.ui.common.rememberAsync
import com.xuperclean.tv.ui.theme.tvFocusBorder
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.xuperType

/** Secciones de catÃ¡logo: filtros reales sobre el pool del home (type/tags del portal). */
enum class CatalogKind(val title: String, val matches: (VodAsset) -> Boolean) {
    Pelicula("Películas", { it.type == "1" || it.programType.equals("movie", ignoreCase = true) }),
    Series("Series", { it.isSeries }),
    Kids("Kids", { it.hasAnyTag("family", "kids", "infantil", "cartoon") }),
    Anime("Anime", { it.hasAnyTag("anime", "animation") }),
}

/** Compara contra los tags del portal, el Ãºnico clasificador real del catÃ¡logo free. */
internal fun VodAsset.hasAnyTag(vararg wanted: String): Boolean {
    val list = tags?.lowercase()?.split(',')?.map { it.trim() } ?: return false
    return wanted.any { w -> list.any { it == w } }
}

@Composable
fun CatalogScreen(kind: CatalogKind, onOpenAsset: (VodAsset) -> Unit) {
    // Contador de reintentos: al cambiar, la clave de rememberAsync recarga.
    var intento by remember { mutableIntStateOf(0) }
    when (val state = rememberAsync("catalog-${kind.name}-$intento") {
        XuperRepository.catalogAssets()
    }) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Grid)
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        is UiState.Ready -> CatalogGrid(kind, state.value, onOpenAsset)
    }
}

@Composable
private fun CatalogGrid(
    kind: CatalogKind,
    assets: List<VodAsset>,
    onOpenAsset: (VodAsset) -> Unit,
) {
    val assetsFiltrados = remember(assets, kind) { assets.filter(kind.matches) }
    // Scroll y foco guardables por sección: Película/Series/Kids/Anime conservan cada
    // una su posiciÃ³n y su tarjeta enfocada al volver de un detalle.
    val gridState = rememberLazyGridState()
    var focoGuardado by rememberSaveable { mutableStateOf<String?>(null) }
    var focoPendiente by remember { mutableStateOf(true) }
    val objetivo = focoGuardado ?: assetsFiltrados.firstOrNull()?.contentId
    val consumirFoco: () -> Boolean = {
        if (focoPendiente) {
            focoPendiente = false
            true
        } else {
            false
        }
    }
    if (assetsFiltrados.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            CatalogHeader(kind.title)
            EmptyState(
                "TodavÃ­a no hay contenido disponible en esta sección.",
                Modifier.fillMaxSize(),
            )
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        CatalogHeader(kind.title, conteo = "${assetsFiltrados.size} títulos")
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(168.dp),
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(assetsFiltrados, key = { it.contentId }, contentType = { "poster" }) { asset ->
                GridCard(
                    asset = asset,
                    onOpenAsset = onOpenAsset,
                    focoObjetivo = objetivo,
                    consumirFoco = consumirFoco,
                    alEnfocar = { focoGuardado = it },
                )
            }
        }
    }
}

@Composable
internal fun CatalogHeader(title: String, conteo: String? = null) {
    val t = xuperType()
    Row(
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 16.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            text = title,
            style = t.display,
            color = XuperColors.Texto,
        )
        if (conteo != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = conteo,
                style = t.meta,
                color = XuperColors.TextoSecundario,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun GridCard(
    asset: VodAsset,
    onOpenAsset: (VodAsset) -> Unit,
    focoObjetivo: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (focoObjetivo == asset.contentId && consumirFoco()) {
            runCatching { foco.requestFocus() }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            onClick = { onOpenAsset(asset) },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .focusRequester(foco)
                .onFocusChanged { if (it.isFocused) alEnfocar(asset.contentId) },
            border = tvFocusBorder(),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
        ) {
            PosterImage(asset = asset, modifier = Modifier.fillMaxSize(), showTitle = false, light = true)
        }
        Text(
            text = asset.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
        )
    }
}
