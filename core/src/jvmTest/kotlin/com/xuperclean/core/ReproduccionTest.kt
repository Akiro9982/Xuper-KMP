package com.xuperclean.core

import com.xuperclean.core.crypto.XuperCrypto
import com.xuperclean.core.net.JvmHttpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

// Reproducción real de un canal en vivo desde el cliente del repo (red, sin emulador).
//
// Registra un terminal, obtiene sesión y CDNs, elige canal y CDN con StreamBuilder y
// descarga la lista HLS y el primer segmento, exactamente como lo hace la app.
class ReproduccionTest {

    private val http = JvmHttpEngine(readTimeoutMs = 25_000)

    private suspend fun post(
        host: String, ruta: String, cuerpo: String, clave: String,
        apk: String, version: String, spkg: String,
    ): String {
        val r = http.post(
            "https://$host$ruta",
            mapOf(
                "apk" to apk, "apkVer" to version, "spkgVer" to spkg,
                "user-agent" to "okhttp/4.9.3",
                "content-type" to "application/json;charset=utf-8",
                "cache-control" to "no-store",
            ),
            cuerpo.encodeToByteArray(),
        )
        val datos = Regex("\"data\"\\s*:\\s*\"([0-9a-fA-F]+)\"").find(r.bodyText)?.groupValues?.get(1)
            ?: return "{}"
        return XuperCrypto.decryptResponse(datos, clave)
    }

    @Test
    fun `reproduce un canal en vivo`() = runTest {
        val config = XuperConfig(sn = "").apply { profileUrl = "" }
        var identidad: PortalIdentity? = null
        val store = object : IdentityStore {
            override fun load(): PortalIdentity? = identidad
            override fun save(identity: PortalIdentity) { identidad = identity }
        }
        NexusPortal(config, store) { h, r, c, k, a, v, s -> post(h, r, c, k, a, v, s) }
            .ensureRegistered()
        delay(2_000)

        val client = XuperPortalClient(config, http)
        val cuenta = client.active()
        delay(2_000)
        val slb = client.slbInfo(cuenta)
        delay(2_000)
        val canales = client.liveData(cuenta)
        assertTrue(canales.isNotEmpty(), "sin canales")

        val cdns = StreamBuilder.liveCdnCandidates(slb.cdnList)
        println("cdn candidatos: " + cdns.map { it.mainAddr })
        assertTrue(cdns.isNotEmpty(), "sin CDN de live")

        var ok = false
        var ultimo = ""
        for (cdn in cdns) {
            val auth = cdn.urlList.firstOrNull { it.tag == "free" }?.url ?: continue
            for (ch in canales.filter { it.liveAddressList.isNotEmpty() }.take(4)) {
                val addr = StreamBuilder.pickLiveAddress(ch) ?: continue
                val url = StreamBuilder.liveM3u8Url(cdn, addr.playCode)
                val hdr = StreamBuilder.liveHeaders(auth, addr.license ?: "")
                val r = runCatching { http.get(url, hdr) }.getOrNull()
                ultimo = url + " -> " + (r?.status ?: "error")
                if (r != null && r.status == 200 && r.bodyText.startsWith("#EXTM3U")) {
                    println("PLAYLIST OK: " + url + " (" + r.bodyText.length + " bytes) canal=" + ch.name)

                    val linea = r.bodyText.lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    assertTrue(linea != null, "playlist sin segmentos")
                    val segUrl = if (linea.startsWith("http")) linea
                    else url.substringBeforeLast('/') + "/" + linea
                    val seg = http.get(segUrl, hdr + mapOf("Range" to "bytes=0-1879"))
                    println("SEGMENTO: HTTP " + seg.status + " bytes=" + seg.body.size + " " + segUrl.take(100))
                    assertTrue(
                        (seg.status == 200 || seg.status == 206) && seg.body.isNotEmpty() &&
                            (seg.body[0].toInt() and 0xFF) == 0x47,
                        "segmento inválido: HTTP " + seg.status,
                    )
                    ok = true
                    break
                }
            }
            if (ok) break
        }
        assertTrue(ok, "ningún CDN entregó playlist. Último: " + ultimo)
    }
}