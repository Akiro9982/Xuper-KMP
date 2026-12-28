package com.xuperclean.core.history

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HistoryLocationsTest {

    private fun dentroDe(file: File, folder: File): Boolean =
        file.canonicalPath.startsWith(folder.canonicalPath + File.separator)

    @Test
    fun `el historial de escritorio queda fuera de la instalación y del actualizador`() {
        val root = File(System.getProperty("java.io.tmpdir"), "xuper-history-paths-${System.nanoTime()}")
        val home = File(root, "user").apply { mkdirs() }
        val local = File(root, "LocalAppData").apply { mkdirs() }
        try {
            val history = HistoryLocations.desktopHistoryFile(home.absolutePath)
            val installDir = File(local, "Xuper")
            val updatesDir = File(local, "XuperUpdates")
            assertTrue(dentroDe(history, File(home, ".xuper")))
            assertFalse(dentroDe(history, installDir))
            assertFalse(dentroDe(history, updatesDir))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `el historial de Android queda dentro de los datos privados de la app`() {
        val filesDir = File(System.getProperty("java.io.tmpdir"), "xuper-android-files-${System.nanoTime()}")
        val history = HistoryLocations.androidHistoryFile(filesDir)
        assertTrue(dentroDe(history, File(filesDir, "history")))
    }
}
