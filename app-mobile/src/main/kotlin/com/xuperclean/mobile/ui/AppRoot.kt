package com.xuperclean.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.core.update.UpdateState
import com.xuperclean.mobile.ui.detail.DetailScreen
import com.xuperclean.mobile.ui.player.PlayerPayload
import com.xuperclean.mobile.ui.player.PlayerScreen
import com.xuperclean.mobile.ui.settings.SettingsScreen
import com.xuperclean.mobile.update.AppUpdates

private const val SEP_ASSET = "\u001F"

/** Destinos visibles en la barra inferior del teléfono en vertical. */
private val TABS_BARRA = listOf(
    XuperTab.Inicio, XuperTab.Live, XuperTab.Peliculas, XuperTab.Series, XuperTab.Buscar,
)

/** Destinos secundarios que viven tras «Más» en la barra inferior. */
private val TABS_MAS = listOf(XuperTab.Kids, XuperTab.Anime, XuperTab.Historial, XuperTab.Ajustes)

/**
 * Codifica lo imprescindible de un asset para reabrir su ficha tras la muerte del proceso:
 * id, tipo (decide serie/película al recargar la ficha), título, alias y primer póster.
 */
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

private val OverlayStackSaver = listSaver<SnapshotStateList<Overlay>, String>(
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

internal fun iconoTab(tab: XuperTab) = when (tab) {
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
fun AppRoot() {
    var tabName by rememberSaveable { mutableStateOf(XuperTab.Inicio.name) }
    val tab = XuperTab.entries.firstOrNull { it.name == tabName } ?: XuperTab.Inicio
    val stack = rememberSaveable(saver = OverlayStackSaver) { mutableStateListOf<Overlay>() }
    val holder = rememberSaveableStateHolder()
    val updateState by AppUpdates.current.state.collectAsState()
    var mostrarMas by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { AppUpdates.current.checkIfIdle() }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    val overlay = stack.lastOrNull()
    val base: Any = stack.filterIsInstance<Overlay.Detail>().lastOrNull() ?: tab

    var jugadaTemporadaId by rememberSaveable { mutableStateOf<String?>(null) }
    fun registrarJugada(payload: PlayerPayload) {
        (payload as? PlayerPayload.Episode)?.let { jugadaTemporadaId = it.asset.contentId }
    }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    Box(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // En paneles anchos (landscape, tablet, plegable abierto) la navegación va
            // en un riel lateral; en teléfono vertical, en una barra inferior compacta.
            val ancho = maxWidth >= 600.dp
            val arriba = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val abajo = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val hayActualizacion = updateState is UpdateState.Available

            if (ancho) {
                Row(Modifier.fillMaxSize().padding(top = arriba)) {
                    RielLateral(
                        tab = tab,
                        hayActualizacion = hayActualizacion,
                        onSelect = { tabName = it.name; stack.clear() },
                    )
                    ContenidoPrincipal(
                        base = base,
                        tab = tab,
                        stack = stack,
                        holder = holder,
                        jugadaTemporadaId = jugadaTemporadaId,
                        onRegistrarJugada = ::registrarJugada,
                        onAbrirDetalle = { a -> stack.add(Overlay.Detail(a)) },
                        onReproducir = { p -> stack.add(Overlay.Player(p)) },
                        onReanudar = { p -> stack.add(Overlay.Detail(p.toVodAsset())) },
                        onAbrirHistorial = { tabName = XuperTab.Historial.name; stack.clear() },
                        alIrAVivo = { tabName = XuperTab.Live.name },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Column(Modifier.fillMaxSize().padding(top = arriba)) {
                    ContenidoPrincipal(
                        base = base,
                        tab = tab,
                        stack = stack,
                        holder = holder,
                        jugadaTemporadaId = jugadaTemporadaId,
                        onRegistrarJugada = ::registrarJugada,
                        onAbrirDetalle = { a -> stack.add(Overlay.Detail(a)) },
                        onReproducir = { p -> stack.add(Overlay.Player(p)) },
                        onReanudar = { p -> stack.add(Overlay.Detail(p.toVodAsset())) },
                        onAbrirHistorial = { tabName = XuperTab.Historial.name; stack.clear() },
                        alIrAVivo = { tabName = XuperTab.Live.name },
                        modifier = Modifier.weight(1f),
                    )
                    BarraInferior(
                        tab = tab,
                        hayActualizacion = hayActualizacion,
                        insetInferior = abajo,
                        onSelect = { tabName = it.name; stack.clear() },
                        onMas = { mostrarMas = true },
                    )
                }
            }
        }

        if (mostrarMas) {
            HojaMas(
                hayActualizacion = updateState is UpdateState.Available,
                onDismiss = { mostrarMas = false },
                onSelect = { t ->
                    tabName = t.name
                    stack.clear()
                    mostrarMas = false
                },
            )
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

@Composable
private fun ContenidoPrincipal(
    base: Any,
    tab: XuperTab,
    stack: SnapshotStateList<Overlay>,
    holder: SaveableStateHolder,
    jugadaTemporadaId: String?,
    onRegistrarJugada: (PlayerPayload) -> Unit,
    onAbrirDetalle: (VodAsset) -> Unit,
    onReproducir: (PlayerPayload) -> Unit,
    onReanudar: (WatchProgress) -> Unit,
    onAbrirHistorial: () -> Unit,
    alIrAVivo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = base,
        transitionSpec = {
            (fadeIn(XuperMotion.out(200)) + slideInVertically(XuperMotion.out(220)) { it / 36 })
                .togetherWith(fadeOut(tween(130, easing = XuperMotion.EaseOut)))
        },
        label = "content",
        modifier = modifier.fillMaxSize(),
    ) { state ->
        val clave = when (state) {
            is Overlay.Detail -> "detail-${stack.indexOfLast { it is Overlay.Detail && it.asset == state.asset }}-${state.asset.contentId}"
            is XuperTab -> "tab-${state.name}"
            else -> "tab"
        }
        holder.SaveableStateProvider(clave) {
            when (state) {
                is Overlay.Detail -> DetailScreen(
                    asset = state.asset,
                    jugadaTemporadaId = jugadaTemporadaId,
                    onPlay = { payload ->
                        onRegistrarJugada(payload)
                        onReproducir(payload)
                    },
                    onOpenAsset = onAbrirDetalle,
                )
                is XuperTab -> when (state) {
                    XuperTab.Inicio -> HomeScreen(
                        onOpenAsset = onAbrirDetalle,
                        onPlay = onReproducir,
                        onAbrirHistorial = onAbrirHistorial,
                        alIrAVivo = alIrAVivo,
                    )
                    XuperTab.Historial -> HistoryScreen(onPlay = onReproducir)
                    XuperTab.Live -> LiveScreen(onOpenChannel = onReproducir)
                    XuperTab.Peliculas -> CatalogScreen(CatalogKind.Pelicula, onOpenAsset = onAbrirDetalle)
                    XuperTab.Series -> CatalogScreen(CatalogKind.Series, onOpenAsset = onAbrirDetalle)
                    XuperTab.Kids -> CatalogScreen(CatalogKind.Kids, onOpenAsset = onAbrirDetalle)
                    XuperTab.Anime -> CatalogScreen(CatalogKind.Anime, onOpenAsset = onAbrirDetalle)
                    XuperTab.Buscar -> SearchScreen(onOpenAsset = onAbrirDetalle)
                    XuperTab.Ajustes -> SettingsScreen()
                }
                else -> Unit
            }
        }
    }
}

/** Riel lateral compacto para pantallas anchas (landscape/teléfono grande/tablet). */
@Composable
private fun RielLateral(
    tab: XuperTab,
    hayActualizacion: Boolean,
    onSelect: (XuperTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(76.dp)
            .background(XuperColors.Superficie)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        XuperLogoMark(Modifier.size(22.dp))
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            XuperTab.entries.forEach { t ->
                val selected = tab == t
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(XuperShapes.Control)
                        .background(if (selected) XuperColors.SuperficieMax else Color.Transparent)
                        .clickable(role = Role.Tab) { onSelect(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = iconoTab(t),
                            contentDescription = t.label,
                            tint = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
                            modifier = Modifier.size(21.dp),
                        )
                        if (selected) {
                            Spacer(Modifier.height(4.dp))
                            Box(
                                Modifier
                                    .width(14.dp)
                                    .height(2.dp)
                                    .background(XuperColors.Telon),
                            )
                        }
                    }
                    if (hayActualizacion && t == XuperTab.Ajustes) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 9.dp, end = 9.dp)
                                .size(7.dp)
                                .background(XuperColors.Telon, CircleShape)
                                .semantics { contentDescription = "Ajustes, actualización disponible" },
                        )
                    }
                }
            }
        }
    }
}

