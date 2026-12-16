package com.xuperclean.tv.ui

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xuperclean.tv.ui.common.ErrorState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fase 4 (errores accionables), sin red: el estado de error muestra un mensaje
 * humano y «Reintentar» focuseable que notifica al pulsar. En TV, al aparecer,
 * el botón debe tomar el foco (no hay cursor que lo busque con el mando).
 */
@RunWith(AndroidJUnit4::class)
class Fase4ErrorStateTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun reintentarEstaFocadoYNotificaAlPulsar() {
        var pulsaciones = 0
        composeRule.setContent {
            ErrorState(
                mensaje = "Sin conexión a internet. Comprueba tu red e inténtalo de nuevo.",
                onReintentar = { pulsaciones++ },
            )
        }

        composeRule.onNodeWithText("Sin conexión a internet. Comprueba tu red e inténtalo de nuevo.")
            .assertExists()
        composeRule.onNodeWithText("Reintentar")
            .assertIsFocused()
            .performClick()

        assertEquals(1, pulsaciones)
    }

    @Test
    fun accionSecundariaVisibleCuandoSePasa() {
        var irAVivo = false
        composeRule.setContent {
            ErrorState(
                mensaje = "No se pudo cargar el contenido. Inténtalo de nuevo.",
                onReintentar = {},
                accionSecundaria = "Ir a TV en vivo",
                onAccionSecundaria = { irAVivo = true },
            )
        }

        composeRule.onNodeWithText("Ir a TV en vivo")
            .assertExists()
            .performClick()

        assertEquals(true, irAVivo)
    }
}
