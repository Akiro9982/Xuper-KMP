package com.xuperclean.core.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xuperclean.core.SeasonEntry
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.presentation.EpisodeItem
import com.xuperclean.core.presentation.MediaDetail
import com.xuperclean.core.ui.ImagenRemote
import com.xuperclean.core.ui.design.XuperBadge
import com.xuperclean.core.ui.design.XuperChip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperProgressBar
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import androidx.compose.ui.semantics.Role

/** Línea de metadatos de la ficha (nota · año · duración · género/país), igual en las tres apps. */
@Composable
public fun XuperMetaLine(
    detalle: MediaDetail,
    modifier: Modifier = Modifier,
    separador: String = " · ",
    maxLines: Int = 1,
) {
    if (detalle.metadata.isNotEmpty()) {
        Text(
            text = detalle.metadata.joinToString(separador),
            style = xuperType().meta,
            color = XuperColors.TextoSecundario,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

/** Bloque de sinopsis de la ficha: TMDB primero; si no hay, la del portal («N/A» se ignora). */
@Composable
public fun XuperSynopsis(
    detalle: MediaDetail,
    modifier: Modifier = Modifier,
) {
    val sinopsis = detalle.synopsis ?: return
    if (sinopsis.isEmpty()) return
    Column(modifier) {
        Text("Sinopsis", style = xuperType().section, color = XuperColors.Texto)
        Spacer(Modifier.height(6.dp))
        Text(sinopsis, style = xuperType().body, color = XuperColors.TextoSecundario)
    }
}

/**
 * Selector de temporadas compartido. La plataforma aporta su chip (Material en
 * móvil/escritorio, TV con foco D-pad), su distribución y su título.
 */
@Composable
public fun XuperSeasonSelector(
    temporadas: List<SeasonEntry>,
    temporadaActual: Int?,
    onSelectSeason: (VodAsset) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(8.dp),
    chip: @Composable (temporada: SeasonEntry, selected: Boolean, onClick: () -> Unit) -> Unit =
        { temporada, selected, onClick ->
            XuperChip(label = temporada.label, selected = selected, onClick = onClick)
        },
) {
    if (temporadas.size <= 1) return
    LazyRow(
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = horizontalArrangement,
    ) {
        items(temporadas, key = { it.asset.contentId }, contentType = { "season-chip" }) { temporada ->
            chip(temporada, temporada.number == temporadaActual) { onSelectSeason(temporada.asset) }
        }
    }
}

/**
 * Tarjeta de episodio compartida: número, título, sinopsis y captura (TMDB) con
 * respaldo del portal, más avance y marca de visto/siguiente. El contenedor por
 * defecto es la tarjeta Material de Xuper; TV pasa su Surface con foco D-pad.
 */
@Composable
public fun XuperEpisodeCard(
    item: EpisodeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imagenAlto: Dp = 120.dp,
    container: @Composable (
        onClick: () -> Unit,
        modifier: Modifier,
        esSiguiente: Boolean,
        content: @Composable () -> Unit,
    ) -> Unit = { click, mod, siguiente, content ->
        XuperEpisodeCardContainer(click, mod, siguiente, content)
    },
) {
    val vista = item.view
    val visto = item.watched
    val esSiguiente = item.next
    val fraccion = item.progress?.fraction?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    container(onClick, modifier, esSiguiente) {
        Box(Modifier.fillMaxWidth().heightIn(min = 84.dp)) {
            Column(Modifier.fillMaxWidth()) {
                if (vista.imageUrl != null) {
                    ImagenRemote(
                        url = vista.imageUrl,
                        modifier = Modifier.fillMaxWidth().height(imagenAlto),
                        contentDescription = "Captura del episodio ${vista.number}",
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        "Episodio ${vista.number}",
                        style = xuperType().labelSmall,
                        color = XuperColors.TextoApagado,
                        maxLines = 1,
                    )
                    if (vista.title != null) {
                        Text(
                            vista.title,
                            style = xuperType().titleSmall,
                            color = XuperColors.Texto,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            vista.number.toString(),
                            style = xuperType().section,
                            color = XuperColors.Texto,
                            maxLines = 1,
                        )
                    }
                    if (vista.synopsis != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            vista.synopsis,
                            style = xuperType().labelSmall,
                            color = XuperColors.TextoSecundario,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            when {
                esSiguiente -> XuperBadge(
                    text = "Siguiente",
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                )
                visto -> Text(
                    "Visto",
                    style = xuperType().labelSmall,
                    color = XuperColors.TextoApagado,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                        .semantics { contentDescription = "Visto" },
                )
            }
            if (fraccion > 0f && !visto) {
                XuperProgressBar(
                    progress = fraccion,
                    alto = 3.dp,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun XuperEpisodeCardContainer(
    onClick: () -> Unit,
    modifier: Modifier,
    esSiguiente: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(XuperShapes.Card)
            .background(XuperColors.SuperficieAlta)
            .border(
                width = if (esSiguiente) 1.5.dp else 1.dp,
                color = if (esSiguiente) XuperColors.Telon else XuperColors.Hairline,
                shape = XuperShapes.Card,
            )
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        content()
    }
}
