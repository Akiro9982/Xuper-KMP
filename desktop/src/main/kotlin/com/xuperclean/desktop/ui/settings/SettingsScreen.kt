package com.xuperclean.desktop.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import com.xuperclean.core.AudioTracks
import com.xuperclean.core.update.AppUpdate
import com.xuperclean.core.update.UpdateConfig
import com.xuperclean.core.update.UpdateController
import com.xuperclean.core.update.UpdateState
import com.xuperclean.core.update.formatBytes
import com.xuperclean.core.ui.design.XuperButton
import com.xuperclean.core.ui.design.XuperChip
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperProgressBar
import com.xuperclean.core.ui.design.XuperSectionTitle
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.desktop.data.DesktopWatchStore
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.update.AppUpdates
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI

/** Ajustes de escritorio: actualizaciones, reproducción y acerca de. */
@Composable
fun SettingsScreen(onExit: () -> Unit) {
    val controller = AppUpdates.current
    val estado by controller.state.collectAsState()
    LaunchedEffect(Unit) { controller.checkIfIdle() }
    val t = xuperType()

    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize().background(XuperColors.Fondo),
        contentPadding = PaddingValues(start = 32.dp, top = 26.dp, end = 32.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(contentType = "settings-header") {
            Column(Modifier.padding(bottom = 4.dp)) {
                Text("Ajustes", style = t.display, color = XuperColors.Texto)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Versión ${controller.currentVersion.name} (${controller.channel.label})",
                    style = t.meta,
                    color = XuperColors.TextoSecundario,
                )
            }
        }
        item(contentType = "updates-card") { Panel { UpdatesCard(controller, estado, onExit) } }
        item(contentType = "playback-card") { Panel { PlaybackCard() } }
        item(contentType = "about-card") { Panel { AboutCard(controller) } }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(XuperShapes.Panel)
            .background(XuperColors.Superficie)
            .border(1.dp, XuperColors.Hairline, XuperShapes.Panel)
            .padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
private fun PlaybackCard() {
    var audio by remember { mutableStateOf(DesktopWatchStore.audioLanguage) }
    var escala by remember { mutableFloatStateOf(DesktopWatchStore.subtitleScale) }
    val context = LocalPlatformContext.current
    val scope = rememberCoroutineScope()
    val t = xuperType()
    XuperSectionTitle(title = "Reproducción")
    Text("Idioma de audio preferido", style = t.titleSmall, color = XuperColors.Texto)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        XuperChip(
            label = "Latino",
            selected = audio == AudioTracks.LATINO,
            onClick = {
                audio = AudioTracks.LATINO
                DesktopWatchStore.audioLanguage = AudioTracks.LATINO
            },
        )
        XuperChip(
            label = "Español",
            selected = audio == AudioTracks.ESPANOL,
            onClick = {
                audio = AudioTracks.ESPANOL
                DesktopWatchStore.audioLanguage = AudioTracks.ESPANOL
            },
        )
    }
    Text("Tamaño de subtítulos", style = t.titleSmall, color = XuperColors.Texto)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0.85f to "85 %", 1f to "100 %", 1.25f to "125 %", 1.5f to "150 %")
            .forEach { (valor, etiqueta) ->
                XuperChip(
                    label = etiqueta,
                    selected = escala == valor,
                    onClick = {
                        escala = valor
                        DesktopWatchStore.subtitleScale = valor
                    },
                )
            }
    }
    XuperButton(
        text = "Limpiar caché de imágenes",
        onClick = {
            scope.launch {
                runCatching {
                    val loader = SingletonImageLoader.get(context)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                }
            }
        },
        primary = false,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Borra los pósters guardados; se volverán a descargar al navegar.",
        style = t.labelSmall,
        color = XuperColors.TextoSecundario,
    )
    val tmdb = XuperRepository.tmdbStatus()
    Text("TMDB", style = t.titleSmall, color = XuperColors.Texto)
    Text(
        tmdb.label,
        style = t.bodySmall,
        color = if (tmdb == com.xuperclean.core.tmdb.TmdbStatus.ACTIVO) {
            XuperColors.TextoSecundario
        } else {
            XuperColors.Error
        },
    )
}

