package com.xuperclean.core.ui.design

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Variante de esqueleto según la pantalla que está cargando:
 * - [Hero]: Inicio (héroe + fila de tarjetas).
 * - [Grid]: Catálogo (cabecera + rejilla de pósters).
 * - [Results]: Buscar (solo rejilla adaptativa; el título y el campo ya están en pantalla).
 * - [ResultsTv]: Buscar en TV (3 columnas fijas, como la rejilla real).
 * - [Detail]: ficha (héroe + sinopsis + chips + episodios).
 * - [Channels]: TV en vivo completo (cabecera + chips + rejilla de canales).
 * - [ChannelsGrid]: solo la rejilla de canales (TV ya muestra su cabecera).
 */
public enum class XuperSkeletonKind { Hero, Grid, Results, ResultsTv, Detail, Channels, ChannelsGrid }

/**
 * Un solo latido lento (alfa 0.45 → 0.85, 1,2 s) leído en fase de dibujo:
 * barato en TV de gama baja y sin recomposición por fotograma.
 */
@Composable
private fun rememberLatido(): State<Float> =
    rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.45f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                durationMillis = 1100,
                easing = XuperMotion.EaseInOut,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton-alpha",
    )

@Composable
private fun Hueso(
    modifier: Modifier = Modifier,
    shape: Shape = XuperShapes.Card,
    latido: State<Float>,
    color: androidx.compose.ui.graphics.Color = XuperColors.SuperficieAlta,
) {
    Box(
        modifier
            .clip(shape)
            .graphicsLayer { alpha = latido.value }
            .background(color),
    )
}

/** Panel de héroe: fondo más oscuro que los huesos para que las líneas se lean. */
@Composable
private fun PanelHeroe(
    modifier: Modifier,
    latido: State<Float>,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(XuperShapes.Hero)
            .graphicsLayer { alpha = latido.value }
            .background(XuperColors.Superficie),
    ) {
        content()
    }
}

/**
 * Esqueleto de carga de Xuper: silueta de la pantalla real (héroe, rejilla,
 * búsqueda, ficha o canales) con superficies planas que laten suavemente. Sin texto.
 */
@Composable
public fun XuperSkeleton(
    kind: XuperSkeletonKind,
    modifier: Modifier = Modifier,
) {
    val latido = rememberLatido()
    BoxWithConstraints(modifier.fillMaxSize()) {
        when (kind) {
            XuperSkeletonKind.Hero -> SkeletonHero(latido)
            XuperSkeletonKind.Grid -> SkeletonGrid(latido, conTitulo = true)
            XuperSkeletonKind.Results -> SkeletonGrid(latido, conTitulo = false)
            XuperSkeletonKind.ResultsTv -> SkeletonGrid(latido, conTitulo = false, columnasFijas = 3)
            XuperSkeletonKind.Detail -> SkeletonDetail(latido)
            XuperSkeletonKind.Channels -> SkeletonChannels(latido, conCabecera = true)
            XuperSkeletonKind.ChannelsGrid -> SkeletonChannels(latido, conCabecera = false)
        }
    }
}

