package com.xuperclean.core.history

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Códec del archivo de historial. El sobre guarda la versión del formato, una suma
 * SHA-256 del contenido y los datos.
 *
 * Compatibilidad hacia adelante:
 *  - un archivo de una versión más nueva no se considera dañado y nunca se aparta;
 *    [inspect] lo marca como [Inspection.FutureVersion] para que el repositorio no lo
 *    sobrescriba ni lo reemplace por una copia antigua;
 *  - cualquier cambio de formato debe subir [HISTORY_SCHEMA_VERSION] y añadir aquí la
 *    migración desde las versiones anteriores. La versión 1 nunca se reutiliza.
 */
public object HistoryCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class Envelope(
        val schemaVersion: Int,
        val checksum: String,
        val payload: HistoryData,
    )

    public data class Selected(
        val data: HistoryData,
        val source: String,
    )

    public sealed interface Inspection {
        public data class Valid(val data: HistoryData) : Inspection
        public data class FutureVersion(val schemaVersion: Int) : Inspection
        public data class Invalid(val reason: String) : Inspection
    }

    public fun encode(data: HistoryData): String {
        val payloadJson = json.encodeToString(HistoryData.serializer(), data)
        val checksum = HistorySha256.hex(payloadJson.encodeToByteArray())
        val envelope = Envelope(
            schemaVersion = HISTORY_SCHEMA_VERSION,
            checksum = checksum,
            payload = data,
        )
        return json.encodeToString(Envelope.serializer(), envelope)
    }

    /** Devuelve `null` si el texto no es válido, está dañado o la suma no coincide. */
    public fun decode(text: String?): HistoryData? =
        (inspect(text) as? Inspection.Valid)?.data

    /**
     * Inspecciona un archivo sin modificarlo. Distingue un archivo de una versión futura
     * (que debe conservarse intacto) de uno dañado o inválido.
     */
    public fun inspect(text: String?): Inspection {
        if (text.isNullOrBlank()) return Inspection.Invalid("vacío")
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return Inspection.Invalid("json")
        val version = runCatching { root["schemaVersion"]?.jsonPrimitive?.int }.getOrNull()
            ?: return Inspection.Invalid("versión")
        val payloadObject = root["payload"] as? JsonObject
        val payloadVersion = runCatching {
            payloadObject?.get("schemaVersion")?.jsonPrimitive?.intOrNull
        }.getOrNull()
        val maxVersion = maxOf(version, payloadVersion ?: version)
        if (maxVersion > HISTORY_SCHEMA_VERSION) {
            return Inspection.FutureVersion(maxVersion)
        }
        if (version != HISTORY_SCHEMA_VERSION) return Inspection.Invalid("versión")
        if (payloadVersion != null && payloadVersion != HISTORY_SCHEMA_VERSION) {
            return Inspection.Invalid("versión del contenido")
        }
        val envelope = runCatching {
            json.decodeFromString(Envelope.serializer(), text)
        }.getOrNull() ?: return Inspection.Invalid("estructura")
        if (envelope.schemaVersion != HISTORY_SCHEMA_VERSION) {
            return Inspection.Invalid("versión")
        }
        if (envelope.payload.schemaVersion != HISTORY_SCHEMA_VERSION) {
            return Inspection.Invalid("versión del contenido")
        }
        val payloadJson = json.encodeToString(HistoryData.serializer(), envelope.payload)
        val expected = HistorySha256.hex(payloadJson.encodeToByteArray())
        if (envelope.checksum.lowercase() != expected) {
            return Inspection.Invalid("suma")
        }
        return Inspection.Valid(envelope.payload)
    }

    /** Mayor versión futura encontrada entre las copias, o `null` si no hay ninguna. */
    public fun futureVersion(candidates: List<StoredHistory>): Int? =
        candidates.mapNotNull { candidate ->
            (inspect(candidate.text) as? Inspection.FutureVersion)?.schemaVersion
        }.maxOrNull()

    /**
     * Elige la copia válida con más [HistoryData.revision] (y, si empatan, más
     * secuencia). Ante empate exacto manda el orden de [candidates], que pone el
     * principal primero.
     */
    public fun selectBest(candidates: List<StoredHistory>): Selected? {
        var best: Selected? = null
        for (candidate in candidates) {
            val data = decode(candidate.text) ?: continue
            val current = best
            val better = current == null ||
                data.revision > current.data.revision ||
                (data.revision == current.data.revision &&
                    data.nextSequence > current.data.nextSequence)
            if (better) best = Selected(data, candidate.source)
        }
        return best
    }
}
