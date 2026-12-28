package com.xuperclean.core

import com.xuperclean.core.model.VodAsset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Agrupación de temporadas tal y como las devuelve el portal (nombre con sufijo T1/T2 y alias). */
class SeriesGroupingTest {

    private fun serie(
        nombre: String,
        id: String = nombre,
        tipo: String = "0",
        alias: String? = null,
    ) = VodAsset(
        contentId = id,
        name = nombre,
        type = tipo,
        programType = if (tipo == "0") "teleplay" else "movie",
        alias = alias,
    )

    @Test
    fun `detecta la temporada del sufijo`() {
        assertEquals(1, SeriesGrouping.seasonNumber("Un Show Más T1"))
        assertEquals(2, SeriesGrouping.seasonNumber("Un show más T2"))
        assertEquals(3, SeriesGrouping.seasonNumber("Otra Serie Temporada 3"))
        assertEquals(1, SeriesGrouping.seasonNumber("Chi.: Chikyuu no Undou ni Tsuite"))
        assertEquals(1, SeriesGrouping.seasonNumber("Un show más: la película"))
    }

    @Test
    fun `la temporada tambien sale del nombre del episodio`() {
        assertEquals(2, SeriesGrouping.seasonFromEpisode("Star vs. the Forces of Evil Season 2 - 1"))
        assertEquals(2, SeriesGrouping.seasonFromEpisode("Star vs. las fuerzas del mal T2_1"))
        assertEquals(6, SeriesGrouping.seasonFromEpisode("Historias corrientes T6_1"))
        assertEquals(1, SeriesGrouping.seasonFromEpisode("ONZE: Nueva generación T1_8"))
        assertEquals(null, SeriesGrouping.seasonFromEpisode("Episodio 5"))
        assertEquals(null, SeriesGrouping.seasonFromEpisode(null))
        // Un nombre sin sufijo no finge una temporada.
        assertEquals(null, SeriesGrouping.seasonOrNull("Star vs. the Forces of Evil"))
        assertEquals(2, SeriesGrouping.seasonOrNull("Star vs. the Forces of Evil Season 2"))
    }

    @Test
    fun `detecta las variantes temp y season del portal`() {
        assertEquals(2, SeriesGrouping.seasonNumber("Master of None Temp.2"))
        assertEquals(1, SeriesGrouping.seasonNumber("Underwear Temp.1"))
        assertEquals(2, SeriesGrouping.seasonNumber("Historias corrientes T2"))
        assertEquals(6, SeriesGrouping.seasonNumber("Regular Show Season6"))
        assertEquals("master of none", SeriesGrouping.baseName("Master of None Temp.2"))
        assertEquals("Regular Show", SeriesGrouping.searchTitle("Regular Show Season2"))
    }

    @Test
    fun `el titulo base ignora mayusculas acentos y sufijo`() {
        assertEquals("un show mas", SeriesGrouping.baseName("Un Show Más T1"))
        assertEquals("un show mas", SeriesGrouping.baseName("Un show más T2"))
        // La puntuación (:) se normaliza igual que en TMDB para que el match no falle.
        assertEquals("un show mas las cintas perdidas", SeriesGrouping.baseName("Un Show Más: Las Cintas Perdidas T1"))
    }

    @Test
    fun `agrupa dos temporadas en una sola serie`() {
        val grupos = SeriesGrouping.group(
            listOf(
                serie("Un show más T2", "t2"),
                serie("Un Show Más T1", "t1"),
            ),
        )
        assertEquals(1, grupos.size)
        assertEquals("un show mas", grupos.first().baseName)
        assertEquals(listOf(1, 2), grupos.first().seasons.map { it.number })
        assertEquals(listOf("t1", "t2"), grupos.first().seasons.map { it.asset.contentId })
        assertTrue(grupos.first().isMultiSeason)
    }

    @Test
    fun `une los titulos alternos y sus temporadas por alias`() {
        // Caso real del portal: T1/T2 salen como «Un Show Más» y T3/T4 como
        // «Historias corrientes», pero todas comparten el alias «Regular Show».
        val grupos = SeriesGrouping.group(
            listOf(
                serie("Un Show Más T1", "a1", alias = "Regular Show S1"),
                serie("Un show más T2", "a2", alias = "Regular Show S2"),
                serie("Historias corrientes T3", "b3", alias = "Regular Show Season3"),
                serie("Historias corrientes T4", "b4", alias = "Regular Show Season4"),
            ),
        )
        assertEquals(1, grupos.size)
        assertEquals(listOf(1, 2, 3, 4), grupos.single().seasons.map { it.number })
        assertEquals("Un Show Más", grupos.single().displayName)
    }

