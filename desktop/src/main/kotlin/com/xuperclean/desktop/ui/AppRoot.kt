package com.xuperclean.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.update.UpdateState
import com.xuperclean.desktop.ui.detail.DetailScreen
import com.xuperclean.desktop.ui.player.PlayerPayload
import com.xuperclean.desktop.ui.player.PlayerScreen
import com.xuperclean.desktop.ui.settings.SettingsScreen
import com.xuperclean.desktop.update.AppUpdates

/** Destinos del menú lateral (IA de la app original). */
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

@Composable
fun AppRoot(
    window: java.awt.Window,
    windowState: androidx.compose.ui.window.WindowState,
    onExit: () -> Unit,
) {
    var tab by remember { mutableStateOf<Tab>(Tab.Destacados) }
    val stack = remember { mutableStateListOf<Overlay>() }
    val updateState by AppUpdates.current.state.collectAsState()

    LaunchedEffect(Unit) { AppUpdates.current.checkIfIdle() }

    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

    val overlay = stack.lastOrNull()
    // El reproductor se SUPERPONE al contenido en vez de expulsarlo de la
    // composición: con el vídeo abierto, la ficha/pestaña sigue compuesta debajo y
    // su estado (temporada, scroll, datos) sobrevive tal cual; al cerrar no hay
    // «re-apertura» con destello de carga ni animación de entrada (#3).
    val base = stack.filterIsInstance<Overlay.Detail>().lastOrNull() ?: tab
    val holder = rememberSaveableStateHolder()

    // Temporada jugada en el reproductor: la ficha la sigue al saltar episodios y
    // cruzar de temporada (#3).
    var jugadaTemporadaId by rememberSaveable { mutableStateOf<String?>(null) }
    fun registrarJugada(payload: PlayerPayload) {
        (payload as? PlayerPayload.Episode)?.let { jugadaTemporadaId = it.asset.contentId }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val compacto = maxWidth < 1020.dp
        Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            SideNav(
                tab = tab,
                compacto = compacto,
                hayActualizacion = updateState is UpdateState.Available,
                onSelect = { tab = it; stack.clear() },
            )
            AnimatedContent(
                targetState = base,
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(initialScale = 0.99f, animationSpec = tween(180)))
                        .togetherWith(fadeOut(tween(140)))
                },
                label = "content",
                modifier = Modifier.fillMaxSize(),
            ) { state ->
                // Cada destino conserva su estado guardable (temporada elegida, scroll)
                // al salir y volver: el holder los apila por clave de pantalla.
                val clave = when (state) {
                    is Overlay.Detail -> "detail-${stack.lastIndexOf(state)}-${state.asset.contentId}"
                    is Tab -> "tab-${state.label}"
                    else -> "other"
                }
                holder.SaveableStateProvider(clave) {
                when (state) {
                    is Overlay.Detail -> DetailScreen(
                        asset = state.asset,
                        jugadaTemporadaId = jugadaTemporadaId,
                        onBack = { pop() },
                        onPlay = { p ->
                            registrarJugada(p)
                            stack.add(Overlay.Player(p))
                        },
                        onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                    )
                    is Overlay.Player -> Unit
                    Tab.Live -> LiveScreen(onOpenChannel = { p -> stack.add(Overlay.Player(p)) })
                    Tab.Destacados -> DestacadosScreen(
                        onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                        // «Continuar viendo» abre la ficha del capítulo guardado, igual
                        // que móvil y TV: conserva la temporada del usuario y deja decidir
                        // entre reanudar o elegir otro episodio (#2 de la ronda).
                        onResume = { p -> stack.add(Overlay.Detail(p.toVodAsset())) },
                        // Salida desde el error de portada: «Ir a TV en vivo» cambia de pestaña.
                        alIrAVivo = { tab = Tab.Live },
                    )
                    Tab.Pelicula -> CatalogScreen(CatalogKind.Pelicula, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                    Tab.Series -> CatalogScreen(CatalogKind.Series, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                    Tab.Kids -> CatalogScreen(CatalogKind.Kids, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                    Tab.Anime -> CatalogScreen(CatalogKind.Anime, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                    Tab.Explorar -> SearchScreen(onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                    Tab.Ajustes -> SettingsScreen(onExit = onExit)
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
                        // Sustituye el reproductor en la pila: el payload nuevo reinicia la
                        // resolución desde el efecto clave-payload y guarda el progreso del viejo.
                        registrarJugada(nuevo)
                        if (stack.lastOrNull() is Overlay.Player) {
                            stack[stack.lastIndex] = Overlay.Player(nuevo)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SideNav(
    tab: Tab,
    compacto: Boolean,
    hayActualizacion: Boolean,
    onSelect: (Tab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(if (compacto) 76.dp else 210.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = if (compacto) 10.dp else 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = if (compacto) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        TABS.forEach { t ->
            val selected = tab == t
            Surface(
                onClick = { onSelect(t) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (compacto) Arrangement.Center else Arrangement.Start,
                    modifier = Modifier.padding(horizontal = if (compacto) 0.dp else 14.dp),
                ) {
                    Box {
                        Icon(
                            iconOf(t),
                            contentDescription = t.label,
                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
                    if (!compacto) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            t.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
