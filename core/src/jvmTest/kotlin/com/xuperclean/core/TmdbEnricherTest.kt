package com.xuperclean.core

import com.xuperclean.core.model.AssetData
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.HttpResult
import com.xuperclean.core.tmdb.TmdbCacheStore
import com.xuperclean.core.tmdb.TmdbClient
import com.xuperclean.core.tmdb.TmdbCredentials
import com.xuperclean.core.tmdb.TmdbEnricher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests del enriquecimiento TMDB sin red: cliente HTTP simulado con respuestas
 * reales de TMDB (recortadas) y almacén de caché en memoria.
 */
class TmdbEnricherTest {

    private class FakeHttp(private val rutas: MutableMap<String, String>) : HttpEngine {
        val llamadas = mutableListOf<String>()
        override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult =
            throw IllegalStateException("TMDB solo usa GET")

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
            llamadas += url
            val ruta = url
                .removePrefix("https://api.themoviedb.org/3")
                .substringBefore('?')
            val cuerpo = rutas[ruta] ?: return HttpResult(404, emptyMap(), "{}".encodeToByteArray())
            return HttpResult(200, emptyMap(), cuerpo.encodeToByteArray())
        }
    }

    private class MemoriaStore : com.xuperclean.core.tmdb.TmdbCacheStore {
        var datos: String? = null
        override fun leer(): String? = datos
        override fun guardar(json: String) { datos = json }
    }

    private fun rutasTMDB(): MutableMap<String, String> = mutableMapOf(
        "/search/tv" to """
            {"results":[{"id":1396,"name":"Breaking Bad","original_name":"Breaking Bad","first_air_date":"2008-01-20"}],"total_results":1}
        """.trimIndent(),
        "/tv/1396" to """
            {"id":1396,"name":"Breaking Bad","original_name":"Breaking Bad",
             "first_air_date":"2008-01-20","overview":"Un profesor de química diagnostica una enfermedad terminal.",
             "vote_average":8.9,"number_of_seasons":5,
             "genres":[{"id":18,"name":"Drama"},{"id":80,"name":"Crimen"}],
             "poster_path":"/1qqGWskD5Vi6plhtL7QDhgUXaME.jpg","backdrop_path":"/lxsWk43tJh2YQINE6KrIftFUyqE.jpg"}
        """.trimIndent(),
        "/tv/1396/season/5" to """
            {"_id":"abc","name":"Temporada 5","overview":"La última temporada.",
             "poster_path":"/p.jpg",
             "episodes":[
               {"episode_number":1,"name":"Grey Matter","overview":"Walt y Jesse cocinan en un RV.",
                "still_path":"/still1.jpg","air_date":"2012-07-15","vote_average":8.5},
               {"episode_number":2,"name":"5×5","overview":"Episodio dos.","still_path":null}
             ]}
        """.trimIndent(),
        "/search/movie" to """
            {"results":[{"id":27205,"title":"Inception","original_title":"Inception","release_date":"2010-07-15"}]}
        """.trimIndent(),
        "/movie/27205" to """
            {"id":27205,"title":"Origen","original_title":"Inception","release_date":"2010-07-15",
             "overview":"Un ladrón roba secretos desde los sueños.","vote_average":8.4,
             "genres":[{"id":878,"name":"Ciencia ficción"}],
             "poster_path":"/p2.jpg","backdrop_path":"/b2.jpg"}
        """.trimIndent(),
    )

    private fun asset(
        contentId: String,
        name: String,
        alias: String?,
        type: String,
        release: String? = null,
    ) = VodAsset(
        contentId = contentId, name = name, alias = alias, type = type,
        programType = if (type == "0") "teleplay" else "movie",
        releaseTime = release,
    )

    @Test
    fun consultas_prioriza_alias_sin_sufijo() {
        val enricher = TmdbEnricher(TmdbClient(FakeHttp(mutableMapOf()), TmdbCredentials("k")), null)
        val serie = asset("1", "Un Show Más T1", "Regular Show S1", "0")
        assertEquals(listOf("Regular Show", "Un Show Más"), enricher.consultasPara(serie))

        // Sin alias: searchTitle no despega el sufijo pegado («papelT1»), así que
        // la consulta va tal cual (TMDB busca difusamente).
        val sinAlias = asset("2", "La casa de papelT1", null, "0")
        assertEquals(listOf("La casa de papelT1"), enricher.consultasPara(sinAlias))
    }

    @Test
    fun elegir_acepta_coincidencia_fuerte_y_rechaza_la_debil() {
        val enricher = TmdbEnricher(TmdbClient(FakeHttp(mutableMapOf()), TmdbCredentials("k")), null)
        val exacto = com.xuperclean.core.tmdb.CandidatoTmdb(1, "Breaking Bad", "Breaking Bad", 2008)
        val ajeno = com.xuperclean.core.tmdb.CandidatoTmdb(2, "Better Call Saul", "Better Call Saul", 2015)
        assertNotNull(enricher.elegir(listOf(exacto, ajeno), "Breaking Bad", 2012))
        assertEquals(1, enricher.elegir(listOf(exacto, ajeno), "Breaking Bad", 2012)!!.id)
        // Ningún candidato se parece: no hay match (mejor datos del portal).
        assertNull(enricher.elegir(listOf(ajeno), "Breaking Bad", 2012))
    }

    @Test
    fun serie_completa_con_temporada_episodios_y_caché() = runTest {
        val rutas = rutasTMDB()
        val http = FakeHttp(rutas)
        val store = MemoriaStore()
        val enricher = TmdbEnricher(TmdbClient(http, TmdbCredentials(apiKey = "k")), store)

        val t5 = asset("bb-t5", "Breaking Bad T5", "Breaking Bad S5", "0", release = "2012-07-15")
        val info = enricher.enrich(t5)
        assertNotNull(info)
        assertEquals("Breaking Bad", info.titulo)
        assertEquals("Un profesor de química diagnostica una enfermedad terminal.", info.sinopsis)
        assertEquals(8.9, info.evaluacion)
        assertEquals(listOf("Drama", "Crimen"), info.generos)
        assertTrue(info.posterUrl!!.startsWith("https://image.tmdb.org/t/p/w500/"))
        val temporada = assertNotNull(info.temporada)
        assertEquals(5, temporada.numero)
        assertEquals(2, temporada.episodios.size)
        assertEquals("Grey Matter", temporada.episodios[0].titulo)
        assertEquals("https://image.tmdb.org/t/p/w300/still1.jpg", temporada.episodios[0].imagenUrl)
        assertNull(temporada.episodios[1].imagenUrl)

        // Persistencia: otro enricher (simulando un arranque nuevo) lee la caché
        // y no repite ninguna petición.
        val http2 = FakeHttp(rutas)
        val enricher2 = TmdbEnricher(TmdbClient(http2, TmdbCredentials("k")), store)
        // La caché se carga en el primer enrich; peek sin cargar devuelve null a propósito,
        // así que se hace un enrich que debe servirse de la caché.
        val t5b = enricher2.enrich(t5)
        assertNotNull(t5b)
        assertEquals("Breaking Bad", t5b.titulo)
        assertTrue(http2.llamadas.isEmpty(), "la caché persistida Evitó las llamadas: ${http2.llamadas}")
    }

    @Test
    fun pelicula_en_español_y_miss_cacheado() = runTest {
        val rutas = mutableMapOf(
            "/search/movie" to """{"results":[{"id":27205,"title":"Origen","original_title":"Inception","release_date":"2010-07-15"}]}""",
            "/movie/27205" to """
                {"id":27205,"title":"Origen","original_title":"Inception","release_date":"2010-07-15",
                 "overview":"Un ladrón roba secretos desde los sueños.","vote_average":8.4,
                 "genres":[],"poster_path":"/p2.jpg"}
            """.trimIndent(),
            "/search/tv" to """{"results":[]}""",
        )
        val http = FakeHttp(rutas)
        val store = MemoriaStore()
        val enricher = TmdbEnricher(TmdbClient(http, TmdbCredentials("k")), store)

        val peli = asset("inception", "Origen", "Inception", "1", release = "2010-07-15")
        val info = enricher.enrich(peli)
        assertNotNull(info)
        assertEquals("Origen", info.titulo)
        assertEquals("Inception", info.tituloOriginal)
        assertEquals(2010, info.anio)

        // Sin coincidencia: miss cacheado, sin datos.
        val ajena = asset("xyz", "Una peli inventada Zzzqx", "Zzzqx nonsense", "1")
        assertNull(enricher.enrich(ajena))
        assertTrue(store.datos!!.contains("\"miss\":true"))
    }

    @Test
    fun titulo_ligero_sin_temporada_y_completado_despues() = runTest {
        val rutas = rutasTMDB()
        val http = FakeHttp(rutas)
        val store = MemoriaStore()
        val enricher = TmdbEnricher(TmdbClient(http, TmdbCredentials("k")), store)

        val t5 = asset("bb-t5", "Breaking Bad T5", "Breaking Bad S5", "0", release = "2012-07-15")
        // Ruta ligera (tarjetas de catálogo): nada de /season/.
        val ligera = enricher.enrichTitulo(t5)
        assertNotNull(ligera)
        assertEquals("Breaking Bad", ligera!!.titulo)
        assertNull(ligera.temporada)
        assertTrue(http.llamadas.none { it.contains("/season/") }, "la ruta ligera pidió temporadas: ${http.llamadas}")

        // La ficha completa reutiliza la caché y solo pide la temporada.
        val completa = enricher.enrich(t5)
        assertNotNull(completa)
        assertEquals(5, completa!!.temporada!!.numero)
        assertTrue(http.llamadas.last().contains("/season/5"))
    }

    @Test
    fun credenciales_desde_archivo() {
        val creds = TmdbCredentials.desdeTexto("""{"apiKey":"abc","accessToken":"tok","language":"es-ES"}""")
        assertNotNull(creds)
        assertEquals("abc", creds.apiKey)
        assertEquals("tok", creds.accessToken)
        assertEquals("es-ES", creds.language)
        assertTrue(creds.habilitado)
        // Vacías: no habilita.
        assertNull(TmdbCredentials.desdeTexto("{}"))
        assertFalseHabilitado(TmdbCredentials.desdeTexto("""{"apiKey":"","accessToken":""}"""))
    }

    @Test
    fun titulo_visible_usa_traduccion_y_conserva_portal_si_tmdb_no_traduce() {
        val traducido = com.xuperclean.core.tmdb.TmdbInfo(
            tmdbId = 27205, serie = false, titulo = "Origen", tituloOriginal = "Inception",
        )
        assertEquals("Origen", traducido.tituloVisible("Inception T1"))

        // TMDB devolvió el título original (sin traducción es-*): manda el portal.
        val sinTraduccion = com.xuperclean.core.tmdb.TmdbInfo(
            tmdbId = 1463182, serie = false,
            titulo = "A Wisconsin Christmas Pie", tituloOriginal = "A Wisconsin Christmas Pie",
        )
        assertEquals("Navidad con pastel de cerezas", sinTraduccion.tituloVisible("Navidad con pastel de cerezas"))

        // Mismo título en ambos: se limpia el sufijo de temporada del portal.
        val igual = com.xuperclean.core.tmdb.TmdbInfo(
            tmdbId = 1396, serie = true, titulo = "Breaking Bad", tituloOriginal = "Breaking Bad",
        )
        assertEquals("Breaking Bad", igual.tituloVisible("Breaking Bad T1"))
        assertEquals("Breaking Bad", igual.tituloVisible("Breaking Bad"))
    }

    @Test
    fun serie_con_titulo_solo_en_alternativos_y_anio_distinto() = runTest {
        // Caso Nagatoro: TMDB solo trae el nombre en inglés mayúsculas y el
        // original_name en japonés; el romaji del portal («Ijiranaide, Nagatoro-san»)
        // está en alternative_titles. La T2 del portal es de 2023 y TMDB data la
        // serie en 2021: el fallback no depende del año.
        val rutas = mutableMapOf(
            "/search/tv" to """
                {"results":[{"id":105556,"name":"DON'T TOY WITH ME, MISS NAGATORO",
                  "original_name":"イジらないで、長瀞さん","first_air_date":"2021-04-11"}],"total_results":1}
            """.trimIndent(),
            "/tv/105556/alternative_titles" to """
                {"id":105556,"results":[
                  {"iso_3166_1":"ES","title":"No juegues conmigo, señorita Nagatoro","type":""},
                  {"iso_3166_1":"JP","title":"Ijiranaide, Nagatoro-san","type":""},
                  {"iso_3166_1":"JP","title":"Ijiranaide, Nagatoro-san 2nd Attack","type":""}
                ]}
            """.trimIndent(),
            "/tv/105556" to """
                {"id":105556,"name":"DON'T TOY WITH ME, MISS NAGATORO","original_name":"イジらないで、長瀞さん",
                 "first_air_date":"2021-04-11","overview":"Una estudiante se burla de su compañero.",
                 "vote_average":8.2,"number_of_seasons":2,"genres":[],
                 "poster_path":"/p.jpg","backdrop_path":"/b.jpg"}
            """.trimIndent(),
            "/tv/105556/season/1" to """
                {"name":"Temporada 1","overview":"","poster_path":null,
                 "episodes":[{"episode_number":1,"name":"Eres un poco... / ¿No vas a enfadarte?",
                   "overview":"Primer episodio.","still_path":"/s1.jpg"}]}
            """.trimIndent(),
            "/tv/105556/season/2" to """
                {"name":"Temporada 2","overview":"","poster_path":null,
                 "episodes":[{"episode_number":1,"name":"Si tú y yo somos íntimos~",
                   "overview":"Segunda temporada.","still_path":"/s2.jpg"}]}
            """.trimIndent(),
        )
        val http = FakeHttp(rutas)
        val enricher = TmdbEnricher(TmdbClient(http, TmdbCredentials("k")), MemoriaStore())

        val t2 = asset("nag-t2", "Ijiranaide,Nagatoro-san T2", "Ijiranaide, Nagatoro-san S2", "0", release = "2023-01-01")
        val info = enricher.enrich(t2)
        assertNotNull(info)
        assertEquals(105556, info.tmdbId)
        val temporada = assertNotNull(info.temporada)
        assertEquals(2, temporada.numero)
        assertEquals("Si tú y yo somos íntimos~", temporada.episodios.single().titulo)
        assertEquals("https://image.tmdb.org/t/p/w300/s2.jpg", temporada.episodios.single().imagenUrl)

        // Un título alternativo que no coincide exacto no acepta la ficha.
        val otra = asset("xyz", "Otra Serie Distinta T1", null, "0")
        assertNull(enricher.enrich(otra))
    }

    @Test
    fun fallback_alternativos_exige_coincidencia_exacta() = runTest {
        val rutas = mutableMapOf(
            "/tv/105556/alternative_titles" to """
                {"id":105556,"results":[
                  {"iso_3166_1":"JP","title":"Ijiranaide, Nagatoro-san"},
                  {"iso_3166_1":"JP","title":"Ijiranaide, Nagatoro-san 2nd Attack"}
                ]}
            """.trimIndent(),
        )
        val enricher = TmdbEnricher(TmdbClient(FakeHttp(rutas), TmdbCredentials("k")), null)
        val candidato = com.xuperclean.core.tmdb.CandidatoTmdb(105556, "DON'T TOY WITH ME, MISS NAGATORO", "イジらないで、長瀞さん", 2021)
        // T1: el rótulo del portal con el espacio tras la coma normaliza igual.
        assertEquals(105556, enricher.elegirPorTituloAlternativo(listOf(candidato), "Ijiranaide,Nagatoro-san")!!.id)
        // La T2 del portal coincide con el alternativo completo.
        assertEquals(105556, enricher.elegirPorTituloAlternativo(listOf(candidato), "Ijiranaide, Nagatoro-san 2nd Attack")!!.id)
        // Parcial: no basta con parecerse.
        assertNull(enricher.elegirPorTituloAlternativo(listOf(candidato), "Ijiranaide"))
        assertNull(enricher.elegirPorTituloAlternativo(listOf(candidato), "Nagatoro"))
    }

    @Test
    fun cache_de_version_anterior_se_descarta_y_se_rebuscac_como_nueva() = runTest {
        // Caché tal como la escribía la versión sin `version` (v1): un «miss» de
        // Nagatoro y una búsqueda previa apuntando a un id equivocado.
        val rutas = rutasTMDB()
        val vieja = """{"items":{"nag-t1":{"en":"${System.currentTimeMillis()}","miss":true}},"busquedas":{"tv:Breaking Bad":{"en":"${System.currentTimeMillis()}","id":999999,"nombre":"Otro"}}}"""
        val store = MemoriaStore().apply { datos = vieja }
        val http = FakeHttp(rutas)
        val enricher = TmdbEnricher(TmdbClient(http, TmdbCredentials("k")), store)

        // El miss viejo ya no bloquea: se vuelve a buscar en TMDB.
        val info = enricher.enrich(asset("nag-t1", "Breaking Bad T5", "Breaking Bad S5", "0", release = "2012-07-15"))
        assertNotNull(info)
        assertEquals("Breaking Bad", info.titulo)
        // La búsqueda previa (id 999999) tampoco se reutiliza: se pidió /search/tv.
        assertTrue(http.llamadas.any { it.contains("/search/tv") }, "no rebuscó: ${http.llamadas}")
        assertEquals(TmdbEnricher.CACHE_VERSION, TmdbEnricher.JSON.parseToJsonElement(store.datos!!).let {
            (it as kotlinx.serialization.json.JsonObject)["version"]!!.toString().trim('"').toInt()
        })
        assertTrue(!store.datos!!.contains("999999"), "conservó la búsqueda vieja: ${store.datos}")
    }

    @Test
    fun cache_vacia_de_version_anterior_se_reescribe_sin_archivo_de_miss() = runTest {
        val vieja = """{"items":{"nag-t1":{"en":"1","miss":true}},"busquedas":{}}"""
        val store = MemoriaStore().apply { datos = vieja }
        val rutas = mutableMapOf("/search/tv" to """{"results":[]}""")
        val enricher = TmdbEnricher(TmdbClient(FakeHttp(rutas), TmdbCredentials("k")), store)
        assertNull(enricher.enrich(asset("nag-t1", "Serie Inexistente Zz", null, "0")))
        // Tras la primera pasada la caché es de la versión actual y sin el miss viejo.
        val json = kotlinx.serialization.json.Json.parseToJsonElement(store.datos!!) as kotlinx.serialization.json.JsonObject
        assertEquals(TmdbEnricher.CACHE_VERSION.toString(), json["version"]!!.toString().trim('"'))
    }

    private fun assertFalseHabilitado(creds: TmdbCredentials?) {
        assertTrue(creds == null || !creds.habilitado)
    }
}