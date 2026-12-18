package com.xuperclean.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.model.Channel
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.design.XuperChip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.rememberAsync
import com.xuperclean.mobile.ui.player.PlayerPayload

/** Secciones de catálogo: filtros reales sobre el pool del home (type/tags del portal). */
enum class CatalogKind(val title: String, val matches: (VodAsset) -> Boolean) {
    Pelicula("Películas", { it.type == "1" || it.programType.equals("movie", ignoreCase = true) }),
    Series("Series", { it.isSeries }),
    Kids("Kids", { it.hasAnyTag("family", "kids", "infantil", "cartoon") }),
    Anime("Anime", { it.hasAnyTag("anime", "animation") }),
}

/** Compara contra los tags del portal, el único clasificador real del catálogo free. */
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
private fun CatalogGrid(kind: CatalogKind, assets: List<VodAsset>, onOpenAsset: (VodAsset) -> Unit) {
    val assetsFiltrados = remember(assets, kind) { assets.filter(kind.matches) }
    if (assetsFiltrados.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            Header(kind.title)
            XuperEmptyState(
                title = "Sin contenido",
                message = "Todavía no hay títulos disponibles en esta sección.",
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }
    val gridState = rememberLazyGridState()
    Column(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        Header(kind.title, muted = "${assetsFiltrados.size} títulos")
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(132.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(assetsFiltrados, key = { it.contentId }, contentType = { "poster" }) { asset ->
                XuperPosterCard(
                    asset = asset,
                    title = asset.name.fixDisplayText(),
                    onClick = { onOpenAsset(asset) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun Header(title: String, muted: String? = null) {
    val t = xuperType()
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp),
    ) {
        Text(
            text = title,
            style = t.display,
            color = XuperColors.Texto,
        )
        if (muted != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = muted,
                style = t.meta,
                color = XuperColors.TextoSecundario,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
fun LiveScreen(onOpenChannel: (PlayerPayload) -> Unit) {
    var categoria by rememberSaveable { mutableStateOf<Long?>(null) }
    // Contador de reintentos: recarga categorías y canales al cambiar.
    var intento by remember { mutableIntStateOf(0) }
    val categorias = rememberAsync("live-categories-$intento") { XuperRepository.liveCategories() }
    val listaCategorias = (categorias as? UiState.Ready)?.value.orEmpty()

    when (val state = rememberAsync("live-channels-$categoria-$intento") {
        val id = categoria
        if (id == null) XuperRepository.liveChannels()
        else XuperRepository.liveChannelsPorColumna(id)
    }) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Channels)
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(state.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        is UiState.Ready -> LiveGrid(
            channels = state.value,
            categorias = listaCategorias,
            categoria = categoria,
            onCategoria = { categoria = it },
            onOpenChannel = onOpenChannel,
        )
    }
}

@Composable
private fun LiveGrid(
    channels: List<Channel>,
    categorias: List<com.xuperclean.core.model.ColumnInfo>,
    categoria: Long?,
    onCategoria: (Long?) -> Unit,
    onOpenChannel: (PlayerPayload) -> Unit,
) {
    val chipsState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    Column(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        val nombreCat = categorias.firstOrNull { it.id == categoria }?.name
        Header(if (nombreCat == null) "TV en vivo" else nombreCat, muted = "${channels.size} canales")
        LazyRow(
            state = chipsState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 14.dp),
        ) {
            item("all", contentType = "chip") {
                XuperChip(label = "Todos", selected = categoria == null, onClick = { onCategoria(null) })
            }
            items(categorias, key = { it.id }, contentType = { "chip" }) { c ->
                XuperChip(
                    label = c.name ?: "Categoría",
                    selected = categoria == c.id,
                    onClick = { onCategoria(c.id) },
                )
            }
        }
        if (channels.isEmpty()) {
            XuperEmptyState(
                title = "Sin canales",
                message = "No hay canales disponibles en esta categoría.",
                modifier = Modifier.fillMaxSize(),
            )
            return@Column
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(168.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(channels, key = { it.channelCode }, contentType = { "channel" }) { channel ->
                ChannelCard(channel) {
                    // La URL se resuelve al pulsar (los tickets caducan)
                    onOpenChannel(PlayerPayload.Live(channel))
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(channel: Channel, onClick: () -> Unit) {
    val t = xuperType()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(XuperShapes.Card)
            .background(XuperColors.SuperficieAlta)
            .border(1.dp, XuperColors.Hairline, XuperShapes.Card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val logo = channel.posterUrl
        if (!logo.isNullOrBlank()) {
            AsyncImage(
                model = logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(XuperColors.SuperficieMax)
                    .padding(4.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(XuperColors.SuperficieMax),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = channel.channelNumber?.toString() ?: "·",
                    style = t.titleSmall,
                    color = XuperColors.TextoSecundario,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = channel.alias ?: channel.name ?: "Canal",
                style = t.titleSmall,
                color = XuperColors.Texto,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (channel.channelNumber != null) "Canal ${channel.channelNumber}" else "Canal",
                    style = t.labelSmall,
                    color = XuperColors.TextoSecundario,
                    maxLines = 1,
                )
                Spacer(Modifier.width(5.dp))
                Box(
                    Modifier
                        .size(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(XuperColors.Telon),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "En vivo",
                    style = t.labelSmall,
                    color = XuperColors.TelonClaro,
                    maxLines = 1,
                )
            }
        }
    }
}
