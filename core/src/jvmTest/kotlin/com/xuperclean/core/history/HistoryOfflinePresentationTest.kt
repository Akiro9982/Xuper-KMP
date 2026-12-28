package com.xuperclean.core.history

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** La pantalla de Historial se lee del archivo local, sin red, y conserva el orden. */
class HistoryOfflinePresentationTest {

    private fun repo(file: File): HistoryRepository =
        HistoryRepository(
            storage = JvmHistoryFileStore(file),
            clock = { 1_000L },
        )

    private fun identity(title: String, season: Int, episode: Int, assetId: String) =
        EpisodeIdentity(
            titleKind = HistoryKind.SERIES,
            title = title,
            originalTitle = title,
            assetIds = listOf(assetId),
            seasonNumber = season,
            episodeNumber = episode,
            episodeId = "ep-$title-$season-$episode",
            episodeTitle = "Capítulo $episode",
        )

    @Test
    fun `el historial se lee del disco sin red y mantiene el orden por actividad`() {
        val dir = Files.createTempDirectory("xuper-history-screen-").toFile()
        try {
            val file = File(File(dir, "history"), "history.json")
            val repo = repo(file)
            assertTrue(
                repo.recordProgress(
                    identity("Alfa", 1, 1, "asset-alfa"),
                    positionMs = 600_000L,
                    durationMs = 2_400_000L,
                ),
            )
            assertTrue(
                repo.recordProgress(
                    identity("Beta", 1, 1, "asset-beta"),
                    positionMs = 300_000L,
                    durationMs = 1_800_000L,
                ),
            )
            assertTrue(
                repo.recordProgress(
                    identity("Alfa", 1, 2, "asset-alfa"),
                    positionMs = 100_000L,
                    durationMs = 2_400_000L,
                ),
            )
            assertTrue(repo.flush())

            // Nuevo proceso: solo lee el archivo local; no hay ninguna llamada de red.
            val reabierto = repo(file)
            val entries = HistoryPresentation.entries(reabierto.state.value)
            assertEquals(listOf("Alfa", "Beta"), entries.map { it.title.title })
            assertEquals("T1 · E2", entries.first().latestLabel)
            assertEquals(2, entries.first().totalCount)
            assertEquals("T1 · E1", entries.first().episodes.first().label)

            val continuar = HistoryPresentation.continueEntries(reabierto.state.value)
            assertEquals(listOf("Alfa", "Beta"), continuar.map { it.title.title })
            assertTrue(continuar.all { it.target != null })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `si la serie desaparece el registro sigue en la pantalla`() {
        val dir = Files.createTempDirectory("xuper-history-screen-").toFile()
        try {
            val file = File(File(dir, "history"), "history.json")
            val repo = repo(file)
            assertTrue(
                repo.recordProgress(
                    identity("Serie perdida", 1, 1, "asset-ido"),
                    positionMs = 300_000L,
                    durationMs = 2_400_000L,
                ),
            )
            val entry = HistoryPresentation.entries(repo.state.value).single()
            assertEquals("Serie perdida", entry.title.title)
            assertNotNull(entry.target)
            assertTrue(HistoryPresentation.unavailableMessage(entry.title.title).contains("se conserva"))
            // Borrarla de la pantalla es una acción explícita, nunca automática.
            assertTrue(repo.state.value.titles.any { it.title == "Serie perdida" })
        } finally {
            dir.deleteRecursively()
        }
    }
}
