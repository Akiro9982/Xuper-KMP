package com.xuperclean.desktop.ui.common

import com.xuperclean.core.ui.UiState

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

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
        modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = mensaje,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onReintentar) {
            Text("Reintentar")
        }
        if (accionSecundaria != null && onAccionSecundaria != null) {
            Spacer(Modifier.height(10.dp))
            Button(onClick = onAccionSecundaria) {
                Text(accionSecundaria)
            }
        }
    }
}

/**
 * Esqueleto de carga con brillo continuo: reproduce la silueta de la pantalla
 * (hero + filas de tarjetas con su título) mientras llega el contenido, así el
 * salto al cargar es mínimo. Una sola animación infinita leída en fase de dibujo
 * (`drawBehind`): sin recomposición por frame ni imágenes de relleno.
 * Con [compact] = true muestra tres puntos en cascada + etiqueta.
 */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    label: String = "Cargando",
    compact: Boolean = false,
) {
    if (compact) {
        val pulso = rememberInfiniteTransition(label = "puntos")
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { i ->
                    val alpha by pulso.animateFloat(
                        initialValue = 0.25f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            tween(650, delayMillis = i * 170),
                            RepeatMode.Reverse,
                        ),
                        label = "punto$i",
                    )
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha)),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val paso = rememberInfiniteTransition(label = "brillo")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(1500, easing = LinearEasing),
                RepeatMode.Restart,
            ),
            label = "paso",
        )
    Column(
        modifier.padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SkeletonBox(Modifier.fillMaxWidth().weight(1.1f), RoundedCornerShape(16.dp), paso)
        SkeletonBox(Modifier.size(width = 190.dp, height = 17.dp), RoundedCornerShape(6.dp), paso)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(4) { SkeletonCard(Modifier.weight(1f), paso) }
        }
        SkeletonBox(Modifier.size(width = 155.dp, height = 17.dp), RoundedCornerShape(6.dp), paso)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(4) { SkeletonCard(Modifier.weight(1f), paso) }
        }
        Spacer(Modifier.weight(0.35f))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** Tarjeta del esqueleto: póster 16:9 + línea de título debajo, como las reales. */
@Composable
private fun SkeletonCard(modifier: Modifier = Modifier, paso: State<Float>) {
    Column(modifier) {
        SkeletonBox(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            RoundedCornerShape(10.dp),
            paso,
        )
        Spacer(Modifier.height(9.dp))
        SkeletonBox(Modifier.size(width = 96.dp, height = 11.dp), RoundedCornerShape(5.dp), paso)
    }
}

/**
 * Bloque del esqueleto con una banda de brillo que lo recorre en diagonal.
 * El progreso se lee dentro de `drawBehind`: el estado anima en fase de dibujo
 * y la composición no se repite por frame.
 */
@Composable
private fun SkeletonBox(modifier: Modifier, forma: Shape, paso: State<Float>) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val brillo = lerp(base, MaterialTheme.colorScheme.onSurface, 0.20f)
    Box(
        modifier
            .clip(forma)
            .drawBehind {
                val ancho = size.width
                val centro = -ancho * 0.6f + paso.value * ancho * 2.2f
                val degradado = Brush.linearGradient(
                    colors = listOf(base, brillo, base),
                    start = Offset(centro - ancho * 0.55f, 0f),
                    end = Offset(centro + ancho * 0.55f, size.height * 0.4f),
                )
                drawRect(degradado)
            },
    )
}

/**
 * Mensaje de estado vacío. Con [accion] muestra un botón debajo
 * (p. ej. «Buscar de nuevo»).
 */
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
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (accion != null && onAccion != null) {
            Spacer(Modifier.height(14.dp))
            Button(onClick = onAccion) {
                Text(accion)
            }
        }
    }
}
