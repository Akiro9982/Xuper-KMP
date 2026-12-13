package com.xuperclean.desktop.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.xuperclean.desktop.player.DesktopFullscreen
import com.xuperclean.desktop.player.MpvSurface
import kotlinx.coroutines.delay
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.io.File

/**
 * Sonda de pantalla completa del reproductor de escritorio.
 *
 * Se ejecuta en un escritorio de Windows propio y oculto (ver
 * [DesktopProbeLauncher]) para verificar la app **en segundo plano**, sin mostrar
 * ventanas ni robar el foco al usuario. Sobre una ventana Compose real con la
 * superficie de vídeo embebida comprueba:
 *
 *  1. el fondo del panel pesado (el «cuadro blanco» al empezar a reproducir),
 *  2. que entrar en pantalla completa no lo deshace Compose (regresión del bug),
 *  3. que salir devuelve estilo, tamaño, posición y z-order originales,
 *  4. que `release()` al cerrar el reproductor también restaura todo.
 *
 * `--legacy` reproduce la combinación antigua (`DesktopFullscreen` +
 * `WindowState.placement = Fullscreen`) para demostrar el fallo corregido.
 */
private var fallos = 0
private val reporte = StringBuilder()

private fun linea(texto: String) {
    println(texto)
    reporte.appendLine(texto)
}

private fun comprobar(ok: Boolean, descripcion: String, detalle: String = "") {
    if (!ok) fallos++
    linea("${if (ok) "OK  " else "FALLO"} $descripcion${if (detalle.isBlank()) "" else "  [$detalle]"}")
}

fun main(args: Array<String>) {
    val legacy = args.contains("--legacy")
    val destino = args.firstOrNull { it.startsWith("--report=") }
        ?.substringAfter('=')?.takeIf { it.isNotBlank() }?.let(::File)

    linea("== Sonda de pantalla completa (modo ${if (legacy) "ANTIGUO" else "CORREGIDO"}) ==")

    application {
        val estado = rememberWindowState(size = DpSize(900.dp, 560.dp))
        Window(
            onCloseRequest = { exitApplication() },
            state = estado,
            title = "Xuper fullscreen probe",
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                MpvSurface(Modifier.fillMaxSize(), onCanvas = { })
            }
            LaunchedEffect(Unit) {
                try {
                    ejecutar(window, estado, legacy)
                } catch (e: Throwable) {
                    fallos++
                    linea("FALLO excepción: ${e::class.simpleName}: ${e.message}")
                } finally {
                    detenerMpv()
                    linea(if (fallos == 0) "RESULTADO: OK" else "RESULTADO: $fallos fallo(s)")
                    destino?.writeText(reporte.toString(), Charsets.UTF_8)
                    exitApplication()
                }
            }
        }
    }
    kotlin.system.exitProcess(if (fallos == 0) 0 else 1)
}

