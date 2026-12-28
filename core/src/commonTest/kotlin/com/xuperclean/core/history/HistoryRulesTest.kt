package com.xuperclean.core.history

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HistoryRulesTest {

    private var ids = 0
    private fun nuevoId(): String = "t${++ids}"

    private fun serie(
        titulo: String = "Star vs. las fuerzas del mal",
        alias: String? = null,
        assetId: String = "season-1",
        temporada: Int? = 1,
        episodio: Int? = 1,
        episodioId: String = "ep-s1-1",
        tituloEpisodio: String? = null,
        tmdbId: Int? = null,
    ) = EpisodeIdentity(
        titleKind = HistoryKind.SERIES,
        title = titulo,
        originalTitle = alias,
        tmdbId = tmdbId,
        assetIds = listOf(assetId),
        seasonNumber = temporada,
        episodeNumber = episodio,
        episodeId = episodioId,
        episodeTitle = tituloEpisodio,
    )

    private fun pelicula(
        titulo: String = "Peli",
        assetId: String = "p1",
        duracion: Long = 3_600_000L,
    ) = EpisodeIdentity(
        titleKind = HistoryKind.MOVIE,
        title = titulo,
        assetIds = listOf(assetId),
        episodeId = assetId,
    )

    private fun guardar(
        data: HistoryData,
        identity: EpisodeIdentity,
        pos: Long,
        dur: Long,
        fin: Boolean = false,
        host: String? = null,
        ahora: Long = 1_000L,
    ): HistoryData = HistoryRules.recordProgress(
        data = data,
        identity = identity,
        positionMs = pos,
        durationMs = dur,
        reachedEnd = fin,
        sourceHost = host,
        nowMs = ahora,
        newTitleId = { nuevoId() },
    )

    @Test
    fun `umbrales de registro reanudación y visto`() {
        assertFalse(HistoryRules.isWatchedByThreshold(0L, 1_000L))
        assertFalse(HistoryRules.isWatchedByThreshold(60_000L, 0L))
        assertFalse(HistoryRules.isWatchedByThreshold(10_000L, 3_600_000L))
        assertFalse(HistoryRules.isResumable(10_000L, 3_600_000L))
        assertTrue(HistoryRules.isResumable(30_000L, 3_600_000L))
        assertTrue(HistoryRules.isResumable(60_000L, 3_600_000L))
        // 95 % de una hora: visto.
        assertTrue(HistoryRules.isWatchedByThreshold(3_420_000L, 3_600_000L))
        assertFalse(HistoryRules.isResumable(3_420_000L, 3_600_000L))
        // Episodio corto (5 min): el último minuto lo marca visto aunque no llegue al 95 %.
        assertTrue(HistoryRules.isWatchedByThreshold(240_000L, 300_000L))
        assertFalse(HistoryRules.isWatchedByThreshold(239_000L, 300_000L))
        // Un toque accidental no crea historial ni cambia el objeto.
        val vacio = HistoryData()
        val sinCambios = guardar(vacio, pelicula(), pos = 10_000L, dur = 3_600_000L)
        assertTrue(sinCambios.titles.isEmpty())
        assertSame(vacio, sinCambios)
    }

    @Test
    fun `un episodio visto no se retoma al 95 por ciento`() {
        val visto = HistoryEpisode(
            titleId = "t1",
            key = "s1e1",
            positionMs = 96L,
            durationMs = 100L,
            completed = true,
        )
        assertEquals(0L, HistoryRules.resumePositionMs(visto))
        val aMedias = visto.copy(positionMs = 60_000L, durationMs = 3_600_000L, completed = false)
        assertEquals(60_000L, HistoryRules.resumePositionMs(aMedias))
        val casiVisto = aMedias.copy(positionMs = 3_500_000L)
        assertEquals(0L, HistoryRules.resumePositionMs(casiVisto))
        assertEquals(0L, HistoryRules.resumePositionMs(aMedias.copy(positionMs = 10_000L)))
    }

    @Test
    fun `una serie tiene una sola ficha aunque cambie de temporada o de copia`() {
        var data = HistoryData()
        data = guardar(
            data,
            serie(titulo = "Star vs. las fuerzas del mal T1", assetId = "copiaT1", temporada = 1, episodio = 1, episodioId = "ep-t1-1"),
            pos = 60_000L, dur = 1_360_000L, ahora = 1_000L,
        )
        data = guardar(
            data,
            serie(titulo = "Star vs. las fuerzas del mal T2", assetId = "copiaT2", temporada = 2, episodio = 1, episodioId = "ep-t2-1"),
            pos = 50_000L, dur = 1_360_000L, ahora = 2_000L,
        )
        assertEquals(1, data.titles.size)
        val titulo = data.titles.single()
        // La temporada del título no cambia la ficha: el nombre queda limpio.
        assertEquals("Star vs. las fuerzas del mal T2", titulo.title)
        assertTrue("copiaT1" in titulo.assetIds && "copiaT2" in titulo.assetIds)
        val eps = HistoryRules.episodesFor(data, titulo.id)
        assertEquals(listOf("s1e1", "s2e1"), eps.map { it.key })
        assertEquals(listOf("ep-t1-1", "ep-t2-1"), eps.map { it.episodeIds.single() })

        // Otra copia de la misma temporada: actualiza el mismo episodio, no crea otro.
        data = guardar(
            data,
            serie(titulo = "Star vs. las fuerzas del mal T2", assetId = "copiaT2-b", temporada = 2, episodio = 1, episodioId = "ep-t2-1-alt"),
            pos = 70_000L, dur = 1_360_000L, ahora = 3_000L,
        )
        assertEquals(1, data.titles.size)
        assertEquals(2, data.episodes.size)
        val ep2 = HistoryRules.episodesFor(data, titulo.id).last()
        assertEquals(70_000L, ep2.positionMs)
        assertEquals(listOf("ep-t2-1", "ep-t2-1-alt"), ep2.episodeIds)
    }

    @Test
    fun `el doblaje y el original se unen por alias y tmdb`() {
        var data = HistoryData()
        data = guardar(
            data,
            serie(titulo = "Star vs. the Forces of Evil", assetId = "en-1", episodioId = "en-e1", tmdbId = 1234),
            pos = 60_000L, dur = 1_360_000L, ahora = 1_000L,
        )
        data = guardar(
            data,
            serie(titulo = "Star vs. las fuerzas del mal", alias = "Star vs. the Forces of Evil", assetId = "es-1", episodioId = "es-e1", tmdbId = 1234),
            pos = 70_000L, dur = 1_360_000L, ahora = 2_000L,
        )
        assertEquals(1, data.titles.size)
        assertEquals("Star vs. las fuerzas del mal", data.titles.single().title)
        // También por alias aunque no venga TMDB.
        var sinTmdb = HistoryData()
        sinTmdb = guardar(sinTmdb, serie(titulo = "Un Show Más T1", alias = "Regular Show S1", assetId = "a1"), 60_000L, 1_360_000L)
        sinTmdb = guardar(sinTmdb, serie(titulo = "Historias corrientes T3", alias = "Regular Show S3", assetId = "a3", temporada = 3, episodioId = "a3e1"), 60_000L, 1_360_000L)
        assertEquals(1, sinTmdb.titles.size)
        assertEquals(2, sinTmdb.episodes.size)
    }

    @Test
    fun `si hay ambigüedad no se une una serie con otra`() {
        // Dos fichas ya existentes con el mismo título normalizado (por ejemplo, de una
        // importación antigua). Una entrada nueva sin id ni TMDB no debe elegir una al azar.
        val data = HistoryData(
            titles = listOf(
                HistoryTitle(
                    id = "t1", kind = HistoryKind.SERIES, title = "Serie",
                    assetIds = listOf("a"), identityKeys = listOf("serie"),
                ),
                HistoryTitle(
                    id = "t2", kind = HistoryKind.SERIES, title = "Serie",
                    assetIds = listOf("b"), identityKeys = listOf("serie"),
                ),
            ),
        )
        val nueva = guardar(data, serie(titulo = "Serie", assetId = "c", episodioId = "e3"), 60_000L, 1_360_000L)
        assertEquals(3, nueva.titles.size)
        // La entrada nueva no reemplaza ni modifica las dos ambiguas.
        assertEquals(2, nueva.titles.count { it.id == "t1" || it.id == "t2" })
        // Serie y película con el mismo título tampoco se mezclan.
        val conPeli = guardar(nueva, pelicula(titulo = "Serie", assetId = "p9"), 60_000L, 3_600_000L)
        assertEquals(4, conPeli.titles.size)
        assertEquals(1, conPeli.titles.count { it.kind == HistoryKind.MOVIE })
    }

    @Test
    fun `un episodio renumerado con otro título no sobrescribe al anterior`() {
        var data = HistoryData()
        data = guardar(
            data,
            serie(assetId = "t1", temporada = 1, episodio = 1, episodioId = "id-a", tituloEpisodio = "Piloto"),
            pos = 60_000L, dur = 1_500_000L,
        )
        val antes = data.episodes.single()
        data = guardar(
            data,
            serie(assetId = "t1", temporada = 1, episodio = 1, episodioId = "id-b", tituloEpisodio = "Otro episodio"),
            pos = 80_000L, dur = 1_500_000L,
        )
        assertEquals(1, data.titles.size)
        assertEquals(2, data.episodes.size)
        val original = data.episodes.first { it.episodeIds.contains("id-a") }
        assertEquals(antes.positionMs, original.positionMs)
        assertEquals("Piloto", original.episodeTitle)
        assertTrue(data.episodes.any { it.key == "s1e1#id-b" && it.episodeTitle == "Otro episodio" })
    }

    @Test
    fun `el host se guarda solo como nombre`() {
        var data = guardar(
            HistoryData(),
            pelicula(),
            pos = 60_000L, dur = 3_600_000L,
            host = "https://user:pass@CDN.Example.com:8443/video.ts?token=secreto#t",
        )
        assertEquals("cdn.example.com", data.episodes.single().sourceHost)
        assertFalse(data.episodes.single().sourceHost.orEmpty().contains("secreto"))
        // Un aviso sin host no borra el último host conocido.
        data = guardar(data, pelicula(), pos = 90_000L, dur = 3_600_000L, host = null, ahora = 2_000L)
        assertEquals("cdn.example.com", data.episodes.single().sourceHost)
        assertNull(HistoryRules.sanitizeSourceHost("   "))
        assertEquals("cdn.example.com", HistoryRules.sanitizeSourceHost("cdn.example.com/path?x=1"))
    }

    @Test
    fun `no hay tope de entradas`() {
        var data = HistoryData()
        repeat(60) { i ->
            data = guardar(data, pelicula(titulo = "Peli $i", assetId = "p$i"), 60_000L, 3_600_000L, ahora = 1_000L + i)
        }
        assertEquals(60, data.titles.size)
        assertEquals(60, data.episodes.size)
    }

    @Test
    fun `el orden usa la secuencia y no el reloj`() {
        var data = HistoryData()
        data = guardar(data, pelicula(titulo = "A", assetId = "a"), 60_000L, 3_600_000L, ahora = 10_000L)
        data = guardar(data, pelicula(titulo = "B", assetId = "b"), 60_000L, 3_600_000L, ahora = 500L)
        val continuar = HistoryRules.continueWatching(data)
        assertEquals(listOf("B", "A"), continuar.map { it.title.title })
        assertTrue(data.titles.first { it.title == "B" }.lastActivitySeq > data.titles.first { it.title == "A" }.lastActivitySeq)
    }

    @Test
    fun `continuar viendo tiene una entrada por serie y muestra el último en curso`() {
        var data = HistoryData()
        data = guardar(data, serie(assetId = "t1", temporada = 1, episodio = 1, episodioId = "e1"), 60_000L, 1_500_000L, ahora = 1_000L)
        data = guardar(data, serie(assetId = "t1", temporada = 1, episodio = 2, episodioId = "e2"), 70_000L, 1_500_000L, ahora = 2_000L)
        data = guardar(data, pelicula(titulo = "Peli", assetId = "p1"), 80_000L, 3_600_000L, ahora = 3_000L)
        val continuar = HistoryRules.continueWatching(data)
        assertEquals(2, continuar.size)
        assertEquals("Peli", continuar.first().title.title)
        val serie = continuar.first { it.title.kind == HistoryKind.SERIES }
        assertEquals(1, data.titles.count { it.kind == HistoryKind.SERIES })
        assertEquals("e2", serie.episode?.episodeIds?.single())
        assertEquals(70_000L, serie.positionMs)
        // Un episodio terminado sale de «Continuar viendo».
        val terminada = HistoryRules.recordProgress(
            data, serie(assetId = "t1", temporada = 1, episodio = 2, episodioId = "e2"),
            1_450_000L, 1_500_000L, reachedEnd = true, nowMs = 4_000L, newTitleId = { nuevoId() },
        )
        assertFalse(HistoryRules.continueWatching(terminada).any { it.title.kind == HistoryKind.SERIES })
    }

    @Test
    fun `el siguiente conocido se muestra a cero y se limpia al empezar`() {
        var data = HistoryData()
        data = guardar(data, serie(temporada = 1, episodio = 1, episodioId = "e1"), 1_450_000L, 1_500_000L, fin = true, ahora = 1_000L)
        val titleId = data.titles.single().id
        data = HistoryRules.setUpNext(
            data,
            titleId,
            HistoryNextEpisode(seasonNumber = 1, episodeNumber = 2, episodeId = "e2"),
            nowMs = 2_000L,
        )
        val siguiente = HistoryRules.continueWatching(data).single()
        assertTrue(siguiente.startsFromZero)
        assertNull(siguiente.episode)
        assertEquals(0L, siguiente.positionMs)
        assertEquals(2, siguiente.next?.episodeNumber)

        // Con solo 20 s todavía no se reanuda: la tarjeta sigue ofreciendo el E2 a 0.
        data = guardar(data, serie(temporada = 1, episodio = 2, episodioId = "e2"), 20_000L, 1_500_000L, ahora = 3_000L)
        val temprano = HistoryRules.continueWatching(data).single()
        assertTrue(temprano.startsFromZero)
        assertNull(temprano.episode)
        assertEquals(2, temprano.next?.episodeNumber)
        assertNotNull(data.titles.single().upNext)

        // Al pasar de 30 s desaparece el aviso y queda el episodio en curso.
        data = guardar(data, serie(temporada = 1, episodio = 2, episodioId = "e2"), 40_000L, 1_500_000L, ahora = 4_000L)
        val enCurso = HistoryRules.continueWatching(data).single()
        assertNotNull(enCurso.episode)
        assertFalse(enCurso.startsFromZero)
        assertEquals(40_000L, enCurso.positionMs)
        assertNull(data.titles.single().upNext)

        // Un siguiente que ya estaba visto no se ofrece.
        var vistos = HistoryData()
        vistos = guardar(vistos, serie(temporada = 1, episodio = 1, episodioId = "e1"), 1_450_000L, 1_500_000L, fin = true)
        vistos = guardar(vistos, serie(temporada = 1, episodio = 2, episodioId = "e2"), 1_450_000L, 1_500_000L, fin = true, ahora = 2_000L)
        val idVistos = vistos.titles.single().id
        vistos = HistoryRules.setUpNext(
            vistos, idVistos,
            HistoryNextEpisode(seasonNumber = 1, episodeNumber = 2, episodeId = "e2"),
            nowMs = 3_000L,
        )
        assertTrue(HistoryRules.continueWatching(vistos).isEmpty())
    }

    @Test
    fun `el siguiente no visto cruza temporadas y respeta lo a medias`() {
        val disponibles = listOf(
            EpisodeCandidate(1, 1, "e1", "Uno"),
            EpisodeCandidate(1, 2, "e2", "Dos"),
            EpisodeCandidate(2, 1, "e3", "Tres"),
            EpisodeCandidate(2, 2, "e4", "Cuatro"),
        )
        fun dataCon(vararg pares: Triple<Int, Int, Long>): HistoryData {
            var data = HistoryData()
            pares.forEachIndexed { index, (temporada, numero, pos) ->
                data = guardar(
                    data,
                    serie(titulo = "Serie", temporada = temporada, episodio = numero, episodioId = "e${temporada}-$numero"),
                    pos = pos, dur = 1_500_000L, ahora = 1_000L + index,
                )
            }
            return data
        }
        // Sin historial: el primero.
        assertEquals("e1", HistoryRules.nextUnseen(disponibles, emptyList())?.episodeId)
        // S1E1 visto: avanza a S1E2.
        val soloE1 = listOf(
            HistoryEpisode(
                "x", "s1e1", 1, 1, listOf("e1"),
                positionMs = 1_450_000L, durationMs = 1_500_000L, completed = true,
            ),
        )
        assertEquals("e2", HistoryRules.nextUnseen(disponibles, soloE1)?.episodeId)
        // S1E2 a medias: se retoma antes de avanzar.
        assertEquals("e2", HistoryRules.nextUnseen(disponibles, dataCon(Triple(1, 2, 60_000L)).episodes)?.episodeId)
        // S1E1 y S1E2 vistos: cruza a la T2, E1.
        val dosVistos = dataCon(
            Triple(1, 1, 1_450_000L),
            Triple(1, 2, 1_450_000L),
        ).let { d ->
            d.copy(episodes = d.episodes.map { it.copy(completed = true) })
        }
        assertEquals("e3", HistoryRules.nextUnseen(disponibles, dosVistos.episodes)?.episodeId)
        // Todo visto: no ofrece nada.
        val todos = dataCon(
            Triple(1, 1, 1_450_000L), Triple(1, 2, 1_450_000L),
            Triple(2, 1, 1_450_000L), Triple(2, 2, 1_450_000L),
        ).let { d -> d.copy(episodes = d.episodes.map { it.copy(completed = true) }) }
        assertNull(HistoryRules.nextUnseen(disponibles, todos.episodes))
        assertNull(HistoryRules.nextUnseen(emptyList(), todos.episodes))
        // Ver adelantado el S2E1 no reinicia al S1E1: propone el S2E2.
        val adelantado = dataCon(Triple(2, 1, 1_450_000L)).let { d ->
            d.copy(episodes = d.episodes.map { it.copy(completed = true) })
        }
        assertEquals("e4", HistoryRules.nextUnseen(disponibles, adelantado.episodes)?.episodeId)
    }

    @Test
    fun `marcar visto no visto y borrar`() {
        var data = HistoryData()
        data = guardar(data, serie(temporada = 1, episodio = 1, episodioId = "e1"), 60_000L, 1_500_000L)
        data = guardar(data, serie(temporada = 1, episodio = 2, episodioId = "e2"), 70_000L, 1_500_000L, ahora = 2_000L)
        val titleId = data.titles.single().id

        val visto = HistoryRules.markWatched(data, titleId, "s1e1", nowMs = 3_000L)
        val ep1 = visto.episodes.first { it.key == "s1e1" }
        assertTrue(ep1.completed)
        assertEquals(1_500_000L, ep1.positionMs)
        assertEquals(3_000L, ep1.completedAt)
        assertEquals(0L, HistoryRules.resumePositionMs(ep1))

        // Marcar no visto borra el avance del episodio pero conserva la serie y el otro.
        val noVisto = HistoryRules.markUnwatched(visto, titleId, "s1e1")
        assertEquals(1, noVisto.titles.size)
        assertEquals(listOf("s1e2"), noVisto.episodes.map { it.key })
        assertEquals("s1e2", HistoryRules.continueWatching(noVisto).single().episode?.key)

        // Borrar el último episodio deja la serie sin ficha huérfana.
        val sinNada = HistoryRules.removeEpisode(noVisto, titleId, "s1e2")
        assertTrue(sinNada.titles.isEmpty())
        assertTrue(sinNada.episodes.isEmpty())

        // Marcar visto un episodio que aún no existía lo crea terminado.
        val desdeFicha = HistoryRules.markEpisodeWatched(
            HistoryData(),
            serie(temporada = 2, episodio = 4, episodioId = "e24"),
            durationMs = 1_500_000L,
            nowMs = 4_000L,
            newTitleId = { "t-nuevo" },
        )
        val creado = desdeFicha.episodes.single()
        assertTrue(creado.completed)
        assertEquals(1_500_000L, creado.positionMs)
        assertEquals("t-nuevo", desdeFicha.titles.single().id)
        assertTrue(HistoryRules.continueWatching(desdeFicha).isEmpty())
        assertTrue(HistoryRules.removeTitle(desdeFicha, "t-nuevo").titles.isEmpty())
    }

    @Test
    fun `registrar dos veces el mismo episodio no duplica`() {
        var data = HistoryData()
        data = guardar(data, serie(episodioId = "e1"), 60_000L, 1_500_000L, ahora = 1_000L)
        data = guardar(data, serie(episodioId = "e1"), 120_000L, 1_500_000L, ahora = 2_000L)
        assertEquals(1, data.titles.size)
        assertEquals(1, data.episodes.size)
        assertEquals(120_000L, data.episodes.single().positionMs)
        assertEquals(2, data.revision)
        assertEquals(1_000L, data.episodes.single().startedAt)
        assertEquals(2_000L, data.episodes.single().lastWatchedAt)
    }
}
