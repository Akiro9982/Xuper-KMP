package com.xuperclean.desktop.tools

import com.sun.jna.Native
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser

/**
 * Utilidades Win32 compartidas por las sondas de interfaz.
 *
 * Todas miden la ventana real: rectángulo exterior, **área cliente en coordenadas de
 * pantalla** (lo que ve el usuario), área de trabajo (escritorio menos barra de
 * tareas) y estado de maximizado.
 */
internal const val WS_CAPTION = 0x00C00000
internal const val WS_POPUP = 0x80000000.toInt()
internal const val WS_EX_TOPMOST = 0x00000008
internal const val WS_MAXIMIZE = 0x01000000

/** `ClientToScreen` e `IsZoomed`, que no vienen en la interfaz `User32` de JNA. */
internal interface User32Extra : com.sun.jna.Library {
    fun ClientToScreen(hwnd: WinDef.HWND, punto: WinDef.POINT): WinDef.BOOL
    fun IsZoomed(hwnd: WinDef.HWND): WinDef.BOOL
}

internal val user32Extra: User32Extra by lazy {
    Native.load("user32", User32Extra::class.java, com.sun.jna.win32.W32APIOptions.DEFAULT_OPTIONS)
}

internal class EstadoVentana(val style: Int, val exStyle: Int, val rect: WinDef.RECT)

internal fun estadoDe(hwnd: WinDef.HWND): EstadoVentana {
    val user32 = User32.INSTANCE
    val rect = WinDef.RECT().also { user32.GetWindowRect(hwnd, it) }
    return EstadoVentana(
        user32.GetWindowLong(hwnd, -16),
        user32.GetWindowLong(hwnd, -20),
        rect,
    )
}

internal fun monitorDe(hwnd: WinDef.HWND): WinDef.RECT = infoDe(hwnd).rcMonitor

/** Área de trabajo del monitor: el escritorio menos la barra de tareas. */
internal fun areaDeTrabajo(hwnd: WinDef.HWND): WinDef.RECT = infoDe(hwnd).rcWork

internal fun infoDe(hwnd: WinDef.HWND): WinUser.MONITORINFO {
    val user32 = User32.INSTANCE
    val monitor = user32.MonitorFromWindow(hwnd, 2) ?: error("sin monitor para el HWND")
    val info = WinUser.MONITORINFO().also { it.cbSize = it.size() }
    check(user32.GetMonitorInfo(monitor, info).booleanValue()) { "GetMonitorInfo falló" }
    return info
}

/**
 * Rectángulo visible (área cliente) en coordenadas de pantalla.
 *
 * Es lo que de verdad ve el usuario: en una ventana maximizada coincide con el área
 * de trabajo; si la ventana se expande bajo la barra de tareas, el borde inferior del
 * cliente queda por debajo.
 */
internal fun clienteEnPantalla(hwnd: WinDef.HWND): WinDef.RECT {
    val user32 = User32.INSTANCE
    val cliente = WinDef.RECT().also { user32.GetClientRect(hwnd, it) }
    val origen = WinDef.POINT(0, 0)
    check(user32Extra.ClientToScreen(hwnd, origen).booleanValue()) { "ClientToScreen falló" }
    return WinDef.RECT().also {
        it.left = origen.x
        it.top = origen.y
        it.right = origen.x + (cliente.right - cliente.left)
        it.bottom = origen.y + (cliente.bottom - cliente.top)
    }
}

/** `true` si lo visible está dentro del área de trabajo (con 1 px de tolerancia). */
internal fun dentroDelArea(hwnd: WinDef.HWND, area: WinDef.RECT): Boolean {
    val c = clienteEnPantalla(hwnd)
    return c.left >= area.left - 1 && c.top >= area.top - 1 &&
        c.right <= area.right + 1 && c.bottom <= area.bottom + 1
}

/** `showCmd` de `GetWindowPlacement` (3 = maximizada de verdad). */
internal fun showCmdDe(hwnd: WinDef.HWND): Int {
    val placement = WinUser.WINDOWPLACEMENT().also { it.length = it.size() }
    User32.INSTANCE.GetWindowPlacement(hwnd, placement)
    placement.read()
    return placement.showCmd
}

internal fun rectIgual(a: WinDef.RECT, b: WinDef.RECT): Boolean =
    a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom

/** Tolerancia de 1 px: Windows puede ajustar el marco al restaurar. */
internal fun cerca(a: WinDef.RECT, b: WinDef.RECT): Boolean =
    kotlin.math.abs(a.left - b.left) <= 1 && kotlin.math.abs(a.top - b.top) <= 1 &&
        kotlin.math.abs((a.right - a.left) - (b.right - b.left)) <= 1 &&
        kotlin.math.abs((a.bottom - a.top) - (b.bottom - b.top)) <= 1

internal fun rectTexto(r: WinDef.RECT): String =
    "${r.left},${r.top} ${r.right - r.left}x${r.bottom - r.top}"
