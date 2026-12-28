package com.xuperclean.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.ChildFriendly
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.xuperclean.core.CatalogKind
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperLogoMark
import com.xuperclean.core.ui.design.XuperMotion
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.XuperTab
import com.xuperclean.core.ui.design.XuperWordmark
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.update.UpdateState
import com.xuperclean.desktop.ui.detail.DetailScreen
import com.xuperclean.desktop.ui.player.PlayerPayload
import com.xuperclean.desktop.ui.player.PlayerScreen
import com.xuperclean.desktop.ui.settings.SettingsScreen
import com.xuperclean.desktop.update.AppUpdates

sealed interface Overlay {
    data class Detail(val asset: VodAsset) : Overlay
    data class Player(val payload: PlayerPayload) : Overlay
}

private fun WatchProgress.toPlayerPayload(): PlayerPayload {
    val epId = episodeId
    return if (isSeries && epId != null) {
        PlayerPayload.Episode(
            asset = toVodAsset(),
            episode = EpisodeInfo(contentId = epId, name = episodeName, seriesNumber = episodeNumber),
            tituloSerie = name,
            temporada = seasonNumber,
            serieKey = aliasKey,
        )
    } else {
        PlayerPayload.Vod(toVodAsset())
    }
}

private fun iconOf(tab: XuperTab) = when (tab) {
    XuperTab.Inicio -> Icons.Outlined.Home
    XuperTab.Live -> Icons.Outlined.LiveTv
    XuperTab.Peliculas -> Icons.Outlined.Movie
    XuperTab.Series -> Icons.Outlined.SmartDisplay
    XuperTab.Historial -> Icons.Outlined.History
    XuperTab.Kids -> Icons.Outlined.ChildFriendly
    XuperTab.Anime -> Icons.Outlined.Animation
    XuperTab.Buscar -> Icons.Outlined.Search
    XuperTab.Ajustes -> Icons.Outlined.Settings
}

