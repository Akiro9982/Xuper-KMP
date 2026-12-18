package com.xuperclean.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.xuperclean.core.SearchResult
import com.xuperclean.core.SeriesGrouping
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.UiState
import com.xuperclean.core.ui.design.XuperChip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperMotion
import com.xuperclean.core.ui.design.XuperPosterCard
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.ui.common.ErrorState
import com.xuperclean.mobile.ui.common.LoadingState
import com.xuperclean.mobile.ui.common.rememberAsync

private val SUGERENCIAS = listOf(
    "Acción", "Comedia", "Drama", "Terror", "Anime", "Infantil", "Ciencia ficción", "Romance",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(onOpenAsset: (VodAsset) -> Unit) {
    // Consulta y último término buscado guardables: cambiar de pestaña no borra la búsqueda.
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var intento by remember { mutableIntStateOf(0) }
    val t = xuperType()

    Column(Modifier.fillMaxSize().background(XuperColors.Fondo).imePadding()) {
        Header("Buscar")
        CampoBusqueda(
            query = query,
            onQuery = { query = it },
            onLimpiar = { query = ""; submitted = "" },
            modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
        )
        LaunchedEffect(query) {
            if (query.length >= 3) {
                kotlinx.coroutines.delay(500) // debounce
                submitted = query
            } else if (query.isBlank()) {
                submitted = ""
            }
        }

        if (submitted.isNotEmpty()) {
            when (val state = rememberAsync("search-$submitted-$intento") {
                XuperRepository.search(submitted, pageSize = 50)
            }) {
                is UiState.Loading -> LoadingState(Modifier.fillMaxSize().padding(top = 16.dp), kind = com.xuperclean.core.ui.design.XuperSkeletonKind.Results)
                is UiState.Error -> ErrorState(
                    mensaje = textoErrorAmable(state.message),
                    onReintentar = { intento++ },
                    modifier = Modifier.fillMaxSize(),
                )
                is UiState.Ready -> {
                    // Memoizado: teclear en el buscador recompone la pantalla y no debe
                    // recalcular el aplanado y la agrupación en cada tecla.
                    val resultados = remember(state.value) {
                        val items = state.value.searchItemList
                            .flatMap { it.itemList }
                            .map { it.toVodAsset() }
                        SeriesGrouping.searchResults(items)
                    }
                    if (resultados.isEmpty()) {
                        XuperEmptyState(
                            title = "Sin resultados",
                            message = "No encontramos \"$submitted\". Prueba con otro título o género.",
                            actionLabel = "Buscar de nuevo",
                            onAction = { query = ""; submitted = "" },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val gridState = rememberLazyGridState()
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(124.dp),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(resultados, key = { it.asset.contentId }, contentType = { "search-result" }) { resultado ->
                                SearchCard(resultado, onOpenAsset)
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Sugerencias",
                    style = t.section,
                    color = XuperColors.Texto,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SUGERENCIAS.forEach { termino ->
                        XuperChip(
                            label = termino,
                            selected = false,
                            onClick = {
                                query = termino
                                submitted = termino
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CampoBusqueda(
    query: String,
    onQuery: (String) -> Unit,
    onLimpiar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = xuperType()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borde by animateColorAsState(
        targetValue = if (focused) XuperColors.TextoSecundario else XuperColors.Hairline,
        animationSpec = XuperMotion.out(XuperMotion.FAST_MS),
        label = "search-border",
    )
    Row(
        modifier = modifier
            .clip(XuperShapes.Control)
            .background(XuperColors.SuperficieAlta)
            .border(1.dp, borde, XuperShapes.Control)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = XuperColors.TextoApagado,
            modifier = Modifier.size(20.dp),
        )
        Box(Modifier.weight(1f).padding(vertical = 13.dp)) {
            if (query.isEmpty()) {
                Text(
                    text = "Películas y series",
                    style = t.body,
                    color = XuperColors.TextoApagado,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = t.body.copy(color = XuperColors.Texto),
                cursorBrush = SolidColor(XuperColors.Marfil),
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Borrar búsqueda",
                tint = XuperColors.TextoSecundario,
                modifier = Modifier
                    .size(28.dp)
                    .clip(XuperShapes.Badge)
                    .clickable(onClick = onLimpiar)
                    .padding(4.dp),
            )
        }
    }
}

/** Póster 2:3 con título fuera de la imagen, igual que el resto de tarjetas. */
@Composable
private fun SearchCard(resultado: SearchResult, onOpenAsset: (VodAsset) -> Unit) {
    XuperPosterCard(
        asset = resultado.asset,
        title = resultado.title,
        onClick = { onOpenAsset(resultado.asset) },
        modifier = Modifier.fillMaxWidth(),
    )
}
