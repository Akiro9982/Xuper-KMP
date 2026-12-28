package com.xuperclean.core

import com.xuperclean.core.data.PortalStore
import com.xuperclean.core.data.XuperRepository
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.HttpResult
import com.xuperclean.core.tmdb.TmdbEnricher
import com.xuperclean.core.tmdb.TmdbStatus
import okhttp3.OkHttpClient
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Orden de credenciales TMDB (build → perfil remoto → archivo local) y estado visible. */
class TmdbCredentialsResolutionTest {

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

    private fun archivoLocal(contenido: String?): File {
        val archivo = File.createTempFile("xuper-tmdb-", ".json")
        archivo.deleteOnExit()
        if (contenido != null) archivo.writeText(contenido) else archivo.delete()
        return archivo
    }

    @Test
    fun orden_build_luego_perfil_luego_archivo() {
        val archivo = archivoLocal("""{"apiKey":"file-key","accessToken":"file-token","language":"es-ES"}""")

        val soloArchivo = TmdbEnricher.credenciales(archivo = archivo)
        assertTrue(soloArchivo.habilitado)
        assertEquals("file-key", soloArchivo.apiKey)
        assertEquals("es-ES", soloArchivo.language)

        val conPerfil = TmdbEnricher.credenciales(apiKey = "profile-key", language = "es-MX", archivo = archivo)
        assertTrue(conPerfil.habilitado)
        assertEquals("profile-key", conPerfil.apiKey)
        assertFalse(conPerfil.accessToken == "file-token")

        val conBuild = TmdbEnricher.credenciales(
            buildApiKey = "build-key",
            apiKey = "profile-key",
            archivo = archivo,
        )
        assertTrue(conBuild.habilitado)
        assertEquals("build-key", conBuild.apiKey)

        val vacias = TmdbEnricher.credenciales(archivo = archivoLocal(null))
        assertFalse(vacias.habilitado)
    }

    @Test
    fun estado_desactivado_sin_credenciales_y_activo_con_claves_ficticias() {
        val sinArchivo = archivoLocal(null)
        val desactivado = XuperRepository(
            httpEngine = SinRed(),
            probeClient = OkHttpClient(),
            store = StoreVacio(),
            tmdbCredentialsFile = sinArchivo,
        )
        assertEquals(TmdbStatus.DESACTIVADO, desactivado.tmdbStatus())
        assertEquals("TMDB desactivado", desactivado.tmdbStatus().label)

        val activo = XuperRepository(
            httpEngine = SinRed(),
            probeClient = OkHttpClient(),
            store = StoreVacio(),
            tmdbApiKeyBuild = "clave-ficticia",
            tmdbAccessTokenBuild = "token-ficticio",
            tmdbLanguageBuild = "es-MX",
            tmdbCredentialsFile = sinArchivo,
        )
        assertEquals(TmdbStatus.ACTIVO, activo.tmdbStatus())
        assertEquals("TMDB activo", activo.tmdbStatus().label)
    }
}