@Composable
private fun SkeletonHero(latido: State<Float>) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = if (maxWidth >= 600.dp) 32.dp else 20.dp
        val altoHeroe = (maxHeight * 0.75f).coerceIn(280.dp, 430.dp)
        val anchoTarjeta = if (maxWidth >= 600.dp) 280.dp else 236.dp
        Column(Modifier.fillMaxSize()) {
            PanelHeroe(
                Modifier.fillMaxWidth().height(altoHeroe),
                latido,
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = pad, end = pad, bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Hueso(Modifier.width(150.dp).height(12.dp), XuperShapes.Badge, latido)
                    Hueso(Modifier.width(260.dp).height(30.dp), XuperShapes.Badge, latido)
                    Hueso(Modifier.width(280.dp).height(12.dp), XuperShapes.Badge, latido)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Hueso(Modifier.width(128.dp).height(42.dp), XuperShapes.Control, latido)
                        Hueso(Modifier.width(118.dp).height(42.dp), XuperShapes.Control, latido)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Hueso(Modifier.width(160.dp).height(20.dp), XuperShapes.Badge, latido)
                Row(
                    Modifier.fillMaxWidth().clipToBounds(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    repeat(4) {
                        Column(
                            Modifier.width(anchoTarjeta),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Hueso(Modifier.fillMaxWidth().aspectRatio(16f / 9f), XuperShapes.Card, latido)
                            Hueso(Modifier.fillMaxWidth(0.7f).height(11.dp), XuperShapes.Badge, latido)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkeletonGrid(latido: State<Float>, conTitulo: Boolean, columnasFijas: Int? = null) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ancho = maxWidth >= 680.dp
        val pad = if (ancho) 32.dp else 20.dp
        // Ancho mínimo de tarjeta real: 132 dp (móvil), 168 dp (TV), 150 dp (escritorio).
        val anchoMinimo = when {
            maxWidth < 680.dp -> 132.dp
            maxWidth < 880.dp -> 168.dp
            else -> 150.dp
        }
        val separacion = if (ancho) 16.dp else 14.dp
        // Mismo cálculo que GridCells.Adaptive: columnas según el ancho disponible.
        val columnas = columnasFijas ?: (((maxWidth - pad * 2 + separacion) / (anchoMinimo + separacion))
            .toInt().coerceIn(2, 8))
        Column(Modifier.fillMaxSize().padding(horizontal = pad)) {
            if (conTitulo) {
                Spacer(Modifier.height(if (ancho) 26.dp else 18.dp))
                Hueso(Modifier.width(170.dp).height(28.dp), XuperShapes.Badge, latido)
                Spacer(Modifier.height(if (ancho) 22.dp else 18.dp))
            }
            repeat(2) { fila ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(separacion),
                ) {
                    repeat(columnas) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Hueso(
                                Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                                XuperShapes.Card,
                                latido,
                            )
                            Hueso(Modifier.fillMaxWidth(0.8f).height(10.dp), XuperShapes.Badge, latido)
                        }
                    }
                }
                Spacer(Modifier.height(if (fila == 0) 20.dp else 0.dp))
            }
        }
    }
}

@Composable
private fun SkeletonDetail(latido: State<Float>) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = if (maxWidth >= 600.dp) 32.dp else 20.dp
        val altoHeroe = (maxHeight * 0.55f).coerceIn(260.dp, 320.dp)
        Column(Modifier.fillMaxSize()) {
            PanelHeroe(
                Modifier.fillMaxWidth().height(altoHeroe),
                latido,
            ) {
                Hueso(
                    Modifier.align(Alignment.TopStart).padding(start = pad, top = 20.dp).size(40.dp),
                    XuperShapes.Control,
                    latido,
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = pad, end = pad, bottom = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Hueso(Modifier.width(150.dp).height(12.dp), XuperShapes.Badge, latido)
                    Hueso(Modifier.width(280.dp).height(30.dp), XuperShapes.Badge, latido)
                    Hueso(Modifier.width(120.dp).height(12.dp), XuperShapes.Badge, latido)
                    Hueso(Modifier.width(134.dp).height(42.dp), XuperShapes.Control, latido)
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Hueso(Modifier.width(120.dp).height(20.dp), XuperShapes.Badge, latido)
                Hueso(Modifier.fillMaxWidth().height(11.dp), XuperShapes.Badge, latido)
                Hueso(Modifier.fillMaxWidth(0.85f).height(11.dp), XuperShapes.Badge, latido)
                Hueso(Modifier.fillMaxWidth(0.5f).height(11.dp), XuperShapes.Badge, latido)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) {
                        Hueso(Modifier.width(76.dp).height(32.dp), XuperShapes.Chip, latido)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(3) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Hueso(Modifier.fillMaxWidth().aspectRatio(16f / 9f), XuperShapes.Card, latido)
                            Hueso(Modifier.fillMaxWidth(0.8f).height(10.dp), XuperShapes.Badge, latido)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkeletonChannels(latido: State<Float>, conCabecera: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ancho = maxWidth >= 600.dp
        val pad = if (ancho) 32.dp else 20.dp
        val separacion = 12.dp
        // Ancho mínimo de tarjeta real: 168 dp (móvil), 240 dp (TV), 300 dp (escritorio).
        val anchoMinimo = when {
            maxWidth < 680.dp -> 168.dp
            maxWidth < 1000.dp -> 240.dp
            else -> 300.dp
        }
        val columnas = ((maxWidth - pad * 2 + separacion) / (anchoMinimo + separacion))
            .toInt().coerceIn(1, 4)
        Column(Modifier.fillMaxSize().padding(horizontal = pad)) {
            if (conCabecera) {
                Spacer(Modifier.height(if (ancho) 26.dp else 18.dp))
                Hueso(Modifier.width(170.dp).height(28.dp), XuperShapes.Badge, latido)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) {
                        Hueso(Modifier.width(68.dp).height(32.dp), XuperShapes.Chip, latido)
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
            repeat(3) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(separacion),
                ) {
                    repeat(columnas) {
                        Row(
                            Modifier.weight(1f).height(66.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Hueso(Modifier.size(44.dp), XuperShapes.Control, latido)
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Hueso(Modifier.fillMaxWidth(0.65f).height(12.dp), XuperShapes.Badge, latido)
                                Hueso(Modifier.fillMaxWidth(0.4f).height(10.dp), XuperShapes.Badge, latido)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}
