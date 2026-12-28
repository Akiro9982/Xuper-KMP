package com.xuperclean.core.history

import java.io.File
import java.io.FileOutputStream

/**
 * Almacenamiento del historial en un archivo local. Sirve para Android/TV y escritorio
 * porque usa solo `java.io` (disponible desde Android API 1), no `java.nio.file`.
 *
 * Escritura atómica:
 *  1. se escribe el temporal y se fuerza a disco con `fsync`;
 *  2. el principal actual se rota a `.bak`;
 *  3. el temporal se renombra al principal.
 *
 * Un corte entre pasos deja siempre al menos una copia válida: el principal anterior,
 * el `.bak` o el temporal completo. Si el corte fue a mitad del temporal, el principal
 * sigue intacto. Al abrir, el repositorio prueba las tres copias y elige la de mayor
 * revisión.
 */
public class JvmHistoryFileStore(baseFile: File) : HistoryStorage {

    private val base: File = baseFile.absoluteFile
    private val backup: File = File(base.parentFile, base.name + ".bak")
    private val temp: File = File(base.parentFile, base.name + ".tmp")
    private val lock = Any()

    override fun readCandidates(): List<StoredHistory> = synchronized(lock) {
        listOf(
            HistoryStorage.MAIN to base,
            HistoryStorage.BACKUP to backup,
            HistoryStorage.TEMP to temp,
        ).mapNotNull { (source, file) ->
            runCatching {
                if (file.isFile) StoredHistory(source, file.readText(Charsets.UTF_8)) else null
            }.getOrNull()
        }
    }

    override fun commit(text: String): Boolean = synchronized(lock) {
        runCatching {
            val parent = base.parentFile
            if (parent != null) {
                parent.mkdirs()
                if (!parent.isDirectory) return@synchronized false
            }
            writeDurable(temp, text)

            if (base.isFile) {
                if (backup.exists() && !backup.delete()) return@synchronized false
                if (!base.renameTo(backup)) return@synchronized false
            }
            if (!temp.renameTo(base)) {
                // Si el renombrado falla, se intenta dejar el principal anterior en su sitio.
                if (!base.exists() && backup.isFile) backup.renameTo(base)
                return@synchronized false
            }
            true
        }.getOrDefault(false)
    }

    override fun quarantine() {
        synchronized(lock) {
            val parent = base.parentFile ?: return
            val stamp = System.currentTimeMillis()
            listOf(base, backup, temp).forEachIndexed { index, file ->
                if (!file.exists()) return@forEachIndexed
                var target = File(parent, "${base.name}.corrupt-$stamp-$index")
                var n = 2
                while (target.exists()) {
                    target = File(parent, "${base.name}.corrupt-$stamp-$index-${n++}")
                }
                runCatching { file.renameTo(target) }
            }
        }
    }

    private fun writeDurable(file: File, text: String) {
        FileOutputStream(file).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
    }
}
