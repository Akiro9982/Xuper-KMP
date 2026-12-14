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
    linea(
        "  ventana activa=${window.isActive} " +
            "foco=${java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner != null}",
    )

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
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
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

    // --- 7) tamaño real de la app (1240x720) y la barra de tareas
    val areaTrabajo = areaDeTrabajo(hwnd)
    linea("  área de trabajo: ${rectTexto(areaTrabajo)}")
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(1000)
    val baseApp = estadoDe(hwnd)
    val clienteApp = clienteEnPantalla(hwnd)
    linea("  app 1240x720: rect=${rectTexto(baseApp.rect)} cliente=${rectTexto(clienteApp)}")
    DesktopFullscreen.enter(window)
    delay(1500)
    DesktopFullscreen.exit(window)
    delay(1500)
    val trasApp = estadoDe(hwnd)
    comprobar(
        cerca(trasApp.rect, baseApp.rect),
        "1240x720: al salir recupera exactamente su tamaño",
        "${rectTexto(trasApp.rect)} vs ${rectTexto(baseApp.rect)}",
    )
    comprobar(
        cerca(clienteEnPantalla(hwnd), clienteApp),
        "1240x720: el área visible vuelve a ser la misma",
        "${rectTexto(clienteEnPantalla(hwnd))} vs ${rectTexto(clienteApp)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "1240x720: la ventana no se expande por debajo de la barra de tareas",
        "${rectTexto(trasApp.rect)} vs área ${rectTexto(areaTrabajo)}",
    )
    comprobar(
        (trasApp.style and WS_MAXIMIZE) == 0,
        "1240x720: sigue sin maximizar",
        "style=0x${Integer.toHexString(trasApp.style)}",
    )

    // --- 8) maximizar con el botón de AWT y entrar/salir de pantalla completa
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1200)
    val rectMaxAwt = estadoDe(hwnd).rect
    linea("  maximizada con AWT: rect=${rectTexto(rectMaxAwt)} zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} placement=${estado.placement}")
    DesktopFullscreen.enter(window)
    delay(1200)
    DesktopFullscreen.exit(window)
    delay(1500)
    val trasMaxAwt = estadoDe(hwnd)
    linea("  tras salir: rect=${rectTexto(trasMaxAwt.rect)} zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} cliente=${rectTexto(clienteEnPantalla(hwnd))} placement=${estado.placement} style=0x${Integer.toHexString(trasMaxAwt.style)}")
    comprobar(
        (trasMaxAwt.style and WS_MAXIMIZE) != 0,
        "maximizada con AWT: al salir sigue maximizada de verdad",
        "style=0x${Integer.toHexString(trasMaxAwt.style)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "maximizada con AWT: no se expande por debajo de la barra de tareas",
        "${rectTexto(trasMaxAwt.rect)} vs área ${rectTexto(areaTrabajo)}",
    )
    // Al restaurar (doble clic en la barra de título) debe quedar dentro del área.
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    delay(1200)
    val restaurada = estadoDe(hwnd)
    linea("  restaurada: rect=${rectTexto(restaurada.rect)} placement=${estado.placement}")
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "maximizada con AWT: al restaurar queda dentro del área de trabajo",
        "${rectTexto(restaurada.rect)} vs área ${rectTexto(areaTrabajo)}",
    )
    comprobar(
        (restaurada.style and WS_MAXIMIZE) == 0,
        "maximizada con AWT: al restaurar ya no está maximizada",
        "style=0x${Integer.toHexString(restaurada.style)}",
    )

    // --- 10) salida desde un hilo que no es el de la interfaz (fin de vídeo)
    // `player.onEnd` llega desde el hilo de mpv y llama a cerrar() -> exit().
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1200)
    val rectMaxHilo = estadoDe(hwnd).rect
    DesktopFullscreen.enter(window)
    delay(1200)
    val hilo = Thread { DesktopFullscreen.exit(window) }
    hilo.start()
    hilo.join()
    delay(1500)
    val trasHilo = estadoDe(hwnd)
    linea("  salida desde otro hilo: rect=${rectTexto(trasHilo.rect)} zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} cliente=${rectTexto(clienteEnPantalla(hwnd))} placement=${estado.placement}")
    comprobar(
        user32Extra.IsZoomed(hwnd).booleanValue() == ((rectMaxHilo.bottom - rectMaxHilo.top) > 0),
        "salida desde otro hilo: la ventana maximizada sigue maximizada",
        "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} rect=${rectTexto(trasHilo.rect)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "salida desde otro hilo: no se expande por debajo de la barra de tareas",
        "${rectTexto(trasHilo.rect)} vs área ${rectTexto(areaTrabajo)}",
    )
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(1000)

    // --- 11) entrar en pantalla completa desde otro hilo (cambio de fuente)
    val baseHilo2 = estadoDe(hwnd)
    val hilo2 = Thread { DesktopFullscreen.enter(window); DesktopFullscreen.exit(window) }
    hilo2.start()
    hilo2.join()
    delay(1500)
    comprobar(
        cerca(estadoDe(hwnd).rect, baseHilo2.rect),
        "entrar/salir desde otro hilo: la ventana vuelve a su tamaño",
        "${rectTexto(estadoDe(hwnd).rect)} vs ${rectTexto(baseHilo2.rect)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "entrar/salir desde otro hilo: dentro del área de trabajo",
        "${rectTexto(estadoDe(hwnd).rect)} vs área ${rectTexto(areaTrabajo)}",
    )
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(1000)
    val baseRapida = estadoDe(hwnd)
    val clienteRapida = clienteEnPantalla(hwnd)
    repeat(5) {
        DesktopFullscreen.enter(window)
        DesktopFullscreen.exit(window)
    }
    delay(1500)
    val trasRapida = estadoDe(hwnd)
    comprobar(
        cerca(trasRapida.rect, baseRapida.rect),
        "alternancia rápida: la ventana vuelve a su tamaño",
        "${rectTexto(trasRapida.rect)} vs ${rectTexto(baseRapida.rect)}",
    )
    comprobar(
        cerca(clienteEnPantalla(hwnd), clienteRapida),
        "alternancia rápida: el área visible vuelve a ser la misma",
        "${rectTexto(clienteEnPantalla(hwnd))} vs ${rectTexto(clienteRapida)}",
    )

    // --- 12) si algo reaplica el tamaño de pantalla completa tras salir (lo que
    // produce la ventana «expandida por debajo de la barra de tareas»), la revisión
    // diferida debe devolver la ventana a su sitio sin tocar nada más.
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(1000)
    val antesSabotaje = estadoDe(hwnd).rect
    DesktopFullscreen.enter(window)
    delay(800)
    DesktopFullscreen.exit(window)
    delay(80)
    // Simulación del fallo: alguien (AWT, Compose o Windows) reaplica el rectángulo
    // del monitor justo después de restaurar.
    window.setSize(1366, 768)
    val justoTrasSabotaje = estadoDe(hwnd).rect
    linea("  sabotaje: rect justo después=${rectTexto(justoTrasSabotaje)}")
    delay(1200)
    val trasSabotaje = estadoDe(hwnd)
    linea("  sabotaje: rect corregido=${rectTexto(trasSabotaje.rect)}")
    comprobar(
        cerca(trasSabotaje.rect, antesSabotaje),
        "una reaplicación tardía del tamaño se corrige sola",
        "${rectTexto(trasSabotaje.rect)} vs ${rectTexto(antesSabotaje)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "tras la corrección la ventana no queda bajo la barra de tareas",
        "${rectTexto(clienteEnPantalla(hwnd))} vs área ${rectTexto(areaTrabajo)}",
    )

    // --- 13) reproducción del caso maximizado: el estilo dice «maximizada» pero la
    // ventana sigue con el rectángulo de pantalla completa (AWT puede dejar el estado
    // maximizado mientras estamos a pantalla completa). Al salir debe quedar en el
    // rectángulo maximizado real, no al tamaño del monitor.
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(800)
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1200)
    val rectMaxHibrido = estadoDe(hwnd).rect
    DesktopFullscreen.enter(window)
    delay(900)
    // Híbrido: WS_MAXIMIZE puesto con el rectángulo de pantalla completa todavía.
    User32.INSTANCE.SetWindowLong(
        hwnd,
        -16,
        User32.INSTANCE.GetWindowLong(hwnd, -16) or WS_MAXIMIZE,
    )
    DesktopFullscreen.exit(window)
    delay(1500)
    val trasHibrido = estadoDe(hwnd)
    linea(
        "  híbrido maximizado: rect=${rectTexto(trasHibrido.rect)} " +
            "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} " +
            "esperado=${rectTexto(rectMaxHibrido)}",
    )
    comprobar(
        cerca(trasHibrido.rect, rectMaxHibrido),
        "maximizada híbrida: al salir recupera el rectángulo maximizado real",
        "${rectTexto(trasHibrido.rect)} vs ${rectTexto(rectMaxHibrido)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "maximizada híbrida: sin contenido bajo la barra de tareas",
        rectTexto(clienteEnPantalla(hwnd)),
    )
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    delay(800)

    // --- 14) maximizada: si después de salir alguien la des-maximiza (Compose puede
    // aplicar Floating), debe volver a su rectángulo **normal**, no al de pantalla
    // completa que Windows pudo memorizar al moverla estando maximizada.
    window.setBounds(63, 0, 1240, 720)
    delay(1000)
    val normalOriginal = estadoDe(hwnd).rect
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1200)
    DesktopFullscreen.enter(window)
    delay(900)
    DesktopFullscreen.exit(window)
    delay(1200)
    // Lo que haría Compose/AWT al des-maximizar la ventana.
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    delay(1500)
    val trasDesmaximizar = estadoDe(hwnd)
    linea(
        "  des-maximizar tras pantalla completa: rect=${rectTexto(trasDesmaximizar.rect)} " +
            "normal original=${rectTexto(normalOriginal)}",
    )
    comprobar(
        cerca(trasDesmaximizar.rect, normalOriginal),
        "maximizada y luego des-maximizada: vuelve a su rectángulo normal",
        "${rectTexto(trasDesmaximizar.rect)} vs ${rectTexto(normalOriginal)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "maximizada y luego des-maximizada: sin contenido bajo la barra de tareas",
        rectTexto(clienteEnPantalla(hwnd)),
    )

    // --- 15) maximizada: el síntoma reportado. Al salir, AWT des-maximiza la ventana
    // y la deja con el tamaño del monitor; la vigilancia debe devolverla a maximizada
    // (es lo que se arreglaba a mano pulsando maximizar).
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(800)
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1200)
    val rectMax15 = estadoDe(hwnd).rect
    DesktopFullscreen.enter(window)
    delay(900)
    DesktopFullscreen.exit(window)
    delay(900) // más allá de las primeras revisiones: el fallo llega tarde
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setSize(1366, 768)
    val rota = estadoDe(hwnd)
    linea(
        "  maximizada + des-maximizada tardía: rect=${rectTexto(rota.rect)} " +
            "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()}",
    )
    delay(2500)
    val reparada = estadoDe(hwnd)
    linea(
        "  reparada: rect=${rectTexto(reparada.rect)} " +
            "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} " +
            "esperado=${rectTexto(rectMax15)}",
    )
    comprobar(
        user32Extra.IsZoomed(hwnd).booleanValue() && cerca(reparada.rect, rectMax15),
        "maximizada + des-maximizada tardía: la vigilancia la devuelve a maximizada",
        "${rectTexto(reparada.rect)} vs ${rectTexto(rectMax15)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "maximizada + des-maximizada tardía: sin contenido bajo la barra de tareas",
        rectTexto(clienteEnPantalla(hwnd)),
    )
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    delay(800)

    // --- 16) el patrón de la captura: ventana «flotante» con el rectángulo maximizado
    // y el bit WS_MAXIMIZE puesto (IsZoomed miente). El cliente queda 8 px bajo la
    // barra de tareas y solo se arreglaba pulsando maximizar.
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    window.setBounds(63, 0, 1240, 720)
    delay(800)
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.MAXIMIZED_BOTH
    delay(1200)
    val rectMax16 = estadoDe(hwnd).rect
    DesktopFullscreen.enter(window)
    delay(800)
    DesktopFullscreen.exit(window)
    delay(600) // tras la restauración inicial, antes de las revisiones tardías
    // Híbrido: rectángulo maximizado sin zoom real, pero con el bit WS_MAXIMIZE.
    User32.INSTANCE.ShowWindow(hwnd, 9) // SW_RESTORE: des-maximiza de verdad
    delay(300)
    linea(
        "  tras SW_RESTORE: rect=${rectTexto(estadoDe(hwnd).rect)} " +
            "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} " +
            "cliente=${rectTexto(clienteEnPantalla(hwnd))}",
    )
    User32.INSTANCE.SetWindowPos(
        hwnd,
        WinDef.HWND(com.sun.jna.Pointer.createConstant(-2L)),
        rectMax16.left,
        rectMax16.top,
        rectMax16.right - rectMax16.left,
        rectMax16.bottom - rectMax16.top,
        0x0020 or 0x0040,
    )
    linea(
        "  tras mover al rect maximizado: rect=${rectTexto(estadoDe(hwnd).rect)} " +
            "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} " +
            "cliente=${rectTexto(clienteEnPantalla(hwnd))}",
    )
    User32.INSTANCE.SetWindowLong(
        hwnd,
        -16,
        User32.INSTANCE.GetWindowLong(hwnd, -16) or WS_MAXIMIZE,
    )
    val hibrido = estadoDe(hwnd)
    linea(
        "  híbrido en rect maximizado: rect=${rectTexto(hibrido.rect)} " +
            "zoomed=${user32Extra.IsZoomed(hwnd).booleanValue()} " +
            "showCmd=${showCmdDe(hwnd)} cliente=${rectTexto(clienteEnPantalla(hwnd))}",
    )
    delay(2500)
    val reparado16 = estadoDe(hwnd)
    linea(
        "  reparado: rect=${rectTexto(reparado16.rect)} showCmd=${showCmdDe(hwnd)} " +
            "cliente=${rectTexto(clienteEnPantalla(hwnd))}",
    )
    comprobar(
        showCmdDe(hwnd) == 3,
        "híbrido en rect maximizado: queda maximizada de verdad (showCmd=SW_SHOWMAXIMIZED)",
        "showCmd=${showCmdDe(hwnd)}",
    )
    comprobar(
        dentroDelArea(hwnd, areaTrabajo),
        "híbrido en rect maximizado: el cliente vuelve a estar dentro del área",
        "${rectTexto(clienteEnPantalla(hwnd))} vs área ${rectTexto(areaTrabajo)}",
    )
    (window as? java.awt.Frame)?.extendedState = java.awt.Frame.NORMAL
    delay(800)
}

// ------------------------------------------------------------------ utilidades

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
