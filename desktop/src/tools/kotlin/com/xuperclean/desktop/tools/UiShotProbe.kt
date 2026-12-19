package com.xuperclean.desktop.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.GDI32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinGDI
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperSkeletonKind
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.AppRoot
import com.xuperclean.desktop.ui.CatalogKind
import com.xuperclean.desktop.ui.CatalogScreen
import com.xuperclean.desktop.ui.LiveScreen
import com.xuperclean.desktop.ui.SearchScreen
import com.xuperclean.desktop.ui.common.LoadingState
import com.xuperclean.desktop.ui.detail.DetailScreen
import com.xuperclean.desktop.ui.player.PlayerPayload
import com.xuperclean.desktop.ui.player.PlayerScreen
import com.xuperclean.desktop.ui.settings.SettingsScreen
import com.xuperclean.desktop.ui.theme.XuperTheme
import kotlinx.coroutines.delay
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Captura de la app de escritorio real dentro de un escritorio oculto (ver
 * [DesktopProbeLauncher]): abre la ventana Compose con `AppRoot`, espera a que
 * cargue el inicio y guarda el área cliente en un PNG. No aparece en pantalla ni
 * roba el foco.
 *
 * Uso: `./gradlew :desktop:uiShot` (opcional `-PshotOut=ruta.png -PshotWait=9000`).
 */
private interface ShotUser32 : Library {
    fun PrintWindow(hwnd: WinDef.HWND, hdc: WinDef.HDC, flags: Int): Int
    fun ShowWindow(hwnd: WinDef.HWND, cmd: Int): Int
    fun SetForegroundWindow(hwnd: WinDef.HWND): Int
    fun SetActiveWindow(hwnd: WinDef.HWND): Int
    fun SetFocus(hwnd: WinDef.HWND): Int
}

fun main(args: Array<String>) {
    val out = args.firstOrNull { it.startsWith("--out=") }?.substringAfter('=')?.let(::File)
        ?: File(System.getProperty("java.io.tmpdir"), "xuper-ui-shot.png")
    val report = args.firstOrNull { it.startsWith("--report=") }?.substringAfter('=')?.let(::File)
    val espera = args.firstOrNull { it.startsWith("--wait=") }?.substringAfter('=')?.toLongOrNull() ?: 9000L
    val pantalla = args.firstOrNull { it.startsWith("--screen=") }?.substringAfter('=') ?: "inicio"
    val busqueda = args.firstOrNull { it.startsWith("--find=") }?.substringAfter('=')?.takeIf { it.isNotBlank() }
    val temporada = args.firstOrNull { it.startsWith("--season=") }?.substringAfter('=')?.toIntOrNull()
    val informe = StringBuilder()
    fun linea(t: String) { println(t); informe.appendLine(t) }

    var codigo = 0
    application {
        val estado = rememberWindowState(size = DpSize(1240.dp, 720.dp))
        Window(
            onCloseRequest = { exitApplication() },
            state = estado,
            title = "Xuper ui shot",
        ) {
            XuperTheme {
                when (pantalla) {
                    "inicio" -> AppRoot(window = window, windowState = estado, onExit = { exitApplication() })
                    "peliculas" -> Caja { CatalogScreen(CatalogKind.Pelicula, onOpenAsset = {}) }
                    "buscar" -> Caja { SearchScreen(onOpenAsset = {}) }
                    "ajustes" -> Caja { SettingsScreen(onExit = { exitApplication() }) }
                    "live" -> Caja { LiveScreen(onOpenChannel = {}) }
                    "detalle" -> Caja { DetalleProbe(busqueda, temporada, onExit = { exitApplication() }) }
                    "player" -> JugadorProbe(window, estado, espera) { exitApplication() }
                    // Esqueletos de carga reales de cada pantalla (sin datos).
                    "sk-inicio" -> Caja { LoadingState(Modifier.fillMaxSize()) }
                    "sk-peliculas" -> Caja { LoadingState(Modifier.fillMaxSize(), kind = XuperSkeletonKind.Grid) }
                    "sk-buscar" -> Caja {
                        Box(Modifier.fillMaxSize().padding(top = 20.dp)) {
                            LoadingState(Modifier.fillMaxSize(), kind = XuperSkeletonKind.Results)
                        }
                    }
                    "sk-detalle" -> Caja { LoadingState(Modifier.fillMaxSize(), kind = XuperSkeletonKind.Detail) }
                    "sk-live" -> Caja { LoadingState(Modifier.fillMaxSize(), kind = XuperSkeletonKind.Channels) }
                    else -> AppRoot(window = window, windowState = estado, onExit = { exitApplication() })
                }
            }
            LaunchedEffect(Unit) {
                try {
                    delay(espera)
                    val hwnd = Native.getComponentPointer(window)?.let { WinDef.HWND(it) }
                    if (hwnd == null) {
                        linea("FALLO: la ventana no tiene HWND")
                        codigo = 1
                    } else {
                        val img = capturar(hwnd)
                        out.parentFile?.mkdirs()
                        ImageIO.write(img, "png", out)
                        linea("Captura ${img.width}x${img.height} -> ${out.absolutePath}")
                        linea("RESULTADO: OK")
                    }
                } catch (e: Throwable) {
                    linea("FALLO: ${e::class.simpleName}: ${e.message}")
                    codigo = 1
                } finally {
                    report?.writeText(informe.toString(), Charsets.UTF_8)
                    exitApplication()
                }
            }
        }
    }
    kotlin.system.exitProcess(codigo)
}

