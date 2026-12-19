package com.xuperclean.desktop.tools

import com.xuperclean.desktop.update.DesktopUpdateDownloader
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * Auditoría del actualizador de escritorio.
 *
 * Comprueba, en un escritorio de Windows oculto y sin tocar la instalación real:
 *  1. que el script se lanza y se ejecuta (el fallo de comillas abría una consola
 *     vacía que se quedaba abierta),
 *  2. que el script generado espera al PID correcto, instala, relanza la app y se
 *     borra a sí mismo,
 *  3. que un fallo de instalación se reintenta una vez,
 *  4. que el comando de lanzamiento pasa la ruta sin comillas manuales (Java cita).
 *
 * El msiexec real se sustituye por un marcador para no instalar nada.
 */
private var fallos = 0
private val reporte = StringBuilder()

private fun linea(texto: String) {
    println(texto)
    reporte.appendLine(texto)
}

private fun comprobar(ok: Boolean, descripcion: String, detalle: String = "") {
    if (!ok) fallos++
    linea("${if (ok) "OK  " else "FALLO"} $descripcion${if (detalle.isBlank()) "" else "  [$detalle]"}")
}

private fun esperar(condicion: () -> Boolean, maxMs: Long): Boolean {
    val fin = System.currentTimeMillis() + maxMs
    while (System.currentTimeMillis() < fin) {
        if (condicion()) return true
        Thread.sleep(100)
    }
    return condicion()
}

/** `true` si el sistema tiene un proceso con esa imagen (consulta exacta con tasklist). */
private fun procesoConNombre(nombre: String): Boolean {
    val proceso = ProcessBuilder("tasklist", "/FI", "IMAGENAME eq $nombre", "/NH")
        .redirectErrorStream(true)
        .start()
    val texto = proceso.inputStream.bufferedReader().readText()
    proceso.waitFor()
    return texto.contains(nombre, ignoreCase = true)
}

/** `true` si queda alguna consola ejecutando [fragmento]. */
private fun hayConsolaCon(fragmento: String): Boolean =
    ProcessHandle.allProcesses().toList().any { h ->
        h.info().commandLine().orElse("").contains(fragmento, ignoreCase = true)
    }

private fun matarProcesos(fragmento: String) {
    ProcessHandle.allProcesses().toList()
        .filter { h -> h.info().commandLine().orElse("").contains(fragmento, ignoreCase = true) }
        .forEach { runCatching { it.destroyForcibly() } }
}

/** Termina todos los procesos de una imagen (taskkill /F) y espera a que desaparezcan. */
private fun matarImagen(nombre: String, maxMs: Long = 20_000) {
    runCatching {
        ProcessBuilder("taskkill", "/F", "/IM", nombre).redirectErrorStream(true).start().waitFor()
    }
    esperar({ !procesoConNombre(nombre) }, maxMs)
}

/** Desinstala el MSI de auditoría (por usuario, silencioso). */
private fun desinstalar(msi: File) {
    runCatching {
        ProcessBuilder("msiexec.exe", "/x", msi.absolutePath, "/qn", "/norestart")
            .start()
            .waitFor(180, java.util.concurrent.TimeUnit.SECONDS)
    }
}

/**
 * Instalación REAL: ejecuta el script generado con msiexec sobre un MSI desechable
 * (`XuperUpdateAudit`), comprueba que no instala hasta que la «app» cierra, que el
 * instalador termina con código correcto, que relanza la app, que no queda ninguna
 * consola y que la auditoría se desinstala sin tocar Xuper.
 */
