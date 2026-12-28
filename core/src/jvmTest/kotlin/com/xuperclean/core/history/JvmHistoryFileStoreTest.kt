package com.xuperclean.core.history

import com.xuperclean.core.WatchHistory
import com.xuperclean.core.WatchProgress
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class JvmHistoryFileStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("xuper-history-test-").toFile()

    private fun archivo(dir: File): File = File(File(dir, "history"), "history.json")

    private fun pelicula(id: String) = EpisodeIdentity(
        titleKind = HistoryKind.MOVIE,
        title = "Peli $id",
        assetIds = listOf(id),
        episodeId = id,
    )

    private fun repo(file: File, legacy: String? = null): HistoryRepository {
        var n = 0
        return HistoryRepository(
            storage = JvmHistoryFileStore(file),
            legacyRaw = legacy,
            clock = { 1_000L },
            newTitleId = { "t${++n}" },
        )
    }

    @Test
    fun `commit y recarga conservan los datos y crean la copia bak`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val repo = repo(file)
            assertTrue(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L, sourceHost = "https://cdn.example.com/a.ts?x=1"))
            assertTrue(file.isFile)
            assertFalse(File(file.parentFile, file.name + ".bak").exists())

            assertTrue(repo.recordProgress(pelicula("p2"), 70_000L, 3_600_000L))
            val bak = File(file.parentFile, file.name + ".bak")
            assertTrue(bak.isFile)
            assertEquals(2, assertNotNull(HistoryCodec.decode(file.readText())).titles.size)
            assertEquals(1, assertNotNull(HistoryCodec.decode(bak.readText())).titles.size)

            val reabierto = repo(file)
            assertEquals(HistoryLoadOutcome.LOADED, reabierto.loadOutcome)
            assertEquals(2, reabierto.state.value.titles.size)
            assertEquals("cdn.example.com", reabierto.state.value.episodes.first().sourceHost)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `un corte a mitad del temporal no toca el principal`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val repo = repo(file)
            assertTrue(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L))
            // Simula el corte mientras se escribía el temporal.
            File(file.parentFile, file.name + ".tmp").writeText("{\"schemaVersion\":1,\"checksum\":\"abc")
            val reabierto = repo(file)
            assertEquals(HistoryLoadOutcome.LOADED, reabierto.loadOutcome)
            assertEquals(1, reabierto.state.value.titles.size)
            assertEquals("Peli p1", reabierto.state.value.titles.single().title)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `un temporal completo y más reciente se recupera`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val repo = repo(file)
            assertTrue(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L))
            val base = assertNotNull(HistoryCodec.decode(file.readText()))
            val nueva = HistoryRules.recordProgress(
                data = base,
                identity = pelicula("p2"),
                positionMs = 60_000L,
                durationMs = 3_600_000L,
                nowMs = 2_000L,
                newTitleId = { "t2" },
            )
            // Corte después de escribir el temporal y antes de rotar el principal.
            File(file.parentFile, file.name + ".tmp").writeText(HistoryCodec.encode(nueva))

            val reabierto = repo(file)
            assertEquals(HistoryLoadOutcome.RECOVERED, reabierto.loadOutcome)
            assertEquals(2, reabierto.state.value.titles.size)
            // La recuperación deja el principal sano y quita el temporal.
            assertEquals(2, assertNotNull(HistoryCodec.decode(file.readText())).titles.size)
            assertFalse(File(file.parentFile, file.name + ".tmp").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `si falta el principal se recupera el bak`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val repo = repo(file)
            assertTrue(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L))
            assertTrue(repo.recordProgress(pelicula("p2"), 60_000L, 3_600_000L))
            // El .bak contiene p1; el principal (p2) se pierde.
            assertTrue(file.delete())
            val reabierto = repo(file)
            assertEquals(HistoryLoadOutcome.RECOVERED, reabierto.loadOutcome)
            assertEquals(listOf("Peli p1"), reabierto.state.value.titles.map { it.title })
            assertNotNull(HistoryCodec.decode(file.readText()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `una suma incorrecta en el principal usa el bak`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val repo = repo(file)
            assertTrue(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L))
            assertTrue(repo.recordProgress(pelicula("p2"), 60_000L, 3_600_000L))
            val alterado = file.readText().replace("\"durationMs\":3600000", "\"durationMs\":3600001")
            assertTrue(alterado != file.readText())
            file.writeText(alterado)
            assertTrue(HistoryCodec.decode(alterado) == null)

            val reabierto = repo(file)
            assertEquals(HistoryLoadOutcome.RECOVERED, reabierto.loadOutcome)
            assertEquals(listOf("Peli p1"), reabierto.state.value.titles.map { it.title })
            assertEquals(1, assertNotNull(HistoryCodec.decode(file.readText())).titles.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `si todo está dañado se apartan los archivos sin borrarlos`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            file.parentFile.mkdirs()
            file.writeText("archivo principal roto")
            File(file.parentFile, file.name + ".tmp").writeText("{\"schemaVersion\":1")
            val reabierto = repo(file)
            assertEquals(HistoryLoadOutcome.DAMAGED, reabierto.loadOutcome)
            assertTrue(reabierto.state.value.titles.isEmpty())
            assertFalse(file.exists())
            assertFalse(File(file.parentFile, file.name + ".tmp").exists())
            val apartados = file.parentFile.listFiles().orEmpty().filter { it.name.startsWith("history.json.corrupt-") }
            assertEquals(2, apartados.size)
            assertTrue(apartados.any { it.readText() == "archivo principal roto" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `la migración antigua se guarda una sola vez y no se duplica al reabrir`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val legacy = WatchHistory.encode(
                listOf(
                    WatchProgress(
                        contentId = "ep1",
                        assetId = "serie-1",
                        name = "Una serie T1",
                        type = "0",
                        isSeries = true,
                        episodeId = "ep1",
                        episodeNumber = 1,
                        seasonNumber = 1,
                        positionMs = 60_000L,
                        durationMs = 1_360_000L,
                        updatedAt = 1_000L,
                    ),
                ),
            )
            val primero = repo(file, legacy = legacy)
            assertEquals(HistoryLoadOutcome.MIGRATED, primero.loadOutcome)
            assertEquals(1, primero.state.value.titles.size)
            assertTrue(file.isFile)
            assertNotNull(HistoryCodec.decode(file.readText()))

            val segundo = repo(file, legacy = legacy)
            assertEquals(HistoryLoadOutcome.LOADED, segundo.loadOutcome)
            assertEquals(1, segundo.state.value.titles.size)
            assertEquals(1, segundo.state.value.episodes.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `un fallo de disco no pierde el estado en memoria`() {
        val dir = tempDir()
        try {
            val bloqueo = File(dir, "no-es-carpeta")
            bloqueo.writeText("x")
            val file = File(bloqueo, "history.json")
            val repo = repo(file)
            assertFalse(repo.recordProgress(pelicula("p1"), 60_000L, 3_600_000L))
            assertEquals(1, repo.state.value.titles.size)
            assertFalse(repo.flush())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `varias hebras guardando a la vez no corrompen el archivo`() {
        val dir = tempDir()
        try {
            val file = archivo(dir)
            val repo = HistoryRepository(
                storage = JvmHistoryFileStore(file),
                legacyRaw = null,
                clock = { 1_000L },
            )
            val hebras = 6
            val porHebra = 8
            val listo = CountDownLatch(hebras)
            val salida = CountDownLatch(hebras)
            val errores = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
            repeat(hebras) { h ->
                thread(name = "history-test-$h") {
                    try {
                        listo.countDown()
                        listo.await()
                        repeat(porHebra) { i ->
                            val id = "p-$h-$i"
                            assertTrue(repo.recordProgress(pelicula(id), 60_000L, 3_600_000L))
                        }
                    } catch (t: Throwable) {
                        errores += t
                    } finally {
                        salida.countDown()
                    }
                }
            }
            assertTrue(salida.await(60, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue(errores.isEmpty(), "errores: $errores")
            assertEquals(hebras * porHebra, repo.state.value.titles.size)
            assertTrue(repo.flush())
            val enDisco = assertNotNull(HistoryCodec.decode(file.readText()))
            assertEquals(hebras * porHebra, enDisco.titles.size)
            assertTrue(enDisco.episodes.all { it.sourceHost == null })
        } finally {
            dir.deleteRecursively()
        }
    }
}
