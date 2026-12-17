package com.xuperclean.core

import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.candidatasPoster
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PosterCandidatasTest {

    @Test
    fun poster_tmdb_va_siempre_antes_que_el_portal_y_sin_reescribir_host() {
        val tmdb = "https://image.tmdb.org/t/p/w500/poster.jpg"
        val portalIcon = "https://cdn.portal.example/public/images/icon.jpg"
        val portalPoster = "https://cdn.portal.example/public/images/poster.jpg"
        val asset = VodAsset(
            contentId = "x",
            name = "X",
            posterList = listOf(
                Poster(fileUrl = portalIcon, fileType = "icon"),
                Poster(fileUrl = portalPoster, fileType = "poster"),
                Poster(fileUrl = tmdb, fileType = "poster"),
            ),
        )

        val candidatas = asset.candidatasPoster(listOf("icon", "poster", "stage"))

        assertEquals(tmdb, candidatas.first(), "TMDB debe ser la primera portada aunque el portal sea tipo icon")
        // El host de respaldo del portal no debe aplicarse a las URLs de TMDB.
        assertFalse(candidatas.any { it.contains("cftpbe.39114gi1.com/t/p/") })
        // El portal queda después, como respaldo, con su host alternativo intercalado.
        val idxPortal = candidatas.indexOf(portalIcon)
        assertTrue(idxPortal > 0)
        assertTrue(candidatas.indexOf("https://cftpbe.39114gi1.com/public/images/icon.jpg") > idxPortal)
        assertTrue(candidatas.indexOf(portalPoster) > idxPortal)
    }

    @Test
    fun sin_tmdb_se_usan_las_del_portal_por_tipo_y_con_respaldo() {
        val icon = "https://cdn.portal.example/public/images/icon.jpg"
        val poster = "https://cdn.portal.example/public/images/poster.jpg"
        val asset = VodAsset(
            contentId = "y",
            name = "Y",
            posterList = listOf(
                Poster(fileUrl = poster, fileType = "poster"),
                Poster(fileUrl = icon, fileType = "icon"),
            ),
        )

        val candidatas = asset.candidatasPoster(listOf("icon", "poster", "stage"))

        assertEquals(icon, candidatas.first(), "preferTypes debe seguir mandando cuando solo hay portal")
        assertTrue(candidatas.contains("https://cftpbe.39114gi1.com/public/images/icon.jpg"))
        assertTrue(candidatas.contains(poster))
    }
}
