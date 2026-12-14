package com.xuperclean.desktop.player

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.awt.Window
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities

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
 * La restauración usa `SetWindowPlacement` (la API canónica): repone el rectángulo
 * normal y el estado maximizado **sin animación** y relativo al área de trabajo
 * actual. Recolocar una ventana maximizada con `SetWindowPos` + `ShowWindow` podía
 * dejar una ventana «flotante» con el rectángulo maximizado (8 px por debajo de la
 * barra de tareas, arreglado solo al volver a maximizar), y las animaciones de
 * maximizar/restaurar podían interrumpirse a mitad. Después de restaurar se verifica
 * la geometría y, si algo (AWT, Compose o Windows) la vuelve a mover, se corrige.
 */
object DesktopFullscreen {

    private data class Snapshot(
        val hwnd: WinDef.HWND,
        val style: Int,
        val rect: WinDef.RECT,
        val placement: WinUser.WINDOWPLACEMENT,
        val maximized: Boolean,
        val workArea: WinDef.RECT,
        val clienteAntes: WinDef.RECT,
    )

    /** Estado de la ventana en pantalla completa (Windows). */
    private var snapshot: Snapshot? = null

    /** Alternativa para otros sistemas: `GraphicsDevice.fullScreenWindow`. */
    private var awtFallback: Window? = null

    /** Identificador de la última restauración, para no pisar una nueva entrada. */
    private val revision = AtomicInteger()

    /** Evita reentrar en `corregir` cuando el propio ajuste dispara un evento. */
    private var corrigiendo = false

    /** Traza de diagnóstico: `%LOCALAPPDATA%\Xuper\fullscreen.log`. */
    private val trazaArchivo: File by lazy {
        File(
            System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
            "Xuper/fullscreen.log",
        )
    }
    private var trazaIniciada = false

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
        val placement = placementDe(hwnd) ?: return false
        val info = infoDe(hwnd) ?: return false
        val maximized = isZoomed(hwnd) || placement.showCmd == SW_SHOWMAXIMIZED
        traza("ENTER inicio ${estadoTexto(hwnd)} maximizada=$maximized")