/** Barra inferior del teléfono en vertical: 5 destinos + «Más». */
@Composable
private fun BarraInferior(
    tab: XuperTab,
    hayActualizacion: Boolean,
    insetInferior: androidx.compose.ui.unit.Dp,
    onSelect: (XuperTab) -> Unit,
    onMas: () -> Unit,
) {
    val t = xuperType()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(XuperColors.Superficie)
            .padding(bottom = insetInferior),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(XuperColors.Hairline))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            run {
                // Se muestran los 5 principales; Kids, Anime y Ajustes viven en «Más»,
                // salvo que la pestaña activa sea una de las secundarias.
                val visibles = if (tab in TABS_MAS) TABS_BARRA.take(4) + tab else TABS_BARRA
                visibles.forEach { destino ->
                    val selected = tab == destino
                    BarraItem(
                        tab = destino,
                        selected = selected,
                        hayPunto = hayActualizacion && destino == XuperTab.Ajustes,
                        onClick = { onSelect(destino) },
                        modifier = Modifier.weight(1f),
                    )
                }
                BarraMas(selected = false, onClick = onMas, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BarraItem(
    tab: XuperTab,
    selected: Boolean,
    hayPunto: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    etiquetaForzada: String? = null,
) {
    val t = xuperType()
    Column(
        modifier = modifier
            .clip(XuperShapes.Control)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box {
            Icon(
                imageVector = iconoTab(tab),
                contentDescription = null,
                tint = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
                modifier = Modifier.size(22.dp),
            )
            if (hayPunto) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .background(XuperColors.Telon, CircleShape),
                )
            }
        }
        Text(
            text = etiquetaForzada ?: tab.label,
            style = t.nav,
            color = if (selected) XuperColors.Texto else XuperColors.TextoSecundario,
            maxLines = 1,
        )
        Box(
            Modifier
                .width(18.dp)
                .height(2.dp)
                .background(if (selected) XuperColors.Telon else Color.Transparent),
        )
    }
}

