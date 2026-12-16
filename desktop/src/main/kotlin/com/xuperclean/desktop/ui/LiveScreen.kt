package com.xuperclean.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.xuperclean.core.model.Channel
import com.xuperclean.desktop.data.XuperRepository
import androidx.compose.runtime.mutableIntStateOf
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.ui.common.EmptyState
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.core.ui.UiState
import com.xuperclean.desktop.ui.common.rememberAsync
import com.xuperclean.desktop.ui.player.PlayerPayload
import coil3.compose.AsyncImage

@Composable
fun LiveScreen(onOpenChannel: (PlayerPayload) -> Unit) {
    var filtro by remember { mutableStateOf("") }
    var categoria by remember { mutableStateOf<Long?>(null) }

    // Categorías reales del portal (#3): 38 en el árbol LIVE.
    // El contador de reintentos recarga categorías y canales al cambiar.
    var intento by remember { mutableIntStateOf(0) }
    val categorias = rememberAsync("live-categories-$intento") { XuperRepository.liveCategories() }
    val listaCategorias = (categorias as? UiState.Ready)?.value.orEmpty()

    val clave = "live-channels-$categoria-$intento"
    val estado = rememberAsync(clave) {
        val id = categoria
        if (id == null) XuperRepository.liveChannels()
        else XuperRepository.liveChannelsPorColumna(id)
    }

    when (estado) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize())
        is UiState.Error -> ErrorState(
            mensaje = textoErrorAmable(estado.message),
            onReintentar = { intento++ },
            modifier = Modifier.fillMaxSize(),
        )
        is UiState.Ready -> {
            val canales = remember(estado.value, filtro) {
                val q = filtro.trim().lowercase()
                if (q.isEmpty()) estado.value
                else estado.value.filter { c ->
                    (c.alias ?: c.name).lowercase().contains(q) ||
                        c.channelNumber?.toString() == q ||
                        (c.channelNumber?.toString()?.startsWith(q) == true)
                }
            }
            Column(Modifier.fillMaxSize()) {
                val nombreCat = listaCategorias.firstOrNull { it.id == categoria }?.name
                CatalogHeader(
                    if (nombreCat == null) "TV en vivo · ${canales.size} canales"
                    else "$nombreCat · ${canales.size} canales",
                )
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    item("all", contentType = "chip") {
                        androidx.compose.material3.FilterChip(
                            selected = categoria == null,
                            onClick = { categoria = null },
                            label = { Text("Todos") },
                        )
                    }
                    items(listaCategorias, key = { it.id }, contentType = { "chip" }) { c ->
                        androidx.compose.material3.FilterChip(
                            selected = categoria == c.id,
                            onClick = { categoria = c.id },
                            label = { Text(c.name ?: "Categoría") },
                        )
                    }
                }
                OutlinedTextField(
                    value = filtro,
                    onValueChange = { filtro = it },
                    label = { Text("Filtrar por nombre o número") },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp)
                        .padding(bottom = 12.dp),
                )
                if (canales.isEmpty() && filtro.isNotBlank()) {
                    EmptyState(
                        "No hay canales que coincidan con \"${filtro.trim()}\".",
                        Modifier.fillMaxSize(),
                        accion = "Buscar de nuevo",
                        onAccion = { filtro = "" },
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(280.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 32.dp, end = 32.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(canales, key = { it.channelCode }, contentType = { "channel" }) { ch ->
                            ChannelCard(ch) { onOpenChannel(PlayerPayload.Live(ch)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(ch: Channel, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(52.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) {
                val logo = ch.posterUrl
                if (!logo.isNullOrBlank()) {
                    AsyncImage(
                        model = logo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                    )
                } else {
                    Text(
                        "${ch.channelNumber ?: "·"}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    ch.alias ?: ch.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
                Text(
                    "Canal ${ch.channelNumber ?: "·"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val etiqueta = qualityLabel(ch.quality)
            if (etiqueta != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.extraSmall,
                ) {
                    Text(
                        etiqueta,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/** `quality`: 1 SD · 2 HD · 3 FHD · 4 4K (ver iptv-api.md §5). */
private fun qualityLabel(quality: String?): String? = when (quality) {
    "2" -> "HD"
    "3" -> "FHD"
    "4" -> "4K"
    else -> null
}
