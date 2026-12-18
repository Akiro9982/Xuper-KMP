package com.xuperclean.tv.ui.common

import com.xuperclean.core.ui.UiState

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material3.CircularProgressIndicator
import androidx.tv.material3.Button
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.xuperclean.core.ui.design.XuperColors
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
 * Error accionable: mensaje humano (nunca la excepción cruda) + «Reintentar»
 * focuseable. Al aparecer, el botón toma el foco: en TV no hay cursor que lo busque.
 */
@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun ErrorState(
    mensaje: String,
    onReintentar: () -> Unit,
    modifier: Modifier = Modifier,
    accionSecundaria: String? = null,
    onAccionSecundaria: (() -> Unit)? = null,
) {
    val t = xuperType()
    val focoReintentar = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focoReintentar.requestFocus() } }
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "No se pudo cargar",
            style = t.section,
            color = XuperColors.Texto,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = mensaje,
            style = t.body,
            color = XuperColors.TextoSecundario,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onReintentar,
            modifier = Modifier.focusRequester(focoReintentar),
        ) {
            Text("Reintentar")
        }
        if (accionSecundaria != null && onAccionSecundaria != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onAccionSecundaria) {
                Text(accionSecundaria)
            }
        }
    }
}

/**
 * Carga en calma: esqueleto con la silueta de la pantalla real que late suave,
 * sin texto (un solo alfa en fase de dibujo, barato en TV de gama baja).
 * Con [compact] = true (sobre el vídeo) solo muestra el indicador.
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
