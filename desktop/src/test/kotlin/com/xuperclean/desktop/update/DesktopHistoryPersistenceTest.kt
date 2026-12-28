package com.xuperclean.desktop.update

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopHistoryPersistenceTest {

    @Test
    fun `el script del actualizador no toca el historial`() {
        val dir = Files.createTempDirectory("xuper-update-audit").toFile()
        try {
            val downloader = DesktopUpdateDownloader(File(dir, "updates").toPath())
            val script = downloader.scriptDeInstalacion(
                pid = 123,
                msi = File(dir, "xuper.msi").toPath(),
                exe = File(dir, "Xuper.exe").toPath(),
                log = File(dir, "install.log").toPath(),
            )
            assertFalse(script.contains(".xuper"))
            assertFalse(script.contains("history"))
            assertFalse(script.contains("msiexec /x"))
            // El único borrado es el del propio script temporal.
            script.lines().filter { it.contains("del ", ignoreCase = true) }.forEach { line ->
                assertTrue(line.contains("%~f0"), "borrado inesperado: $line")
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
