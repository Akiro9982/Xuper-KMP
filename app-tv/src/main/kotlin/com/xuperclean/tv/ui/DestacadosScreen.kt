package com.xuperclean.tv.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Surface
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.heroDestacado
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.tv.data.WatchStore
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.EmptyState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.tv.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.rememberAssetEnriquecido
import com.xuperclean.tv.ui.common.rememberAsync
import com.xuperclean.tv.ui.theme.tvFocusBorder

/** Degradado del hero (precalculado, un solo objeto). */
private val HeroScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.5f to Color.Black.copy(alpha = 0.25f),
    1f to Color.Black.copy(alpha = 0.80f),
)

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
    // Scroll y foco guardables: al volver de un detalle se reentra donde se estaba.
    // `focoPendiente` se consume una sola vez (la primera tarjeta destino gana).
    val listState = rememberLazyListState()
    var focoGuardado by rememberSaveable { mutableStateOf<String?>(null) }
    var focoPendiente by remember { mutableStateOf(true) }
    val consumirFoco: () -> Boolean = {
        if (focoPendiente) {
            focoPendiente = false
            true
        } else {
            false
        }
    }
    val alEnfocar: (String) -> Unit = { focoGuardado = it }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (hero != null) {
            item(key = "hero", contentType = "hero") {
                HeroCard(
                    asset = hero,
                    onOpenAsset = onOpenAsset,
                    focoGuardado = focoGuardado,
                    consumirFoco = consumirFoco,
                    alEnfocar = alEnfocar,
                )
            }
        }
        if (continuar.isNotEmpty()) {
            item(key = "continue", contentType = "continue-row") {
                Column {
                    Text(
                        text = "Continuar viendo",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 32.dp, bottom = 10.dp),
                    )
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(continuar, key = { it.assetId }, contentType = { "continue-card" }) { item ->
                            ContinueCard(
                                item = item,
                                onResume = onResume,
                                focoGuardado = focoGuardado,
                                consumirFoco = consumirFoco,
                                alEnfocar = alEnfocar,
                            )
                        }
                    }
                }
            }
        }
        filas.forEach { fila ->
            item(key = "row-${fila.id}", contentType = "poster-row") {
                Column {
                    Text(
                        text = fila.name ?: "",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 32.dp, bottom = 10.dp),
                    )
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(fila.assetList, key = { it.contentId }, contentType = { "poster" }) { asset ->
                            RowCard(
                                asset = asset,
                                onOpenAsset = onOpenAsset,
                                focoGuardado = focoGuardado,
                                consumirFoco = consumirFoco,
                                alEnfocar = alEnfocar,
                            )
                        }
                    }
                }
            }
        }
        item(key = "spacer", contentType = "spacer") { Spacer(Modifier.height(24.dp)) }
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
    val visible = rememberAssetEnriquecido(asset)
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if ((focoGuardado == null || focoGuardado == asset.contentId) && consumirFoco()) {
            runCatching { foco.requestFocus() }
        }
    }
    // Un único objetivo focuseable: la propia tarjeta («Ver ahora» es solo el rótulo
    // visual). Antes convivían el Surface pulsable y un Button interior, dos paradas
    // de foco para la misma acción.
    Surface(
        onClick = { onOpenAsset(asset) },
        modifier = Modifier
            .padding(horizontal = 32.dp)
            .fillMaxWidth()
            .height(300.dp)
            .focusRequester(foco)
            .onFocusChanged { if (it.isFocused) alEnfocar(asset.contentId) }
            .semantics { contentDescription = "Ver ahora: ${visible.name}" },
        border = tvFocusBorder(grosor = 4.dp),
    ) {
        Box {
            PosterImage(asset = visible, modifier = Modifier.fillMaxSize(), light = false)
            Box(Modifier.matchParentSize().background(HeroScrim))
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = visible.name,
                        style = MaterialTheme.typography.displaySmall,
                        color = Color.White,
                        maxLines = 2,
                    )
                    val tags = visible.tags
                    if (!tags.isNullOrEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tags.replace(",", " · "),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Text(
                        "Ver ahora",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

/** Tarjeta de «Continuar viendo»: póster, capítulo y barra de avance (#8). */
@Composable
private fun ContinueCard(
    item: WatchProgress,
    onResume: (WatchProgress) -> Unit,
    focoGuardado: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
) {
    val asset = remember(item) { item.toVodAsset() }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (focoGuardado == item.assetId && consumirFoco()) {
            runCatching { foco.requestFocus() }
        }
    }
    val subtitulo = listOfNotNull(
        item.episodeLabel,
        if (item.remainingMinutes > 0) "${item.remainingMinutes} min" else null,
    ).joinToString(" · ").ifBlank { null }

    Surface(
        onClick = { onResume(item) },
        modifier = Modifier
            .height(150.dp)
            .width(266.dp)
            .focusRequester(foco)
            .onFocusChanged { if (it.isFocused) alEnfocar(item.assetId) },
        border = tvFocusBorder(),
    ) {
        Box {
            PosterImage(
                asset = asset,
                modifier = Modifier.fillMaxSize(),
                showTitle = true,
                light = true,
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

/** Tarjeta de fila: tamaño fijo (16:9) para no medir imágenes enormes. */
@Composable
private fun RowCard(
    asset: VodAsset,
    onOpenAsset: (VodAsset) -> Unit,
    focoGuardado: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (focoGuardado == asset.contentId && consumirFoco()) {
            runCatching { foco.requestFocus() }
        }
    }
    Surface(
        onClick = { onOpenAsset(asset) },
        modifier = Modifier
            .height(150.dp)
            .width(266.dp)
            .focusRequester(foco)
            .onFocusChanged { if (it.isFocused) alEnfocar(asset.contentId) },
        border = tvFocusBorder(),
    ) {
        PosterImage(asset = asset, modifier = Modifier.fillMaxSize(), showTitle = true, light = true)
    }
}
