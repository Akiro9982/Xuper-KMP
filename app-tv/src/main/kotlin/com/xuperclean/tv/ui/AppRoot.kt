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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.ChildFriendly
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.xuperclean.core.update.UpdateState
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.tv.ui.detail.DetailScreen
import com.xuperclean.tv.ui.player.PlayerPayload
import com.xuperclean.tv.ui.theme.tvCardColors
import com.xuperclean.tv.ui.player.PlayerScreen
import com.xuperclean.tv.ui.settings.SettingsScreen
import com.xuperclean.tv.update.AppUpdates

/**
 * Destinos de primer nivel (IA heredada de la app original, probada).
 * El menú lateral es la navegación; abrir detalle/reproductor es una acción de pila.
 */
sealed class Tab(val label: String) {
    data object Live : Tab("TV en vivo")
    data object Destacados : Tab("Destacados")
    data object Pelicula : Tab("Película")
    data object Series : Tab("Series")
    data object Kids : Tab("Kids")
    data object Anime : Tab("Anime")
    data object Explorar : Tab("Explorar")
    data object Ajustes : Tab("Ajustes")
}

private const val SEP_ASSET = "\u001F"

/**
 * Codifica lo imprescindible de un asset para reabrir su ficha tras la muerte del proceso:
 * id, tipo (decide serie/película al recargar la ficha), título, alias y primer póster.
 * El detalle completo se vuelve a pedir al portal con esos datos.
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

/**
 * Pila guardable: solo sobreviven las fichas (con su asset mínimo). El reproductor no se
 * restaura tras la muerte del proceso: sus URLs/tickets caducan y al volver se reabre
 * desde la ficha, que es donde el usuario estaba.
 */
private val OverlayStackSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Overlay>, String>(
    save = { stack -> stack.filterIsInstance<Overlay.Detail>().map { encodeDetailAsset(it.asset) } },
    restore = { saved ->
        val lista = mutableStateListOf<Overlay>()
        saved.mapTo(lista) { Overlay.Detail(decodeDetailAsset(it)) }
        lista
    },
)

/** Pantallas de pila (por encima de las pestañas). */
sealed interface Overlay {
    data class Detail(val asset: VodAsset) : Overlay
    data class Player(val payload: PlayerPayload) : Overlay
}

/**
 * «Continuar viendo» reabre el capítulo guardado como episodio, con su temporada y su
 * número reales; si se abriera como película se perderían ambos (#8).
 */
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

private val TABS = listOf(
    Tab.Live, Tab.Destacados, Tab.Pelicula, Tab.Series, Tab.Kids, Tab.Anime, Tab.Explorar,
    Tab.Ajustes,
)

private fun iconOf(tab: Tab) = when (tab) {
    Tab.Live -> Icons.Filled.LiveTv
    Tab.Destacados -> Icons.Filled.PlayArrow
    Tab.Pelicula -> Icons.Filled.Movie
    Tab.Series -> Icons.Filled.SmartDisplay
    Tab.Kids -> Icons.Filled.ChildFriendly
    Tab.Anime -> Icons.Filled.Animation
    Tab.Explorar -> Icons.Filled.Search
    Tab.Ajustes -> Icons.Filled.Settings
}