private suspend fun ejecutar(
    window: java.awt.Window,
    estado: androidx.compose.ui.window.WindowState,
    legacy: Boolean,
) {
    delay(1500)

    val hwnd = Native.getComponentPointer(window)?.let { WinDef.HWND(it) }
    if (hwnd == null) {
        comprobar(false, "La ventana tiene HWND nativo")
        return
    }
    val user32 = User32.INSTANCE

    // --- 1) cuadro blanco: fondo del panel que contiene el vídeo pesado
    val canvas = buscarCanvas(window)
    comprobar(canvas != null, "La superficie de vídeo está montada")
    var ancestro: Component? = canvas?.parent
    var nivel = 1
    while (ancestro != null) {
        val c = ancestro.background
        linea(
            "  ancestro $nivel: ${ancestro.javaClass.name} background=" +
                (c?.let { "#%02x%02x%02x".format(it.red, it.green, it.blue) } ?: "null"),
        )
        ancestro = ancestro.parent
        nivel++
    }
    val fondoPanel = canvas?.parent?.background
    val fondoCanvas = canvas?.background
    val negro = fondoPanel != null && fondoPanel.red == 0 && fondoPanel.green == 0 && fondoPanel.blue == 0
    comprobar(
        fondoCanvas != null && fondoCanvas.red == 0 && fondoCanvas.green == 0 && fondoCanvas.blue == 0,
        "La superficie de vídeo pinta negro desde el primer fotograma (antes: blanco)",
        "canvas=${fondoCanvas?.let { "#%02x%02x%02x".format(it.red, it.green, it.blue) }}",
    )
    comprobar(
        negro,
        "El contenedor del vídeo también es negro (sin gris al redimensionar)",
        "fondo=${fondoPanel?.let { "#%02x%02x%02x".format(it.red, it.green, it.blue) }}",
    )

    val base = estadoDe(hwnd)
    val monitor = monitorDe(hwnd)
    linea("base: style=0x${Integer.toHexString(base.style)} rect=${rectTexto(base.rect)}")
    linea("monitor: ${rectTexto(monitor)}")

    // --- 1b) reproductor real: mpv embebido en la superficie y su ventana hija
    val mpv = arrancarMpv(canvas)
    linea(
        if (mpv != null) {
            "  mpv embebido: ventana hija 0x${java.lang.Long.toHexString(com.sun.jna.Pointer.nativeValue(mpv.pointer))}"
        } else {
            "  mpv no disponible: se omite la comprobación del reproductor"
        },
    )
    fun comprobarMpv(etiqueta: String) {
        val hijo = mpv ?: return
        val r = WinDef.RECT().also { user32.GetWindowRect(hijo, it) }
        val c = WinDef.RECT().also { user32.GetClientRect(hwnd, it) }
        comprobar(
            (r.right - r.left) == (c.right - c.left) && (r.bottom - r.top) == (c.bottom - c.top),
            "$etiqueta: la ventana de mpv sigue el tamaño del vídeo",
            "${r.right - r.left}x${r.bottom - r.top} vs ${c.right - c.left}x${c.bottom - c.top}",
        )
    }

    fun comprobarDentro(ciclo: Int) {
        val dentro = estadoDe(hwnd)
        comprobar(
            rectIgual(dentro.rect, monitor),
            "ciclo $ciclo: la ventana sigue cubriendo el monitor 1,5 s después de entrar",
            rectTexto(dentro.rect),
        )
        comprobar(
            (dentro.style and WS_CAPTION) == 0 && (dentro.style and WS_POPUP) != 0,
            "ciclo $ciclo: sin barra de título (WS_POPUP)",
            "style=0x${Integer.toHexString(dentro.style)}",
        )
        comprobar(DesktopFullscreen.isActiveFor(window), "ciclo $ciclo: estado nativo activo")
        comprobar(
            superficieLlena(window),
            "ciclo $ciclo: el vídeo ocupa toda la ventana (Compose se ha recolocado)",
            superficieTexto(window),
        )
        comprobarMpv("ciclo $ciclo en pantalla completa")
    }

    fun comprobarFuera(
        ciclo: String,
        referencia: EstadoVentana = base,
        placementEsperado: WindowPlacement? = WindowPlacement.Floating,
    ) {
        val fuera = estadoDe(hwnd)
        comprobar(
            fuera.style == referencia.style,
            "$ciclo: estilo original restaurado",
            "0x${Integer.toHexString(fuera.style)} vs 0x${Integer.toHexString(referencia.style)}",
        )
        comprobar(
            cerca(fuera.rect, referencia.rect),
            "$ciclo: tamaño y posición originales restaurados",
            "${rectTexto(fuera.rect)} vs ${rectTexto(referencia.rect)}",
        )
        comprobar(
            (fuera.exStyle and WS_EX_TOPMOST) == 0,
            "$ciclo: ya no queda «siempre encima»",
            "exStyle=0x${Integer.toHexString(fuera.exStyle)}",
        )
        comprobar(
            estado.placement != WindowPlacement.Fullscreen,
            "$ciclo: WindowState no se queda en Fullscreen",
            estado.placement.toString(),
        )
        if (placementEsperado != null) {
            comprobar(
                estado.placement == placementEsperado,
                "$ciclo: WindowState vuelve a $placementEsperado",
                estado.placement.toString(),
            )
        }
        comprobar(window.isShowing, "$ciclo: la ventana sigue visible y usable")
        comprobar(
            superficieLlena(window),
            "$ciclo: el vídeo vuelve a llenar la ventana",
            superficieTexto(window),
        )
        comprobarMpv("$ciclo tras salir")
    }

    // --- 2) entrar y salir varias veces: estilo, tamaño y z-order
    repeat(3) { i ->
        val ciclo = i + 1
        if (legacy) {
            LegacyFullscreen.enter(window)
            estado.placement = WindowPlacement.Fullscreen
        } else {
            DesktopFullscreen.enter(window)
        }
        val justo = estadoDe(hwnd)
        linea("  ciclo $ciclo: justo tras entrar rect=${rectTexto(justo.rect)} awt=${window.bounds}")
        delay(1500)
        comprobarDentro(ciclo)
        if (legacy) {
            LegacyFullscreen.exit()
            estado.placement = WindowPlacement.Floating
        } else {
            DesktopFullscreen.exit(window)
        }
        delay(1500)
        comprobarFuera("ciclo $ciclo")
    }

    // --- 4) cerrar el reproductor en pantalla completa (release) también restaura
    DesktopFullscreen.enter(window)
    delay(800)
    DesktopFullscreen.release(window)
    delay(1200)
    comprobarFuera("release con el vídeo a pantalla completa")

    // --- 5) la ventana estaba maximizada antes de reproducir: debe volver maximizada
    estado.placement = WindowPlacement.Maximized
    delay(1200)
    val estiloMaximizado = estadoDe(hwnd).style
    val rectMaximizado = estadoDe(hwnd).rect
    linea("  maximizada: style=0x${Integer.toHexString(estiloMaximizado)} rect=${rectTexto(rectMaximizado)}")
    if (legacy) {
        LegacyFullscreen.enter(window)
        estado.placement = WindowPlacement.Fullscreen
    } else {
        DesktopFullscreen.enter(window)
    }
    delay(1200)
    if (legacy) {
        LegacyFullscreen.exit()
        estado.placement = WindowPlacement.Floating
    } else {
        DesktopFullscreen.exit(window)
    }
    delay(1500)
    val trasMax = estadoDe(hwnd)
    comprobar(
        cerca(trasMax.rect, rectMaximizado),
        "maximizada antes de reproducir: al salir sigue maximizada (no atrapada a pantalla completa)",
        "${rectTexto(trasMax.rect)} vs ${rectTexto(rectMaximizado)}",
    )
    comprobar(
        estado.placement != WindowPlacement.Fullscreen,
        "maximizada: WindowState no se queda en Fullscreen",
        estado.placement.toString(),
    )
    comprobar(
        (trasMax.style and WS_MAXIMIZE) != 0,
        "maximizada: la ventana está realmente maximizada (usable, con barra de título)",
        "style=0x${Integer.toHexString(trasMax.style)}",
    )
    // Se deja la ventana flotante con la geometría original para la última prueba.
    estado.placement = WindowPlacement.Floating
    window.setBounds(48, 48, 900, 560)
    delay(1000)
    val baseFinal = estadoDe(hwnd)

    // --- 6) cambiar de aplicación no debe dejar la ventana secuestrando el escritorio
    DesktopFullscreen.enter(window)
    delay(500)
    DesktopFullscreen.setTopmost(window, false)
    delay(300)
    comprobar(
        (estadoDe(hwnd).exStyle and WS_EX_TOPMOST) == 0,
        "al perder el foco se suelta «siempre encima» (la barra de tareas queda accesible)",
    )
    DesktopFullscreen.setTopmost(window, true)
    DesktopFullscreen.exit(window)
    delay(800)
    comprobarFuera("salida tras perder/recuperar el foco", baseFinal, placementEsperado = null)
}

