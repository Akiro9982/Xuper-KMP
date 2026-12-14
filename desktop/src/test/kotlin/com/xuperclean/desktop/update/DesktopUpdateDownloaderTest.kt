package com.xuperclean.desktop.update

import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Contrato del instalador de escritorio.
 *
 * Cubre los fallos que provocaban que la actualización no se aplicara:
 *  - el comando de lanzamiento no debe llevar comillas manuales (Java las escapaba y
 *    `start` abría una consola vacía),
 *  - la espera al cierre de Xuper no debe usar coincidencia por subcadena,
 *  - el MSI y el script deben vivir fuera de la carpeta de instalación,
 *  - el script debe reintentar, tratar 3010 como éxito y cerrarse.
 */
class DesktopUpdateDownloaderTest {

    private val downloader = DesktopUpdateDownloader()
    private val msi = Paths.get("C:\\Users\\test\\AppData\\Local\\XuperUpdates\\xuper-desktop-0.2.6.msi")
    private val exe = Paths.get("C:\\Users\\test\\AppData\\Local\\Xuper\\Xuper.exe")
    private val log = Paths.get("C:\\Users\\test\\AppData\\Local\\XuperUpdates\\install.log")

    private val script: String
        get() = downloader.scriptDeInstalacion(1234L, msi, exe, log)

    @Test
    fun `el comando de lanzamiento no lleva comillas manuales`() {
        val comando = downloader.comandoDeLanzamiento(Paths.get("C:\\ruta con espacios\\install-update.cmd"))

        assertEquals(listOf("cmd.exe", "/c", "start", "", "/min"), comando.dropLast(1))
        assertFalse(comando.last().contains('"'), "la ruta va sin comillas: ${comando.last()}")
        assertTrue(comando.last().endsWith("install-update.cmd"))
    }

    @Test
    fun `la espera al cierre usa el PID exacto en CSV`() {
        assertTrue(script.contains("tasklist /FI \"PID eq %PID%\" /FO CSV /NH"))
        assertTrue(script.contains("findstr /L /C:\"\\\"%PID%\\\"\""))
        assertFalse(
            script.contains("| find \"%PID%\""),
            "no debe usar la coincidencia por subcadena que esperaba PIDs ajenos",
        )
    }

    @Test
    fun `el script instala con msiexec pasivo y tratamiento de 3010`() {
        assertTrue(script.contains("start \"\" /wait msiexec /i \"%MSI%\" /passive /norestart /L*v \"%LOG%\""))
        assertTrue(script.contains("if errorlevel 3010 goto fin"), "3010 (reinicio requerido) es éxito")
        assertTrue(script.contains("set /a INTENTOS+=1"), "reintenta una vez")
        assertTrue(script.contains("if %INTENTOS% GEQ 2 goto fin"))
    }

    @Test
    fun `el script deja constancia del código de salida del instalador`() {
        assertTrue(script.contains("set \"CODIGO=%ERRORLEVEL%\""))
        assertTrue(script.contains("> \"%LOG%.codigo\" echo %CODIGO%"))
        val codigo = script.lines().indexOfFirst { it.contains("%LOG%.codigo") }
        val relanzar = script.lines().indexOfFirst { it.startsWith("if exist \"%EXE%\"") }
        assertTrue(codigo in 0 until relanzar, "el código se escribe antes de relanzar")
    }

    @Test
    fun `el script relanza la app, se borra y cierra la consola`() {
        val lineas = script.lines()
        val relanzar = lineas.indexOfFirst { it.startsWith("if exist \"%EXE%\" start \"\" \"%EXE%\"") }
        val borrar = lineas.indexOfFirst { it.startsWith("del \"%~f0\"") }
        val salir = lineas.indexOfFirst { it.trim() == "exit /b" }

        assertTrue(relanzar >= 0, "debe volver a abrir Xuper")
        assertTrue(borrar > relanzar, "debe borrarse después de relanzar")
        assertTrue(salir > borrar, "debe cerrar la consola al terminar")
    }

    @Test
    fun `el script espera al proceso con un tope de tiempo`() {
        assertTrue(script.contains("if %ESPERAS% GEQ 60 goto listo"), "no puede esperar para siempre")
    }

    @Test
    fun `la carpeta de actualizaciones queda fuera de la instalación`() {
        val ruta = downloader.updateDir.toAbsolutePath().toString().replace('\\', '/').lowercase()

        assertTrue(ruta.endsWith("/xuperupdates"), "ruta=$ruta")
        assertFalse(
            ruta.contains("/xuper/updates"),
            "el MSI es dueño de %LOCALAPPDATA%/Xuper: la actualización podía borrar el script",
        )
    }
}
