package com.xuperclean.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.xuperclean.core.CatalogKind
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperLogoMark
import com.xuperclean.core.ui.design.XuperTab
import com.xuperclean.core.ui.design.XuperWordmark
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.update.UpdateState
import com.xuperclean.tv.ui.detail.DetailScreen
import com.xuperclean.tv.ui.player.PlayerPayload
import com.xuperclean.tv.ui.player.PlayerScreen
import com.xuperclean.tv.ui.settings.SettingsScreen
import com.xuperclean.tv.ui.theme.tvCardColors
import com.xuperclean.tv.update.AppUpdates

private const val SEP_ASSET = "\u001F"

internal fun encodeDetailAsset(asset: VodAsset): String = listOf(
    asset.contentId,
    asset.type.orEmpty(),
    asset.programType.orEmpty(),
    asset.name,
    asset.alias.orEmpty(),
    asset.posterList.firstOrNull()?.fileUrl.orEmpty(),
).joinToString(SEP_ASSET)

internal fun decodeDetailAsset(texto: String): VodAsset {
    val p = texto.split(SEP_ASSET)
    fun campo(i: Int): String = p.getOrElse(i) { "" }
    val poster = campo(5).takeIf { it.isNotEmpty() }
    return VodAsset(
        contentId = campo(0),
        name = campo(3),
        type = campo(1).takeIf { it.isNotEmpty() },
        programType = campo(2).takeIf { it.isNotEmpty() },
        alias = campo(4).takeIf { it.isNotEmpty() },
        posterList = if (poster != null) {
            listOf(com.xuperclean.core.model.Poster(fileUrl = poster))
        } else {
            emptyList()
        },
    )
}

private val OverlayStackSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Overlay>, String>(
    save = { stack -> stack.filterIsInstance<Overlay.Detail>().map { encodeDetailAsset(it.asset) } },
    restore = { saved ->
        val lista = mutableStateListOf<Overlay>()
        saved.mapTo(lista) { Overlay.Detail(decodeDetailAsset(it)) }
        lista
    },
)

sealed interface Overlay {
    data class Detail(val asset: VodAsset) : Overlay
    data class Player(val payload: PlayerPayload) : Overlay
}

