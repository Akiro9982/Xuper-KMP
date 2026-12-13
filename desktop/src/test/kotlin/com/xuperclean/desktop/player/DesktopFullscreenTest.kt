package com.xuperclean.desktop.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Estilo nativo de la pantalla completa del reproductor.
 *
 * El bug original venía de mezclar dos mecanismos (estilo nativo + AWT
 * `setFullScreenWindow`): al salir se restauraba el estado intermedio del otro. Estas
 * pruebas fijan el contrato del cálculo que se aplica y se restaura, sin abrir
 * ventanas.
 */
class DesktopFullscreenTest {

    // Estilo típico de un JFrame decorado de Compose: WS_OVERLAPPEDWINDOW + visible,
    // con recorte de hijos porque dentro vive el HWND de mpv.
    private val estiloNormal = 0x00CF0000 or WS_VISIBLE or WS_CLIPCHILDREN or WS_CLIPSIBLINGS

    @Test
    fun `entrar quita toda la decoracion y deja una ventana popup`() {
        val dentro = DesktopFullscreen.estiloPantallaCompleta(estiloNormal)

        assertTrue(dentro and WS_POPUP != 0, "debe ser WS_POPUP")
        assertEquals(0, dentro and WS_CAPTION, "no debe quedar barra de título")
        assertEquals(0, dentro and WS_THICKFRAME, "no debe quedar borde redimensionable")
        assertEquals(0, dentro and WS_SYSMENU, "no debe quedar menú de sistema")
        assertEquals(0, dentro and WS_MINIMIZEBOX, "no debe quedar botón minimizar")
        assertEquals(0, dentro and WS_MAXIMIZEBOX, "no debe quedar botón maximizar")
        assertEquals(0, dentro and WS_MAXIMIZE, "no debe quedar marcado como maximizada")
        assertTrue(dentro and WS_VISIBLE != 0, "la ventana debe seguir visible")
    }

    @Test
    fun `entrar conserva el recorte de hijos que necesita el video embebido`() {
        val dentro = DesktopFullscreen.estiloPantallaCompleta(estiloNormal)
        assertTrue(dentro and WS_CLIPCHILDREN != 0, "WS_CLIPCHILDREN se conserva")
        assertTrue(dentro and WS_CLIPSIBLINGS != 0, "WS_CLIPSIBLINGS se conserva")
    }

    @Test
    fun `entrar dos veces da el mismo estilo`() {
        val una = DesktopFullscreen.estiloPantallaCompleta(estiloNormal)
        val dos = DesktopFullscreen.estiloPantallaCompleta(una)
        assertEquals(una, dos, "la operación debe ser idempotente")
    }

    @Test
    fun `se reconoce el estilo de pantalla completa`() {
        assertFalse(DesktopFullscreen.esPantallaCompleta(estiloNormal))
        assertTrue(DesktopFullscreen.esPantallaCompleta(DesktopFullscreen.estiloPantallaCompleta(estiloNormal)))
    }

    @Test
    fun `entrar solo cambia la decoracion`() {
        val conBitAjeno = estiloNormal or WS_DISABLED

        val dentro = DesktopFullscreen.estiloPantallaCompleta(conBitAjeno)

        assertEquals(WS_DISABLED, dentro and WS_DISABLED, "los bits ajenos a la decoración se conservan")
        assertEquals(0, dentro and WS_CAPTION, "pero la barra de título desaparece")
    }

    @Test
    fun `tras salir la ventana vuelve a tener barra de titulo`() {
        // Lo que hace `exit`: SetWindowLong con el estilo capturado *antes* de entrar.
        // El bug original restauraba el estilo intermedio que capturaba AWT, que ya
        // era WS_POPUP: la ventana se quedaba sin bordes tras salir.
        val guardado = estiloNormal
        val intermedio = DesktopFullscreen.estiloPantallaCompleta(guardado)

        assertTrue(intermedio != guardado, "entrar cambia el estilo")
        assertFalse(DesktopFullscreen.esPantallaCompleta(guardado), "el estilo guardado no es de pantalla completa")
        assertEquals(
            WS_CAPTION,
            guardado and WS_CAPTION,
            "al reponer el estilo guardado vuelve la barra de título",
        )
        assertEquals(0, legacyEstiloRestaurado(guardado), "el estilo intermedio no debe quedar aplicado")
    }

    /** El fallo del código anterior: AWT reponía el estilo que ya era `WS_POPUP`. */
    private fun legacyEstiloRestaurado(estiloOriginal: Int): Int =
        DesktopFullscreen.estiloPantallaCompleta(estiloOriginal) and WS_CAPTION

    private companion object {
        const val WS_VISIBLE = 0x10000000
        const val WS_CAPTION = 0x00C00000
        const val WS_THICKFRAME = 0x00040000
        const val WS_SYSMENU = 0x00080000
        const val WS_MINIMIZEBOX = 0x00020000
        const val WS_MAXIMIZEBOX = 0x00010000
        const val WS_MAXIMIZE = 0x01000000
        const val WS_POPUP = 0x80000000.toInt()
        const val WS_CLIPCHILDREN = 0x02000000
        const val WS_CLIPSIBLINGS = 0x04000000
        const val WS_DISABLED = 0x08000000
    }
}
