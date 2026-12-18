package com.xuperclean.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.Surface
import coil3.compose.AsyncImage
import com.xuperclean.core.model.Channel
import com.xuperclean.tv.data.XuperRepository
import androidx.compose.runtime.mutableIntStateOf
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.tv.ui.common.EmptyState
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.core.ui.UiState
import com.xuperclean.tv.ui.common.rememberAsync
import com.xuperclean.tv.ui.player.PlayerPayload
import com.xuperclean.tv.ui.theme.tvCardColors
import com.xuperclean.tv.ui.theme.tvFocusBorder
import com.xuperclean.tv.ui.theme.tvChipColors

/** Normaliza tildes y mayúsculas para que «pelicula» encuentre «Película». */
private val Acentos = Regex("\\p{M}+")

private fun normalizar(texto: String): String =
    java.text.Normalizer.normalize(texto, java.text.Normalizer.Form.NFD)
        .replace(Acentos, "")
        .lowercase()

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun LiveScreen(onOpenChannel: (PlayerPayload) -> Unit) {
    // Categoría, texto y canal enfocado guardables: salir al reproductor y volver
    // devuelve la guía tal como estaba (antes se perdía todo).
    var categoria by rememberSaveable { mutableStateOf<Long?>(null) }
    // TextFieldValue para leer la selección: «izquierda» con el cursor al principio
    // debe devolver el foco al panel lateral (mismo atrapamiento que en Explorar).
    var campoTexto by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    val busqueda = campoTexto.text
    val focoManager = LocalFocusManager.current
    var focoCanal by rememberSaveable { mutableStateOf<String?>(null) }
    val campoFoco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (focoCanal == null) runCatching { campoFoco.requestFocus() }
    }
    val chipsState = rememberLazyListState()
    // Categorías reales del portal (#3): 38 en el árbol LIVE.
    // Contador de reintentos compartido por categorías y canales: recarga ambas claves.
    var intento by remember { mutableIntStateOf(0) }
    val categorias = rememberAsync("live-categories-$intento") { XuperRepository.liveCategories() }
    val listaCategorias = (categorias as? UiState.Ready)?.value.orEmpty()

    // Los chips NO se desmontan al cambiar de categoría: si desaparecen, el foco del
    // D-pad cae al rail lateral y la guía queda inalcanzable.
    val chipsFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val chipColors = tvChipColors()
    Column(Modifier.fillMaxSize()) {
        val nombreCat = listaCategorias.firstOrNull { it.id == categoria }?.name
        val cargando = rememberAsync("live-channels-$categoria-$intento") {
            val id = categoria
            if (id == null) XuperRepository.liveChannels()
            else XuperRepository.liveChannelsPorColumna(id)
        }
        val canales = (cargando as? UiState.Ready)?.value
        // Filtrado local inmediato: la guía completa ya está en memoria y no se vuelve
        // a consultar el portal por cada tecla.
        // Índice normalizado una sola vez por carga: teclear no debe re-normalizar
        // cada canal en cada tecla (en gama baja se notaba en el buscador del directo).
        val indice = remember(canales) {
            canales.orEmpty().map { c ->
                c to (normalizar(c.alias.orEmpty()) + "\u0000" + normalizar(c.name))
            }
        }
        val filtrados = remember(indice, busqueda) {
            val q = normalizar(busqueda.trim())
            if (q.isEmpty()) indice.map { it.first }
            else indice.filter { (c, nombre) ->
                nombre.contains(q) || c.channelNumber?.toString()?.contains(q) == true
            }.map { it.first }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 32.dp, top = 24.dp, bottom = 16.dp),
        ) {
            val (tituloLive, conteoLive) = when {
                canales == null && nombreCat == null -> "TV en vivo" to null
                canales == null -> nombreCat.orEmpty() to null
                busqueda.isNotBlank() ->
                    "TV en vivo" to "${filtrados.size} de ${canales.size} canales"
                nombreCat == null -> "TV en vivo" to "${canales.size} canales"
                else -> nombreCat to "${canales.size} canales"
            }
            val t = xuperType()
            Text(
                text = tituloLive,
                style = t.display,
                color = XuperColors.Texto,
            )
            if (conteoLive != null) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = conteoLive,
                    style = t.meta,
                    color = XuperColors.TextoSecundario,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 2.dp)
                .onPreviewKeyEvent { e ->
                    when {
                        // Desde el campo (o su icono de limpiar) bajar lleva a las categorías.
                        e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown ->
                            runCatching { chipsFocus.requestFocus() }.isSuccess
                        // «Izquierda» con el cursor al principio sale al panel lateral;
                        // a mitad de texto la tecla sigue moviendo el cursor.
                        e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft &&
                            campoTexto.selection.start == 0 -> {
                            focoManager.moveFocus(FocusDirection.Left)
                            true
                        }
                        else -> false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = campoTexto,
                onValueChange = { campoTexto = it },
                singleLine = true,
                label = { Text("Buscar canal") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                shape = XuperShapes.Control,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = XuperColors.Texto,
                    unfocusedTextColor = XuperColors.Texto,
                    focusedContainerColor = XuperColors.Superficie,
                    unfocusedContainerColor = XuperColors.Superficie,
                    focusedBorderColor = XuperColors.Marfil,
                    unfocusedBorderColor = XuperColors.HairlineFuerte,
                    focusedLabelColor = XuperColors.TextoSecundario,
                    unfocusedLabelColor = XuperColors.TextoSecundario,
                    cursorColor = XuperColors.Marfil,
                    focusedLeadingIconColor = XuperColors.Texto,
                    unfocusedLeadingIconColor = XuperColors.TextoSecundario,
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 8.dp)
                    .clip(XuperShapes.Control)
                    .focusRequester(campoFoco),
            )
        }
        LazyRow(
            state = chipsState,
            contentPadding = PaddingValues(horizontal = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .focusRequester(chipsFocus)
                .padding(bottom = 12.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown) {
                        // La rejilla puede no existir todavía (cargando/error): sin este
                        // guardia, requestFocus sobre un FocusRequester sin adjuntar lanza.
                        runCatching { gridFocus.requestFocus() }.isSuccess
                    } else {
                        false
                    }
                },
        ) {
            item("all", contentType = "chip") {
                FilterChip(
                    selected = categoria == null,
                    onClick = { categoria = null },
                    colors = chipColors,
                    content = { TvText("Todos") },
                )
            }
            items(listaCategorias, key = { it.id }, contentType = { "chip" }) { c ->
                FilterChip(
                    selected = categoria == c.id,
                    onClick = { categoria = c.id },
                    colors = chipColors,
                    content = { TvText(c.name ?: "Categoría") },
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            when (val state = cargando) {
                is UiState.Loading -> LoadingState(Modifier.fillMaxSize(), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.ChannelsGrid)
                is UiState.Error -> ErrorState(
                    mensaje = textoErrorAmable(state.message),
                    onReintentar = { intento++ },
                    modifier = Modifier.fillMaxSize(),
                )
                is UiState.Ready -> if (filtrados.isEmpty()) {
                    EmptyState(
                        "No hay canales que coincidan con \"${busqueda.trim()}\".",
                        Modifier.fillMaxSize(),
                        accion = "Buscar de nuevo",
                        onAccion = {
                            campoTexto = TextFieldValue("")
                            runCatching { campoFoco.requestFocus() }
                        },
                    )
                } else {
                    ChannelGrid(
                        channels = filtrados,
                        gridFocus = gridFocus,
                        focoObjetivo = focoCanal,
                        onEnfocarCanal = { focoCanal = it },
                        onOpenChannel = onOpenChannel,
                    )
                }
            }
        }
    }
}

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelGrid(
    channels: List<Channel>,
    gridFocus: FocusRequester,
    focoObjetivo: String?,
    onEnfocarCanal: (String) -> Unit,
    onOpenChannel: (PlayerPayload) -> Unit,
) {
    val gridState = rememberLazyGridState()
    var focoPendiente by remember { mutableStateOf(true) }
    val consumirFoco: () -> Boolean = {
        if (focoPendiente) {
            focoPendiente = false
            true
        } else {
            false
        }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(240.dp),
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(gridFocus),
    ) {
        items(channels, key = { it.channelCode }, contentType = { "channel" }) { channel ->
            ChannelCard(
                channel = channel,
                focoObjetivo = focoObjetivo,
                consumirFoco = consumirFoco,
                alEnfocar = onEnfocarCanal,
            ) {
                // La URL se resuelve al pulsar (los tickets caducan); el reproductor
                // muestra "Conectando…" mientras tanto.
                onOpenChannel(PlayerPayload.Live(channel))
            }
        }
    }
}

