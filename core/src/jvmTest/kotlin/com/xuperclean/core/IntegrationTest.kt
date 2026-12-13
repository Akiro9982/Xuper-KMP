package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.HttpEngine
import com.xuperclean.core.model.ActiveData
import com.xuperclean.core.net.JvmHttpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Test de INTEGRACIÓN contra el servicio real (requiere red).
//
// Reproduce el flujo del cliente móvil 5.2.0 tal como lo usa la app:
//   registro v3/snToken -> v8/active -> v15/getSlbInfo -> v6/getLiveData -> VOD.
// El terminal se registra al vuelo (misma cuenta personal), así que cada ejecución
// obtiene su propio userId y no depende de un SN fijo del emulador.
//
// La descarga de medios (m3u8 / _media.ts) NO se comprueba aquí: el CDN actual exige
// la firma del cliente nativo (P2SP: sign2/Content-License derivados en libijkext.so)
// y devuelve 403 a cualquier ruta para peticiones HTTP planas.
class IntegrationTest {

    private val http: HttpEngine = JvmHttpEngine()

    private suspend fun post(
        host: String, ruta: String, cuerpo: String, clave: String,
        apk: String, version: String, spkgVer: String,
    ): String {
        val r = http.post(
            "https://$host$ruta",
            mapOf(
                "apk" to apk,
                "apkVer" to version,
                "spkgVer" to spkgVer,
                "user-agent" to "okhttp/4.9.3",
                "content-type" to "application/json;charset=utf-8",
                "cache-control" to "no-store",
            ),
            cuerpo.encodeToByteArray(),
        )
        val codigo = Regex("\"returnCode\"\\s*:\\s*\"([^\"]*)\"").find(r.bodyText)?.groupValues?.get(1)
        if (codigo != null && codigo != "0") {
            val mensaje = Regex("\"errorMessage\"\\s*:\\s*\"([^\"]*)\"").find(r.bodyText)?.groupValues?.get(1)
            throw XuperException.of(codigo, mensaje)
        }
        val datos = Regex("\"data\"\\s*:\\s*\"([0-9a-fA-F]+)\"").find(r.bodyText)?.groupValues?.get(1)
            ?: return "{}"
        return XuperCrypto.decryptResponse(datos, clave)
    }

    private suspend fun sesion(): Pair<XuperConfig, ActiveData> {
        val config = XuperConfig(sn = "").apply {
            profileUrl = ""
            macAddr = "02:aa:bb:cc:dd:ee"
        }
        var identidad: PortalIdentity? = null
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) { identidad = identity }
        }
        val nexus = NexusPortal(config, store) { h, r, c, k, a, v, s -> post(h, r, c, k, a, v, s) }
        nexus.ensureRegistered()
        delay(2_000)
        return config to XuperPortalClient(config, http).active()
    }

    @Test
    fun `cadena live completa`() = runTest {
        val (config, account) = sesion()
        assertTrue(account.userId.isNotEmpty(), "active: userId vacío")
        assertEquals("masmobile", account.portalCode)

        val client = XuperPortalClient(config, http)
        assertTrue(account.jwtToken != null, "active: sin jwtToken")

        delay(2_000)
        val slb = client.slbInfo(account)
        assertTrue(slb.cdnList.isNotEmpty(), "getSlbInfo: sin CDNs")
        assertTrue(slb.cdnList.any { it.cdnId?.startsWith("live_") == true }, "sin CDN de live")

        delay(2_000)
        val channels = client.liveData(account)
        assertTrue(channels.size > 500, "getLiveData: solo " + channels.size + " canales")
        assertTrue(
            channels.any { c -> c.liveAddressList.any { it.playCode.isNotEmpty() } },
            "ningún canal con playCode",
        )
    }

    @Test
    fun `cadena VOD completa`() = runTest {
        val (config, account) = sesion()
        val client = XuperPortalClient(config, http)

        delay(2_000)
        val home = client.nextColumns(account)
        assertTrue(home.recommendList.isNotEmpty(), "getNextColumns: sin filas")
        val asset = home.recommendList.first { it.assetList.isNotEmpty() }.assetList.first()

        delay(2_000)
        val ticket = client.startPlayVod(
            session = account,
            contentId = asset.contentId,
            type = asset.type ?: "1",
        )
        assertTrue(ticket.episodeList.isNotEmpty(), "startPlayVOD: sin episodios")
        val variante = ticket.episodeList[0].variants.first()
        assertTrue(variante.licenseList.isNotEmpty(), "variante sin licencia")
        assertTrue(variante.contentId.isNotEmpty(), "variante sin contentId")
    }

    @Test
    fun `busqueda y detalle de serie`() = runTest {
        val (config, account) = sesion()
        val client = XuperPortalClient(config, http)

        delay(2_000)
        val search = client.searchByName(account, "friends")
        val serie = search.searchItemList
            .flatMap { it.itemList }
            .firstOrNull { it.programType == "teleplay" && (it.volumnCount ?: 0) > 0 }
        assertTrue(serie != null, "busqueda: sin series")

        delay(2_000)
        val detail = client.itemData(account, serie!!.contentId, type = "0")
        assertTrue(detail.simpleProgramList.isNotEmpty(), "serie sin episodios")
    }

    /**
     * Reproduce una serie **abierta desde el buscador**. Es el caso que fallaba con
     * `portal100002` porque la columna VOD estaba fijada a `87026`; ahora `playTicket`
     * descubre la columna vigente del propio portal.
     */
    @Test
    fun `ticket de serie desde busqueda con columna descubierta`() = runTest {
        val (config, account) = sesion()
        val client = XuperPortalClient(config, http)

        delay(2_000)
        val serie = client.searchByName(account, "friends").searchItemList
            .flatMap { it.itemList }
            .map { it.toVodAsset() }
            .firstOrNull { it.isSeries }
        assertTrue(serie != null, "busqueda: sin series")

        delay(2_000)
        val detalle = client.itemData(account, serie!!.contentId, type = "0")
        val episodio = detalle.simpleProgramList.firstOrNull()
        assertTrue(episodio != null, "serie sin episodios")

        delay(2_000)
        val ticket = client.playTicket(account, serie, episodio)
        assertTrue(ticket.episodeList.isNotEmpty(), "playTicket de serie sin episodios")
        assertTrue(
            ticket.episodeList.any { it.variants.isNotEmpty() },
            "playTicket de serie sin variantes",
        )
    }

    @Test
    fun `error de portal produce excepcion tipada`() = runTest {
        val (config, account) = sesion()
        val client = XuperPortalClient(config, http)

        delay(2_000)
        try {
            client.itemData(account, "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF", type = "1")
            assertTrue(false, "debía fallar")
        } catch (e: XuperException) {
            assertTrue(e is XuperException.Portal || e is XuperException.Kick)
        }
    }
}