// ------------------------------------------------------------------ utilidades

private const val WS_CAPTION = 0x00C00000
private const val WS_POPUP = 0x80000000.toInt()
private const val WS_EX_TOPMOST = 0x00000008
private const val WS_MAXIMIZE = 0x01000000

/**
 * Reproducción fiel del código anterior (v0.2.4), solo para que la sonda demuestre el
 * fallo que se corrigió:
 *
 *  - cambiaba el estilo a `WS_POPUP`,
 *  - intentaba `SetWindowPos` con el pseudo-handle de 32 bits que JNA crea para
 *    `Pointer.createConstant(-1)` → Windows responde `ERROR_INVALID_WINDOW_HANDLE` y
 *    la ventana no se movía,
 *  - confiaba el tamaño real a `WindowState.placement = Fullscreen` (AWT
 *    `setFullScreenWindow`) y, al salir, AWT reponía el estilo que encontró, que ya
 *    era `WS_POPUP`: la ventana quedaba sin bordes y a tamaño del monitor.
 */
private object LegacyFullscreen {
    private var hwnd: WinDef.HWND? = null
    private var estilo = 0

    private val chrome = 0x00C00000 or 0x00040000 or 0x00080000 or
        0x00020000 or 0x00010000 or 0x00800000 or 0x00400000 or 0x01000000

    fun enter(window: java.awt.Window): Boolean {
        val h = Native.getComponentPointer(window)?.let { WinDef.HWND(it) } ?: return false
        val u = User32.INSTANCE
        estilo = u.GetWindowLong(h, -16)
        hwnd = h
        u.SetWindowLong(h, -16, (estilo and chrome.inv()) or WS_POPUP or 0x10000000)
        // El bug: este handle de 32 bits que Windows rechaza.
        u.SetWindowPos(
            h,
            WinDef.HWND(com.sun.jna.Pointer.createConstant(-1)),
            0, 0, 0, 0,
            0x0001 or 0x0002 or 0x0010,
        )
        return true
    }

    fun exit() {
        val h = hwnd ?: return
        hwnd = null
        val u = User32.INSTANCE
        u.SetWindowLong(h, -16, estilo)
        u.SetWindowPos(
            h,
            WinDef.HWND(com.sun.jna.Pointer.createConstant(-2)),
            0, 0, 0, 0,
            0x0001 or 0x0002 or 0x0010,
        )
    }
}

private class EstadoVentana(val style: Int, val exStyle: Int, val rect: WinDef.RECT)

