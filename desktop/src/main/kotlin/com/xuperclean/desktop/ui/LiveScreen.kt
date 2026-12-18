package com.xuperclean.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xuperclean.core.model.Channel
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.design.XuperBadge
import com.xuperclean.core.ui.design.XuperChip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.common.rememberAsync
import com.xuperclean.desktop.ui.player.PlayerPayload
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Color

@Composable
fun LiveScreen(onOpenChannel: (PlayerPayload) -> Unit) {
    var filtro by remember { mutableStateOf("") }
    var categoria by remember { mutableStateOf<Long?>(null) }

    var intento by remember { mutableIntStateOf(0) }
    val categorias = rememberAsync("live-categories-$intento") { XuperRepository.liveCategories() }
    val listaCategorias = (categorias as? UiState.Ready)?.value.orEmpty()

    val clave = "live-channels-$categoria-$intento"
    val estado = rememberAsync(clave) {
        val id = categoria
        if (id == null) XuperRepository.liveChannels() else XuperRepository.liveChannelsPorColumna(id)
    }

    when (estado) {
        is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Channels)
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
            val t = xuperType()
            val chipsState = rememberLazyListState()
            val gridState = rememberLazyGridState()
            Column(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
                val nombreCat = listaCategorias.firstOrNull { it.id == categoria }?.name
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 26.dp, bottom = 16.dp),
                ) {
                    Text("TV en vivo", style = t.display, color = XuperColors.Texto)
                    if (nombreCat != null) {
                        Text(
                            nombreCat,
                            style = t.meta,
                            color = XuperColors.TextoSecundario,
                            modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                        )
                    }
                    Text(
                        "${canales.size} canales",
                        style = t.meta,
                        color = XuperColors.TextoApagado,
                        modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
                    )
                }

                LazyRow(
                    state = chipsState,
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 14.dp),
                ) {
                    item("all", contentType = "chip") {
                        XuperChip(label = "Todos", selected = categoria == null, onClick = { categoria = null })
                    }
                    items(listaCategorias, key = { it.id }, contentType = { "chip" }) { c ->
                        XuperChip(
                            label = c.name ?: "Categoría",
                            selected = categoria == c.id,
                            onClick = { categoria = c.id },
                        )
                    }
                }

                OutlinedTextField(
                    value = filtro,
                    onValueChange = { filtro = it },
                    placeholder = { Text("Filtrar por nombre o número", color = XuperColors.TextoApagado) },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null, tint = XuperColors.TextoApagado)
                    },
                    shape = XuperShapes.Control,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = XuperColors.SuperficieAlta,
                        unfocusedContainerColor = XuperColors.SuperficieAlta,
                        focusedTextColor = XuperColors.Texto,
                        unfocusedTextColor = XuperColors.Texto,
                        cursorColor = XuperColors.Marfil,
                        focusedBorderColor = XuperColors.TextoSecundario,
                        unfocusedBorderColor = XuperColors.Hairline,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).padding(bottom = 14.dp),
                )

                if (canales.isEmpty()) {
                    XuperEmptyState(
                        title = if (filtro.isNotBlank()) "Sin coincidencias" else "Sin canales",
                        message = if (filtro.isNotBlank()) {
                            "No hay canales que coincidan con \"${filtro.trim()}\"."
                        } else {
                            "No hay canales disponibles en esta categoría."
                        },
                        actionLabel = if (filtro.isNotBlank()) "Limpiar filtro" else null,
                        onAction = if (filtro.isNotBlank()) ({ filtro = "" }) else null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(300.dp),
                        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 28.dp),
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
    val t = xuperType()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(78.dp)
            .clip(XuperShapes.Card)
            .background(XuperColors.SuperficieAlta)
            .border(1.dp, XuperColors.Hairline, XuperShapes.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(XuperColors.SuperficieMax),
            contentAlignment = Alignment.Center,
        ) {
            val logo = ch.posterUrl
            if (!logo.isNullOrBlank()) {
                AsyncImage(
                    model = logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(5.dp),
                )
            } else {
                Text(
                    "${ch.channelNumber ?: "—"}",
                    style = t.titleSmall,
                    color = XuperColors.TextoSecundario,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                ch.alias ?: ch.name ?: "Canal",
                style = t.titleSmall,
                color = XuperColors.Texto,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Canal ${ch.channelNumber ?: "—"}", style = t.meta, color = XuperColors.TextoSecundario)
                Box(Modifier.size(6.dp).clip(CircleShape).background(XuperColors.Telon))
                Text("En vivo", style = t.meta, color = XuperColors.TelonClaro)
            }
        }
        val etiqueta = qualityLabel(ch.quality)
        if (etiqueta != null) {
            XuperBadge(
                text = etiqueta,
                color = XuperColors.SuperficieMax,
                contentColor = XuperColors.TextoSecundario,
            )
        }
    }
}

private fun qualityLabel(quality: String?): String? = when (quality) {
    "2" -> "HD"
    "3" -> "FHD"
    "4" -> "4K"
    else -> null
}
