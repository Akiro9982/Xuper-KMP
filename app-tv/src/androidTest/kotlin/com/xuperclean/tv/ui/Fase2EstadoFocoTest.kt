package com.xuperclean.tv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fase 2 (estado guardable y foco TV), sin red: lo que se compone en frío.
 * El recorrido completo Destacados→Detalle→Reproductor→Atrás necesita datos
 * del portal y un emulador con red; queda como verificación manual en TV.
 */
@RunWith(AndroidJUnit4::class)
class Fase2EstadoFocoTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun saverDeFichaConservaIdTipoTituloAliasYPoster() {
        val asset = VodAsset(
            contentId = "12345",
            name = "Serie de prueba",
            type = "0",
            programType = "teleplay",
            alias = "Alias Serie",
            posterList = listOf(Poster(fileUrl = "https://img/poster.jpg")),
        )

        val restaurado = decodeDetailAsset(encodeDetailAsset(asset))

        assertEquals(asset.contentId, restaurado.contentId)
        assertEquals(asset.type, restaurado.type)
        assertEquals(asset.programType, restaurado.programType)
        assertEquals(asset.name, restaurado.name)
        assertEquals(asset.alias, restaurado.alias)
        assertEquals("https://img/poster.jpg", restaurado.posterList.firstOrNull()?.fileUrl)
        assertTrue("debe seguir siendo serie", restaurado.isSeries)
    }

    @Test
    fun saverDeFichaMinimaSinPosterNoRevienta() {
        val restaurado = decodeDetailAsset(encodeDetailAsset(VodAsset(contentId = "9", name = "X")))

        assertEquals("9", restaurado.contentId)
        assertEquals("X", restaurado.name)
        assertTrue(restaurado.posterList.isEmpty())
    }

    @Test
    fun buscarEntraConElFocoEnElCampo() {
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SearchScreen(onOpenAsset = {})
            }
        }

        composeRule.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun vivoPintaLosChipsSinEsperarRed() {
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LiveScreen(onOpenChannel = {})
            }
        }

        composeRule.onNodeWithText("Todos").assertExists()
    }
}