@Composable
private fun Caja(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(XuperColors.Fondo)) { content() }
}

/** Reproductor VOD real del escritorio con controles, para revisar su cromo. */
@Composable
private fun JugadorProbe(
    window: java.awt.Window,
    estado: androidx.compose.ui.window.WindowState,
    espera: Long,
    onExit: () -> Unit,
) {
    var asset by remember { mutableStateOf<VodAsset?>(null) }
    LaunchedEffect(Unit) {
        asset = runCatching {
            val lista = XuperRepository.catalogAssets()
            lista.firstOrNull { it.type == "1" || it.programType.equals("movie", ignoreCase = true) }
                ?: lista.firstOrNull()
        }.getOrNull()
    }
    val actual = asset
    if (actual == null) {
        LoadingState(Modifier.fillMaxSize())
    } else {
        PlayerScreen(
            payload = PlayerPayload.Vod(actual),
            window = window,
            windowState = estado,
            onClose = onExit,
            onCambiarEpisodio = {},
        )
    }
}

/**
 * Ficha de la primera serie del catálogo real, para capturar Detalle con datos.
 * Con `--find=<texto>` abre la primera serie de la búsqueda del portal que coincida
 * (p. ej. `--find=nagatoro`), para validar una serie concreta.
 */
@Composable
private fun DetalleProbe(busqueda: String?, temporada: Int?, onExit: () -> Unit) {
    var asset by remember { mutableStateOf<VodAsset?>(null) }
    LaunchedEffect(Unit) {
        asset = runCatching {
            if (busqueda != null) {
                val serie = XuperRepository.search(busqueda, pageNum = 1, pageSize = 50).searchItemList
                    .flatMap { it.itemList }
                    .map { it.toVodAsset() }
                    .firstOrNull { it.isSeries }
                if (serie != null && temporada != null) {
                    XuperRepository.seasonsFor(serie).firstOrNull { it.number == temporada }?.asset ?: serie
                } else {
                    serie
                }
            } else {
                val lista = XuperRepository.catalogAssets()
                lista.firstOrNull { it.isSeries } ?: lista.firstOrNull()
            }
        }.getOrNull()
    }
    val actual = asset
    if (actual == null) {
        LoadingState(Modifier.fillMaxSize())
    } else {
        DetailScreen(
            asset = actual,
            onBack = onExit,
            onPlay = {},
            onOpenAsset = {},
        )
    }
}

private fun capturar(hwnd: WinDef.HWND): BufferedImage {
    val user32 = User32.INSTANCE
    val gdi32 = GDI32.INSTANCE
    val rc = WinDef.RECT()
    user32.GetClientRect(hwnd, rc)
    val w = rc.right - rc.left
    val h = rc.bottom - rc.top
    require(w > 0 && h > 0) { "ventana sin tamaño ($w x $h)" }

    val hdcPantalla = user32.GetDC(null)
    val hdcMem = gdi32.CreateCompatibleDC(hdcPantalla)
    val hbm = gdi32.CreateCompatibleBitmap(hdcPantalla, w, h)
    val anterior = gdi32.SelectObject(hdcMem, hbm)
    try {
        val shot = Native.load("user32", ShotUser32::class.java)
        // PW_CLIENTONLY (1) | PW_RENDERFULLCONTENT (2)
        val ok = shot.PrintWindow(hwnd, hdcMem, 3)
        require(ok != 0) { "PrintWindow devolvió 0" }

        val bi = WinGDI.BITMAPINFO()
        bi.bmiHeader.biSize = bi.bmiHeader.size().toInt()
        bi.bmiHeader.biWidth = w
        bi.bmiHeader.biHeight = -h
        bi.bmiHeader.biPlanes = 1
        bi.bmiHeader.biBitCount = 32
        bi.bmiHeader.biCompression = WinGDI.BI_RGB
        val mem = Memory(w.toLong() * h * 4)
        val lineas = gdi32.GetDIBits(hdcMem, hbm, 0, h, mem, bi, WinGDI.DIB_RGB_COLORS)
        require(lineas > 0) { "GetDIBits devolvió $lineas" }

        val datos = ByteArray(w * h * 4)
        mem.read(0, datos, 0, datos.size)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        var i = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val b = datos[i].toInt() and 0xFF
                val g = datos[i + 1].toInt() and 0xFF
                val r = datos[i + 2].toInt() and 0xFF
                val a = datos[i + 3].toInt() and 0xFF
                img.setRGB(x, y, ((if (a == 0) 255 else a) shl 24) or (r shl 16) or (g shl 8) or b)
                i += 4
            }
        }
        return img
    } finally {
        gdi32.SelectObject(hdcMem, anterior)
        gdi32.DeleteObject(hbm)
        gdi32.DeleteDC(hdcMem)
        user32.ReleaseDC(null, hdcPantalla)
    }
}
