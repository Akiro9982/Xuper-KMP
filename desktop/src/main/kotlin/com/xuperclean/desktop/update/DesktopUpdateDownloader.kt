package com.xuperclean.desktop.update

import com.xuperclean.core.update.AppUpdate
import com.xuperclean.core.update.InstallResult
import com.xuperclean.core.update.UpdateConfig
import com.xuperclean.core.update.UpdateDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Actualizador de escritorio (MSI por usuario).
 *
 * - Descarga en `%LOCALAPPDATA%\XuperUpdates` (fuera de la carpeta de instalación:
 *   una actualización del MSI no puede borrar el instalador a medio ejecutar).
 * - Verifica el SHA-256 publicado por GitHub antes de ejecutar nada.
 * - El MSI se instala con msiexec /passive en modo «por usuario».
 * - Un script .cmd espera a que Xuper cierre, instala (con un reintento) y vuelve a
 *   abrir la app. Solo se lanza cuando el usuario confirma el cierre.
 */
class DesktopUpdateDownloader(
    internal val updateDir: Path = carpetaPorDefecto(),
) : UpdateDownloader {

    override suspend fun download(
        update: AppUpdate,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        require(update.asset.downloadUrl.startsWith("https://github.com/")) {
            "La actualización no apunta a GitHub; se canceló por seguridad."
        }

        Files.createDirectories(updateDir)
        limpiarDescargasAnteriores()

        val destino = updateDir.resolve("xuper-desktop-${update.version.name}.msi")
        val temporal = updateDir.resolve("${destino.fileName}.part")
        Files.deleteIfExists(temporal)

        val conexion = (URI(update.asset.downloadUrl).toURL().openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("User-Agent", UpdateConfig.userAgent)
            setRequestProperty("Accept", "application/octet-stream")
        }

        try {
            if (conexion.responseCode !in 200..299) {
                throw IllegalStateException("La descarga falló (HTTP ${conexion.responseCode}).")
            }

            val total = conexion.contentLengthLong.takeIf { it > 0 } ?: update.asset.size
            val digest = MessageDigest.getInstance("SHA-256")
            var descargado = 0L
            var ultimoAviso = 0L

            conexion.inputStream.use { entrada ->
                Files.newOutputStream(temporal).use { salida ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val leidos = entrada.read(buffer)
                        if (leidos < 0) break
                        salida.write(buffer, 0, leidos)
                        digest.update(buffer, 0, leidos)
                        descargado += leidos
                        if (descargado - ultimoAviso >= 512 * 1024) {
                            ultimoAviso = descargado
                            onProgress(descargado, total)
                        }
                    }
                }
            }
            onProgress(descargado, total)

            val shaEsperado = requireNotNull(update.asset.sha256) {
                "El release de escritorio no publica SHA-256; se canceló por seguridad."
            }
            if (digest.digest().toHex() != shaEsperado.lowercase()) {
                throw IllegalStateException("El archivo descargado no coincide con el SHA-256 publicado.")
            }
            if (update.asset.size > 0 && descargado != update.asset.size) {
                throw IllegalStateException("La descarga quedó incompleta ($descargado de ${update.asset.size} bytes).")
            }

            try {
                Files.move(temporal, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(temporal, destino, StandardCopyOption.REPLACE_EXISTING)
            }
            destino.toAbsolutePath().toString()
        } catch (e: Exception) {
            Files.deleteIfExists(temporal)
            throw e
        } finally {
            conexion.disconnect()
        }
    }

    override suspend fun install(update: AppUpdate, path: String): InstallResult =
        withContext(Dispatchers.IO) {
            val msi = runCatching { Paths.get(path) }.getOrNull()
                ?: return@withContext InstallResult.Failed("La ruta del MSI no es válida.")
            if (!Files.isRegularFile(msi)) {
                return@withContext InstallResult.Failed("El MSI descargado ya no existe. Vuelve a descargarlo.")
            }

            val exe = ejecutableInstalado()
                ?: return@withContext InstallResult.Failed(
                    "La instalación automática solo está disponible en Xuper instalado con el MSI. " +
                        "En modo desarrollo, descarga el MSI desde GitHub Releases.",
                )

            try {
                val script = updateDir.resolve("install-update.cmd")
                val log = updateDir.resolve("install.log")
                Files.writeString(
                    script,
                    scriptDeInstalacion(
                        pid = ProcessHandle.current().pid(),
                        msi = msi.toAbsolutePath(),
                        exe = exe.toAbsolutePath(),
                        log = log.toAbsolutePath(),
                    ),
                    StandardCharsets.UTF_8,
                )
                if (!lanzarScript(script)) {
                    return@withContext InstallResult.Failed(
                        "No se pudo iniciar el instalador. Revisa $script",
                    )
                }
                InstallResult.Started
            } catch (e: Exception) {
                InstallResult.Failed("No se pudo preparar el instalador: ${e.message ?: "sin detalle"}")
            }
        }

    /**
     * Comando con el que se lanza el script.
     *
     * La ruta va **sin comillas manuales**: Java la entrecomilla al construir la línea
     * de comandos. Es la forma canónica y evita ambigüedades con rutas que llevan
     * espacios o comillas (el comando anterior también funcionaba, pero su corrección
     * no era el fallo: el problema era lanzar el instalador al descargar).
     *
     * El script se ejecuta con `cmd /c` dentro de la ventana minimizada. Con `start`
     * directo sobre un .cmd, Windows abre `cmd /K`: la ventana queda abierta al
     * terminar y, como el script se borra a sí mismo, muestra «No se ha encontrado
     * el archivo por lotes».
     */
    internal fun comandoDeLanzamiento(script: Path): List<String> =
        listOf("cmd.exe", "/c", "start", "", "/min", "cmd", "/c", script.toAbsolutePath().toString())

    /** Lanza el .cmd en su propia consola minimizada (sobrevive al cierre de la app). */
    internal fun lanzarScript(script: Path): Boolean = runCatching {
        ProcessBuilder(comandoDeLanzamiento(script))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        true
    }.getOrDefault(false)

    /** `jpackage.app-path` solo existe en la app empaquetada; en desarrollo no se instala. */
    private fun ejecutableInstalado(): Path? {
        val ruta = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() } ?: return null
        var exe = runCatching { Paths.get(ruta) }.getOrNull() ?: return null
        if (Files.isDirectory(exe)) exe = exe.resolve("Xuper.exe")
        return exe.takeIf { Files.isRegularFile(it) }
    }

    private fun limpiarDescargasAnteriores() {
        runCatching {
            Files.newDirectoryStream(updateDir).use { entradas ->
                entradas.forEach { archivo ->
                    val nombre = archivo.fileName.toString()
                    if (nombre.endsWith(".msi") || nombre.endsWith(".part")) {
                        Files.deleteIfExists(archivo)
                    }
                }
            }
        }
    }

    /**
     * Script de instalación.
     *
     * - Espera al proceso de Xuper con `tasklist /FO CSV` + `findstr` sobre el PID
     *   entrecomillado (el `find` anterior coincidía por subcadena y podía esperar a
     *   un PID ajeno para siempre), con un tope de ~2 minutos.
     * - Instala con msiexec /passive y reintenta una vez si falla por un error
     *   transitorio (archivos aún en uso, otra instalación en curso).
     * - Trata 3010 (reinicio requerido) como éxito.
     * - Vuelve a abrir Xuper, se borra a sí mismo desde un proceso aparte (borrar el
     *   archivo en ejecución hace que cmd muestre «No se ha encontrado el archivo por
     *   lotes») y sale con el código del instalador.
     */
    internal fun scriptDeInstalacion(pid: Long, msi: Path, exe: Path, log: Path): String =
        listOf(
            "@echo off",
            "setlocal EnableExtensions",
            "set \"PID=$pid\"",
            "set \"MSI=$msi\"",
            "set \"EXE=$exe\"",
            "set \"LOG=$log\"",
            "set \"ESPERAS=0\"",
            "set \"INTENTOS=0\"",
            ":esperar",
            "tasklist /FI \"PID eq %PID%\" /FO CSV /NH 2>NUL | findstr /L /C:\"\\\"%PID%\\\"\" >NUL",
            "if errorlevel 1 goto listo",
            "set /a ESPERAS+=1",
            "if %ESPERAS% GEQ 60 goto listo",
            "ping -n 2 127.0.0.1 >NUL",
            "goto esperar",
            ":listo",
            "ping -n 3 127.0.0.1 >NUL",
            ":instalar",
            "start \"\" /wait msiexec /i \"%MSI%\" /passive /norestart /L*v \"%LOG%\"",
            "if errorlevel 3010 goto fin",
            "if not errorlevel 1 goto fin",
            "set /a INTENTOS+=1",
            "if %INTENTOS% GEQ 2 goto fin",
            "ping -n 6 127.0.0.1 >NUL",
            "goto instalar",
            ":fin",
            "set \"CODIGO=%ERRORLEVEL%\"",
            "> \"%LOG%.codigo\" echo %CODIGO%",
            "if exist \"%EXE%\" start \"\" \"%EXE%\"",
            "start \"\" /b cmd /c \"ping -n 3 127.0.0.1 >NUL & del \"%~f0\" >NUL 2>&1\"",
            "exit /b %CODIGO%",
        ).joinToString("\r\n", postfix = "\r\n")

    private fun ByteArray.toHex(): String = joinToString("") { byte ->
        (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
    }

    companion object {
        /**
         * Fuera de `%LOCALAPPDATA%\Xuper`: el MSI es dueño de esa carpeta y una
         * actualización podía borrar el script/MSI mientras se ejecutaban.
         */
        private fun carpetaPorDefecto(): Path {
            val local = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                ?: Paths.get(System.getProperty("user.home"), "AppData", "Local").toString()
            return Paths.get(local, "XuperUpdates")
        }
    }
}