        snapshot = Snapshot(
            hwnd = hwnd,
            style = style,
            rect = rect,
            placement = placement,
            maximized = maximized,
            workArea = info.rcWork,
            clienteAntes = clienteEnPantalla(hwnd),
        )
        // Fuera barra de título, bordes y botones; dentro WS_POPUP. Se conservan
        // WS_CLIPCHILDREN/WS_CLIPSIBLINGS, que el vídeo embebido necesita para no
        // parpadear cuando el padre se repinta.
        user32.SetWindowLong(hwnd, GWL_STYLE, estiloPantallaCompleta(style))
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
            traza("ENTER falló (SetWindowPos) ${estadoTexto(hwnd)}")
            return false
        }
        traza("ENTER fin ${estadoTexto(hwnd)}")
        return true
    }

    /**
     * Sale de pantalla completa restaurando estilo y colocación previos.
     * Devuelve `false` si no había nada que restaurar.
     */
    @Synchronized
    fun exit(window: Window): Boolean {
        val saved = snapshot
        if (saved == null) return exitAwt(window)
        snapshot = null
        traza("EXIT inicio ${estadoTexto(saved.hwnd)} maximizada=${saved.maximized}")

        aplicarRestauracion(window, saved)
        traza("EXIT tras restaurar ${estadoTexto(saved.hwnd)}")
        vigilar(window, saved, revision.incrementAndGet())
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

    /** `true` si la ventana está maximizada de verdad (estado nativo). */
    fun estaMaximizada(window: Window): Boolean {
        val hwnd = rootHwnd(window) ?: return false
        return estaMaximizadaNativo(hwnd)
    }

    /**
     * Mantiene la ventana encima solo mientras tiene el foco. Si el usuario cambia de
     * aplicación con el reproductor en pantalla completa, la barra de tareas y las
     * demás ventanas vuelven a estar accesibles en lugar de quedar tapadas.
     */
    @Synchronized
    fun setTopmost(window: Window, topmost: Boolean) {
        val saved = snapshot ?: return
        User32.INSTANCE.SetWindowPos(
            saved.hwnd,
            if (topmost) HWND_TOPMOST else HWND_NOTOPMOST,
            0, 0, 0, 0,
            SWP_NOMOVE or SWP_NOSIZE or SWP_NOACTIVATE,
        )
    }

    // ------------------------------------------------------------ restauración

    /**
     * Registro de diagnóstico de las transiciones de pantalla completa.
     *
     * Se escribe en `%LOCALAPPDATA%\Xuper\fullscreen.log` (una sesión por arranque,
     * limitado a 256 KB). Sirve para capturar en el equipo del usuario el estado
     * exacto de la ventana cuando la restauración no se comporta como debe.
     */
    internal fun traza(mensaje: String) {
        runCatching {
            val hora = java.time.LocalTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss.SSS"))
            trazaArchivo.parentFile?.mkdirs()
            if (!trazaIniciada) {
                trazaIniciada = true
                if (trazaArchivo.length() > 256 * 1024) trazaArchivo.delete()
                trazaArchivo.appendText(
                    "=== Xuper ${System.getProperty("xuper.version") ?: "?"} · " +
                        "${System.getProperty("os.name")} ${System.getProperty("os.arch")} · " +
                        "pantalla ${java.awt.Toolkit.getDefaultToolkit().screenSize.width}x" +
                        "${java.awt.Toolkit.getDefaultToolkit().screenSize.height} ===\n",
                    Charsets.UTF_8,
                )
            }
            trazaArchivo.appendText(
                "$hora [${Thread.currentThread().name}] $mensaje\n",
                Charsets.UTF_8,
            )
        }
    }

    /** Estado completo de la ventana para la traza. */
    private fun estadoTexto(hwnd: WinDef.HWND): String {
        val user32 = User32.INSTANCE
        fun r(x: WinDef.RECT?): String =
            if (x == null) "?" else "${x.left},${x.top} ${x.right - x.left}x${x.bottom - x.top}"
        val rect = WinDef.RECT().also { user32.GetWindowRect(hwnd, it) }
        val placement = placementDe(hwnd)
        val info = infoDe(hwnd)
        return "rect=${r(rect)} cliente=${r(clienteEnPantalla(hwnd))} " +
            "zoomed=${isZoomed(hwnd)} showCmd=${placement?.showCmd} " +
            "normal=${r(placement?.rcNormalPosition)} " +
            "style=0x${Integer.toHexString(user32.GetWindowLong(hwnd, GWL_STYLE))} " +
            "work=${r(info?.rcWork)} monitor=${r(info?.rcMonitor)}"
    }

    private fun aplicarRestauracion(window: Window, saved: Snapshot) {
        val user32 = User32.INSTANCE
        if (!user32.IsWindow(saved.hwnd)) return

        user32.SetWindowLong(saved.hwnd, GWL_STYLE, saved.style)
        // Colocación canónica: rectángulo normal y maximizado/normal sin animación.
        saved.placement.showCmd =
            if (saved.maximized) SW_SHOWMAXIMIZED else SW_SHOWNORMAL
        saved.placement.length = saved.placement.size()
        saved.placement.write()
        user32.SetWindowPlacement(saved.hwnd, saved.placement)
        // La restauración no toca el z-order: se suelta «siempre encima».
        user32.SetWindowPos(
            saved.hwnd,
            HWND_NOTOPMOST,
            0, 0, 0, 0,
            SWP_NOMOVE or SWP_NOSIZE or SWP_NOACTIVATE,
        )
        if (saved.maximized) sincronizarMaximizado(window)
        // `SetWindowPlacement` no avisa a AWT: se queda con los márgenes de cuando la
        // ventana no tenía decoración (insets 0) y Compose maqueta el contenido para
        // el tamaño de pantalla completa, dejando la barra inferior bajo la barra de
        // tareas. Un `SWP_FRAMECHANGED` con la geometría definitiva hace que AWT
        // recalcule los márgenes y que Compose vuelva a colocar todo.
        val nativo = WinDef.RECT().also { user32.GetWindowRect(saved.hwnd, it) }
        user32.SetWindowPos(
            saved.hwnd,
            null,
            nativo.left,
            nativo.top,
            (nativo.right - nativo.left).coerceAtLeast(1),
            (nativo.bottom - nativo.top).coerceAtLeast(1),
            SWP_FRAMECHANGED or SWP_NOZORDER or SWP_NOACTIVATE,
        )
        // Con los márgenes ya recalculados, se le dicen a AWT los límites reales:
        // así `Component.bounds - insets` coincide con el área cliente y Compose
        // maqueta con el tamaño correcto.
        val ancho = (nativo.right - nativo.left).coerceAtLeast(1)
        val alto = (nativo.bottom - nativo.top).coerceAtLeast(1)
        val aplicarAwt: () -> Unit = {
            runCatching { window.setBounds(nativo.left, nativo.top, ancho, alto) }
            // `SetWindowPlacement`/`setBounds` no siempre generan el evento que Compose
            // necesita para volver a maquetar: se fuerza un ciclo de tamaño de 1 px y
            // se valida la jerarquía AWT (los paneles internos de Compose incluidos).
            runCatching {
                val b = window.bounds
                if (b.width > 2 && b.height > 2) {
                    window.setSize(b.width, b.height - 1)
                    window.setSize(b.width, b.height)
                }
                window.validate()
                window.repaint()
            }
            Unit
        }
        if (SwingUtilities.isEventDispatchThread()) aplicarAwt()
        else SwingUtilities.invokeLater(aplicarAwt)
        corregir(window, saved)
    }

    /**
     * Comprueba que la ventana quedó donde debe y la vuelve a colocar si algo la
     * movió. Es la red que impide que quede expandida bajo la barra de tareas.
     *
     * Con la ventana maximizada no basta con mirar `IsZoomed`: AWT puede
     * des-maximizarla después de restaurar y dejarla «flotante» con el rectángulo del
     * monitor (justo el tamaño de pantalla completa), que se ve por debajo de la barra
     * de tareas y solo se arregla maximizando. Por eso también se compara el
     * rectángulo real con el guardado.
     */
    private fun corregir(window: Window, saved: Snapshot) {
        val user32 = User32.INSTANCE
        if (!user32.IsWindow(saved.hwnd)) return
        if (snapshot != null) return // se volvió a entrar: no interferir
        if (corrigiendo) return

        corrigiendo = true
        try {
            val antes = estadoTexto(saved.hwnd)
            val actual = WinDef.RECT().also { user32.GetWindowRect(saved.hwnd, it) }
            val overflow = clienteBajoLaBarra(saved)
            val sintoma = esRectanguloDePantalla(saved.hwnd, actual) || overflow
            val mismoRect = cerca(actual, saved.rect)

            if (saved.maximized) {
                // Maximizada de verdad, en su rectángulo y sin desbordar: correcta.
                if (estaMaximizadaNativo(saved.hwnd) && mismoRect && !overflow) return
                // Restaurada por el usuario a un tamaño normal y distinto: se respeta.
                if (!estaMaximizadaNativo(saved.hwnd) && !mismoRect && !sintoma) return
                // Cualquier otra cosa (rectángulo maximizado sin ser maximizada,
                // desbordamiento, rectángulo del monitor) se repara maximizando.
                traza("CORREGIR maximizada: $antes")
                maximizarDeVerdad(user32, saved)
                sincronizarMaximizado(window)
                traza("CORREGIR maximizada hecho: ${estadoTexto(saved.hwnd)}")
                return
            }

            if (isZoomed(saved.hwnd)) {
                // Alguien la maximizó después: se respeta y no se toca.
                return
            }
            if (mismoRect) return
            if (!sintoma) return // movimiento/redimensionado normal del usuario

            traza("CORREGIR normal: $antes")
            user32.SetWindowPos(
                saved.hwnd,
                HWND_NOTOPMOST,
                saved.rect.left,
                saved.rect.top,
                (saved.rect.right - saved.rect.left).coerceAtLeast(1),
                (saved.rect.bottom - saved.rect.top).coerceAtLeast(1),
                SWP_FRAMECHANGED or SWP_SHOWWINDOW,
            )
            traza("CORREGIR normal hecho: ${estadoTexto(saved.hwnd)}")
        } finally {
            corrigiendo = false
        }
    }

    /**
     * Maximiza de verdad: primero vuelve al rectángulo normal y luego maximiza, para
     * que Windows no crea que ya está maximizada (y no la deje con el tamaño de la
     * pantalla completa). `SetWindowPlacement` no anima.
     */
    private fun maximizarDeVerdad(user32: User32, saved: Snapshot) {
        colocar(user32, saved, SW_SHOWNORMAL)
        colocar(user32, saved, SW_SHOWMAXIMIZED)
        // Último recurso si Windows sigue sin considerarla maximizada de verdad.
        if (!estaMaximizadaNativo(saved.hwnd)) {
            user32.ShowWindow(saved.hwnd, SW_RESTORE)
            user32.ShowWindow(saved.hwnd, SW_MAXIMIZE)
        }
    }

    private fun colocar(user32: User32, saved: Snapshot, showCmd: Int) {
        saved.placement.length = saved.placement.size()
        saved.placement.showCmd = showCmd
        saved.placement.write()
        user32.SetWindowPlacement(saved.hwnd, saved.placement)
    }

    /** `true` si el área cliente actual se sale del área de trabajo y antes no. */
    private fun clienteBajoLaBarra(saved: Snapshot): Boolean {
        val area = infoDe(saved.hwnd)?.rcWork ?: saved.workArea
        val cliente = clienteEnPantalla(saved.hwnd)
        val dentro = { c: WinDef.RECT ->
            c.bottom <= area.bottom + 1 && c.right <= area.right + 1 &&
                c.top >= area.top - 1 && c.left >= area.left - 1
        }
        return !dentro(cliente) && dentro(saved.clienteAntes)
    }

    /** `true` si el rectángulo es (casi) el del monitor, no el de una ventana normal. */
    private fun esRectanguloDePantalla(hwnd: WinDef.HWND, actual: WinDef.RECT): Boolean {
        val monitor = infoDe(hwnd)?.rcMonitor ?: return false
        return actual.left <= monitor.left + 2 && actual.top <= monitor.top + 2 &&
            actual.right >= monitor.right - 2 && actual.bottom >= monitor.bottom - 2
    }

    private fun vigilar(window: Window, saved: Snapshot, token: Int) {
        // Revisiones puntuales: al restaurar y por si algo lo deshace después.
        revisarEn(120, token, window, saved)
        revisarEn(400, token, window, saved)
        revisarEn(900, token, window, saved)
        revisarEn(1600, token, window, saved)

        // Y ante cualquier cambio de tamaño/posición durante 2 s.
        val escucha = object : java.awt.event.ComponentAdapter() {
            override fun componentResized(e: java.awt.event.ComponentEvent?) {
                if (revision.get() == token && snapshot == null) corregir(window, saved)
            }

            override fun componentMoved(e: java.awt.event.ComponentEvent?) {
                if (revision.get() == token && snapshot == null) corregir(window, saved)
            }
        }
        window.addComponentListener(escucha)
        javax.swing.Timer(2000) { window.removeComponentListener(escucha) }.apply {
            isRepeats = false
            start()
        }
    }

    private fun revisarEn(ms: Int, token: Int, window: Window, saved: Snapshot) {
        val timer = javax.swing.Timer(ms) {
            if (revision.get() == token && snapshot == null) {
                val antes = estadoTexto(saved.hwnd)
                corregir(window, saved)
                val despues = estadoTexto(saved.hwnd)
                if (antes != despues) traza("REVISIÓN ${ms}ms corrigió: $antes -> $despues")
                else traza("REVISIÓN ${ms}ms sin cambios: $despues")
            }
        }
        timer.isRepeats = false
        timer.start()
    }

    /** Avisa a AWT del estado maximizado para que Compose no lo deshaga. */
    private fun sincronizarMaximizado(window: Window) {
        val frame = window as? java.awt.Frame ?: return
        val esperado = java.awt.Frame.MAXIMIZED_BOTH
        val sincronizar = {
            if (frame.extendedState and esperado != esperado) {
                frame.extendedState = esperado
            }
        }
        if (SwingUtilities.isEventDispatchThread()) sincronizar()
        else SwingUtilities.invokeLater(sincronizar)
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

    private fun placementDe(hwnd: WinDef.HWND): WinUser.WINDOWPLACEMENT? = runCatching {
        val placement = WinUser.WINDOWPLACEMENT().also { it.length = it.size() }
        if (!User32.INSTANCE.GetWindowPlacement(hwnd, placement).booleanValue()) return null
        placement.read()
        placement
    }.getOrNull()

    private fun infoDe(hwnd: WinDef.HWND): WinUser.MONITORINFO? = runCatching {
        val monitor = User32.INSTANCE.MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST)
            ?: return null
        val info = WinUser.MONITORINFO().also { it.cbSize = it.size() }
        if (!User32.INSTANCE.GetMonitorInfo(monitor, info).booleanValue()) return null
        info
    }.getOrNull()

    private fun isZoomed(hwnd: WinDef.HWND): Boolean =
        runCatching { user32Extra.IsZoomed(hwnd).booleanValue() }.getOrDefault(false)

    /**
     * Maximizada de verdad según `GetWindowPlacement` (`showCmd`). `IsZoomed`/el bit
     * `WS_MAXIMIZE` pueden estar puestos en una ventana que en realidad está flotante
     * con el rectángulo maximizado (el patrón que se veía tras salir de pantalla
     * completa y que solo se arreglaba pulsando maximizar).
     */
    private fun estaMaximizadaNativo(hwnd: WinDef.HWND): Boolean {
        val placement = placementDe(hwnd)
        return if (placement != null) placement.showCmd == SW_SHOWMAXIMIZED else isZoomed(hwnd)
    }

    /** Rectángulo visible (área cliente) en coordenadas de pantalla. */
    private fun clienteEnPantalla(hwnd: WinDef.HWND): WinDef.RECT {
        val user32 = User32.INSTANCE
        val cliente = WinDef.RECT().also { user32.GetClientRect(hwnd, it) }
        val origen = WinDef.POINT(0, 0)
        if (!user32Extra.ClientToScreen(hwnd, origen).booleanValue()) return cliente
        return WinDef.RECT().also {
            it.left = origen.x
            it.top = origen.y
            it.right = origen.x + (cliente.right - cliente.left)
            it.bottom = origen.y + (cliente.bottom - cliente.top)
        }
    }

    private fun cerca(a: WinDef.RECT, b: WinDef.RECT): Boolean =
        kotlin.math.abs(a.left - b.left) <= 1 && kotlin.math.abs(a.top - b.top) <= 1 &&
            kotlin.math.abs((a.right - a.left) - (b.right - b.left)) <= 1 &&
            kotlin.math.abs((a.bottom - a.top) - (b.bottom - b.top)) <= 1

    /** `IsZoomed` y `ClientToScreen`, que no vienen en la interfaz `User32` de JNA. */
    private interface User32Extra : com.sun.jna.Library {
        fun IsZoomed(hwnd: WinDef.HWND): WinDef.BOOL
        fun ClientToScreen(hwnd: WinDef.HWND, punto: WinDef.POINT): WinDef.BOOL
    }

    private val user32Extra: User32Extra by lazy {
        Native.load("user32", User32Extra::class.java, com.sun.jna.win32.W32APIOptions.DEFAULT_OPTIONS)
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
    private const val SW_RESTORE = 9
    private const val SW_SHOWNORMAL = 1
    private const val SW_SHOWMAXIMIZED = 3

    private const val SWP_NOSIZE = 0x0001
    private const val SWP_NOMOVE = 0x0002
    private const val SWP_NOZORDER = 0x0004
    private const val SWP_NOACTIVATE = 0x0010
    private const val SWP_FRAMECHANGED = 0x0020
    private const val SWP_SHOWWINDOW = 0x0040

    /** Bits que forman la decoración: se quitan al entrar y se devuelven al salir. */
    private const val CHROME_MASK = WS_CAPTION or WS_THICKFRAME or WS_SYSMENU or
        WS_MINIMIZEBOX or WS_MAXIMIZEBOX or WS_BORDER or WS_DLGFRAME or WS_MAXIMIZE
}
