package com.xuperclean.desktop.update

import com.xuperclean.core.update.AppUpdate
import com.xuperclean.core.update.AppVersion
import com.xuperclean.core.update.InstallResult
import com.xuperclean.core.update.UpdateAsset
import com.xuperclean.core.update.UpdateChannel
import com.xuperclean.core.update.UpdateCheck
import com.xuperclean.core.update.UpdateChecker
import com.xuperclean.core.update.UpdateController
import com.xuperclean.core.update.UpdateDownloader
import com.xuperclean.core.update.UpdateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Flujo de actualización del escritorio, sin red ni instalación real.
 *
 * El fallo original lanzaba el instalador al terminar la descarga: el script quedaba
 * esperando en una consola abierta y podía solaparse con un segundo intento. El flujo
 * correcto es descargar → confirmar → lanzar el instalador.
 */
class UpdateFlowTest {

    private val actual = AppVersion(0, 2, 5)
    private val nueva = AppVersion(0, 2, 6)
    private val update = AppUpdate(
        channel = UpdateChannel.DESKTOP,
        version = nueva,
        tag = "desktop-v0.2.6",
        title = "Xuper 0.2.6",
        notes = "notas",
        publishedAt = "2026-12-14T00:00:00Z",
        releaseUrl = "https://example.com",
        asset = UpdateAsset(
            name = "xuper-desktop-0.2.6.msi",
            downloadUrl = "https://github.com/x/y/xuper-desktop-0.2.6.msi",
            size = 100,
            sha256 = "0".repeat(64),
        ),
    )

    private class FalsoChecker(private val update: AppUpdate?) : UpdateChecker {
        override suspend fun check(channel: UpdateChannel, current: AppVersion): UpdateCheck =
            UpdateCheck(channel, current, latest = update, isNewer = update != null)
    }

    private class FalsoDownloader(
        private val bloqueo: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
    ) : UpdateDownloader {
        var descargas = 0
        var instalaciones = 0
        override suspend fun download(update: AppUpdate, onProgress: (Long, Long) -> Unit): String {
            descargas++
            onProgress(update.asset.size, update.asset.size)
            bloqueo?.await()
            return "C:/falso/xuper.msi"
        }

        override suspend fun install(update: AppUpdate, path: String): InstallResult {
            instalaciones++
            return InstallResult.Started
        }
    }

    private fun controlador(downloader: FalsoDownloader) = UpdateController(
        client = FalsoChecker(update),
        channel = UpdateChannel.DESKTOP,
        currentVersion = actual,
        downloader = downloader,
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun `descargar no lanza el instalador hasta confirmar`() {
        val downloader = FalsoDownloader()
        val controller = controlador(downloader)
        controller.check()

        controller.download()

        assertTrue(controller.state.value is UpdateState.Ready, "estado=${controller.state.value}")
        assertEquals(1, downloader.descargas)
        assertEquals(0, downloader.instalaciones, "no debe lanzar el instalador al descargar")
    }

    @Test
    fun `confirmar la instalacion lanza el instalador una vez`() {
        val downloader = FalsoDownloader()
        val controller = controlador(downloader)
        controller.check()
        controller.download()

        controller.installDownloaded()

        assertTrue(controller.state.value is UpdateState.InstallLaunched)
        assertEquals(1, downloader.instalaciones)
    }

    @Test
    fun `movil y tv conservan la descarga e instalacion en un paso`() {
        val downloader = FalsoDownloader()
        val controller = controlador(downloader)
        controller.check()

        controller.downloadAndInstall()

        assertTrue(controller.state.value is UpdateState.InstallLaunched)
        assertEquals(1, downloader.descargas)
        assertEquals(1, downloader.instalaciones)
    }

    @Test
    fun `descargar dos veces no duplica la descarga en curso`() {
        val bloqueo = kotlinx.coroutines.CompletableDeferred<Unit>()
        val downloader = FalsoDownloader(bloqueo)
        val controller = controlador(downloader)
        controller.check()

        controller.download()
        // Con la primera descarga aún en curso, la segunda pulsación se ignora.
        controller.download()

        assertEquals(1, downloader.descargas)
        assertEquals(0, downloader.instalaciones)
        bloqueo.complete(Unit)
    }

    @Test
    fun `sin actualizacion disponible el estado queda al dia`() {
        val downloader = FalsoDownloader()
        val controller = UpdateController(
            client = FalsoChecker(null),
            channel = UpdateChannel.DESKTOP,
            currentVersion = actual,
            downloader = downloader,
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
        controller.check()

        assertFalse(controller.state.value is UpdateState.Available)
        assertTrue(controller.state.value is UpdateState.UpToDate)
    }
}
