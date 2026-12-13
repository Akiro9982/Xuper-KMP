package com.xuperclean.desktop.player

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.awt.Window

/**
 * Pantalla completa en Windows con un único dueño del estado: el estilo nativo.
 *
 * Por qué no se usa `WindowState.placement = Fullscreen`: en Windows esa colocación
 * acaba en `GraphicsDevice.setFullScreenWindow`, que guarda los límites y el estilo que
 * encuentra *en ese instante* para restaurarlos al salir. Si además se cambia el estilo
 * a mano (lo necesario para que el HWND hijo de mpv no deje la barra de título), cada
 * mecanismo guarda el estado intermedio del otro y al salir se restaura una ventana
 * sin bordes y del tamaño del monitor: la app se queda «en pantalla completa» y sin
 * forma de moverla. Además Compose reescribe `WindowState.placement` en cada
 * `componentResized`, así que los dos caminos se peleaban en bucle.
 *
 * Aquí solo se toca Win32: se guarda estilo, estilo extendido, rectángulo y estado de
 * maximizado; se entra con `WS_POPUP` cubriendo el monitor; y al salir se restaura
 * exactamente lo anterior. Todas las operaciones son idempotentes.
 */
object DesktopFullscreen {

    private data class Snapshot(
        val hwnd: WinDef.HWND,
        val style: Int,
        val rect: WinDef.RECT,
        val maximized: Boolean,
    )

    /** Estado de la ventana en pantalla completa (Windows). */
    private var snapshot: Snapshot? = null

    /** Alternativa para otros sistemas: `GraphicsDevice.fullScreenWindow`. */
    private var awtFallback: Window? = null

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    /** Hay alguna ventana en pantalla completa. */
    val isActive: Boolean get() = snapshot != null || awtFallback != null

    /** `true` si esta ventana concreta está en pantalla completa. */
    fun isActiveFor(window: Window): Boolean {
        val state = snapshot
        if (state != null) {
            val hwnd = rootHwnd(window) ?: return false
            return state.hwnd.pointer == hwnd.pointer
        }
        return awtFallback === window
    }

    /**
     * Entra en pantalla completa. Devuelve `false` si no se pudo aplicar.
     * Llamarlo dos veces seguidas no hace nada la segunda vez.
     */
    @Synchronized
    fun enter(window: Window): Boolean {
        if (snapshot != null) return true
        if (!isWindows) return enterAwt(window)

        val hwnd = rootHwnd(window) ?: return enterAwt(window)
        val user32 = User32.INSTANCE
        val style = user32.GetWindowLong(hwnd, GWL_STYLE)
        val rect = WinDef.RECT().also { user32.GetWindowRect(hwnd, it) }
        val maximized = (style and WS_MAXIMIZE) != 0
        val monitor = user32.MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST) ?: return false
        val info = WinUser.MONITORINFO().also { it.cbSize = it.size() }
        if (!user32.GetMonitorInfo(monitor, info).booleanValue()) return false

