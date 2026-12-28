package com.xuperclean.core.history

import java.io.File

/**
 * Rutas oficiales del historial local. Están fuera de la carpeta de instalación:
 *  - Android/TV: `filesDir/history/history.json` (datos privados de la app; sobreviven
 *    a la actualización del APK).
 *  - Escritorio: `~/.xuper/history/history.json` (el MSI instala en
 *    `%LOCALAPPDATA%\Xuper` y el actualizador usa `%LOCALAPPDATA%\XuperUpdates`).
 */
public object HistoryLocations {

    public fun androidHistoryFile(filesDir: File): File =
        File(File(filesDir, "history"), "history.json")

    public fun desktopHistoryFile(
        userHome: String = System.getProperty("user.home"),
    ): File = File(File(File(userHome, ".xuper"), "history"), "history.json")
}

/**
 * Instancia única del historial para la app en ejecución. Las pantallas y los
 * reproductores la obtienen con [repository]; el arranque llama a [init] una vez y el
 * ciclo de vida llama a [flush] al pasar a segundo plano o cerrar la ventana.
 */
public object HistoryRuntime {

    private val lock = Any()
    private var instance: HistoryRepository? = null

    public fun init(historyFile: File, legacyRaw: String? = null): HistoryRepository =
        synchronized(lock) {
            instance ?: HistoryRepository(
                storage = JvmHistoryFileStore(historyFile),
                legacyRaw = legacyRaw,
                clock = { System.currentTimeMillis() },
            ).also { instance = it }
        }

    public val repository: HistoryRepository
        get() = repositoryOrNull() ?: error("HistoryRuntime no fue inicializado")

    /** Para reproductores y sondas que pueden ejecutarse sin el arranque normal de la app. */
    public fun repositoryOrNull(): HistoryRepository? = synchronized(lock) { instance }

    public fun isInitialized(): Boolean = synchronized(lock) { instance != null }

    /** Devuelve `true` si no queda nada pendiente por guardar. */
    public fun flush(): Boolean = synchronized(lock) {
        instance?.flush() ?: true
    }
}