@Composable
fun AppRoot(
    window: java.awt.Window,
    windowState: androidx.compose.ui.window.WindowState,
    onExit: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(XuperTab.Inicio.name) }
    val actual = XuperTab.entries.firstOrNull { it.name == tab } ?: XuperTab.Inicio
    val stack = remember { mutableStateListOf<Overlay>() }
    val updateState by AppUpdates.current.state.collectAsState()

    LaunchedEffect(Unit) { AppUpdates.current.checkIfIdle() }

    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

    val overlay = stack.lastOrNull()
    val base: Any = stack.filterIsInstance<Overlay.Detail>().lastOrNull() ?: actual
    val holder = rememberSaveableStateHolder()

    var jugadaTemporadaId by rememberSaveable { mutableStateOf<String?>(null) }
    fun registrarJugada(payload: PlayerPayload) {
        (payload as? PlayerPayload.Episode)?.let { jugadaTemporadaId = it.asset.contentId }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compacto = maxWidth < 1020.dp
        Row(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
            SideNav(
                tab = actual,
                compacto = compacto,
                hayActualizacion = updateState is UpdateState.Available,
                onSelect = {
                    tab = it.name
                    stack.clear()
                },
            )
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = base,
                    transitionSpec = {
                        (fadeIn(XuperMotion.out(200)) + slideInVertically(XuperMotion.out(220)) { it / 40 })
                            .togetherWith(fadeOut(tween(130, easing = XuperMotion.EaseOut)))
                    },
                    label = "content",
                    modifier = Modifier.fillMaxSize(),
                ) { state ->
                    val clave = when (state) {
                        is Overlay.Detail -> "detail-${stack.lastIndexOf(state)}-${state.asset.contentId}"
                        is XuperTab -> "tab-${state.name}"
                        else -> "other"
                    }
                    holder.SaveableStateProvider(clave) {
                        when (state) {
                            is Overlay.Detail -> DetailScreen(
                                asset = state.asset,
                                jugadaTemporadaId = jugadaTemporadaId,
                                onBack = { pop() },
                                onPlay = { p -> registrarJugada(p); stack.add(Overlay.Player(p)) },
                                onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                            )
                            is Overlay.Player -> Unit
                            XuperTab.Live -> LiveScreen(onOpenChannel = { p -> stack.add(Overlay.Player(p)) })
                            XuperTab.Inicio -> DestacadosScreen(
                                onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                                onPlay = { p ->
                                    registrarJugada(p)
                                    stack.add(Overlay.Player(p))
                                },
                                onAbrirHistorial = {
                                    tab = XuperTab.Historial.name
                                    stack.clear()
                                },
                                alIrAVivo = { tab = XuperTab.Live.name },
                            )
                            XuperTab.Historial -> HistoryScreen(
                                onPlay = { p ->
                                    registrarJugada(p)
                                    stack.add(Overlay.Player(p))
                                },
                            )
                            XuperTab.Peliculas -> CatalogScreen(CatalogKind.Pelicula, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Series -> CatalogScreen(CatalogKind.Series, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Kids -> CatalogScreen(CatalogKind.Kids, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Anime -> CatalogScreen(CatalogKind.Anime, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Buscar -> SearchScreen(onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Ajustes -> SettingsScreen(onExit = onExit)
                        }
                    }
                }
            }
        }
        if (overlay is Overlay.Player) {
            PlayerScreen(
                payload = overlay.payload,
                window = window,
                windowState = windowState,
                onClose = { pop() },
                onCambiarEpisodio = { nuevo ->
                    registrarJugada(nuevo)
                    if (stack.lastOrNull() is Overlay.Player) stack[stack.lastIndex] = Overlay.Player(nuevo)
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SideNav(
    tab: XuperTab,
    compacto: Boolean,
    hayActualizacion: Boolean,
    onSelect: (XuperTab) -> Unit,
) {
    val t = xuperType()
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(if (compacto) 80.dp else 228.dp)
            .background(XuperColors.Superficie)
            .border(width = 1.dp, color = XuperColors.Hairline)
            .padding(horizontal = if (compacto) 12.dp else 16.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = if (compacto) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (compacto) {
            Box(Modifier.padding(vertical = 10.dp)) {
                XuperLogoMark(Modifier.size(22.dp))
            }
        } else {
            XuperWordmark(Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
        }
        Spacer(Modifier.height(16.dp))

        XuperTab.entries.forEach { destino ->
            val selected = tab == destino
            Surface(
                onClick = { onSelect(destino) },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                color = if (selected) XuperColors.SuperficieMax else androidx.compose.ui.graphics.Color.Transparent,
                contentColor = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
                shape = XuperShapes.Control,
                border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, XuperColors.HairlineFuerte) else null,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (compacto) Arrangement.Center else Arrangement.Start,
                    modifier = Modifier.padding(horizontal = if (compacto) 0.dp else 14.dp),
                ) {
                    val hayPunto = hayActualizacion && destino == XuperTab.Ajustes
                    val estadoTooltip = rememberTooltipState()
                    val icono: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Icon(
                                    iconOf(destino),
                                    contentDescription = if (hayPunto) "Ajustes, actualización disponible" else destino.label,
                                    tint = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
                                    modifier = Modifier.size(20.dp),
                                )
                                if (hayPunto) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd).size(7.dp)
                                            .background(XuperColors.Telon, CircleShape),
                                    )
                                }
                            }
                            if (!compacto) {
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    destino.label,
                                    style = t.label,
                                    color = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (compacto) {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip { Text(destino.label) } },
                            state = estadoTooltip,
                        ) { icono() }
                    } else {
                        icono()
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))
        if (!compacto) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(XuperColors.Telon))
                Text("Xuper", style = t.meta, color = XuperColors.TextoApagado)
            }
        }
    }
}
