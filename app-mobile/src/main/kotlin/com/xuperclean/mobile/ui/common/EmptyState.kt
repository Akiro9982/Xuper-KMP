package com.xuperclean.mobile.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.xuperclean.core.ui.design.XuperEmptyState

/**
 * Mensaje de estado vacío o error no bloqueante. Con [accion] muestra un botón
 * debajo (p. ej. «Buscar de nuevo»).
 */
@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    accion: String? = null,
    onAccion: (() -> Unit)? = null,
) {
    XuperEmptyState(
        title = "Nada por aquí",
        message = message,
        actionLabel = accion,
        onAction = onAccion,
        modifier = modifier,
    )
}