@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun AppRoot() {
    // Escala de TV: se diseña sobre un lienzo virtual de 1024 dp de ancho (16:9).
    // En cualquier resolución —720p, 1080p, 4K o un panel que reporte otra densidad—
    // texto, iconos, separación y foco crecen o decrecen juntos, así que la interfaz
    // mantiene las mismas proporciones y nunca queda amontonada.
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
    // Pestaña y pila guardables: sobreviven al cambio de pestaña, a abrir un detalle
    // e incluso a la muerte del proceso (la ficha se reconstruye con `OverlayStackSaver`).
    var tabName by rememberSaveable { mutableStateOf(Tab.Destacados.label) }
    val tab = TABS.firstOrNull { it.label == tabName } ?: Tab.Destacados
    val stack = rememberSaveable(saver = OverlayStackSaver) { mutableStateListOf<Overlay>() }
    val updateState by AppUpdates.current.state.collectAsState()

    LaunchedEffect(Unit) { AppUpdates.current.checkIfIdle() }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    /**
     * El panel lateral siempre es navegación de primer nivel: al elegir una pestaña
     * se cierra cualquier detalle/reproductor apilado. Antes solo cambiaba `tab`
     * por debajo del detalle, así que el usuario seguía viendo la ficha anterior
     * hasta pulsar Atrás.
     */
    fun irATab(destino: Tab) {
        stack.clear()
        tabName = destino.label
    }

    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    val overlay = stack.lastOrNull()
    // El reproductor se SUPERPONE al contenido en vez de expulsarlo de la composición:
    // con el vídeo abierto, la ficha/pestaña sigue compuesta debajo y su estado
    // (temporada, foco, scroll, consultas) sobrevive tal cual; al cerrar no hay
    // «re-apertura» ni re-solicitud de foco en el botón de reproducir (#3).
    val base = stack.filterIsInstance<Overlay.Detail>().lastOrNull() ?: tab
    val holder = rememberSaveableStateHolder()

    // Temporada jugada en el reproductor: la ficha la sigue al saltar episodios y
    // cruzar de temporada (#3).
    var jugadaTemporadaId by rememberSaveable { mutableStateOf<String?>(null) }
    fun registrarJugada(payload: PlayerPayload) {
        (payload as? PlayerPayload.Episode)?.let { jugadaTemporadaId = it.asset.contentId }
    }

    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize()) {
        SideNav(
            tab = tab,
            onSelect = ::irATab,
            hayActualizacion = updateState is UpdateState.Available,
        )
        // Sin transición entre pantallas: en paneles de 1 GB, animar la pantalla
        // saliente y la entrante a la vez duplica la composición y las descargas de
        // pósters, justo cuando el usuario percibe el cambio como «lento». El cambio
        // directo libera la pantalla anterior y cancela sus cargas de imagen.
        Box(Modifier.fillMaxSize()) {
            // Cada destino conserva su estado guardable (scroll, consultas, foco) al
            // salir y volver: el holder los apila por clave de pantalla.
            val clavePantalla = when (val o = base) {
                is Overlay.Detail -> "detail-${stack.lastIndexOf(o)}-${o.asset.contentId}"
                else -> "tab-${tab.label}"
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
                Tab.Live -> LiveScreen(onOpenChannel = { payload -> stack.add(Overlay.Player(payload)) })
                Tab.Destacados -> DestacadosScreen(
                    onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                    // «Continuar viendo» abre la ficha del capítulo guardado: conserva la
                    // selección de temporada del usuario (bug de la T1) y deja decidir
                    // entre reanudar el episodio o elegir otro.
                    onResume = { p -> stack.add(Overlay.Detail(p.toVodAsset())) },
                    // Salida desde el error de portada: «Ir a TV en vivo» cambia de pestaña.
                    alIrAVivo = { tabName = Tab.Live.label },
                )
                Tab.Pelicula -> CatalogScreen(kind = CatalogKind.Pelicula, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Series -> CatalogScreen(kind = CatalogKind.Series, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Kids -> CatalogScreen(kind = CatalogKind.Kids, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Anime -> CatalogScreen(kind = CatalogKind.Anime, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Explorar -> SearchScreen(onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Ajustes -> SettingsScreen()
            }
            }
        }
    }
        if (overlay is Overlay.Player) {
            // el reproductor es a pantalla completa, sin menú
            PlayerScreen(
                payload = overlay.payload,
                onClose = { pop() },
                onCambiarEpisodio = { nuevo ->
                    // Sustituye el reproductor en la pila en vez de apilar otro: el payload
                    // nuevo reinicia la resolución y el progreso del capítulo viejo se guarda
                    // al soltar el reproductor anterior (DisposableEffect por payload).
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
 * Menú lateral de navegación (patrón drawer/rail M3 para TV).
 * Selección: contenedor + icono + texto (no solo color); foco: Surface de tv-material.
 */
@Composable
private fun SideNav(tab: Tab, onSelect: (Tab) -> Unit, hayActualizacion: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(240.dp)
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 30.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TABS.forEach { t ->
            val selected = tab == t
            // tv-material publica su propio LocalContentColor, que material3.Text/Icon no
            // leen: sin color explícito el texto cae a negro sobre el fondo enfocado.
            var enfocado by remember { mutableStateOf(false) }
            val colorTexto = when {
                enfocado -> MaterialTheme.colorScheme.onPrimaryContainer
                selected -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                onClick = { onSelect(t) },
                modifier = Modifier
                    .padding(horizontal = 18.dp)
                    .fillMaxWidth()
                    .height(52.dp)
                    .onFocusChanged { enfocado = it.isFocused },
                colors = tvCardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                shape = ClickableSurfaceDefaults.shape(shape = MaterialTheme.shapes.medium),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Box {
                        Icon(
                            imageVector = iconOf(t),
                            contentDescription = null,
                            tint = colorTexto,
                            modifier = Modifier.size(26.dp),
                        )
                        if (hayActualizacion && t == Tab.Ajustes) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape),
                            )
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = t.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = colorTexto,
                    )
                }
            }
        }
    }
}