package com.xuperclean.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xuperclean.core.model.VodAsset
import com.xuperclean.desktop.data.XuperRepository
import androidx.compose.runtime.mutableIntStateOf
import com.xuperclean.core.ui.textoErrorAmable
import com.xuperclean.desktop.ui.common.EmptyState
import com.xuperclean.desktop.ui.common.ErrorState
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.core.ui.UiState
import com.xuperclean.desktop.ui.common.rememberAsync

@Composable
fun SearchScreen(onOpenAsset: (VodAsset) -> Unit) {
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var intento by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        CatalogHeader("Explorar")
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Buscar películas y series") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            query = ""
                            submitted = ""
                        },
                    ) {
                        Icon(Icons.Filled.Clear, contentDescription = "Borrar búsqueda")
                    }
                }
            },
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .fillMaxWidth(),
        )
        LaunchedEffect(query) {
            if (query.length >= 3) {
                kotlinx.coroutines.delay(500)
                submitted = query
            }
        }
        if (submitted.isNotEmpty()) {
            when (val state = rememberAsync("search-$submitted-$intento") {
                XuperRepository.search(submitted, pageSize = 50)
            }) {
                is UiState.Loading -> LoadingState(Modifier.fillMaxSize().padding(top = 20.dp))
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
                        // Una ficha por serie, uniendo temporadas y títulos alternos por alias (#4).
                        com.xuperclean.core.SeriesGrouping.searchResults(items)
                    }

                    if (resultados.isEmpty()) {
                        EmptyState(
                            "Sin resultados para \"$submitted\"",
                            Modifier.fillMaxSize(),
                            accion = "Buscar de nuevo",
                            onAccion = { query = ""; submitted = "" },
                        )
                    } else {
                        val tarjetas = remember(resultados) { resultados.map { it.cardAsset } }
                        AssetGrid(tarjetas, onOpenAsset)
                    }
                }
            }
        } else {
            EmptyState("Escribe al menos 3 caracteres para buscar.", Modifier.fillMaxSize())
        }
    }
}
