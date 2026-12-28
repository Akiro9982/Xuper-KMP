package com.xuperclean.core.history

/**
 * Una copia candidata del historial. [source] identifica si es el archivo principal,
 * la copia `.bak`, el temporal `.tmp` o una fuente en memoria de prueba.
 */
public data class StoredHistory(
    val source: String,
    val text: String,
)

/**
 * Contrato de almacenamiento del historial. El núcleo decide qué copia es válida y
 * cuándo apartar archivos dañados; cada plataforma solo lee y escribe bytes de forma
 * atómica.
 *
 * [readCandidates] devuelve, como mínimo, el principal, el respaldo y el temporal que
 * existan. [commit] escribe el texto de forma atómica: temporal + `fsync`, rota el
 * principal a `.bak` y renombra el temporal. [quarantine] mueve los archivos dañados a
 * otro nombre; nunca los borra en silencio.
 */
public interface HistoryStorage {
    public fun readCandidates(): List<StoredHistory>
    public fun commit(text: String): Boolean
    public fun quarantine()

    public companion object {
        public const val MAIN: String = "main"
        public const val BACKUP: String = "bak"
        public const val TEMP: String = "tmp"
    }
}
