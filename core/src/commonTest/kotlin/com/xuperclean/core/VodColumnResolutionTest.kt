package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.model.ActiveData
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.PortalCodeEntry
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.net.HttpResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * La columna de `startPlayVOD` de series no debe ser una constante de la UI: se
 * descubre del árbol del portal y, si el portal la renumera, se reintenta.
 */
class VodColumnResolutionTest {

    private val clave = XuperConfig(sn = "x").portalKey
    private val sesion = ActiveData(
        userId = "u",
        userToken = "t",
        portalCodeList = listOf(PortalCodeEntry("masmobile")),
    )

    /** Portal móvil actual: árbol -1 -> 77030 -> 77041 (Home/VOD). */
    private inner class PortalNuevo : HttpEngine {
        val columnasConsultadas = mutableListOf<Long>()
        val columnasDeTicket = mutableListOf<Long>()
        val tiposDeTicket = mutableListOf<String>()

        override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult {
            val peticion = Json.parseToJsonElement(
                XuperCrypto.decryptResponse(body.decodeToString(), clave),
            ).jsonObject
            return when {
                url.endsWith("/v3/getColumnContents") -> {
                    val columna = peticion["columnId"]!!.jsonPrimitive.long
                    columnasConsultadas += columna
                    val hijos = when (columna) {
                        -1L -> buildJsonArray {
                            add(buildJsonObject {
                                put("id", 77030)
                                put("name", "Root")
                                put("code", "root")
                            })
                        }
                        77030L -> buildJsonArray {
                            add(buildJsonObject {
                                put("id", 77041)
                                put("name", "Home")
                                put("code", "masmobile_vod")
                            })
                            add(buildJsonObject {
                                put("id", 87030)
                                put("name", "Free")
                                put("code", "masmobile_free")
                            })
                        }
                        else -> buildJsonArray { }
                    }
                    ok(buildJsonObject { put("childColumnList", hijos) })
                }
                url.endsWith("/v10/startPlayVOD") -> {
                    val columna = peticion["columnId"]!!.jsonPrimitive.long
                    columnasDeTicket += columna
                    tiposDeTicket += peticion["type"]!!.jsonPrimitive.content
                    if (columna in setOf(0L, 77030L, 77041L, 87030L)) {
                        ok(
                            buildJsonObject {
                                put("episodeList", buildJsonArray {
                                    add(buildJsonObject {
                                        put("episodeNumber", 1)
                                        put("totalMovieList", buildJsonArray {
                                            add(buildJsonObject {
                                                put("quality", "720p")
                                                put("movieList", buildJsonArray {
                                                    add(buildJsonObject {
                                                        put("contentId", "play_id")
                                                    })
                                                })
                                            })
                                        })
                                    })
                                })
                            },
                        )
                    } else {
                        error("portal100002")
                    }
                }
                else -> ok(buildJsonObject { })
            }
        }

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult =
            ok(buildJsonObject { })

        private fun ok(data: JsonObject) = HttpResult(
            200,
            emptyMap(),
            """{"returnCode":"0","data":$data}""".encodeToByteArray(),
        )

        private fun error(codigo: String) = HttpResult(
            200,
            emptyMap(),
            """{"returnCode":"$codigo","errorMessage":"columna inexistente"}""".encodeToByteArray(),
        )
    }

    @Test
    fun `descubre la columna VOD vigente y no usa la vieja`() = runTest {
        val http = PortalNuevo()
        val config = XuperConfig(sn = "x").apply { vodRootColumnId = 87026 }
        val client = XuperPortalClient(config, http)

        val ticket = client.playSeriesTicket(
            session = sesion,
            seriesContentId = "temporada",
            episode = EpisodeInfo(contentId = "episodio", seriesNumber = 1),
        )

        assertTrue(ticket.episodeList.isNotEmpty())
        assertEquals(listOf(77030L), http.columnasDeTicket, "debe usar la raíz nueva")
        assertTrue(http.columnasConsultadas.contains(-1L))
        assertTrue(http.columnasConsultadas.contains(77030L))
    }

    @Test
    fun `pelicula sigue usando columnId 0 y type 1`() = runTest {
        val http = PortalNuevo()
        val client = XuperPortalClient(XuperConfig(sn = "x"), http)

        val ticket = client.playTicket(
            session = sesion,
            asset = VodAsset(
                contentId = "peli",
                name = "Una película",
                type = "1",
                programType = "movie",
            ),
        )

        assertTrue(ticket.episodeList.isNotEmpty())
        assertEquals(listOf(0L), http.columnasDeTicket)
        assertEquals(listOf("1"), http.tiposDeTicket)
    }

    /** Portal antiguo: no entiende `-1`; debe caer al valor del perfil/config. */
    private inner class PortalViejo : HttpEngine {
        val columnasDeTicket = mutableListOf<Long>()

        override suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): HttpResult {
            val peticion = Json.parseToJsonElement(
                XuperCrypto.decryptResponse(body.decodeToString(), clave),
            ).jsonObject
            return when {
                url.endsWith("/v3/getColumnContents") -> HttpResult(
                    200,
                    emptyMap(),
                    """{"returnCode":"aaa100083","errorMessage":"sin raiz"}""".encodeToByteArray(),
                )
                url.endsWith("/v10/startPlayVOD") -> {
                    val columna = peticion["columnId"]!!.jsonPrimitive.long
                    columnasDeTicket += columna
                    if (columna == 87026L) {
                        HttpResult(
                            200,
                            emptyMap(),
                            """{"returnCode":"0","data":{"episodeList":[]}}""".encodeToByteArray(),
                        )
                    } else {
                        HttpResult(
                            200,
                            emptyMap(),
                            """{"returnCode":"portal100002","errorMessage":"columna inexistente"}"""
                                .encodeToByteArray(),
                        )
                    }
                }
                else -> HttpResult(200, emptyMap(), """{"returnCode":"0","data":{}}""".encodeToByteArray())
            }
        }

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult =
            HttpResult(200, emptyMap(), """{"returnCode":"0","data":{}}""".encodeToByteArray())
    }

    @Test
    fun `si el portal no expone la raiz usa la columna del perfil`() = runTest {
        val http = PortalViejo()
        val config = XuperConfig(sn = "x").apply { vodRootColumnId = 87026 }
        val client = XuperPortalClient(config, http)

        client.playSeriesTicket(
            session = sesion,
            seriesContentId = "temporada",
            episode = EpisodeInfo(contentId = "episodio", seriesNumber = 1),
        )

        assertEquals(listOf(87026L), http.columnasDeTicket)
    }
}