    @Test
    fun `una temporada publicada con dos nombres no se repite`() {
        val grupos = SeriesGrouping.group(
            listOf(
                serie("Un show más T2", "a2", alias = "Regular Show S2"),
                serie("Historias corrientes T2", "b2", alias = "Regular Show Season2"),
            ),
        )
        assertEquals(1, grupos.size)
        assertEquals(1, grupos.single().seasons.size)
        assertEquals("a2", grupos.single().seasons.single().asset.contentId)
    }

    @Test
    fun `un spin off no se mezcla con la serie base`() {
        val grupos = SeriesGrouping.group(
            listOf(
                serie("Un Show Más T1", "t1", alias = "Regular Show S1"),
                serie(
                    "Un Show Más: Las Cintas Perdidas T1",
                    "spin",
                    alias = "Regular Show: The Lost Tapes S1",
                ),
            ),
        )
        assertEquals(2, grupos.size)
        assertFalse(grupos.any { it.seasons.size > 1 })
    }

    @Test
    fun `una pelicula no entra en el agrupado de series`() {
        val grupos = SeriesGrouping.group(
            listOf(
                serie("Un show más T2", "t2"),
                serie("Un show más: la película", "peli", tipo = "1"),
            ),
        )
        assertEquals(1, grupos.size)
        assertEquals("t2", grupos.single().cover.contentId)
    }

    @Test
    fun `temporadas de una serie concreta incluyen la actual`() {
        val actual = serie("Un show más T2", "t2")
        val temporadas = SeriesGrouping.seasonsOf(
            listOf(serie("Un Show Más T1", "t1"), serie("Otra Cosa T1", "otra")),
            actual,
        )
        assertEquals(listOf(1, 2), temporadas.map { it.number })
        assertEquals("t2", temporadas.last().asset.contentId)
    }

    @Test
    fun `pendingSearchTerms descubre el alias desde la primera temporada`() {
        // «Generación V» llega sin alias (p. ej. desde «Continuar viendo»); el portal
        // solo devuelve la T1 con el título doblado, pero esa T1 declara el alias
        // original «Gen V». Con él se buscan las demás temporadas.
        val ficha = serie("Generación V", "gv", alias = null)
        val t1 = serie("Generación V T1", "t1", alias = "Gen V S1")
        val t2 = serie("Gen V T2", "t2", alias = "Gen V S2")

        val inicial = SeriesGrouping.pendingSearchTerms(ficha)
        assertEquals(listOf("Generación V"), inicial)

        val descubiertos = SeriesGrouping.pendingSearchTerms(ficha, listOf(t1), inicial.toSet())
        assertEquals(listOf("Gen V"), descubiertos)

        val buscados = inicial.toSet() + descubiertos
        assertTrue(SeriesGrouping.pendingSearchTerms(ficha, listOf(t1, t2), buscados).isEmpty())
        assertEquals(listOf(1, 2), SeriesGrouping.seasonsOf(listOf(t1, t2), ficha).map { it.number })
    }

    @Test
    fun `pendingSearchTerms no mezcla series distintas`() {
        val ficha = serie("Generación V", "gv", alias = null)
        val otra = serie("Otra serie T1", "otra", alias = "Other Show S1")
        val terminos = SeriesGrouping.pendingSearchTerms(ficha, listOf(otra), setOf("Generación V"))
        assertTrue(terminos.isEmpty())
    }

    @Test
    fun `seasonsOf encuentra la serie por su titulo alterno`() {
        val actual = serie("Historias corrientes T3", "b3", alias = "Regular Show Season3")
        val temporadas = SeriesGrouping.seasonsOf(
            listOf(
                serie("Un Show Más T1", "a1", alias = "Regular Show S1"),
                serie("Historias corrientes T3", "b3", alias = "Regular Show Season3"),
            ),
            actual,
        )
        assertEquals(listOf(1, 3), temporadas.map { it.number })
    }

    @Test
    fun `la busqueda devuelve una ficha por serie con titulo limpio`() {
        val resultados = SeriesGrouping.searchResults(
            listOf(
                serie("Un show más T2", "a2", alias = "Regular Show S2"),
                serie("Un Show Más T1", "a1", alias = "Regular Show S1"),
                serie("Historias corrientes T3", "b3", alias = "Regular Show Season3"),
                serie("Un show más: la película", "peli", tipo = "1"),
            ),
        )
        assertEquals(2, resultados.size)
        val serieUnica = resultados.first { it.asset.isSeries }
        assertEquals("Un Show Más", serieUnica.title)
        assertEquals("a1", serieUnica.asset.contentId)
        assertEquals("Un Show Más", serieUnica.cardAsset.name)
    }

