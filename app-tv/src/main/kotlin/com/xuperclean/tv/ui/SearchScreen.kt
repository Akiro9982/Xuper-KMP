package com.xuperclean.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.draw.clip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.fixDisplayText
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.tv.ui.common.EmptyState
import com.xuperclean.tv.ui.common.ErrorState
import com.xuperclean.tv.ui.common.LoadingState
import com.xuperclean.tv.ui.common.PosterImage
import com.xuperclean.core.ui.UiState
import com.xuperclean.tv.ui.common.rememberAsync
import com.xuperclean.tv.ui.theme.tvFocusBorder

@Composable
fun SearchScreen(onOpenAsset: (VodAsset) -> Unit) {
    // Consulta y Ãºltimo tÃ©rmino buscado guardables: cambiar de pestaÃ±a no borra la bÃºsqueda.
    // El texto vive como TextFieldValue para leer la selecciÃ³n: con el cursor al
    // principio, Â«izquierdaÂ» debe devolver el foco al panel (ver el preview de abajo).
    var campoTexto by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    val query = campoTexto.text
    val focoManager = LocalFocusManager.current
    var submitted by rememberSaveable { mutableStateOf("") }
    var intento by remember { mutableIntStateOf(0) }
    val campoFoco = remember { FocusRequester() }
    // Foco de la primera tarjeta de resultados: desde el campo, Â«abajoÂ» debe llevar
    // a la rejilla (el propio TextField consume DPAD_DOWN para mover el cursor).
    // Mismo patrÃ³n que LiveScreen (campo â†’ categorÃ­as â†’ rejilla).
    val primerFoco = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { campoFoco.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        CatalogHeader("Buscar")
        OutlinedTextField(
            value = campoTexto,
            onValueChange = { campoTexto = it },
            label = { Text("Buscar películas y series") },
            singleLine = true,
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
                focusedTrailingIconColor = XuperColors.Texto,
                unfocusedTrailingIconColor = XuperColors.TextoSecundario,
            ),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            campoTexto = TextFieldValue("")
                            submitted = ""
                            runCatching { campoFoco.requestFocus() }
                        },
                    ) {
                        Icon(Icons.Filled.Clear, contentDescription = "Borrar bÃºsqueda")
                    }
                }
            },
            modifier = Modifier
                .padding(start = 32.dp, end = 32.dp)
                .clip(XuperShapes.Control)
                .fillMaxWidth()
                .focusRequester(campoFoco)
                .onPreviewKeyEvent { e ->
                    when {
                        e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown ->
                            runCatching { primerFoco.requestFocus() }.isSuccess
                        // Â«IzquierdaÂ» con el cursor al principio sale al panel lateral:
                        // el TextField consume la tecla para mover el cursor y, sin esto,
                        // el foco queda atrapado en el campo (no se puede volver al rail).
                        // Con el cursor a mitad de texto la tecla sigue editando, como siempre.
                        e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft &&
                            campoTexto.selection.start == 0 -> {
                            focoManager.moveFocus(FocusDirection.Left)
                            true
                        }
                        else -> false
                    }
                },
        )

        // Buscar al pulsar enter/center en el teclado (cuando el texto tiene 3+ caracteres
        // y cambia): el buscador del portal es sensible al texto completo.
        androidx.compose.runtime.LaunchedEffect(query) {
            if (query.length >= 3) {
                kotlinx.coroutines.delay(600) // debounce leve
                submitted = query
            }
        }

        if (submitted.isNotEmpty()) {
            when (val state = rememberAsync("search-$submitted-$intento") {
                XuperRepository.search(submitted, pageSize = 50)
            }) {
                is UiState.Loading -> LoadingState(Modifier.fillMaxSize().padding(top = 24.dp), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.ResultsTv)
                is UiState.Error -> ErrorState(
                    mensaje = textoErrorAmable(state.message),
                    onReintentar = { intento++ },
                    modifier = Modifier.fillMaxSize(),
                )
                is UiState.Ready -> {
                    // Memoizado: teclear en el buscador recompone la pantalla y no debe
                    // recalcular el aplanado y la agrupaciÃ³n en cada tecla.
                    val resultados = remember(state.value) {
                        val items = state.value.searchItemList
                            .flatMap { it.itemList }
                            .map { it.toVodAsset() }
                        // Una ficha por serie, uniendo temporadas y tÃ­tulos alternos por alias (#4).
                        com.xuperclean.core.SeriesGrouping.searchResults(items)
                    }

                    if (resultados.isEmpty()) {
                        EmptyState(
                            "Sin resultados para \"$submitted\"",
                            Modifier.fillMaxSize(),
                            accion = "Buscar de nuevo",
                            onAccion = {
                                campoTexto = TextFieldValue("")
                                submitted = ""
                                runCatching { campoFoco.requestFocus() }
                            },
                        )
                    } else {
                        SearchGrid(resultados, onOpenAsset, primerFoco)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchGrid(
    items: List<com.xuperclean.core.SearchResult>,
    onOpenAsset: (VodAsset) -> Unit,
    primerFoco: FocusRequester,
) {
    // Scroll y foco restaurables al volver de un detalle (solo si el usuario ya habÃ­a
    // enfocado una tarjeta: al entrar, el foco pertenece al campo de bÃºsqueda).
    val gridState = rememberLazyGridState()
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
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(
            items,
            key = { _, item -> item.asset.contentId },
            contentType = { _, _ -> "search-result" },
        ) { indice, resultado ->
            val propio = remember { FocusRequester() }
            val foco = if (indice == 0) primerFoco else propio
            LaunchedEffect(Unit) {
                if (focoGuardado == resultado.asset.contentId && consumirFoco()) {
                    runCatching { foco.requestFocus() }
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = { onOpenAsset(resultado.asset) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .focusRequester(foco)
                        .onFocusChanged { if (it.isFocused) focoGuardado = resultado.asset.contentId },
                    border = tvFocusBorder(),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
                ) {
                    PosterImage(
                        asset = resultado.cardAsset,
                        modifier = Modifier.fillMaxSize(),
                        showTitle = false,
                        light = true,
                    )
                }
                Text(
                    text = resultado.title.fixDisplayText(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
            }
        }
    }
}
