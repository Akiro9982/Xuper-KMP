package com.xuperclean.tv.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceColors
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.SelectableChipColors

/**
 * Colores de foco para tarjetas de TV.
 *
 * tv-material enfoca invirtiendo a un contenedor claro; en un tema oscuro eso produce
 * destellos blancos y, si el texto tiene color fijo, lo vuelve ilegible. Aquí el foco
 * sube un paso de superficie (surfaceContainerHighest) con texto primario, sin cambio
 * de matiz: el estado se lee por el paso de superficie y el borde de [tvFocusBorder].
 */
@Composable
fun tvCardColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    focusedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    focusedContentColor: Color = MaterialTheme.colorScheme.onSurface,
): ClickableSurfaceColors = ClickableSurfaceDefaults.colors(
    containerColor = containerColor,
    contentColor = contentColor,
    focusedContainerColor = focusedContainerColor,
    focusedContentColor = focusedContentColor,
    pressedContainerColor = focusedContainerColor,
    pressedContentColor = focusedContentColor,
)

/**
 * Contorno de foco de las tarjetas de contenido.
 *
 * tv-material solo agranda la tarjeta al enfocarla; a distancia eso no basta para
 * saber qué elemento está seleccionado. Este borde lo dibuja el propio Surface
 * (dentro de su escala), así que acompaña al póster y desaparece al perder el foco.
 *
 * @param grosor ancho del trazo en reposo de foco.
 * @param separacion cuánto se separa el trazo del borde de la tarjeta.
 */
@Composable
fun tvFocusBorder(
    grosor: Dp = 3.dp,
    color: Color = MaterialTheme.colorScheme.onSurface,
    forma: Shape? = null,
    separacion: Dp = 2.dp,
): ClickableSurfaceBorder = ClickableSurfaceDefaults.border(
    focusedBorder = Border(
        border = BorderStroke(grosor, color),
        inset = separacion,
        // Radio anidado: el del contenedor (shapes.medium) menos el inset, nunca por debajo de 4dp.
        shape = forma ?: MaterialTheme.shapes.medium,
    ),
)

/**
 * Colores de los chips de filtro (categorías, temporadas).
 *
 * tv-material usa por defecto un contenedor blanco al enfocar, lo que en un panel
 * económico produce un destello y deja el texto casi invisible. Aquí foco y selección
 * usan pasos de superficie (selected un paso, focused dos) con texto primario, igual
 * que las tarjetas: el estado se distingue por superficie, no por matiz.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun tvChipColors(): SelectableChipColors = FilterChipDefaults.colors(
    containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    focusedContentColor = MaterialTheme.colorScheme.onSurface,
    pressedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    pressedContentColor = MaterialTheme.colorScheme.onSurface,
    selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    selectedContentColor = MaterialTheme.colorScheme.onSurface,
    focusedSelectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    focusedSelectedContentColor = MaterialTheme.colorScheme.onSurface,
    pressedSelectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    pressedSelectedContentColor = MaterialTheme.colorScheme.onSurface,
)