    @Test
    fun `la copia doblada da el nombre visible de la temporada`() {
        val grupos = SeriesGrouping.group(
            listOf(
                VodAsset(
                    contentId = "original",
                    name = "Star vs. the Forces of Evil Temp.2",
                    type = "0",
                    programType = "teleplay",
                    alias = "Star vs. the Forces of Evil S2",
                ),
                VodAsset(
                    contentId = "doblada",
                    name = "Star vs. las fuerzas del mal T2",
                    type = "0",
                    programType = "teleplay",
                    alias = "Star vs. the Forces of Evil S2",
                ),
            ),
        )
        assertEquals(1, grupos.size)
        val temporada = grupos.single().seasons.single()
        assertEquals("doblada", temporada.asset.contentId)
        assertEquals(listOf("original"), temporada.variantes.map { it.contentId })
        assertEquals("Star vs. las fuerzas del mal", grupos.single().displayName)
    }

    @Test
    fun `una temporada duplicada devuelve una sola ficha en la busqueda`() {
        val resultados = SeriesGrouping.searchResults(
            listOf(
                VodAsset(
                    contentId = "original",
                    name = "Star vs. the Forces of Evil Temp.2",
                    type = "0",
                    programType = "teleplay",
                    alias = "Star vs. the Forces of Evil S2",
                ),
                VodAsset(
                    contentId = "doblada",
                    name = "Star vs. las fuerzas del mal T2",
                    type = "0",
                    programType = "teleplay",
                    alias = "Star vs. the Forces of Evil S2",
                ),
            ),
        )
        assertEquals(1, resultados.size)
        assertEquals("Star vs. las fuerzas del mal", resultados.single().title)
        assertEquals("doblada", resultados.single().asset.contentId)
    }

    @Test
    fun `seasonsOf encuentra la temporada actual aunque sea una variante`() {
        val original = VodAsset(
            contentId = "original-t1",
            name = "Star vs. the Forces of Evil Temp.1",
            type = "0",
            programType = "teleplay",
            alias = "Star vs. the Forces of Evil S1",
        )
        val temporadas = SeriesGrouping.seasonsOf(
            listOf(
                original,
                serie("Star vs. las fuerzas del mal T1", "doblada-t1", alias = "Star vs. the Forces of Evil S1"),
                serie("Star vs. las fuerzas del mal T2", "doblada-t2", alias = "Star vs. the Forces of Evil S2"),
            ),
            original,
        )
        assertEquals(listOf(1, 2), temporadas.map { it.number })
        assertEquals("doblada-t1", temporadas.first().asset.contentId)
        assertEquals(listOf("original-t1"), temporadas.first().variantes.map { it.contentId })
        assertTrue(SeriesGrouping.sameSeries(original, temporadas.first().asset))
    }

    @Test
    fun `seasonOf usa el alias cuando el nombre no lleva sufijo`() {
        val asset = VodAsset(
            contentId = "x",
            name = "Star vs. the Forces of Evil",
            alias = "Star vs. the Forces of Evil S2",
            type = "0",
            programType = "teleplay",
        )
        assertEquals(2, SeriesGrouping.seasonOf(asset))
        assertEquals(1, SeriesGrouping.seasonOf(serie("Otra serie")))
    }

    @Test
    fun `la busqueda une peliculas duplicadas pero respeta remakes de distinto anio`() {
        fun peli(id: String, nombre: String, alias: String, anio: String) = VodAsset(
            contentId = id,
            name = nombre,
            alias = alias,
            type = "1",
            programType = "movie",
            releaseTime = "$anio-01-01 00:00:00",
        )
        val resultados = SeriesGrouping.searchResults(
            listOf(
                peli("ts4-br", "Toy Story 4", "Toy Story 4", "2019"),
                peli("ts4-es", "Toy Story 4", "Toy Story 4", "2019"),
                peli("dune-21", "Duna", "Dune", "2021"),
                peli("dune-85", "Dune", "Dune", "1985"),
            ),
        )
        assertEquals(3, resultados.size)
        assertEquals(listOf("ts4-br", "dune-21", "dune-85"), resultados.map { it.asset.contentId })
    }

    @Test
    fun `sin sufijo de temporada se asume una sola temporada`() {
        val grupos = SeriesGrouping.group(listOf(serie("Chi.: Chikyuu no Undou ni Tsuite", "chi")))
        assertEquals(1, grupos.single().seasons.single().number)
    }
}
