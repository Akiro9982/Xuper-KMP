package com.xuperclean.desktop

import com.xuperclean.core.data.PortalStore
import com.xuperclean.core.data.XuperRepository
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.HttpResult
import com.xuperclean.core.tmdb.TmdbEnricher
import com.xuperclean.core.tmdb.TmdbStatus
import com.xuperclean.desktop.data.leerTmdbDelBuild
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Sonda de credenciales TMDB en escritorio: recurso vacío y claves ficticias. */
class DesktopTmdbCredentialsTest {

    private class SinRed : HttpEngine {
        override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult =
            throw IllegalStateException("sin red")

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult =
            throw IllegalStateException("sin red")
    }

    private class StoreVacio : PortalStore {
        override fun portalProfile(): String? = null
        override fun savePortalProfile(json: String) {}
        override fun identity(): String? = null
        override fun saveIdentity(json: String) {}
    }

    private fun repoConRecurso(propiedades: String): Pair<XuperRepository, Triple<String, String, String>> {
        val triple = leerTmdbDelBuild(ByteArrayInputStream(propiedades.toByteArray()))
        val sinArchivo = File.createTempFile("xuper-tmdb-", ".json").apply {
            delete()
            deleteOnExit()
        }
        val repo = XuperRepository(
            httpEngine = SinRed(),
            probeClient = OkHttpClient(),
            store = StoreVacio(),
            tmdbApiKeyBuild = triple.first,
            tmdbAccessTokenBuild = triple.second,
            tmdbLanguageBuild = triple.third,
            tmdbCredentialsFile = sinArchivo,
        )
        return repo to triple
    }

    @Test
    fun recurso_vacio_deja_tmdb_desactivado() {
        val (repo, triple) = repoConRecurso(
            "tmdb.apiKey=\ntmdb.accessToken=\ntmdb.language=es-MX\n",
        )
        assertEquals(Triple("", "", "es-MX"), triple)
        assertEquals(TmdbStatus.DESACTIVADO, repo.tmdbStatus())
        val creds = TmdbEnricher.credenciales(
            buildApiKey = triple.first,
            buildAccessToken = triple.second,
            language = triple.third,
            archivo = File("no-existe-tmdb.json"),
        )
        assertFalse(creds.habilitado)
    }

    @Test
    fun claves_ficticias_construyen_el_enriquecedor() {
        val (repo, triple) = repoConRecurso(
            "tmdb.apiKey=clave-ficticia\ntmdb.accessToken=token-ficticio\ntmdb.language=es-MX\n",
        )
        assertEquals("clave-ficticia", triple.first)
        assertEquals("token-ficticio", triple.second)
        assertEquals("es-MX", triple.third)
        assertEquals(TmdbStatus.ACTIVO, repo.tmdbStatus())
        val creds = TmdbEnricher.credenciales(
            buildApiKey = triple.first,
            buildAccessToken = triple.second,
            language = triple.third,
            archivo = File("no-existe-tmdb.json"),
        )
        assertTrue(creds.habilitado)
        val enricher = TmdbEnricher(
            client = com.xuperclean.core.tmdb.TmdbClient(SinRed(), creds),
            cacheStore = null,
        )
        assertTrue(enricher.habilitado)
        assertEquals(TmdbStatus.ACTIVO, enricher.status)
    }
}