        snapshot = Snapshot(hwnd, style, rect, maximized)
        // Fuera barra de título, bordes y botones; dentro WS_POPUP. Se conservan
        // WS_CLIPCHILDREN/WS_CLIPSIBLINGS, que el vídeo embebido necesita para no
        // parpadear cuando el padre se repinta.
        val nuevo = estiloPantallaCompleta(style)
        user32.SetWindowLong(hwnd, GWL_STYLE, nuevo)
        val area = info.rcMonitor
        val aplicado = user32.SetWindowPos(
            hwnd,
            HWND_TOPMOST,
            area.left,
            area.top,
            area.right - area.left,
            area.bottom - area.top,
            SWP_FRAMECHANGED or SWP_SHOWWINDOW,
        )
        if (!aplicado) {
            // Sin tamaño no hay pantalla completa: se deja la ventana como estaba
            // en lugar de afirmar un estado que la ventana no tiene.
            user32.SetWindowLong(hwnd, GWL_STYLE, style)
            snapshot = null
            return false
        }
        return true
    }

    /**
     * Sale de pantalla completa restaurando estilo y límites previos.
     * Devuelve `false` si no había nada que restaurar.
     */
    @Synchronized
    fun exit(window: Window): Boolean {
        val saved = snapshot
        if (saved == null) return exitAwt(window)
        snapshot = null

        val user32 = User32.INSTANCE
        user32.SetWindowLong(saved.hwnd, GWL_STYLE, saved.style)
        val b = saved.rect
        user32.SetWindowPos(
            saved.hwnd,
            HWND_NOTOPMOST,
            b.left,
            b.top,
            (b.right - b.left).coerceAtLeast(1),
            (b.bottom - b.top).coerceAtLeast(1),
            SWP_FRAMECHANGED or SWP_SHOWWINDOW,
        )
        // Una ventana maximizada no se restaura bien solo con SetWindowPos: sin
        // WS_MAXIMIZE se queda con el rectángulo del monitor. Se repone el estado
        // nativo y se avisa a AWT para que Compose siga viendo «Maximized».
        if (saved.maximized) {
            user32.ShowWindow(saved.hwnd, SW_MAXIMIZE)
            (window as? java.awt.Frame)?.let { frame ->
                val esperado = java.awt.Frame.MAXIMIZED_BOTH
                val sincronizar = {
                    if (frame.extendedState and esperado != esperado) {
                        frame.extendedState = esperado
                    }
                }
                // `setExtendedState` es API de AWT: siempre en el hilo de la interfaz.
                if (javax.swing.SwingUtilities.isEventDispatchThread()) sincronizar()
                else javax.swing.SwingUtilities.invokeLater(sincronizar)
            }
        }
        return true
    }

    /**
     * Libera el estado al cerrar el reproductor o la ventana. A diferencia de la
     * versión anterior, también limpia la pantalla completa de AWT, que antes se
     * quedaba activa y bloqueaba el escritorio.
     */
    fun release(window: Window) {
        if (isActiveFor(window)) exit(window)
    }

    /**
     * Mantiene la ventana encima solo mientras tiene el foco. Si el usuario cambia de
     * aplicación con el reproductor en pantalla completa, la barra de tareas y las
     * demás ventanas vuelven a estar accesibles en lugar de quedar tapadas.
     */
    @Synchronized
    fun setTopmost(window: Window, topmost: Boolean) {
        val saved = snapshot ?: return
        val user32 = User32.INSTANCE
        if (topmost) {
            user32.SetWindowPos(
                saved.hwnd, HWND_TOPMOST, 0, 0, 0, 0,
                SWP_NOMOVE or SWP_NOSIZE or SWP_NOACTIVATE,
            )
        } else {
            user32.SetWindowPos(
                saved.hwnd, HWND_NOTOPMOST, 0, 0, 0, 0,
                SWP_NOMOVE or SWP_NOSIZE or SWP_NOACTIVATE,
            )
        }
    }

    // ------------------------------------------------------------ estilo

    /**
     * Cálculo puro del estilo de pantalla completa: quita toda la decoración y deja
     * una ventana `WS_POPUP` visible. Se conservan los bits de recorte de hijos
     * (`WS_CLIPCHILDREN`/`WS_CLIPSIBLINGS`) que necesita el vídeo embebido.
     *
     * Es puro para poder probarlo sin abrir ventanas (`DesktopFullscreenTest`).
     */
    internal fun estiloPantallaCompleta(style: Int): Int =
        (style and CHROME_MASK.inv()) or WS_POPUP or WS_VISIBLE

    /** `true` si ese estilo ya es el de pantalla completa. */
    internal fun esPantallaCompleta(style: Int): Boolean =
        (style and WS_POPUP) != 0 && (style and CHROME_MASK) == 0 &&
            (style and WS_CLIPCHILDREN) != 0

    // ------------------------------------------------------------ alternativo

    private fun enterAwt(window: Window): Boolean = runCatching {
        val device = window.graphicsConfiguration?.device ?: return false
        device.fullScreenWindow = window
        awtFallback = window
        true
    }.getOrDefault(false)

    private fun exitAwt(window: Window): Boolean {
        val target = awtFallback ?: return false
        awtFallback = null
        return runCatching {
            val device = target.graphicsConfiguration?.device
            if (device != null && device.fullScreenWindow === target) {
                device.fullScreenWindow = null
            }
            true
        }.getOrDefault(false)
    }

    // ------------------------------------------------------------ Win32

    private fun rootHwnd(window: Window): WinDef.HWND? {
        if (!window.isDisplayable) return null
        return runCatching {
            val pointer = Native.getComponentPointer(window) ?: return null
            User32.INSTANCE.GetAncestor(WinDef.HWND(pointer), WinUser.GA_ROOT)
        }.getOrNull()
    }

    // `-1L`/`-2L` explícitos: con un `Int` JNA crea un puntero de 32 bits
    // (0x00000000FFFFFFFF) que Windows rechaza con ERROR_INVALID_WINDOW_HANDLE, y
    // entonces SetWindowPos nunca movía ni fijaba la ventana.
    private val HWND_TOPMOST = WinDef.HWND(Pointer.createConstant(-1L))
    private val HWND_NOTOPMOST = WinDef.HWND(Pointer.createConstant(-2L))

    private const val GWL_STYLE = -16
    private const val WS_VISIBLE = 0x10000000
    private const val WS_BORDER = 0x00800000
    private const val WS_DLGFRAME = 0x00400000
    private const val WS_CAPTION = WS_BORDER or WS_DLGFRAME
    private const val WS_THICKFRAME = 0x00040000
    private const val WS_SYSMENU = 0x00080000
    private const val WS_MINIMIZEBOX = 0x00020000
    private const val WS_MAXIMIZEBOX = 0x00010000
    private const val WS_MAXIMIZE = 0x01000000
    private const val WS_POPUP = 0x80000000.toInt()
    private const val WS_CLIPCHILDREN = 0x02000000
    private const val WS_CLIPSIBLINGS = 0x04000000
    private const val MONITOR_DEFAULTTONEAREST = 2
    private const val SW_MAXIMIZE = 3

    private const val SWP_NOSIZE = 0x0001
    private const val SWP_NOMOVE = 0x0002
    private const val SWP_NOACTIVATE = 0x0010
    private const val SWP_FRAMECHANGED = 0x0020
    private const val SWP_SHOWWINDOW = 0x0040

    /** Bits que forman la decoración: se quitan al entrar y se devuelven al salir. */
    private const val CHROME_MASK = WS_CAPTION or WS_THICKFRAME or WS_SYSMENU or
        WS_MINIMIZEBOX or WS_MAXIMIZEBOX or WS_BORDER or WS_DLGFRAME or WS_MAXIMIZE
}
