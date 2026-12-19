package com.xuperclean.core

import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.model.heroDestacado
import com.xuperclean.core.model.tituloLimpio
import com.xuperclean.core.ui.textoErrorAmable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Lógica pura de la Fase 4 (hero, títulos de episodio, siguiente sin ver y mensajes
 * de error para pantalla): sin red ni portal.
 */
class Fase4ComunTest {

    private fun asset(
        id: String,
        poster: Boolean = true,
        descripcion: String? = null,
        nota: Double? = null,
        anio: String? = null,
    ) = VodAsset(
        contentId = id,
        name = "Título $id",
        description = descripcion,
        score = nota,
        releaseTime = anio,
        posterList = if (poster) listOf(Poster(fileUrl = "https://img/$id.jpg")) else emptyList(),
    )

    @Test
    fun heroPrefierePosterConMetadatosSobreElPrimero() {
        val lista = listOf(
            asset("plano"), // póster pero sin metadatos
            asset("bueno", descripcion = "Una sinopsis"),
            asset("tambien", nota = 8.0),
        )
        assertEquals("bueno", lista.heroDestacado()?.contentId)
    }

    @Test
    fun heroAceptaNotaOAnioComoMetadato() {
        assertEquals("nota", listOf(asset("x"), asset("nota", nota = 7.5)).heroDestacado()?.contentId)
        assertEquals("anio", listOf(asset("x"), asset("anio", anio = "2024")).heroDestacado()?.contentId)
    }

    @Test
    fun heroDegradaConElegancia() {
        // Sin metadatos en ninguno: el primero con póster utilizable.
        assertEquals("p1", listOf(asset("s1", poster = false), asset("p1"), asset("p2")).heroDestacado()?.contentId)
        // Sin ningún póster: el primero de la lista (la UI pintará el fallback tipográfico).
        assertEquals("s1", listOf(asset("s1", poster = false)).heroDestacado()?.contentId)
        // Lista vacía: null, sin excepción.
        assertNull(emptyList<VodAsset>().heroDestacado())
    }

    @Test
    fun tituloLimpioDescartaElNombreCrudoDelPortal() {
        assertEquals("El comienzo", EpisodeInfo(contentId = "e1", name = "El comienzo").tituloLimpio)
        // Nombre crudo «Serie T1_1»: guión bajo y dígitos → se descarta (se muestra «Episodio N»).
        assertNull(EpisodeInfo(contentId = "e1", name = "Serie T1_1").tituloLimpio)
        // Con dígitos tampoco (parece «Episodio 9» o similar, no un título editorial).
        assertNull(EpisodeInfo(contentId = "e1", name = "Capítulo 9").tituloLimpio)
        assertNull(EpisodeInfo(contentId = "e1", name = "  ").tituloLimpio)
        assertNull(EpisodeInfo(contentId = "e1").tituloLimpio)
    }

    private fun progreso(id: String, fraccion: Double) = WatchProgress(
        contentId = id,
        assetId = "serie-1",
        name = "Serie",
        type = "0",
        isSeries = true,
        episodeId = id,
        positionMs = (fraccion * 1000).toLong(),
        durationMs = 1000,
        updatedAt = 1,
    )

    @Test
    fun siguienteSinVerEsElPrimeroNoVisto() {
        val ids = listOf("e1", "e2", "e3")
        val mapa = WatchHistory.episodeProgress(
            listOf(progreso("e1", 1.0), progreso("e2", 0.5)),
        )
        // e2 está empezado (50 %): es el «siguiente» a retomar.
        assertEquals("e2", WatchHistory.siguienteSinVer(ids, mapa))
        assertTrue(WatchHistory.isWatched(mapa["e1"]))
        // Todos vistos → null; lista vacía → null.
        val todo = WatchHistory.episodeProgress(ids.map { progreso(it, 1.0) })
        assertNull(WatchHistory.siguienteSinVer(ids, todo))
        assertNull(WatchHistory.siguienteSinVer(emptyList(), todo))
        // Sin historial: el primero.
        assertEquals("e1", WatchHistory.siguienteSinVer(ids, emptyMap()))
    }

