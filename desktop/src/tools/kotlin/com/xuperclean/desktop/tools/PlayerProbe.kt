package com.xuperclean.desktop.tools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.player.DesktopFullscreen
import com.xuperclean.desktop.ui.player.PlayerPayload
import com.xuperclean.desktop.ui.player.PlayerScreen
import kotlinx.coroutines.delay
import java.awt.event.KeyEvent
import java.io.File
import java.awt.KeyboardFocusManager
import kotlin.system.exitProcess

/**
 * Prueba de punta a punta del reproductor real en un escritorio oculto.
 *
 * Monta el `PlayerScreen` de verdad con un canal del portal, reproduce y pulsa F11
 * por el mismo camino que el usuario (el `KeyEventDispatcher` del reproductor) para
 * comprobar que al entrar y salir de pantalla completa la ventana recupera su
 * geometría y **no se expande por debajo de la barra de tareas**.
 *
 * Requiere red (resuelve un canal real). Se lanza con
 * `gradlew :desktop:playerProbe` sobre un escritorio de Windows oculto.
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
    val destino = args.firstOrNull { it.startsWith("--report=") }
        ?.substringAfter('=')?.takeIf { it.isNotBlank() }?.let(::File)

    linea("== Sonda del reproductor real (escritorio oculto) ==")

    val canal = kotlinx.coroutines.runBlocking {
        runCatching { XuperRepository.liveChannels().firstOrNull() }.getOrNull()
    }
    if (canal == null) {
        linea("FALLO no se pudo obtener un canal del portal")
        destino?.writeText(reporte.toString(), Charsets.UTF_8)
        exitProcess(2)
    }
    linea("canal: ${canal.alias ?: canal.name}")

    application {
        val estado = rememberWindowState(
            size = DpSize(1240.dp, 720.dp),
            position = androidx.compose.ui.window.WindowPosition.Aligned(
                androidx.compose.ui.Alignment.Center,
            ),
        )
        var abierto by remember { mutableStateOf(false) }
        Window(
            onCloseRequest = { exitApplication() },
            state = estado,
            title = "Xuper player probe",
        ) {
            if (abierto) {
                PlayerScreen(
                    payload = PlayerPayload.Live(canal),
                    window = window,
                    windowState = estado,
                    onClose = { abierto = false },
                    onCambiarEpisodio = {},
                )
            } else {
                Box(Modifier.fillMaxSize())
            }
            LaunchedEffect(Unit) {
                try {
                    ejecutar(window, estado, abrir = { abierto = true }, cerrar = { abierto = false })
                } catch (e: Throwable) {
                    fallos++
                    linea("FALLO excepción: ${e::class.simpleName}: ${e.message}")
                } finally {
                    linea(if (fallos == 0) "RESULTADO: OK" else "RESULTADO: $fallos fallo(s)")
                    destino?.writeText(reporte.toString(), Charsets.UTF_8)
                    exitApplication()
                }
            }
        }
    }
    exitProcess(if (fallos == 0) 0 else 1)
}

private suspend fun ejecutar(
    window: java.awt.Window,
    estado: androidx.compose.ui.window.WindowState,
    abrir: () -> Unit,
    cerrar: () -> Unit,
) {
    val hwnd = Native.getComponentPointer(window)?.let { WinDef.HWND(it) }
    if (hwnd == null) {
        comprobar(false, "La ventana tiene HWND nativo")
        return
    }
    val area = areaDeTrabajo(hwnd)
    linea("área de trabajo: ${rectTexto(area)}")
    linea("monitores: ${java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.size}")

    /** Tamaño del Canvas del vídeo y del área cliente, para detectar maquetación obsoleta. */
    fun superficieTexto(etiqueta: String) {
        val canvas = canvasDelVideo(window)
        val cliente = clienteEnPantalla(hwnd)
        DesktopFullscreen.traza(
            "SUPERFICIE $etiqueta canvas=${canvas?.let { "${it.width}x${it.height}@${it.x},${it.y}" } ?: "sin canvas"} " +
                "cliente=${rectTexto(cliente)} awt=${window.width}x${window.height} " +
                "insets=${window.insets.top}/${window.insets.bottom}",
        )
    }

    /** Verifica que tras el ciclo la ventana quedó maximizada y coherente en las tres capas. */
    fun comprobarMaximizadaTrasSalir(
        etiqueta: String,
        referencia: WinDef.RECT,
        cliente: WinDef.RECT,
    ) {
        val actual = estadoDe(hwnd)
        linea(
            "  $etiqueta: rect=${rectTexto(actual.rect)} zoomed=${zoomed(hwnd)} " +
                "style=0x${Integer.toHexString(actual.style)} " +
                "extendedState=0x${Integer.toHexString(extendido(window))} " +
                "placement=${estado.placement}",
        )
        superficieTexto(etiqueta)
        comprobar(
            zoomed(hwnd) && (actual.style and WS_MAXIMIZE) != 0,
            "$etiqueta: nativa maximizada (IsZoomed + WS_MAXIMIZE)",
            "zoomed=${zoomed(hwnd)} style=0x${Integer.toHexString(actual.style)}",
        )
        comprobar(
            cerca(actual.rect, referencia),
            "$etiqueta: rectángulo maximizado",
            "${rectTexto(actual.rect)} vs ${rectTexto(referencia)}",
        )
        comprobar(
            extendido(window) and MAXIMIZED_BOTH == MAXIMIZED_BOTH,
            "$etiqueta: AWT extendedState = MAXIMIZED_BOTH",
            "0x${Integer.toHexString(extendido(window))}",
        )
        comprobar(
            estado.placement == androidx.compose.ui.window.WindowPlacement.Maximized,
            "$etiqueta: Compose placement = Maximized",
            estado.placement.toString(),
        )
        comprobar(
            cerca(clienteEnPantalla(hwnd), cliente),
            "$etiqueta: cliente igual al de antes",
            "${rectTexto(clienteEnPantalla(hwnd))} vs ${rectTexto(cliente)}",
        )
        comprobar(
            dentroDelArea(hwnd, area),
            "$etiqueta: cliente dentro del área de trabajo",
            "${rectTexto(clienteEnPantalla(hwnd))} vs área ${rectTexto(area)}",
        )
        val ins = window.insets
        comprobar(
            window.width - ins.left - ins.right == cliente.right - cliente.left &&
                window.height - ins.top - ins.bottom == cliente.bottom - cliente.top,
            "$etiqueta: AWT (bounds - insets) coincide con el área cliente",
            "awt=${window.width}x${window.height} insets=$ins cliente=${rectTexto(cliente)}",
        )
    }

    // --- Fase 1: flujo real del usuario. La ventana se maximiza ANTES de abrir el
    // reproductor; el reproductor se compone ya con la ventana maximizada.
    delay(1200)
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1500)
    val maxAntesAbrir = estadoDe(hwnd)
    val clienteMaxAntes = clienteEnPantalla(hwnd)
    linea(
        "maximizada antes de abrir: rect=${rectTexto(maxAntesAbrir.rect)} " +
            "cliente=${rectTexto(clienteMaxAntes)} zoomed=${zoomed(hwnd)} " +
            "extendedState=0x${Integer.toHexString(extendido(window))} " +
            "placement=${estado.placement}",
    )
    comprobar(
        zoomed(hwnd) && (maxAntesAbrir.style and WS_MAXIMIZE) != 0,
        "maximizada antes de abrir: nativa maximizada",
        "style=0x${Integer.toHexString(maxAntesAbrir.style)}",
    )
    comprobar(
        extendido(window) and MAXIMIZED_BOTH == MAXIMIZED_BOTH,
        "maximizada antes de abrir: AWT con MAXIMIZED_BOTH",
        "extendedState=0x${Integer.toHexString(extendido(window))}",
    )
    comprobar(
        estado.placement == androidx.compose.ui.window.WindowPlacement.Maximized,
        "maximizada antes de abrir: Compose ve Maximized",
        estado.placement.toString(),
    )
    comprobar(
        dentroDelArea(hwnd, area),
        "maximizada antes de abrir: dentro del área de trabajo",
        rectTexto(clienteMaxAntes),
    )

    // El reproductor se abre con la ventana ya maximizada (como hace el usuario).
    abrir()
    delay(10000)

    val baseMax = estadoDe(hwnd)
    val clienteBaseMax = clienteEnPantalla(hwnd)
    linea(
        "reproductor con ventana maximizada: rect=${rectTexto(baseMax.rect)} " +
            "cliente=${rectTexto(clienteBaseMax)} zoomed=${zoomed(hwnd)} " +
            "extendedState=0x${Integer.toHexString(extendido(window))} placement=${estado.placement}",
    )
    comprobar(
        zoomed(hwnd) && (baseMax.style and WS_MAXIMIZE) != 0,
        "reproductor abierto: la ventana sigue maximizada",
        "style=0x${Integer.toHexString(baseMax.style)}",
    )
    comprobar(
        extendido(window) and MAXIMIZED_BOTH == MAXIMIZED_BOTH,
        "reproductor abierto: AWT sigue en MAXIMIZED_BOTH",
        "extendedState=0x${Integer.toHexString(extendido(window))}",
    )
    comprobar(
        estado.placement == androidx.compose.ui.window.WindowPlacement.Maximized,
        "reproductor abierto: Compose sigue viendo Maximized",
        estado.placement.toString(),
    )
    comprobar(
        dentroDelArea(hwnd, area),
        "reproductor abierto: dentro del área de trabajo",
        rectTexto(clienteBaseMax),
    )
    superficieTexto("antes de entrar en pantalla completa")

    // --- el caso reportado: maximizada, entrar y salir de pantalla completa
    f11(window)
    delay(2000)
    comprobar(
        cerca(estadoDe(hwnd).rect, monitorDe(hwnd)),
        "maximizada: F11 ocupa el monitor entero",
        rectTexto(estadoDe(hwnd).rect),
    )
    f11(window)
    delay(2000)
    comprobarMaximizadaTrasSalir("maximizada antes de abrir: F11 fuera", baseMax.rect, clienteBaseMax)

    f11(window)
    delay(150)
    f11(window)
    delay(2500)
    comprobarMaximizadaTrasSalir("maximizada antes de abrir: F11 rápido", baseMax.rect, clienteBaseMax)

    f11(window)
    f11(window)
    delay(2500)
    comprobarMaximizadaTrasSalir("maximizada antes de abrir: F11 doble", baseMax.rect, clienteBaseMax)

    // --- Fase 2: ventana flotante (no maximizada)
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(1500)
    val base = estadoDe(hwnd)
    val clienteBase = clienteEnPantalla(hwnd)
    linea(
        "reproductor flotante: rect=${rectTexto(base.rect)} cliente=${rectTexto(clienteBase)} " +
            "placement=${estado.placement}",
    )
    comprobar(
        dentroDelArea(hwnd, area),
        "reproductor flotante: dentro del área de trabajo",
        rectTexto(clienteBase),
    )

    fun comprobarRestaurada(etiqueta: String, referencia: WinDef.RECT, cliente: WinDef.RECT) {
        val actual = estadoDe(hwnd)
        linea(
            "  $etiqueta: estado.size=${estado.size} ventana=${window.width}x${window.height} " +
                "estado.placement=${estado.placement}",
        )
        comprobar(
            kotlin.math.abs(estado.size.width.value - window.width) <= 1f &&
                kotlin.math.abs(estado.size.height.value - window.height) <= 1f,
            "$etiqueta: WindowState.size coincide con la ventana (sin tamaño obsoleto)",
            "estado=${estado.size} ventana=${window.width}x${window.height}",
        )
        comprobar(
            cerca(actual.rect, referencia),
            "$etiqueta: la ventana recupera su tamaño y posición",
            "${rectTexto(actual.rect)} vs ${rectTexto(referencia)}",
        )
        comprobar(
            cerca(clienteEnPantalla(hwnd), cliente),
            "$etiqueta: el área visible vuelve a ser la misma",
            "${rectTexto(clienteEnPantalla(hwnd))} vs ${rectTexto(cliente)}",
        )
        comprobar(
            dentroDelArea(hwnd, area),
            "$etiqueta: no se expande por debajo de la barra de tareas",
            "${rectTexto(clienteEnPantalla(hwnd))} vs área ${rectTexto(area)}",
        )
    }

    // --- ciclo normal: F11 dentro, F11 fuera
    f11(window)
    delay(2000)
    comprobar(
        cerca(estadoDe(hwnd).rect, monitorDe(hwnd)),
        "F11: el reproductor ocupa el monitor entero",
        rectTexto(estadoDe(hwnd).rect),
    )
    f11(window)
    delay(2000)
    comprobarRestaurada("F11 fuera", base.rect, clienteBase)

    // --- pulsaciones rápidas: entrar y salir casi sin tiempo (el «a veces»)
    f11(window)
    delay(150)
    f11(window)
    delay(2500)
    comprobarRestaurada("F11 rápido", base.rect, clienteBase)

    // --- dos F11 seguidos en el mismo turno del bucle de eventos
    f11(window)
    f11(window)
    delay(2500)
    comprobarRestaurada("F11 doble", base.rect, clienteBase)

    // --- ventana maximizada (botón maximizar) y ciclo completo
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1500)
    val maxRect = estadoDe(hwnd).rect
    val maxCliente = clienteEnPantalla(hwnd)
    linea("maximizada: rect=${rectTexto(maxRect)} cliente=${rectTexto(maxCliente)}")
    f11(window)
    delay(1800)
    f11(window)
    delay(600)
    linea(
        "  maximizada tras salir: placement=${estado.placement} " +
            "rect=${rectTexto(estadoDe(hwnd).rect)}",
    )
    comprobar(
        (estadoDe(hwnd).style and WS_MAXIMIZE) != 0,
        "maximizada: sigue maximizada tras el ciclo",
        "style=0x${Integer.toHexString(estadoDe(hwnd).style)}",
    )
    comprobar(
        estado.placement == androidx.compose.ui.window.WindowPlacement.Maximized,
        "maximizada: Compose ve el estado real (Maximized, no Floating)",
        estado.placement.toString(),
    )
    comprobar(
        dentroDelArea(hwnd, area),
        "maximizada: no se expande por debajo de la barra de tareas",
        rectTexto(clienteEnPantalla(hwnd)),
    )

    // --- el síntoma reportado: tras salir, la ventana se des-maximiza y queda con el
    // tamaño del monitor. La vigilancia del reproductor debe devolverla a maximizada.
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setSize(1366, 768)
    delay(2500)
    val reparadaMax = estadoDe(hwnd)
    linea(
        "  maximizada reparada: rect=${rectTexto(reparadaMax.rect)} " +
            "style=0x${Integer.toHexString(reparadaMax.style)}",
    )
    comprobar(
        (reparadaMax.style and WS_MAXIMIZE) != 0 && dentroDelArea(hwnd, area),
        "maximizada: una des-maximización al tamaño del monitor se corrige sola",
        "${rectTexto(reparadaMax.rect)} / ${rectTexto(clienteEnPantalla(hwnd))}",
    )
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    delay(1500)

    // --- cerrar el reproductor estando en pantalla completa (botón volver / fin)
    window.setBounds(63, 0, 1240, 720)
    delay(1000)
    val antesCierre = estadoDe(hwnd)
    val clienteCierre = clienteEnPantalla(hwnd)
    f11(window)
    delay(2000)
    cerrar()
    delay(2000)
    comprobarRestaurada("cerrar en pantalla completa", antesCierre.rect, clienteCierre)

    // --- segundo ciclo tras haber cerrado (el estado no debe quedar pegado)
    f11(window)
    delay(1500)
    f11(window)
    delay(2000)
    comprobarRestaurada("segundo ciclo", antesCierre.rect, clienteCierre)

    // --- maximizada + cerrar el reproductor en pantalla completa (Esc / volver)
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1500)
    val maxCierre = estadoDe(hwnd).rect
    val maxCierreCliente = clienteEnPantalla(hwnd)
    linea("maximizada para cerrar: rect=${rectTexto(maxCierre)} cliente=${rectTexto(maxCierreCliente)}")
    f11(window)
    delay(1800)
    cerrar()
    delay(2000)
    comprobarRestaurada("maximizada: cerrar en pantalla completa", maxCierre, maxCierreCliente)
    comprobar(
        (estadoDe(hwnd).style and WS_MAXIMIZE) != 0,
        "maximizada: sigue maximizada tras cerrar en pantalla completa",
        "style=0x${Integer.toHexString(estadoDe(hwnd).style)}",
    )

    // --- maximizada: reabrir el reproductor y repetir el ciclo
    abrir()
    delay(6000)
    f11(window)
    delay(1800)
    f11(window)
    delay(2000)
    comprobarRestaurada("maximizada: reabrir y salir", maxCierre, maxCierreCliente)

    // --- maximizada: salir de pantalla completa y después cerrar el reproductor
    f11(window)
    delay(1500)
    f11(window)
    delay(1500)
    cerrar()
    delay(1800)
    comprobarRestaurada("maximizada: salir y cerrar", maxCierre, maxCierreCliente)
}

// ------------------------------------------------------------------ utilidades

private const val MAXIMIZED_BOTH = 6

/** Canvas del vídeo dentro de la ventana (superficie pesada de Compose). */
private fun canvasDelVideo(componente: java.awt.Component): java.awt.Canvas? {
    if (componente is java.awt.Canvas) return componente
    if (componente is java.awt.Container) {
        for (hijo in componente.components) canvasDelVideo(hijo)?.let { return it }
    }
    return null
}

private fun zoomed(hwnd: WinDef.HWND): Boolean =
    user32Extra.IsZoomed(hwnd).booleanValue()

private fun extendido(window: java.awt.Window): Int =
    (window as? java.awt.Frame)?.extendedState ?: 0

/** Pulsa F11 por el mismo camino que el usuario (KeyEventDispatcher del reproductor). */
private fun f11(window: java.awt.Window) {
    val evento = KeyEvent(
        window,
        KeyEvent.KEY_RELEASED,
        System.currentTimeMillis(),
        0,
        KeyEvent.VK_F11,
        KeyEvent.CHAR_UNDEFINED,
    )
    KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(evento)
}