private fun estadoDe(hwnd: WinDef.HWND): EstadoVentana {
    val user32 = User32.INSTANCE
    val rect = WinDef.RECT().also { user32.GetWindowRect(hwnd, it) }
    return EstadoVentana(
        user32.GetWindowLong(hwnd, -16),
        user32.GetWindowLong(hwnd, -20),
        rect,
    )
}

private fun monitorDe(hwnd: WinDef.HWND): WinDef.RECT {
    val user32 = User32.INSTANCE
    val monitor = user32.MonitorFromWindow(hwnd, 2)
        ?: error("sin monitor para el HWND")
    val info = WinUser.MONITORINFO().also { it.cbSize = it.size() }
    check(user32.GetMonitorInfo(monitor, info).booleanValue()) { "GetMonitorInfo falló" }
    return info.rcMonitor
}

private fun rectIgual(a: WinDef.RECT, b: WinDef.RECT): Boolean =
    a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom

/** Tolerancia de 1 px: Windows puede ajustar el marco al restaurar. */
private fun cerca(a: WinDef.RECT, b: WinDef.RECT): Boolean =
    kotlin.math.abs(a.left - b.left) <= 1 && kotlin.math.abs(a.top - b.top) <= 1 &&
        kotlin.math.abs((a.right - a.left) - (b.right - b.left)) <= 1 &&
        kotlin.math.abs((a.bottom - a.top) - (b.bottom - b.top)) <= 1

private fun rectTexto(r: WinDef.RECT): String =
    "${r.left},${r.top} ${r.right - r.left}x${r.bottom - r.top}"

private var procesoMpv: Process? = null

private fun detenerMpv() {
    procesoMpv?.let { p -> runCatching { p.destroy() } }
    procesoMpv = null
}

/**
 * Arranca mpv embebido sobre la superficie, igual que el reproductor. Sin archivo
 * (`--idle`) solo se crea la ventana de vídeo hija, que es lo que se quiere comprobar:
 * que sigue el tamaño del Canvas al entrar y salir de pantalla completa.
 */
private suspend fun arrancarMpv(canvas: Canvas?): WinDef.HWND? {
    if (canvas == null) return null
    val mpv = com.xuperclean.desktop.player.MpvPlayer.locate() ?: return null
    val hwndCanvas = com.xuperclean.desktop.player.MpvPlayer.hwndOf(canvas)
    if (hwndCanvas == 0L) return null
    procesoMpv = runCatching {
        ProcessBuilder(
            mpv,
            "--wid=$hwndCanvas",
            "--idle=yes",
            "--force-window=yes",
            "--no-terminal",
            "--no-border",
            "--no-osc",
            "--vo=gpu-next",
            "--gpu-context=d3d11",
        ).redirectErrorStream(true).start()
    }.getOrNull() ?: return null
    repeat(20) {
        primerHijo(WinDef.HWND(com.sun.jna.Pointer.createConstant(hwndCanvas)))?.let { return it }
        delay(250)
    }
    return null
}

/** Primera ventana hija con tamaño (la de vídeo que crea mpv dentro del Canvas). */
private fun primerHijo(parent: WinDef.HWND): WinDef.HWND? {
    val u = User32.INSTANCE
    var h = u.GetWindow(parent, WinDef.DWORD(5)) // GW_CHILD
    while (h != null) {
        val r = WinDef.RECT().also { u.GetWindowRect(h, it) }
        if (r.right - r.left > 0 && r.bottom - r.top > 0) return h
        h = u.GetWindow(h, WinDef.DWORD(2)) // GW_HWNDNEXT
    }
    return null
}

private fun buscarCanvas(componente: Component): Canvas? {
    if (componente is Canvas) return componente
    if (componente is Container) {
        for (hijo in componente.components) buscarCanvas(hijo)?.let { return it }
    }
    return null
}

/**
 * El Canvas pesado debe medir exactamente el área cliente de la ventana: si Compose
 * conservara los márgenes de la barra de título después de cambiar el estilo nativo,
 * el vídeo quedaría desplazado o recortado (la «interfaz corrupta» al entrar en
 * pantalla completa). En pantalla completa los márgenes son 0.
 */
private fun superficieLlena(window: java.awt.Window): Boolean {
    val canvas = buscarCanvas(window) ?: return false
    val i = window.insets
    return canvas.width == window.width - i.left - i.right &&
        canvas.height == window.height - i.top - i.bottom
}

private fun superficieTexto(window: java.awt.Window): String {
    val canvas = buscarCanvas(window) ?: return "sin superficie"
    val i = window.insets
    return "vídeo=${canvas.width}x${canvas.height} " +
        "cliente=${window.width - i.left - i.right}x${window.height - i.top - i.bottom} " +
        "márgenes=${i.top}/${i.bottom}/${i.left}/${i.right}"
}
