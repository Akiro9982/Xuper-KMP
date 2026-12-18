package com.xuperclean.core.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas

/**
 * Botón principal de Xuper: marfil de proyector con texto oscuro; secundario en
 * superficie con hairline. Respuesta al pulsar: escala 0.97 en 120 ms.
 */
@Composable
public fun XuperButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = XuperMotion.out(XuperMotion.FEEDBACK_MS),
        label = "xuper-press",
    )
    val fondo = if (primary) XuperColors.Marfil else XuperColors.SuperficieAlta
    val texto = if (primary) XuperColors.SobreMarfil else XuperColors.Texto
    Row(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(XuperShapes.Control)
            .background(if (enabled) fondo else fondo.copy(alpha = 0.35f))
            .then(
                if (!primary) Modifier.border(1.dp, XuperColors.HairlineFuerte, XuperShapes.Control)
                else Modifier,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = xuperType().label,
            color = if (enabled) texto else texto.copy(alpha = 0.5f),
            maxLines = 1,
        )
    }
}

/** Chip de filtro silencioso: superficie para el seleccionado, hairline para el resto. */
@Composable
public fun XuperChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fondo = if (selected) XuperColors.Marfil else Color.Transparent
    val texto = if (selected) XuperColors.SobreMarfil else XuperColors.TextoSecundario
    Box(
        modifier = modifier
            .clip(XuperShapes.Chip)
            .background(fondo)
            .border(1.dp, if (selected) Color.Transparent else XuperColors.Hairline, XuperShapes.Chip)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = xuperType().labelSmall, color = texto, maxLines = 1)
    }
}

/** Insignia pequeña (EN VIVO, Siguiente…). Sin píldora: radio 6. */
@Composable
public fun XuperBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = XuperColors.Telon,
    contentColor: Color = XuperColors.SobreTelon,
    showDot: Boolean = false,
) {
    Row(
        modifier = modifier
            .clip(XuperShapes.Badge)
            .background(color)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(contentColor))
            Spacer(Modifier.width(5.dp))
        }
        Text(text = text, style = xuperType().labelSmall, color = contentColor, maxLines = 1)
    }
}

/** Título de fila o sección. */
@Composable
public fun XuperSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Column(modifier) {
        Text(
            text = title,
            style = xuperType().section,
            color = XuperColors.Texto,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = xuperType().bodySmall,
                color = XuperColors.TextoSecundario,
            )
        }
    }
}

/** Barra de progreso fina: carril hairline y avance rojo de telón. */
@Composable
public fun XuperProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    alto: Dp = 3.dp,
) {
    Box(
        modifier = modifier
            .height(alto)
            .clip(CircleShape)
            .background(XuperColors.HairlineFuerte),
    ) {
        Box(
            Modifier
                .height(alto)
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .clip(CircleShape)
                .background(XuperColors.Telon),
        )
    }
}

/** Marca de Xuper: una X de apertura (dos pares de aspas encontradas). */
@Composable
public fun XuperLogoMark(
    modifier: Modifier = Modifier,
    color: Color = XuperColors.Telon,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val grosor = w * 0.14f
        val hueco = w * 0.10f
        // Dos aspas superiores y dos inferiores que se aproximan al centro sin tocarse.
        fun trazo(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(
                color = color,
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = grosor,
                cap = StrokeCap.Round,
            )
        }
        trazo(w * 0.14f, h * 0.12f, w * 0.5f - hueco, h * 0.5f - hueco)
        trazo(w * 0.86f, h * 0.12f, w * 0.5f + hueco, h * 0.5f - hueco)
        trazo(w * 0.14f, h * 0.88f, w * 0.5f - hueco, h * 0.5f + hueco)
        trazo(w * 0.86f, h * 0.88f, w * 0.5f + hueco, h * 0.5f + hueco)
    }
}

/** Logotipo horizontal: marca + nombre en la tipografía display. */
@Composable
public fun XuperWordmark(
    modifier: Modifier = Modifier,
    color: Color = XuperColors.Texto,
    markColor: Color = XuperColors.Telon,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        XuperLogoMark(Modifier.size(18.dp), color = markColor)
        Text(
            text = "Xuper",
            style = xuperType().headline,
            color = color,
        )
    }
}

/** Estado vacío con acción opcional, con la voz visual de Xuper. */
@Composable
public fun XuperEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        XuperLogoMark(Modifier.size(28.dp), color = XuperColors.TextoApagado)
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = xuperType().title,
            color = XuperColors.Texto,
        )
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = xuperType().body,
                color = XuperColors.TextoSecundario,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            XuperButton(text = actionLabel, onClick = onAction, primary = false)
        }
    }
}

/** Punto de foco/hairline para usar con `Modifier.drawBehind` en tarjetas. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.marco(
    color: Color,
    radio: Float,
    grosor: Float,
) {
    drawRoundRect(
        color = color,
        size = size,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radio, radio),
        style = Stroke(width = grosor),
    )
}
