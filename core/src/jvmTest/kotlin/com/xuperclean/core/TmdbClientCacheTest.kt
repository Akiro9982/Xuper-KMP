package com.xuperclean.core

import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.HttpResult
import com.xuperclean.core.tmdb.TmdbCache
import com.xuperclean.core.tmdb.TmdbCacheStore
import com.xuperclean.core.tmdb.TmdbClient
import com.xuperclean.core.tmdb.TmdbCredentials
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cliente TMDB: idiomas, reintentos, timeout, concurrencia, dedupe y caché. */
class TmdbClientCacheTest {

    private class FakeHttp(
        private val responder: suspend (url: String, headers: Map<String, String>) -> HttpResult,
    ) : HttpEngine {
        val llamadas = mutableListOf<String>()
        override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult =
            throw IllegalStateException("TMDB solo usa GET")

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
            synchronized(llamadas) { llamadas += url }
            return responder(url, headers)
        }
    }

    private class MemoriaStore : TmdbCacheStore {
        var datos: String? = null
        override fun leer(): String? = datos
        override fun guardar(json: String) { datos = json }
    }

    private fun ok(json: String) = HttpResult(200, emptyMap(), json.encodeToByteArray())

    private fun peliculaJson(titulo: String?, overview: String?) = """
        {"id":1,"title":${if (titulo == null) "null" else "\"$titulo\""},
         "original_title":"Original","release_date":"2010-01-01",
         "overview":${if (overview == null) "null" else "\"$overview\""},
         "vote_average":8.0,"genres":[],"poster_path":"/p.jpg"}
    """.trimIndent()

    private fun idioma(url: String): String =
        url.substringAfter("language=", "").substringBefore('&')

    @Test
    fun respaldo_en_us_cuando_falta_texto_o_campo() = runTest {
        val http = FakeHttp { url, _ ->
            when {
                idioma(url) == "es-MX" -> ok(
                    peliculaJson("Origen", null).replace(
                        "\"original_title\":\"Original\"",
                        "\"original_title\":null",
                    ),
                )
                idioma(url) == "en-US" -> ok(
                    peliculaJson("Origen", "A thief steals secrets from dreams.").replace(
                        "\"original_title\":\"Original\"",
                        "\"original_title\":\"Inception\"",
                    ),
                )
                else -> HttpResult(404, emptyMap(), "{}".encodeToByteArray())
            }
        }
        val client = TmdbClient(
            http,
            TmdbCredentials("k"),
            cache = TmdbCache(store = MemoriaStore()),
            retryDelayMs = 0,
        )
        val info = assertNotNull(client.pelicula(1))
        assertEquals("Origen", info.titulo)
        assertEquals("A thief steals secrets from dreams.", info.sinopsis)
        assertEquals("Inception", info.tituloOriginal)
        assertTrue(http.llamadas.any { idioma(it) == "es-MX" })
        assertTrue(http.llamadas.any { idioma(it) == "en-US" })

        // La segunda lectura sale de la caché unificada: no hay más peticiones.
        val antes = http.llamadas.size
        assertNotNull(client.pelicula(1))
        assertEquals(antes, http.llamadas.size)
    }

    @Test
    fun reintenta_429_y_5xx_con_espera_y_devuelve_la_ficha() = runTest {
        var intentos = 0
        val http = FakeHttp { _, _ ->
            intentos++
            when (intentos) {
                1 -> HttpResult(429, emptyMap(), "{}".encodeToByteArray())
                2 -> HttpResult(503, emptyMap(), "{}".encodeToByteArray())
                else -> ok(peliculaJson("Origen", "Sinopsis"))
            }
        }
        val client = TmdbClient(http, TmdbCredentials("k"), retryDelayMs = 0, maxAttempts = 3)
        val info = assertNotNull(client.pelicula(1))
        assertEquals("Origen", info.titulo)
        assertEquals(3, intentos)
    }

    @Test
    fun corta_por_timeout_sin_esperar_para_siempre() = runTest {
        val http = FakeHttp { _, _ ->
            delay(10_000)
            ok(peliculaJson("Tarde", "Sinopsis"))
        }
        val client = TmdbClient(http, TmdbCredentials("k"), retryDelayMs = 0, timeoutMs = 50)
        assertNull(client.pelicula(1))
    }

    @Test
    fun un_solo_limite_de_concurrencia() = runTest {
        var activos = 0
        var maximo = 0
        val http = FakeHttp { url, _ ->
            activos++
            if (activos > maximo) maximo = activos
            delay(30)
            activos--
            val id = url.substringAfter("/movie/").substringBefore('?')
            ok(
                """{"id":$id,"title":"Peli $id","original_title":"Peli $id",
                    "release_date":"2010-01-01","overview":"Sinopsis","vote_average":8.0,
                    "genres":[],"poster_path":"/p.jpg"}""",
            )
        }
        val client = TmdbClient(http, TmdbCredentials("k"), retryDelayMs = 0)
        val resultados = (1..8).map { id -> async { client.pelicula(id) } }.awaitAll()
        assertTrue(resultados.all { it != null })
        assertTrue(maximo <= TmdbClient.MAX_CONCURRENT, "concurrencia máxima: $maximo")
        assertTrue(maximo >= 2, "la prueba debe usar paralelo real: $maximo")
    }

    @Test
    fun agrupa_peticiones_identicas_en_vuelo() = runTest {
        var llamadas = 0
        val http = FakeHttp { _, _ ->
            llamadas++
            delay(30)
            ok(peliculaJson("Origen", "Sinopsis"))
        }
        val client = TmdbClient(http, TmdbCredentials("k"), retryDelayMs = 0)
        val resultados = (1..4).map { async { client.pelicula(1) } }.awaitAll()
        assertTrue(resultados.all { it?.titulo == "Origen" })
        assertEquals(1, llamadas)
    }

    @Test
    fun cache_por_id_idioma_y_temporada_con_version_limite_y_respaldo() = runTest {
        val store = MemoriaStore()
        val respaldo = File.createTempFile("xuper-tmdb-cache-", ".json").apply {
            delete()
            deleteOnExit()
        }
        val http = FakeHttp { url, _ ->
            when {
                url.contains("/season/1") -> ok(
                    """{"name":"Temporada 1","overview":"T1","episodes":[]}""",
                )
                else -> ok(
                    """{"id":1396,"name":"Breaking Bad","original_name":"Breaking Bad",
                        "first_air_date":"2008-01-20","overview":"Sinopsis","vote_average":8.9,
                        "number_of_seasons":1,"genres":[],"poster_path":"/p.jpg"}""",
                )
            }
        }
        val cache = TmdbCache(store = store, backupFile = respaldo)
        val client = TmdbClient(http, TmdbCredentials("k"), cache = cache, retryDelayMs = 0)
        assertNotNull(client.serie(1396))
        assertNotNull(client.temporada(1396, 1))
        assertTrue(respaldo.exists())
        val json = store.datos!!
        assertTrue(json.contains("\"version\":${TmdbCache.VERSION}"))
        assertTrue(json.contains("detalle:tv:1396:es-MX"), "clave de detalle: $json")
        assertTrue(json.contains("temporada:1396:1:es-MX"), "clave de temporada: $json")

        // Nuevo cliente y nueva caché desde el almacén: no repite peticiones.
        val http2 = FakeHttp { _, _ -> HttpResult(500, emptyMap(), "{}".encodeToByteArray()) }
        val cache2 = TmdbCache(store = store)
        val client2 = TmdbClient(http2, TmdbCredentials("k"), cache = cache2, retryDelayMs = 0)
        assertNotNull(client2.serie(1396))
        assertNotNull(client2.temporada(1396, 1))
        assertTrue(http2.llamadas.isEmpty())

        // Otro idioma usa otra clave de caché.
        val http3 = FakeHttp { _, _ -> ok(peliculaJson("Origen", "Sinopsis")) }
        val client3 = TmdbClient(http3, TmdbCredentials("k", language = "en-US"), cache = cache2, retryDelayMs = 0)
        assertNotNull(client3.pelicula(1396))
        val json3 = store.datos!!
        assertTrue(json3.contains("detalle:mv:1396:en-US"), "clave por idioma: $json3")

        // Respaldo: sin almacén principal, la caché se carga del archivo.
        val cacheRespaldo = TmdbCache(store = null, backupFile = respaldo)
        val http4 = FakeHttp { _, _ -> HttpResult(500, emptyMap(), "{}".encodeToByteArray()) }
        val client4 = TmdbClient(http4, TmdbCredentials("k"), cache = cacheRespaldo, retryDelayMs = 0)
        assertNotNull(client4.serie(1396))
        assertTrue(http4.llamadas.isEmpty())

        // Límite de entradas.
        val cacheLimite = TmdbCache(store = null)
        repeat(TmdbCache.MAX_ENTRIES + 25) { i ->
            cacheLimite.guardar("clave-$i", """{"i":$i}""")
        }
        assertEquals(TmdbCache.MAX_ENTRIES, cacheLimite.tamano())

        // TTL: una entrada con ttl 0 ya no se devuelve.
        cacheLimite.guardar("vence", """{"x":1}""")
        assertNull(cacheLimite.obtener("vence", 0))
    }
}
