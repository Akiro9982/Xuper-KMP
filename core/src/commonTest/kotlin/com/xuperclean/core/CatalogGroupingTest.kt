package com.xuperclean.core

import com.xuperclean.core.model.ColumnRow
import com.xuperclean.core.model.NextColumnsData
import com.xuperclean.core.model.VodAsset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogGroupingTest {

    private fun serie(
        nombre: String,
        id: String,
        alias: String,
        tipo: String = "0",
    ) = VodAsset(
        contentId = id,
        name = nombre,
        alias = alias,
        type = tipo,
        programType = if (tipo == "0") "teleplay" else "movie",
    )

    private fun peli(id: String, nombre: String = "Peli $id") =
        VodAsset(contentId = id, name = nombre, type = "1", programType = "movie")

    private fun pelicula(
        id: String,
        nombre: String,
        alias: String? = null,
        anio: String? = null,
    ) = VodAsset(
        contentId = id,
        name = nombre,
        alias = alias,
        type = "1",
        programType = "movie",
        releaseTime = anio?.let { "$it-01-01 00:00:00" },
    )

    @Test
    fun `varias temporadas de la misma serie se convierten en una sola ficha`() {
        val entradas = listOf(
            serie("Star vs. the Forces of Evil Temp.1", "s1", "Star vs. the Forces of Evil S1"),
            serie("Star vs. the Forces of Evil Temp.2", "s2", "Star vs. the Forces of Evil S2"),
            serie("Star vs. las fuerzas del mal T3", "s3", "Star vs. the Forces of Evil S3"),
            peli("p1"),
        )
        val normalizados = CatalogGrouping.normalizeAssets(entradas)
        assertEquals(2, normalizados.size)
        assertTrue(normalizados.any { it.isSeries })
        assertEquals(1, normalizados.count { !it.isSeries })
        val serieUnica = normalizados.first { it.isSeries }
        assertTrue(serieUnica.contentId in setOf("s1", "s2", "s3"))
    }

    @Test
    fun `normalizeHome elimina repetidos en la misma fila y entre filas`() {
        val fila1 = ColumnRow(
            id = 1,
            name = "Disney Series",
            assetList = listOf(
                serie("Star vs. the Forces of Evil Temp.1", "s1", "Star vs. the Forces of Evil S1"),
                serie("Star vs. the Forces of Evil Temp.2", "s2", "Star vs. the Forces of Evil S2"),
                serie("Star vs. the Forces of Evil Temp.3", "s3", "Star vs. the Forces of Evil S3"),
                peli("p1"),
            ),
        )
        val fila2 = ColumnRow(
            id = 2,
            name = "Series repetidas",
            assetList = listOf(
                serie("Star vs. las fuerzas del mal T4", "s4", "Star vs. the Forces of Evil S4"),
                peli("p1"),
                peli("p2"),
            ),
        )
        val filaVacia = ColumnRow(id = 3, name = "Solo repetidos", assetList = listOf(peli("p2")))
        val data = NextColumnsData(recommendList = listOf(fila1, fila2, filaVacia))

        val normalizada = CatalogGrouping.normalizeHome(data)

        assertEquals(2, normalizada.recommendList.size)
        val primera = normalizada.recommendList.first()
        assertEquals("Disney Series", primera.name)
        assertEquals(1, primera.assetList.count { it.isSeries }, "la serie debe aparecer una sola vez en la fila")
        assertEquals(1, primera.assetList.count { !it.isSeries })
        assertEquals(listOf("p2"), normalizada.recommendList[1].assetList.map { it.contentId })
        val todos = normalizada.recommendList.flatMap { it.assetList }
        assertEquals(todos.size, todos.map { it.contentId }.toSet().size)
        assertEquals(3, todos.size)
    }

    @Test
    fun `normalizeAssets no fusiona titulos distintos ni peliculas`() {
        val entradas = listOf(
            serie("Un Show Más T1", "a1", "Regular Show S1"),
            serie("Un Show Más: Las Cintas Perdidas T1", "spin", "Regular Show: The Lost Tapes S1"),
            peli("p1"),
        )
        val normalizados = CatalogGrouping.normalizeAssets(entradas)
        assertEquals(3, normalizados.size)
    }

    @Test
    fun `peliculas duplicadas con mismo alias y anio se muestran una sola vez`() {
        val entradas = listOf(
            pelicula(
                "pt", "Toy Story: Esquecidos pelo Tempo",
                alias = "Toy Story That Time Forgot", anio = "2014",
            ),
            pelicula(
                "es", "Toy Story - Olvidados en el Tiempo",
                alias = "Toy Story That Time Forgot", anio = "2014",
            ),
            pelicula("otra", "Otra película", alias = "Another Movie", anio = "2014"),
        )
        val normalizados = CatalogGrouping.normalizeAssets(entradas)
        assertEquals(2, normalizados.size)
        assertEquals(listOf("pt", "otra"), normalizados.map { it.contentId })
    }

    @Test
    fun `remakes con mismo titulo pero distinto anio no se fusionan`() {
        val entradas = listOf(
            pelicula("dune-2021", "Duna", alias = "Dune", anio = "2021"),
            pelicula("dune-1985", "Dune", alias = "Dune", anio = "1985"),
            pelicula("sicario-2015", "Sicario: Tierra de Nadie", alias = "Sicario", anio = "2015"),
            pelicula("sicario-1996", "Sicario, la ley de la calle", alias = "Sicario", anio = "1996"),
        )
        val normalizados = CatalogGrouping.normalizeAssets(entradas)
        assertEquals(4, normalizados.size)
    }

    @Test
    fun `normalizeHome elimina peliculas repetidas entre filas`() {
        val peliA = pelicula("a", "Avengers: Endgame", alias = "Avengers: Endgame", anio = "2019")
        val peliB = pelicula("b", "Vingadores: Ultimato", alias = "Avengers: Endgame", anio = "2019")
        val fila1 = ColumnRow(id = 1, name = "Fila 1", assetList = listOf(peliA, peli("unica", "Única")))
        val fila2 = ColumnRow(id = 2, name = "Fila 2", assetList = listOf(peliB))
        val normalizada = CatalogGrouping.normalizeHome(NextColumnsData(recommendList = listOf(fila1, fila2)))
        assertEquals(1, normalizada.recommendList.size)
        assertEquals(listOf("a", "unica"), normalizada.recommendList.single().assetList.map { it.contentId })
    }
}
