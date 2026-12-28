package com.xuperclean.mobile.ui.settings

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import com.xuperclean.core.AudioTracks
import com.xuperclean.core.update.AppUpdate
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
import com.xuperclean.mobile.data.WatchStore
import com.xuperclean.mobile.data.XuperRepository
import com.xuperclean.mobile.update.AppUpdates
import kotlinx.coroutines.launch

/** Ajustes de la app. Por ahora: actualizaciones, reproducción y acerca de. */
@Composable
fun SettingsScreen() {
    val controller = AppUpdates.current
    val estado by controller.state.collectAsState()
    LaunchedEffect(Unit) { controller.checkIfIdle() }
    val t = xuperType()

    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize().background(XuperColors.Fondo),
        contentPadding = PaddingValues(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(contentType = "settings-header") {
            Column(Modifier.padding(bottom = 4.dp)) {
                Text(
                    text = "Ajustes",
                    style = t.display,
                    color = XuperColors.Texto,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Versión ${controller.currentVersion.name} (${controller.channel.label})",
                    style = t.meta,
                    color = XuperColors.TextoSecundario,
                )
            }
        }
        item(contentType = "updates-card") { Panel { UpdatesCard(controller, estado) } }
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
            .padding(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
private fun UpdatesCard(controller: UpdateController, estado: UpdateState) {
    XuperSectionTitle(title = "Actualizaciones")
    Estado(controller, estado)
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
private fun Estado(controller: UpdateController, estado: UpdateState) {
    val t = xuperType()
    when (estado) {
        // Sin texto en reposo: el botón «Buscar actualizaciones» ya dice la acción.
        UpdateState.Idle -> Unit

        UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = XuperColors.TextoSecundario,
            )
            Spacer(Modifier.width(10.dp))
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
                "Publicada el ${estado.update.publishedDateLabel()}, ${estado.update.asset.sizeLabel()}",
                style = t.meta,
                color = XuperColors.TextoSecundario,
            )
            Changelog(estado.update, "Changelog de ${estado.update.version.name}")
            XuperButton(
                text = "Descargar e instalar",
                onClick = { controller.downloadAndInstall() },
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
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
            Text("Descarga verificada. Lista para instalar.", style = t.bodySmall, color = XuperColors.Texto)
            XuperButton(
                text = "Instalar",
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
            Spacer(Modifier.width(10.dp))
            Text("Abriendo el instalador…", style = t.bodySmall, color = XuperColors.TextoSecundario)
        }

        is UpdateState.InstallLaunched -> Text(
            "El instalador de Android está abierto. Confirma la instalación y vuelve a abrir Xuper.",
            style = t.bodySmall,
            color = XuperColors.TextoSecundario,
        )

        is UpdateState.PermissionRequired -> {
            Text(estado.message, style = t.bodySmall, color = XuperColors.TextoSecundario)
            XuperButton(
                text = "Instalar",
                onClick = { controller.installDownloaded() },
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UpdateState.Failed -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Warning,
                    contentDescription = null,
                    tint = XuperColors.Error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    estado.message,
                    style = t.bodySmall,
                    color = XuperColors.Error,
                )
            }
            if (estado.update != null) {
                XuperButton(
                    text = "Reintentar descarga",
                    onClick = { controller.downloadAndInstall() },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Changelog(update: AppUpdate, titulo: String) {
    val context = LocalContext.current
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
                .clickable {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
                }
                .padding(vertical = 4.dp),
        )
    }
}

/** Preferencias de reproducción: idioma de audio, tamaño de subtítulos y caché de imágenes. */
@Composable
private fun PlaybackCard() {
    var audio by remember { mutableStateOf(WatchStore.audioLanguage) }
    var escala by remember { mutableFloatStateOf(WatchStore.subtitleScale) }
    val context = LocalContext.current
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
                WatchStore.audioLanguage = AudioTracks.LATINO
            },
        )
        XuperChip(
            label = "Español",
            selected = audio == AudioTracks.ESPANOL,
            onClick = {
                audio = AudioTracks.ESPANOL
                WatchStore.audioLanguage = AudioTracks.ESPANOL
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
                        WatchStore.subtitleScale = valor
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
private fun AboutCard(controller: UpdateController) {
    val context = LocalContext.current
    val t = xuperType()
    XuperSectionTitle(title = "Acerca de")
    Text(
        "Xuper ${controller.currentVersion.name} (${controller.channel.label})",
        style = t.bodySmall,
        color = XuperColors.Texto,
    )
    Text(
        "Cliente libre y multiplataforma. Las actualizaciones se consultan y descargan únicamente de los releases oficiales del repositorio.",
        style = t.labelSmall,
        color = XuperColors.TextoSecundario,
    )
    Text(
        text = "Código y releases en GitHub",
        style = t.labelSmall,
        color = XuperColors.TextoSecundario,
        modifier = Modifier
            .clip(XuperShapes.Control)
            .clickable {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Akiro9982/Xuper-KMP")),
                )
            }
            .padding(vertical = 4.dp),
    )
}