@Composable
private fun BarraMas(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = xuperType()
    Column(
        modifier = modifier
            .clip(XuperShapes.Control)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = "···",
            style = t.titleSmall,
            color = XuperColors.TextoSecundario,
            modifier = Modifier.height(22.dp),
        )
        Text(
            text = "Más",
            style = t.nav,
            color = XuperColors.TextoSecundario,
            maxLines = 1,
        )
        Box(Modifier.width(18.dp).height(2.dp).background(Color.Transparent))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HojaMas(
    hayActualizacion: Boolean,
    onDismiss: () -> Unit,
    onSelect: (XuperTab) -> Unit,
) {
    val t = xuperType()
    val estado = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = estado,
        containerColor = XuperColors.SuperficieAlta,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(XuperColors.HairlineFuerte),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Explorar",
                style = t.section,
                color = XuperColors.Texto,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            TABS_MAS.forEach { destino ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(XuperShapes.Control)
                        .clickable(role = Role.Button) { onSelect(destino) }
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = iconoTab(destino),
                        contentDescription = null,
                        tint = XuperColors.TextoSecundario,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = destino.label,
                        style = t.titleSmall,
                        color = XuperColors.Texto,
                    )
                    if (hayActualizacion && destino == XuperTab.Ajustes) {
                        Spacer(Modifier.width(4.dp))
                        Box(Modifier.size(7.dp).background(XuperColors.Telon, CircleShape))
                    }
                }
            }
        }
    }
}
