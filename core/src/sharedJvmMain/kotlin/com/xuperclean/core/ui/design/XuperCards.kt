package com.xuperclean.core.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.PosterImage
import com.xuperclean.core.ui.XuperBackdrop
import com.xuperclean.core.ui.XuperHeroScrim
import com.xuperclean.core.ui.XuperHeroScrimLateral
import com.xuperclean.core.ui.rememberTmdbInfo

/** Triángulo de reproducción dibujado en código (sin depender de iconos de Material). */
@Composable
public fun XuperPlayIcon(
    modifier: Modifier = Modifier,
    color: Color = XuperColors.SobreMarfil,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.18f, h * 0.10f)
            lineTo(w * 0.90f, h * 0.50f)
            lineTo(w * 0.18f, h * 0.90f)
            close()
        }
        drawPath(p, color)
    }
}

/**
 * Billboard cinematográfico: backdrop horizontal de TMDB (o póster si no hay),
 * scrim cálido, título editorial, metadatos formateados y dos acciones.
 * Igual en móvil y escritorio; TV tiene su propia variante con foco de mando.
 */
@Composable
public fun XuperHero(
    asset: VodAsset,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    onInfo: (() -> Unit)? = null,
    compact: Boolean = false,
    descripcionMaxLineas: Int = 3,
) {
    val tmdb = rememberTmdbInfo(asset)
    val titulo = tmdb?.tituloVisible(asset.name)?.takeIf { it.isNotBlank() }
        ?: asset.name.fixDisplayText()
    val meta = remember(asset, tmdb) { XuperMeta.partesHero(asset, tmdb) }
    val sinopsis = tmdb?.sinopsisUtil
        ?: asset.description?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) }
    val t = xuperType()

    Box(modifier.background(XuperColors.Fondo)) {
        XuperBackdrop(asset = asset, modifier = Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().background(XuperHeroScrim))
        Box(Modifier.matchParentSize().background(XuperHeroScrimLateral))
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(if (compact) 0.94f else 0.62f)
                .widthIn(max = 620.dp)
                .padding(
                    start = if (compact) 20.dp else 40.dp,
                    end = 20.dp,
                    bottom = if (compact) 22.dp else 36.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (meta.isNotEmpty()) {
                Text(
                    text = meta.joinToString(" · "),
                    style = t.meta,
                    color = XuperColors.TextoSecundario,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = titulo,
                style = if (compact) t.display else t.hero,
                color = XuperColors.Texto,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!sinopsis.isNullOrBlank()) {
                Text(
                    text = sinopsis,
                    style = if (compact) t.bodySmall else t.body,
                    color = XuperColors.TextoSecundario,
                    maxLines = descripcionMaxLineas,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                XuperButton(
                    text = "Reproducir",
                    onClick = onPlay,
                    primary = true,
                    icon = { XuperPlayIcon(Modifier.size(15.dp), XuperColors.SobreMarfil) },
                )
                if (onInfo != null) {
                    XuperButton(text = "Más información", onClick = onInfo, primary = false)
                }
            }
        }
    }
}

/**
 * Tarjeta de póster 2:3 con título fuera de la imagen. Hover sutil en escritorio
 * (superficie + hairline, escala 1.03) y pulsación 0.97; sin resplandores.
 */
@Composable
public fun XuperPosterCard(
    asset: VodAsset,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    frame16x9: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.97f
            hovered -> 1.03f
            else -> 1f
        },
        animationSpec = XuperMotion.out(XuperMotion.FAST_MS),
        label = "card-scale",
    )
    val t = xuperType()
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (frame16x9) Modifier.aspectRatio(16f / 9f)
                    else Modifier.aspectRatio(2f / 3f),
                )
                .clip(XuperShapes.Card)
                .background(XuperColors.SuperficieAlta)
                .border(
                    1.dp,
                    if (hovered) XuperColors.HairlineFuerte else XuperColors.Hairline,
                    XuperShapes.Card,
                ),
        ) {
            PosterImage(
                asset = asset,
                modifier = Modifier.fillMaxSize(),
                showTitle = false,
                light = false,
            )
            if (hovered) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(XuperColors.Fondo.copy(alpha = 0.12f)),
                )
            }
        }
        Text(
            text = title,
            style = t.bodySmall,
            color = XuperColors.Texto,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = t.labelSmall,
                color = XuperColors.TextoSecundario,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Tarjeta 16:9 de «Continuar viendo»: backdrop/póster, progreso y metadatos. */
@Composable
public fun XuperContinueCard(
    asset: VodAsset,
    title: String,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.97f
            hovered -> 1.03f
            else -> 1f
        },
        animationSpec = XuperMotion.out(XuperMotion.FAST_MS),
        label = "continue-scale",
    )
    val t = xuperType()
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(XuperShapes.Card)
                .background(XuperColors.SuperficieAlta)
                .border(
                    1.dp,
                    if (hovered) XuperColors.HairlineFuerte else XuperColors.Hairline,
                    XuperShapes.Card,
                ),
        ) {
            XuperBackdrop(asset = asset, modifier = Modifier.fillMaxSize())
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp),
            ) {
                XuperProgressBar(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth(),
                    alto = 3.dp,
                )
            }
        }
        Text(
            text = title,
            style = t.titleSmall,
            color = XuperColors.Texto,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = t.labelSmall,
                color = XuperColors.TextoSecundario,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Botón de reproducción superpuesto a una tarjeta (solo escritorio con ratón). */
@Composable
public fun XuperHoverPlayBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(RoundedCornerShape(50))
            .background(XuperColors.Marfil.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        XuperPlayIcon(Modifier.size(15.dp), XuperColors.SobreMarfil)
    }
}
