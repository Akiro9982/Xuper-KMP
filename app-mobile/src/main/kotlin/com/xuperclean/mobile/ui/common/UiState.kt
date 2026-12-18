package com.xuperclean.mobile.ui.common

import com.xuperclean.core.ui.UiState

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.XuperSkeleton
import com.xuperclean.core.ui.design.XuperSkeletonKind
import com.xuperclean.core.ui.design.xuperType

/** Delegado en la implementación común del core (`com.xuperclean.core.ui.UiState`). */
@Composable
fun <T> rememberAsync(
    key: Any?,
    inicial: (() -> T?)? = null,
    fetch: suspend () -> T,
): UiState<T> = com.xuperclean.core.ui.rememberAsync(key, inicial, fetch)

/**
 * Error accionable: mensaje humano (nunca la excepción cruda) + «Reintentar».
 * [accionSecundaria] es una salida opcional (p. ej. «Ir a TV en vivo» desde el inicio).
 */
@Composable
fun ErrorState(
    mensaje: String,
    onReintentar: () -> Unit,
    modifier: Modifier = Modifier,
    accionSecundaria: String? = null,
    onAccionSecundaria: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        XuperEmptyState(
            title = "No se pudo cargar",
            message = mensaje,
            actionLabel = "Reintentar",
            onAction = onReintentar,
            modifier = Modifier.fillMaxWidth(),
        )
        if (accionSecundaria != null && onAccionSecundaria != null) {
            Text(
                text = accionSecundaria,
                style = xuperType().label,
                color = XuperColors.TextoSecundario,
                modifier = Modifier
                    .clip(XuperShapes.Control)
                    .background(XuperColors.SuperficieAlta)
                    .clickable(onClick = onAccionSecundaria)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/**
 * Carga en calma: esqueleto con la silueta de la pantalla real que late suave,
 * sin texto. Con [compact] = true (superpuesto al vídeo) solo muestra el indicador.
 */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    label: String = "",
    compact: Boolean = false,
    kind: XuperSkeletonKind = XuperSkeletonKind.Hero,
) {
    if (compact) {
        Box(modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = XuperColors.TextoSecundario,
                strokeWidth = 2.dp,
            )
        }
        return
    }
    XuperSkeleton(kind = kind, modifier = modifier)
}