    @Test
    fun episodeProgressSoloIndexaSeriesPorContentId() {
        val pelicula = progreso("p1", 0.4).copy(isSeries = false, episodeId = null)
        val mapa = WatchHistory.episodeProgress(listOf(pelicula, progreso("e1", 0.2)))
        assertEquals(setOf("e1"), mapa.keys)
    }

    @Test
    fun textoErrorAmableTraduceLosCasosConocidos() {
        assertTrue(
            textoErrorAmable("El portal retiró esta versión del cliente; hace falta una app nueva")
                .contains("Actualiza la aplicación"),
        )
        assertTrue(textoErrorAmable("timeout after 10000ms").contains("tardó demasiado"))
        assertTrue(textoErrorAmable("Unable to resolve host \"x\"").contains("Sin conexión"))
        // Nunca la excepción cruda en pantalla para el resto:
        val generico = textoErrorAmable("com.squareup.okhttp3.internal.http2.ErrorCode: PROTOCOL_ERROR")
        assertTrue(generico.contains("No se pudo cargar"))
        assertTrue(!generico.contains("okhttp3"))
        assertTrue(textoErrorAmable(null).contains("No se pudo cargar"))
        assertTrue(textoErrorAmable("").contains("No se pudo cargar"))
    }

    @Test
    fun indiceEpisodioCruzaDeTemporadaEnElIndicePlano() {
        fun ep(id: String, numero: Int) = EpisodeInfo(contentId = id, seriesNumber = numero, name = id)
        fun temp(id: String) = asset(id)
        // Índice plano de dos temporadas, como lo construye XuperRepository.episodiosSerie.
        val serie = listOf(
            EpisodioSerie(1, temp("t1"), ep("e1-1", 1)),
            EpisodioSerie(1, temp("t1"), ep("e1-2", 2)),
            EpisodioSerie(2, temp("t2"), ep("e2-1", 1)),
            EpisodioSerie(2, temp("t2"), ep("e2-2", 2)),
        )
        // Por contentId (la vía del reproductor).
        val i = indiceEpisodio(serie, "e1-2", 1, 2)
        assertEquals(1, i)
        // El «siguiente» del último capítulo de T1 cae en el primero de T2: el
        // índice es plano y está ordenado por temporada, no hay salto posible.
        assertEquals("e2-1", serie[i + 1].episode.contentId)
        assertEquals(2, serie[i + 1].temporada)
        // Sin contentId conocido (otra copia del mismo capítulo): por temporada+número.
        assertEquals(2, indiceEpisodio(serie, null, 2, 1))
        // Desconocido del todo: -1 y quien llama no hace nada.
        assertEquals(-1, indiceEpisodio(serie, "no-existe", 9, 9))
        assertEquals(-1, indiceEpisodio(emptyList(), "x", 1, 1))
    }

    @Test
    fun siguienteSinVerAvanzaTrasEpisodioAdelantado() {
        val ids = listOf("e1", "e2", "e3", "e4", "e5", "e6", "e7", "e8")
        // Solo se vio el 7 completo: debe proponer el 8, no volver al 1.
        val mapa = WatchHistory.episodeProgress(listOf(progreso("e7", 1.0)))
        assertEquals("e8", WatchHistory.siguienteSinVer(ids, mapa))
    }

    @Test
    fun siguienteSinVerNoReiniciaAlPrimeroSiNoSeVieronLosAnteriores() {
        val ids = listOf("e1", "e2", "e3", "e4", "e5", "e6", "e7")
        val mapa = WatchHistory.episodeProgress(listOf(progreso("e7", 1.0)))
        // No hay e8: null (la app decide si reinicia), pero nunca e1.
        assertNull(WatchHistory.siguienteSinVer(ids, mapa))
    }

    @Test
    fun siguienteSinVerRetomaEpisodioAMediasAntesDeAvanzar() {
        val ids = listOf("e1", "e2", "e3")
        val mapa = WatchHistory.episodeProgress(
            listOf(progreso("e1", 1.0), progreso("e2", 0.5)),
        )
        assertEquals("e2", WatchHistory.siguienteSinVer(ids, mapa))
    }
}
