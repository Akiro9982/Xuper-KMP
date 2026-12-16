package com.xuperclean.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.xuperclean.core.WatchProgress
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.update.UpdateState
import com.xuperclean.mobile.update.AppUpdates
import com.xuperclean.mobile.ui.detail.DetailScreen
import com.xuperclean.mobile.ui.player.PlayerPayload
import com.xuperclean.mobile.ui.player.PlayerScreen
import com.xuperclean.mobile.ui.settings.SettingsScreen

/** Destinos de primer nivel (barra inferior). */
sealed class Tab(val label: String) {
    data object Inicio : Tab("Inicio")
    data object Live : Tab("TV")
    data object Pelicula : Tab("Película")
    data object Series : Tab("Series")
    data object Explorar : Tab("Buscar")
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

private val TABS = listOf(Tab.Inicio, Tab.Live, Tab.Pelicula, Tab.Series, Tab.Explorar, Tab.Ajustes)

private fun iconOf(tab: Tab) = when (tab) {
    Tab.Inicio -> Icons.Filled.Home
    Tab.Live -> Icons.Filled.LiveTv
    Tab.Pelicula -> Icons.Filled.Movie
    Tab.Series -> Icons.Filled.SmartDisplay
    Tab.Explorar -> Icons.Filled.Search
    Tab.Ajustes -> Icons.Filled.Settings
}

@Composable
fun AppRoot() {
    // Pestaña y pila guardables: sobreviven al cambio de pestaña, a abrir un detalle
    // e incluso a la muerte del proceso (la ficha se reconstruye con `OverlayStackSaver`).
    var tabName by rememberSaveable { mutableStateOf(Tab.Inicio.label) }
    val tab = TABS.firstOrNull { it.label == tabName } ?: Tab.Inicio
    val stack = rememberSaveable(saver = OverlayStackSaver) { mutableStateListOf<Overlay>() }
    val holder = rememberSaveableStateHolder()
    val updateState by AppUpdates.current.state.collectAsState()

    LaunchedEffect(Unit) { AppUpdates.current.checkIfIdle() }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    val overlay = stack.lastOrNull()
    // El reproductor se SUPERPONE al contenido en vez de expulsarlo de la composición:
    // con el vídeo abierto, la ficha/pestaña sigue compuesta debajo y su estado
    // (temporada, scroll, datos) sobrevive tal cual; al cerrar no hay «re-apertura»
    // con destello de carga ni animación de entrada (#3 de la ronda de feedback).
    val base = stack.filterIsInstance<Overlay.Detail>().lastOrNull() ?: tab

    // Temporada jugada en el reproductor: la ficha la sigue al saltar episodios y
    // cruzar de temporada (#3).
    var jugadaTemporadaId by rememberSaveable { mutableStateOf<String?>(null) }
    fun registrarJugada(payload: PlayerPayload) {
        (payload as? PlayerPayload.Episode)?.let { jugadaTemporadaId = it.asset.contentId }
    }

    // El propio reproductor gestiona «atrás»: primero sale de pantalla completa y
    // sólo después cierra (#19). Su BackHandler se registra después del de aquí,
    // así que es el que se queda con la tecla mientras el vídeo está abierto.
    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                TABS.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = {
                            tabName = t.label
                            stack.clear() // una pestaña siempre lleva al nivel superior
                        },
                        icon = {
                            Box {
                                Icon(iconOf(t), contentDescription = t.label)
                                if (t == Tab.Ajustes && updateState is UpdateState.Available) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .size(8.dp)
                                            .background(MaterialTheme.colorScheme.error, CircleShape),
                                    )
                                }
                            }
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { inner ->
        AnimatedContent(
            targetState = base,
            transitionSpec = {
                (fadeIn(animationSpec = tween(180)) + scaleIn(initialScale = 0.99f, animationSpec = tween(180)))
                    .togetherWith(fadeOut(animationSpec = tween(140)))
            },
            label = "content",
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
        ) { state ->
            // Cada destino conserva su estado guardable (scroll, consultas) al salir y
            // volver: el holder los apila por clave de pantalla.
            val clave = when (state) {
                is Overlay.Detail -> "detail-${stack.lastIndexOf(state)}-${state.asset.contentId}"
                is Tab -> "tab-${state.label}"
                else -> "tab"
            }
            holder.SaveableStateProvider(clave) {
            when (state) {
                is Overlay.Detail -> DetailScreen(
                    asset = state.asset,
                    jugadaTemporadaId = jugadaTemporadaId,
                    onPlay = { payload ->
                        registrarJugada(payload)
                        stack.add(Overlay.Player(payload))
                    },
                    onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                )
                is Overlay.Player -> Unit
                Tab.Inicio -> HomeScreen(
                    onOpenAsset = { a -> stack.add(Overlay.Detail(a)) },
                    // «Continuar viendo» abre la ficha del capítulo guardado: conserva la
                    // selección de temporada del usuario (bug de la T1) y deja decidir
                    // entre reanudar el episodio o elegir otro.
                    onResume = { p -> stack.add(Overlay.Detail(p.toVodAsset())) },
                    // Salida desde el error de inicio: «Ir a TV en vivo» cambia de pestaña.
                    alIrAVivo = { tabName = Tab.Live.label },
                )
                Tab.Live -> LiveScreen(onOpenChannel = { payload -> stack.add(Overlay.Player(payload)) })
                Tab.Pelicula -> CatalogScreen(CatalogKind.Pelicula, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Series -> CatalogScreen(CatalogKind.Series, onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Explorar -> SearchScreen(onOpenAsset = { a -> stack.add(Overlay.Detail(a)) })
                Tab.Ajustes -> SettingsScreen()
            }
            }
        }
    }
        if (overlay is Overlay.Player) {
            // Reproductor inmersivo encima: sin barra visible debajo.
            PlayerScreen(
                payload = overlay.payload,
                onClose = { pop() },
                onCambiarEpisodio = { nuevo ->
                    // Sustituye el reproductor en la pila en vez de apilar otro: el payload
                    // nuevo reinicia la resolución y el progreso del capítulo viejo se guarda
                    // al soltar el reproductor anterior.
                    registrarJugada(nuevo)
                    if (stack.lastOrNull() is Overlay.Player) {
                        stack[stack.lastIndex] = Overlay.Player(nuevo)
                    }
                },
            )
        }
    }
}