private fun auditarInstalacionReal(msi: File) {
    linea("== Instalación real con msiexec (MSI desechable) ==")
    comprobar(msi.isFile, "el MSI de auditoría existe", msi.absolutePath)
    val nombre = "XuperUpdateAudit"
    val local = System.getenv("LOCALAPPDATA")
        ?: File(System.getProperty("user.home"), "AppData\\Local").absolutePath
    val instalado = Paths.get(local, nombre)
    val exe = instalado.resolve("$nombre.exe")

    // Restos de una auditoría anterior.
    if (Files.exists(instalado)) {
        desinstalar(msi)
        esperar({ !Files.exists(instalado) }, 60_000)
    }

    val dir = Files.createTempDirectory("xuper-update-real").toFile()
    val downloader = DesktopUpdateDownloader(dir.toPath())
    val log = File(dir, "real-install.log")
    val codigo = File(dir, "real-install.log.codigo")
    val script = File(dir, "install-update.cmd")

    // Proceso que hace de Xuper: vive ~3 s. El script no debe instalar antes.
    val procesoApp = ProcessBuilder("cmd.exe", "/c", "ping -n 4 127.0.0.1 >NUL").start()
    val inicio = System.currentTimeMillis()
    script.writeText(
        downloader.scriptDeInstalacion(procesoApp.pid(), msi.toPath(), exe, log.toPath()),
    )
    comprobar(downloader.lanzarScript(script.toPath()), "se lanza el script con msiexec real")

    Thread.sleep(1_200)
    comprobar(
        !Files.exists(exe),
        "no instala mientras la app sigue abierta",
        "exe existe=${Files.exists(exe)}",
    )

    val termino = esperar({ !script.isFile }, 180_000)
    comprobar(termino, "el script termina y se borra", "transcurrido=${System.currentTimeMillis() - inicio} ms")
    comprobar(
        Files.isRegularFile(exe),
        "msiexec instaló la app de auditoría",
        exe.toString(),
    )
    val logTexto = runCatching { log.readText(Charsets.UTF_16) }.getOrDefault("")
    comprobar(
        logTexto.contains("Installation success", ignoreCase = true) ||
            logTexto.contains("status: 0", ignoreCase = true),
        "el log de msiexec registra la instalación correcta",
        "log=${log.length()} bytes",
    )
    comprobar(
        codigo.isFile && codigo.readText(Charsets.UTF_8).trim() in setOf("0", "3010"),
        "código de salida del instalador correcto",
        "codigo=${runCatching { codigo.readText().trim() }.getOrNull()}",
    )
    comprobar(
        esperar({ procesoConNombre("$nombre.exe") }, 20_000),
        "el script volvió a abrir la app tras instalar",
    )
    comprobar(
        !hayConsolaCon(script.name),
        "no queda ninguna consola abierta",
    )

    // La app relanzada mantiene bloqueados los JAR: hay que cerrarla antes de desinstalar.
    matarImagen("$nombre.exe")
    comprobar(!procesoConNombre("$nombre.exe"), "la app de auditoría se cierra por completo")
    desinstalar(msi)
    comprobar(
        esperar({ !Files.exists(instalado) }, 90_000),
        "la app de auditoría se desinstala (Xuper real intacto)",
        instalado.toString(),
    )
    dir.deleteRecursively()
}

fun main(args: Array<String>) {
    val destino = args.firstOrNull { it.startsWith("--report=") }
        ?.substringAfter('=')?.takeIf { it.isNotBlank() }?.let(::File)
    val msiReal = args.firstOrNull { it.startsWith("--real=") }
        ?.substringAfter('=')?.takeIf { it.isNotBlank() }?.let(::File)
    linea("== Auditoría del actualizador de escritorio ==")
    try {
        ejecutar()
        if (msiReal != null) auditarInstalacionReal(msiReal)
    } catch (e: Throwable) {
        fallos++
        linea("FALLO excepción: ${e::class.simpleName}: ${e.message}")
    } finally {
        linea(if (fallos == 0) "RESULTADO: OK" else "RESULTADO: $fallos fallo(s)")
        destino?.writeText(reporte.toString(), Charsets.UTF_8)
    }
    exitProcess(if (fallos == 0) 0 else 1)
}

