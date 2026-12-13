package com.xuperclean.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import java.awt.Canvas

/**
 * Superficie pesada (AWT Canvas) dentro de Compose: mpv renderiza aquí por HWND.
 *
 * `onCanvas` se invoca UNA vez, cuando el Canvas ya es displayable (peer creado)
 * y se puede obtener su HWND.
 *
 * El fondo se pasa explícitamente: `SwingPanel` usa **blanco** por defecto y ese
 * blanco es el cuadro que se veía al empezar cualquier reproducción, desde que se
 * crea el panel hasta que mpv pinta su primer fotograma (y en cada hueco durante
 * un cambio de tamaño).
 */
@Composable
fun MpvSurface(
    modifier: Modifier = Modifier,
    fondo: Color = Color.Black,
    onCanvas: (Canvas) -> Unit,
) {
    var canvasRef by remember { mutableStateOf<Canvas?>(null) }
    var entregado by remember { mutableStateOf(false) }

    SwingPanel(
        background = fondo,
        factory = {
            Canvas().apply {
                background = java.awt.Color.BLACK
            }
        },
        modifier = modifier,
        update = { canvasRef = it },
    )

    LaunchedEffect(Unit) {
        while (!entregado) {
            val c = canvasRef
            if (c != null && c.isDisplayable) {
                entregado = true
                // El panel de interoperabilidad de Compose es un JPanel opaco con el
                // gris claro por defecto: asoma en los huecos mientras se recoloca la
                // superficie (por ejemplo al entrar o salir de pantalla completa).
                runCatching { c.parent?.background = java.awt.Color.BLACK }
                onCanvas(c)
            } else {
                kotlinx.coroutines.delay(50)
            }
        }
    }
}
