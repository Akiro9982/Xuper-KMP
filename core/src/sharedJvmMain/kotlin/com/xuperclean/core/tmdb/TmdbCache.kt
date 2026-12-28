package com.xuperclean.core.tmdb

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Caché unificada de respuestas TMDB.
 *
 * Las claves incluyen el id de TMDB, el idioma y (en series) la temporada, así una
 * ficha en español no pisa la inglesa ni una temporada pisa otra. El JSON persistido
 * lleva versión: si cambia el formato, la caché anterior se descarta. Hay un límite
 * de entradas (LRU) y un archivo de respaldo opcional además del almacén principal.
 */
public class TmdbCache(
    private val store: TmdbCacheStore? = null,
    private val backupFile: File? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    public companion object {
        public val JSON: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        public const val VERSION: Int = 1
        public const val MAX_ENTRIES: Int = 300
        public const val TTL_DETALLE_MS: Long = 60L * 24 * 60 * 60 * 1000
        public const val TTL_TEMPORADA_MS: Long = 30L * 24 * 60 * 60 * 1000
        public const val TTL_BUSQUEDA_MS: Long = 24L * 60 * 60 * 1000

        /** Idioma principal pedido: español salvo que la config pida inglés. */
        public fun idiomaBase(language: String): String =
            if (language.trim().lowercase().startsWith("en")) "en-US" else "es-MX"

        /** Idioma de respaldo cuando falta un texto o un campo. */
        public fun idiomaRespaldo(principal: String): String =
            if (principal == "en-US") "es-MX" else "en-US"

        public fun claveDetalle(serie: Boolean, id: Int, idioma: String): String =
            "detalle:${if (serie) "tv" else "mv"}:$id:$idioma"

        public fun claveTemporada(idSerie: Int, numero: Int, idioma: String): String =
            "temporada:$idSerie:$numero:$idioma"

        public fun claveBusqueda(serie: Boolean, query: String, anio: Int?, idioma: String): String =
            "busqueda:${if (serie) "tv" else "mv"}:${query.trim().lowercase()}:${anio ?: 0}:$idioma"

        public fun claveAlternativos(idSerie: Int, idioma: String): String =
            "alternativos:$idSerie:$idioma"
    }

    private data class Entrada(val en: Long, val json: String)

    private val mutex = Mutex()
    private var cargada = false
    private val entradas = LinkedHashMap<String, Entrada>(16, 0.75f, true)

    public suspend fun obtener(clave: String, ttlMs: Long): String? {
        cargar()
        return mutex.withLock {
            val entrada = entradas[clave] ?: return@withLock null
            if (nowMs() - entrada.en >= ttlMs) {
                entradas.remove(clave)
                null
            } else {
                entrada.json
            }
        }
    }

    public suspend fun guardar(clave: String, json: String) {
        cargar()
        mutex.withLock {
            entradas[clave] = Entrada(nowMs(), json)
            while (entradas.size > MAX_ENTRIES) entradas.remove(entradas.keys.first())
            persistir()
        }
    }

    public suspend fun tamano(): Int {
        cargar()
        return mutex.withLock { entradas.size }
    }

    private suspend fun cargar() {
        if (cargada) return
        mutex.withLock {
            if (cargada) return@withLock
            cargada = true
            val texto = runCatching { store?.leer() }.getOrNull()
                ?: runCatching { backupFile?.takeIf { it.exists() }?.readText() }.getOrNull()
                ?: return@withLock
            runCatching {
                val raiz = JSON.parseToJsonElement(texto) as? JsonObject ?: return@runCatching
                val version = (raiz["version"] as? JsonPrimitive)?.content?.toIntOrNull()
                if (version != VERSION) {
                    entradas.clear()
                    return@runCatching
                }
                (raiz["entradas"] as? JsonObject)?.forEach { (clave, valor) ->
                    val obj = valor as? JsonObject ?: return@forEach
                    val en = (obj["en"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return@forEach
                    val json = (obj["json"] as? JsonPrimitive)?.content ?: return@forEach
                    entradas[clave] = Entrada(en, json)
                }
                while (entradas.size > MAX_ENTRIES) entradas.remove(entradas.keys.first())
            }
        }
    }

    private fun persistir() {
        val raiz = buildJsonObject {
            put("version", VERSION)
            put(
                "entradas",
                buildJsonObject {
                    entradas.forEach { (clave, entrada) ->
                        put(
                            clave,
                            buildJsonObject {
                                put("en", entrada.en.toString())
                                put("json", entrada.json)
                            },
                        )
                    }
                },
            )
        }.toString()
        runCatching { store?.guardar(raiz) }
        runCatching {
            backupFile?.let { archivo ->
                archivo.parentFile?.mkdirs()
                archivo.writeText(raiz)
            }
        }
    }
}