@Composable
private fun UpdatesCard(controller: UpdateController, estado: UpdateState, onExit: () -> Unit) {
    XuperSectionTitle(title = "Actualizaciones")
    Estado(controller, estado, onExit)
    val ocupado = estado is UpdateState.Checking ||
        estado is UpdateState.Downloading ||
        estado is UpdateState.Installing
    XuperButton(
        text = if (estado is UpdateState.Checking) "Buscando…" else "Buscar actualizaciones",
        onClick = { controller.check(force = true) },
        enabled = !ocupado,
        primary = false,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Estado(controller: UpdateController, estado: UpdateState, onExit: () -> Unit) {
    val t = xuperType()
    when (estado) {
        UpdateState.Idle -> Unit

        UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = XuperColors.TextoSecundario,
            )
            Spacer(Modifier.width(8.dp))
            Text("Buscando actualizaciones…", style = t.bodySmall, color = XuperColors.TextoSecundario)
        }

        is UpdateState.UpToDate -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = XuperColors.TextoSecundario,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Tienes la última versión (${controller.currentVersion.name}).",
                    style = t.bodySmall,
                    color = XuperColors.Texto,
                )
            }
            estado.latest?.let { Changelog(it, "Novedades de la última versión publicada") }
        }

        is UpdateState.Available -> {
            Text(
                "Nueva versión ${estado.update.version.name}",
                style = t.title,
                color = XuperColors.Texto,
            )
            Text(
                "Publicada el ${estado.update.publishedDateLabel()} · ${estado.update.asset.sizeLabel()}",
                style = t.meta,
                color = XuperColors.TextoSecundario,
            )
            Changelog(estado.update, "Changelog de ${estado.update.version.name}")
            if (AppUpdates.puedeInstalar) {
                XuperButton(
                    text = "Descargar actualización",
                    onClick = { controller.download() },
                    primary = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    "Estás ejecutando Xuper en modo desarrollo. La instalación automática solo está " +
                        "disponible en la versión instalada con el MSI.",
                    style = t.labelSmall,
                    color = XuperColors.TextoSecundario,
                )
                XuperButton(
                    text = "Abrir releases en GitHub",
                    onClick = { abrirNavegador(UpdateConfig.releasesUrl) },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        is UpdateState.Downloading -> {
            val fraccion = if (estado.total > 0) {
                (estado.downloaded.toFloat() / estado.total).coerceIn(0f, 1f)
            } else {
                0f
            }
            XuperProgressBar(progress = fraccion, modifier = Modifier.fillMaxWidth())
            Text(
                if (estado.total > 0) {
                    "Descargando ${estado.update.version.name}… ${formatBytes(estado.downloaded)} de ${formatBytes(estado.total)}"
                } else {
                    "Descargando ${estado.update.version.name}… ${formatBytes(estado.downloaded)}"
                },
                style = t.bodySmall,
                color = XuperColors.TextoSecundario,
            )
        }

        is UpdateState.Ready -> {
            Text(
                "Descarga verificada. Al instalar, Xuper se cerrará para que el MSI pueda " +
                    "reemplazarlo y se volverá a abrir solo.",
                style = t.bodySmall,
                color = XuperColors.Texto,
            )
            XuperButton(
                text = "Instalar y cerrar Xuper",
                onClick = { controller.installDownloaded() },
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UpdateState.Installing -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = XuperColors.TextoSecundario,
            )
            Spacer(Modifier.width(8.dp))
            Text("Preparando el instalador…", style = t.bodySmall, color = XuperColors.TextoSecundario)
        }

        is UpdateState.InstallLaunched -> {
            // El script ya está listo y espera el cierre: se cierra la app para que
            // el MSI pueda reemplazarla. No se deja una consola esperando.
            LaunchedEffect(estado) { onExit() }
            Text(
                "Instalando ${estado.update.version.name}… Xuper se cerrará y se volverá a abrir solo.",
                style = t.bodySmall,
                color = XuperColors.TextoSecundario,
            )
            XuperButton(
                text = "Cerrar Xuper ahora",
                onClick = onExit,
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UpdateState.PermissionRequired -> Text(
            estado.message,
            style = t.bodySmall,
            color = XuperColors.Error,
        )

        is UpdateState.Failed -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Warning,
                    contentDescription = null,
                    tint = XuperColors.Error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(estado.message, style = t.bodySmall, color = XuperColors.Error)
            }
            if (estado.update != null && AppUpdates.puedeInstalar) {
                XuperButton(
                    text = "Reintentar descarga",
                    onClick = { controller.download() },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Changelog(update: AppUpdate, titulo: String) {
    val t = xuperType()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titulo, style = t.titleSmall, color = XuperColors.Texto)
        Text(
            update.notes.ifBlank { "Este release no incluye notas de cambios." },
            style = t.bodySmall,
            color = XuperColors.TextoSecundario,
        )
        Text(
            text = "Ver release en GitHub",
            style = t.labelSmall,
            color = XuperColors.TextoSecundario,
            modifier = Modifier
                .clip(XuperShapes.Control)
                .clickable { abrirNavegador(update.releaseUrl) }
                .padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun AboutCard(controller: UpdateController) {
    val t = xuperType()
    XuperSectionTitle(title = "Acerca de")
    Text(
        "Xuper ${controller.currentVersion.name} (${controller.channel.label})",
        style = t.bodySmall,
        color = XuperColors.Texto,
    )
    Text(
        "Cliente libre y multiplataforma. Las actualizaciones se consultan y descargan " +
            "únicamente de los releases oficiales del repositorio.",
        style = t.labelSmall,
        color = XuperColors.TextoSecundario,
    )
    Text(
        "Los MSI se guardan en %LOCALAPPDATA%\\Xuper\\updates y se instalan por usuario, " +
            "sin pedir permisos de administrador.",
        style = t.labelSmall,
        color = XuperColors.TextoSecundario,
    )
    Text(
        text = "Código y releases en GitHub",
        style = t.labelSmall,
        color = XuperColors.TextoSecundario,
        modifier = Modifier
            .clip(XuperShapes.Control)
            .clickable { abrirNavegador(UpdateConfig.projectUrl) }
            .padding(vertical = 4.dp),
    )
}

private fun abrirNavegador(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}