@Composable
private fun ChannelCard(
    channel: Channel,
    focoObjetivo: String?,
    consumirFoco: () -> Boolean,
    alEnfocar: (String) -> Unit,
    onClick: () -> Unit,
) {
    // tv-material publica su propio LocalContentColor y material3.Text no lo lee: con el
    // contenedor de foco violeta el texto caería a negro y desaparecería.
    var enfocado by remember { mutableStateOf(false) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (focoObjetivo == channel.channelCode && consumirFoco()) {
            runCatching { foco.requestFocus() }
        }
    }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 90.dp)
            .focusRequester(foco)
            .onFocusChanged {
                enfocado = it.isFocused
                if (it.isFocused) alEnfocar(channel.channelCode)
            },
        colors = tvCardColors(),
        border = tvFocusBorder(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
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
                        .width(56.dp)
                        .height(56.dp),
                )
            }
            val t = xuperType()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                androidx.compose.material3.Text(
                    text = channel.alias ?: channel.name,
                    style = t.titleSmall,
                    color = XuperColors.Texto,
                    maxLines = 2,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Text(
                        text = "Canal ${channel.channelNumber ?: "·"}",
                        style = t.meta,
                        color = XuperColors.TextoSecundario,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(XuperColors.Telon),
                    )
                    Spacer(Modifier.width(5.dp))
                    androidx.compose.material3.Text(
                        text = "En vivo",
                        style = t.meta,
                        color = XuperColors.TelonClaro,
                    )
                }
            }
        }
    }
}
