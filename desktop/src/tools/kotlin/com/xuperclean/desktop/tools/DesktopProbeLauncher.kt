package com.xuperclean.desktop.tools

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import java.io.File

/**
 * Lanzador de pruebas de interfaz en segundo plano.
 *
 * Crea un escritorio de Windows propio (`CreateDesktop`) y arranca ahí la sonda de
 * pantalla completa. Todo ocurre en un escritorio que **no es el visible**: la
 * ventana Compose, el HWND de mpv y los cambios de estilo son reales, pero no
 * aparecen en pantalla ni roban el foco, así que el usuario puede seguir usando su
 * equipo mientras se ejecutan las pruebas.
 *
 * Uso: `gradlew :desktop:fullscreenProbe [-Plegacy]` y `gradlew :desktop:playerProbe`.
 */
private const val DESKTOP_ALL_ACCESS = 0x000F01FF
private const val INFINITE = 0xFFFFFFFF.toInt()

private interface User32Desktop : Library {
    fun CreateDesktopW(
        nombre: WString,
        dispositivo: WString?,
        devmode: Pointer?,
        flags: Int,
        acceso: Int,
        atributos: Pointer?,
    ): WinNT.HANDLE?

    fun CloseDesktop(escritorio: WinNT.HANDLE): Boolean
}

fun main(args: Array<String>) {
    val legacy = args.contains("--legacy")
    val player = args.contains("--player")
    val update = args.contains("--update")
    val tmdb = args.contains("--tmdb")
    val shot = args.contains("--shot")
    val propios = setOf("--legacy", "--player", "--update", "--tmdb", "--shot")
    val extra = args.filter { it !in propios }
    val sonda = when {
        player -> "com.xuperclean.desktop.tools.PlayerProbeKt"
        update -> "com.xuperclean.desktop.tools.UpdateProbeKt"
        tmdb -> "com.xuperclean.desktop.tools.TmdbProbeKt"
        shot -> "com.xuperclean.desktop.tools.UiShotProbeKt"
        else -> "com.xuperclean.desktop.tools.FullscreenProbeKt"
    }
    val user32 = Native.load("user32", User32Desktop::class.java)
    val nombre = "XuperProbe-${ProcessHandle.current().pid()}-${System.currentTimeMillis() % 100000}"
    val escritorio = user32.CreateDesktopW(WString(nombre), null, null, 0, DESKTOP_ALL_ACCESS, null)
    if (escritorio == null) {
        System.err.println("No se pudo crear el escritorio oculto: ${Native.getLastError()}")
        kotlin.system.exitProcess(2)
    }
    println("Escritorio oculto creado: $nombre (la prueba no aparece en pantalla)")

    val reporte = File(System.getProperty("java.io.tmpdir"), "xuper-fullscreen-$nombre.txt")
    reporte.delete()

    val classpath = System.getProperty("xuper.probe.classpath")
        ?: System.getProperty("java.class.path")
    val java = File(System.getProperty("java.home"), "bin/java.exe")
    val comando = buildString {
        append('"').append(java.absolutePath).append("\" ")
        append("-Dfile.encoding=UTF-8 ")
        append("--enable-native-access=ALL-UNNAMED ")
        append("-cp \"").append(classpath).append("\" ")
        append(sonda).append(" ")
        append("--report=\"").append(reporte.absolutePath).append("\" ")
        if (legacy) append("--legacy")
        extra.forEach { append(' ').append(it) }
    }

    val si = WinBase.STARTUPINFO().apply {
        cb = WinDef.DWORD(size().toLong())
        lpDesktop = nombre
        write()
    }
    val pi = WinBase.PROCESS_INFORMATION()
    val ok = Kernel32.INSTANCE.CreateProcess(
        null,
        comando,
        null,
        null,
        false,
        WinDef.DWORD(0),
        null,
        System.getProperty("user.dir"),
        si,
        pi,
    )

    var codigo = -1
    if (!ok) {
        System.err.println("CreateProcess falló: ${Native.getLastError()}")
    } else {
        Kernel32.INSTANCE.WaitForSingleObject(pi.hProcess, INFINITE)
        val salida = IntByReference()
        if (Kernel32.INSTANCE.GetExitCodeProcess(pi.hProcess, salida)) {
            codigo = salida.value
        }
        Kernel32.INSTANCE.CloseHandle(pi.hProcess)
        Kernel32.INSTANCE.CloseHandle(pi.hThread)
    }

    if (reporte.isFile) println(reporte.readText(Charsets.UTF_8))
    else System.err.println("La sonda no dejó informe (código $codigo)")
    reporte.delete()
    user32.CloseDesktop(escritorio)

    kotlin.system.exitProcess(if (ok) codigo else 3)
}