private fun ejecutar() {
    val dir = Files.createTempDirectory("xuper-update-probe").toFile()
    val downloader = DesktopUpdateDownloader(dir.toPath())

    // --- 0) el comando ANTIGUO (comillas manuales) también funcionaba: no era la
    // causa. Se deja constancia para no atribuir el fallo a algo que no lo era.
    for ((etiqueta, carpeta) in listOf(
        "sin espacios" to File(dir, "legado"),
        "con espacios" to File(dir, "legado con espacios"),
    )) {
        carpeta.mkdirs()
        val marca = File(carpeta, "marca.txt")
        val scriptLegado = File(carpeta, "legado.cmd")
        scriptLegado.writeText("@echo off\r\n> \"${marca.absolutePath}\" echo ok\r\nexit /b\r\n")
        // Comando exacto del código anterior: comillas manuales dentro del argumento.
        ProcessBuilder(
            "cmd.exe", "/c", "start", "", "/min", "\"${scriptLegado.absolutePath}\"",
        ).start()
        val ejecutado = esperar({ marca.isFile }, 6_000)
        comprobar(
            ejecutado,
            "comando antiguo $etiqueta: ejecuta el script (no era la causa del fallo)",
            "marca=${marca.isFile}",
        )
        matarProcesos(scriptLegado.name)
    }

    // --- 0b) causa real del «primer intento no actualiza»: el flujo antiguo lanzaba
    // un script por intento y todos esperaban al cierre; al cerrar, varios msiexec
    // competían (el segundo suele ser el que aplica).
    val procesoCompartido = ProcessBuilder("cmd.exe", "/c", "ping -n 4 127.0.0.1 >NUL").start()
    val marcasConcurrentes = listOf(File(dir, "concurrente-1.txt"), File(dir, "concurrente-2.txt"))
    val scriptsConcurrentes = marcasConcurrentes.mapIndexed { i, marca ->
        File(dir, "concurrente-$i.cmd").also { s ->
            s.writeText(
                downloader.scriptDeInstalacion(
                    procesoCompartido.pid(),
                    File(dir, "dummy.msi").toPath(),
                    File(dir, "sin-relanzar.cmd").toPath(),
                    marca.toPath(),
                ).replace(
                    "start \"\" /wait msiexec /i \"%MSI%\" /passive /norestart /L*v \"%LOG%\"",
                    ">\"%LOG%\" echo instalado",
                ),
            )
        }
    }
    scriptsConcurrentes.forEach { downloader.lanzarScript(it.toPath()) }
    comprobar(
        esperar({ marcasConcurrentes.all { it.isFile } }, 20_000),
        "dos intentos lanzados al descargar = dos instaladores a la vez (causa)",
        marcasConcurrentes.joinToString { it.isFile.toString() },
    )
    scriptsConcurrentes.forEach { matarProcesos(it.name) }

    // --- 1) el lanzador ejecuta el script (comillas)
    val marcaSimple = File(dir, "lanzado.txt")
    val simple = File(dir, "simple.cmd")
    simple.writeText("@echo off\r\n> \"${marcaSimple.absolutePath}\" echo ok\r\nexit /b\r\n")
    val lanzado = downloader.lanzarScript(simple.toPath())
    comprobar(lanzado, "lanzarScript devuelve true")
    comprobar(
        esperar({ marcaSimple.isFile }, 10_000),
        "el script lanzado se ejecuta (no se abre una consola vacía)",
        "marcador=${marcaSimple.isFile}",
    )

    val comando = downloader.comandoDeLanzamiento(simple.toPath())
    comprobar(
        comando.none { it.contains('"') },
        "el comando pasa la ruta sin comillas manuales (Java las añade)",
        comando.joinToString(" | "),
    )
    comprobar(
        comando.take(6) == listOf("cmd.exe", "/c", "start", "", "/min", "cmd"),
        "el script se abre en consola propia y minimizada y se ejecuta con cmd /c",
        comando.take(6).joinToString(" "),
    )

    // --- 2) script completo: espera al PID, «instala», relanza y se borra
    val marcaRelanzado = File(dir, "relanzado.txt")
    val relanzar = File(dir, "relanzar.cmd")
    relanzar.writeText("@echo off\r\n> \"${marcaRelanzado.absolutePath}\" echo ok\r\nexit /b\r\n")
    val log = File(dir, "install.log")
    val msiFalso = File(dir, "dummy.msi")

    // Proceso que hace de «Xuper»: vive ~3 s y debe terminar antes de instalar.
    val procesoApp = ProcessBuilder("cmd.exe", "/c", "ping -n 4 127.0.0.1 >NUL").start()
    val pidApp = procesoApp.pid()

    val script = File(dir, "install-update.cmd")
    val contenido = downloader
        .scriptDeInstalacion(pidApp, msiFalso.toPath(), relanzar.toPath(), log.toPath())
        .replace(
            "start \"\" /wait msiexec /i \"%MSI%\" /passive /norestart /L*v \"%LOG%\"",
            ">\"%LOG%\" echo instalado",
        )
    script.writeText(contenido)
    comprobar(
        !contenido.contains("msiexec /i"),
        "el script de prueba no invoca el msiexec real",
    )
    comprobar(
        script.readText().contains("findstr /L /C:\"\\\"%PID%\\\"\""),
        "la espera usa CSV + findstr con el PID entrecomillado (sin subcadenas)",
        "línea presente",
    )

    val inicio = System.currentTimeMillis()
    comprobar(downloader.lanzarScript(script.toPath()), "el script completo se lanza")
    comprobar(
        esperar({ log.isFile && log.readText(Charsets.UTF_8).contains("instalado") }, 25_000),
        "el script instala después de que Xuper cierre",
        "log=${runCatching { log.readText() }.getOrNull()?.trim()}",
    )
    val transcurrido = System.currentTimeMillis() - inicio
    comprobar(
        transcurrido >= 2_000,
        "esperó al proceso de la app antes de instalar",
        "${transcurrido} ms (el proceso vive ~3 s)",
    )
    comprobar(
        esperar({ marcaRelanzado.isFile }, 15_000),
        "el script vuelve a abrir Xuper al terminar",
        "relanzado=${marcaRelanzado.isFile}",
    )
    comprobar(
        esperar({ !script.isFile }, 10_000),
        "el script se borra a sí mismo (no queda nada ejecutándose)",
        "script existe=${script.isFile}",
    )
    comprobar(
        !hayConsolaCon(script.name),
        "no queda ninguna consola abierta tras terminar el script",
    )
    comprobar(
        log.isFile && log.readText(Charsets.UTF_8).contains("instalado"),
        "dejó constancia de la instalación en el log",
    )
    if (procesoApp.isAlive) procesoApp.destroyForcibly()

    // --- 3) reintento: el primer «msiexec» falla y el segundo funciona
    val marcaReintento = File(dir, "reintento.txt")
    val relanzar2 = File(dir, "relanzar2.cmd")
    relanzar2.writeText("@echo off\r\nexit /b\r\n")
    val log2 = File(dir, "install2.log")
    val script2 = File(dir, "install-update-2.cmd")
    // PID inexistente: la espera termina de inmediato y solo se prueba el reintento.
    val contenido2 = downloader
        .scriptDeInstalacion(999_999L, msiFalso.toPath(), relanzar2.toPath(), log2.toPath())
        .replace(
            "start \"\" /wait msiexec /i \"%MSI%\" /passive /norestart /L*v \"%LOG%\"",
            "call :msiexec_falso",
        )
        .replace(
            ":fin",
            ":msiexec_falso\r\n" +
                "if \"%INTENTOS%\"==\"0\" (\r\n" +
                "  > \"${marcaReintento.absolutePath}\" echo primer-intento\r\n" +
                "  exit /b 1\r\n" +
                ")\r\n" +
                "> \"${marcaReintento.absolutePath}\" echo segundo-intento\r\n" +
                "exit /b 0\r\n" +
                ":fin",
        )
    script2.writeText(contenido2)
    comprobar(downloader.lanzarScript(script2.toPath()), "el script de reintento se lanza")
    comprobar(
        esperar({ marcaReintento.isFile && marcaReintento.readText().contains("segundo") }, 20_000),
        "un fallo del instalador se reintenta una vez",
        "marca=${runCatching { marcaReintento.readText() }.getOrNull()}",
    )

    dir.deleteRecursively()
}
