package com.xuperclean.desktop

import coil3.disk.directory
import coil3.request.crossfade
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.xuperclean.core.history.HistoryLocations
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.desktop.data.DesktopWatchStore
import com.xuperclean.desktop.ui.AppRoot
import com.xuperclean.desktop.ui.theme.XuperTheme
import java.awt.Image
import java.io.File
import javax.imageio.ImageIO

/** Icono de la ventana (taskbar y alt-tab), empaquetado en resources/icon.png. */
private val iconoVentana: Image? by lazy {
    object {}.javaClass.classLoader?.getResourceAsStream("icon.png")?.use(ImageIO::read)
}

/** Fondo de la ventana: el mismo negro del reproductor, nunca el gris/blanco de AWT. */
private val fondoVentana = java.awt.Color(14, 14, 18)

/**
 * Coil con caché de memoria y disco, igual que móvil y TV: sin loader configurado,
 * desktop re-descargaba TODOS los pósters en cada apertura de pantalla y pegaba al
 * CDN del portal. Con esto cada póster se descarga una vez por instalación y se
 * reutiliza sin red; el fetcher comparte el OkHttp de la app (pool y timeouts).
 */
private fun instalarCoil() {
    coil3.SingletonImageLoader.setUnsafe { context ->
        coil3.ImageLoader.Builder(context)
            .components {
                add(
                    coil3.network.okhttp.OkHttpNetworkFetcherFactory(
                        com.xuperclean.desktop.net.NetProvider.okHttpClient,
                    ),
                )
            }
            .memoryCache {
                coil3.memory.MemoryCache.Builder().maxSizePercent(context, 0.25).build()
            }
            .diskCache {
                coil3.disk.DiskCache.Builder()
                    .directory(
                        java.io.File(java.io.File(System.getProperty("user.home"), ".xuper"), "poster_cache"),
                    )
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}

fun main() {
    instalarCoil()
    HistoryRuntime.init(
        historyFile = HistoryLocations.desktopHistoryFile(),
        legacyRaw = DesktopWatchStore.legacyHistoryJson(),
    )
    Runtime.getRuntime().addShutdownHook(
        Thread({ HistoryRuntime.flush() }, "xuper-history-flush"),
    )
    application {
    val windowState = rememberWindowState(
        size = DpSize(1240.dp, 720.dp),
        position = WindowPosition.Aligned(androidx.compose.ui.Alignment.Center),
    )
    Window(
        onCloseRequest = {
            HistoryRuntime.flush()
            exitApplication()
        },
        title = "Xuper",
        state = windowState,
    ) {
        // Se aplica durante la composición (antes de que Compose muestre la ventana):
        // el `LaunchedEffect` anterior llegaba tarde y se veía un destello claro al
        // arrancar.
        remember(window) {
            window.background = fondoVentana
            window.minimumSize = java.awt.Dimension(640, 420)
            iconoVentana?.let { window.iconImage = it }
        }
        XuperTheme {
            AppRoot(window = window, windowState = windowState, onExit = ::exitApplication)
        }
    }
}
}