private fun WatchProgress.toPlayerPayload(): PlayerPayload {
    val epId = episodeId
    return if (isSeries && epId != null) {
        PlayerPayload.Episode(
            asset = toVodAsset(),
            episode = EpisodeInfo(
                contentId = epId,
                name = episodeName,
                seriesNumber = episodeNumber,
            ),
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

@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun AppRoot() {
    // Escala de TV: se diseña sobre un lienzo virtual de 1024 dp de ancho (16:9).
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val factor = (maxWidth.value / 1024f).coerceIn(0.5f, 3f)
        val base = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(base.density * factor, base.fontScale),
        ) {
            TvContent()
        }
    }
}

@Composable
private fun TvContent() {
    var tabName by rememberSaveable { mutableStateOf(XuperTab.Inicio.name) }
    val tab = XuperTab.entries.firstOrNull { it.name == tabName } ?: XuperTab.Inicio
    val stack = rememberSaveable(saver = OverlayStackSaver) { mutableStateListOf<Overlay>() }
    val updateState by AppUpdates.current.state.collectAsState()

    LaunchedEffect(Unit) { AppUpdates.current.checkIfIdle() }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun irATab(destino: XuperTab) {
        stack.clear()
        tabName = destino.name
    }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    val overlay = stack.lastOrNull()
    val base: Any = stack.filterIsInstance<Overlay.Detail>().lastOrNull() ?: tab
    val holder = rememberSaveableStateHolder()

    var jugadaTemporadaId by rememberSaveable { mutableStateOf<String?>(null) }
    fun registrarJugada(payload: PlayerPayload) {
        (payload as? PlayerPayload.Episode)?.let { jugadaTemporadaId = it.asset.contentId }
    }

    Box(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        Row(Modifier.fillMaxSize()) {
            SideNav(
                tab = tab,
                onSelect = ::irATab,
                hayActualizacion = updateState is UpdateState.Available,
            )
            // Sin transición entre pantallas: en paneles de 1 GB, animar la pantalla
            // saliente y la entrante a la vez duplica la composición y las descargas de
            // pósters, justo cuando el usuario percibe el cambio como «lento».
            Box(Modifier.fillMaxSize()) {
                val clavePantalla = when (val o = base) {
                    is Overlay.Detail -> "detail-${stack.lastIndexOf(o)}-${o.asset.contentId}"
                    else -> "tab-${(base as? XuperTab)?.name ?: tab.name}"
                }
                holder.SaveableStateProvider(clavePantalla) {
                    when (val state = base) {
                        is Overlay.Detail -> DetailScreen(
                            asset = state.asset,
                            jugadaTemporadaId = jugadaTemporadaId,
                            onPlay = { payload ->
                                registrarJugada(payload)
                                stack.add(Overlay.Player(payload))
                            },
                            onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                            onClose = { pop() },
                        )
                        is Overlay.Player -> Unit
                        is XuperTab -> when (state) {
                            XuperTab.Inicio -> DestacadosScreen(
                                onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                                onPlay = { p ->
                                    registrarJugada(p)
                                    stack.add(Overlay.Player(p))
                                },
                                onAbrirHistorial = {
                                    tabName = XuperTab.Historial.name
                                    stack.clear()
                                },
                                alIrAVivo = { tabName = XuperTab.Live.name },
                            )
                            XuperTab.Historial -> HistoryScreen(
                                onPlay = { p ->
                                    registrarJugada(p)
                                    stack.add(Overlay.Player(p))
                                },
                            )
                            XuperTab.Live -> LiveScreen(onOpenChannel = { payload -> stack.add(Overlay.Player(payload)) })
                            XuperTab.Peliculas -> CatalogScreen(kind = CatalogKind.Pelicula, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Series -> CatalogScreen(kind = CatalogKind.Series, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Kids -> CatalogScreen(kind = CatalogKind.Kids, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Anime -> CatalogScreen(kind = CatalogKind.Anime, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Buscar -> SearchScreen(onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                            XuperTab.Ajustes -> SettingsScreen()
                        }
                        else -> Unit
                    }
                }
            }
        }
        if (overlay is Overlay.Player) {
            PlayerScreen(
                payload = overlay.payload,
                onClose = { pop() },
                onCambiarEpisodio = { nuevo ->
                    registrarJugada(nuevo)
                    if (stack.lastOrNull() is Overlay.Player) {
                        stack[stack.lastIndex] = Overlay.Player(nuevo)
                    }
                },
            )
        }
    }
}

/**
 * Menú lateral de navegación TV. Se expande al recibir foco y se colapsa al salir.
 * Misma paleta y mismos destinos que móvil/escritorio; el foco sube un paso de
 * superficie y muestra la línea roja de telón.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SideNav(tab: XuperTab, onSelect: (XuperTab) -> Unit, hayActualizacion: Boolean) {
    var navConFoco by remember { mutableStateOf(false) }
    val expandido = navConFoco
    val ancho = if (expandido) 240.dp else 88.dp
    val t = xuperType()

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(ancho)
            .background(XuperColors.Superficie)
            .padding(vertical = 26.dp, horizontal = 12.dp)
            .onFocusChanged { navConFoco = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = if (expandido) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        if (expandido) {
            XuperWordmark(Modifier.padding(horizontal = 10.dp, vertical = 10.dp))
        } else {
            Box(Modifier.padding(vertical = 12.dp)) {
                XuperLogoMark(Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(8.dp))

        XuperTab.entries.forEach { destino ->
            val selected = tab == destino
            var enfocado by remember { mutableStateOf(false) }
            Surface(
                onClick = { onSelect(destino) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .onFocusChanged { enfocado = it.isFocused },
                colors = tvCardColors(
                    containerColor = if (selected) XuperColors.SuperficieMax else Color.Transparent,
                    contentColor = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
                    focusedContainerColor = XuperColors.SuperficieMax,
                    focusedContentColor = XuperColors.Texto,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (expandido) Arrangement.Start else Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                ) {
                    Box {
                        Icon(
                            imageVector = iconOf(destino),
                            contentDescription = null,
                            tint = when {
                                enfocado || selected -> XuperColors.Texto
                                else -> XuperColors.TextoSecundario
                            },
                            modifier = Modifier.size(24.dp),
                        )
                        if (hayActualizacion && destino == XuperTab.Ajustes) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .background(XuperColors.Telon, CircleShape)
                                    .semantics { contentDescription = "Ajustes, actualización disponible" },
                            )
                        }
                    }
                    if (expandido) {
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = destino.label,
                            style = t.label,
                            color = if (enfocado || selected) XuperColors.Texto else XuperColors.TextoSecundario,
                            maxLines = 1,
                        )
                        if (selected) {
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .width(14.dp)
                                    .height(2.dp)
                                    .background(XuperColors.Telon),
                            )
                        }
                    }
                }
            }
        }
    }
}
