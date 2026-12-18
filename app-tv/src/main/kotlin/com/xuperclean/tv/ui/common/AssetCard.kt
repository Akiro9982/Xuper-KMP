package com.xuperclean.tv.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Mensaje de estado vacío (fondo de secciones sin contenido). Con [accion] muestra
 * un botón focuseable debajo (p. ej. «Buscar de nuevo»): un vacío sin salida deja
 * al mando a distancia sin nada que pulsar.
 */
@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    accion: String? = null,
    onAccion: (() -> Unit)? = null,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (accion != null && onAccion != null) {
            Spacer(Modifier.height(16.dp))
            androidx.tv.material3.Button(onClick = onAccion) {
                Text(accion)
            }
        }
    }
}
