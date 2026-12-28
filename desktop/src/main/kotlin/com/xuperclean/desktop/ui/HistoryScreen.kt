package com.xuperclean.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.history.HistoryData
import com.xuperclean.core.history.HistoryEpisodeView
import com.xuperclean.core.history.HistoryItemStatus
import com.xuperclean.core.history.HistoryPlaybackResolver
import com.xuperclean.core.history.HistoryPresentation
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.core.history.HistoryTarget
import com.xuperclean.core.history.HistoryTitle
import com.xuperclean.core.history.HistoryTitleView
import com.xuperclean.core.ui.design.XuperButton
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperProgressBar
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.common.PosterImage
import com.xuperclean.desktop.ui.player.PlayerPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Sección Historial de escritorio: una entrada por serie ordenada por actividad, ficha
 * con sus episodios y acciones por serie/episodio. Lee el historial local sin red; solo
 * al reanudar consulta la ficha al portal. Si la serie ya no existe, el registro se queda.
 */
@Composable
fun HistoryScreen(onPlay: (PlayerPayload) -> Unit) {
    val repo = HistoryRuntime.repositoryOrNull()
    val vacio = remember { MutableStateFlow(HistoryData()) }
    val data by (repo?.state ?: vacio).collectAsState()
    val entries = remember(data) { HistoryPresentation.entries(data) }
    var seleccionada by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var resolviendo by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reproducir(title: HistoryTitle, target: HistoryTarget?) {
        if (target == null || resolviendo) return
        resolviendo = true
        errorMsg = null
        scope.launch {
            val resuelto = HistoryPlaybackResolver.resolve(title, target) { id, tipo ->
                XuperRepository.itemData(id, tipo)
            }
            resolviendo = false
            val episodio = resuelto?.episode
            if (resuelto == null || (title.kind == com.xuperclean.core.history.HistoryKind.SERIES && episodio == null)) {
                errorMsg = HistoryPresentation.unavailableMessage(title.title)
                return@launch
            }
            val payload = if (title.kind == com.xuperclean.core.history.HistoryKind.SERIES) {
                PlayerPayload.Episode(
                    asset = resuelto.asset,
                    episode = episodio!!,
                    tituloSerie = resuelto.tituloSerie,
                    temporada = resuelto.temporada,
                    serieKey = resuelto.serieKey,
                    startFromZero = resuelto.startsFromZero,
                )
            } else {
                PlayerPayload.Vod(resuelto.asset)
            }
            onPlay(payload)
        }
    }

    fun marcarSerieVista(entry: HistoryTitleView) {
        val r = repo ?: return
        entry.episodes.forEach { vista -> r.markWatched(entry.title.id, vista.episode.key) }
    }

    Box(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        val titulo = entries.firstOrNull { it.title.id == seleccionada }
        if (titulo != null) {
            DetalleSerie(
                entry = titulo,
                errorMsg = errorMsg,
                resolviendo = resolviendo,
                onVolver = { seleccionada = null; errorMsg = null },
                onResumeSerie = { reproducir(titulo.title, titulo.target) },
                onMarcarSerie = { marcarSerieVista(titulo) },
                onEliminarSerie = {
                    repo?.removeTitle(titulo.title.id)
                    seleccionada = null
                },
                onResumeEpisodio = { ep -> reproducir(titulo.title, ep.target) },
                onMarcarEpisodio = { ep ->
                    repo?.markWatched(titulo.title.id, ep.episode.key)
                },
                onDesmarcarEpisodio = { ep ->
                    repo?.markUnwatched(titulo.title.id, ep.episode.key)
                },
                onEliminarEpisodio = { ep ->
                    repo?.removeEpisode(titulo.title.id, ep.episode.key)
                },
            )
            return@Box
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 26.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    HistoryPresentation.SECTION_HISTORY,
                    style = xuperType().display,
                    color = XuperColors.Texto,
                    modifier = Modifier.weight(1f),
                )
                if (entries.isNotEmpty()) {
                    Text(
                        "${entries.size} títulos",
                        style = xuperType().meta,
                        color = XuperColors.TextoSecundario,
                    )
                }
            }
            errorMsg?.let { mensaje ->
                Text(
                    mensaje,
                    style = xuperType().bodySmall,
                    color = XuperColors.Error,
                    modifier = Modifier.padding(horizontal = 32.dp, vertical = 6.dp),
                )
            }
            if (entries.isEmpty()) {
                XuperEmptyState(
                    title = HistoryPresentation.EMPTY_TITLE,
                    message = HistoryPresentation.EMPTY_MESSAGE,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 32.dp, top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(entries, key = { it.title.id }) { entry ->
                        EntradaHistorial(
                            entry = entry,
                            onOpen = { seleccionada = entry.title.id },
                            onResume = { reproducir(entry.title, entry.target) },
                            onMarcarSerie = { marcarSerieVista(entry) },
                            onEliminar = { repo?.removeTitle(entry.title.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntradaHistorial(
    entry: HistoryTitleView,
    onOpen: () -> Unit,
    onResume: () -> Unit,
    onMarcarSerie: () -> Unit,
    onEliminar: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val t = xuperType()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(XuperColors.Superficie)
            .border(1.dp, XuperColors.Hairline, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
        ) {
            PosterImage(asset = entry.posterAsset, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                entry.title.title.fixDisplayText(),
                style = t.titleSmall,
                color = XuperColors.Texto,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                entry.subtitle.fixDisplayText(),
                style = t.meta,
                color = XuperColors.TextoSecundario,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    entry.statusText,
                    if (entry.title.kind == com.xuperclean.core.history.HistoryKind.SERIES && entry.totalCount > 0) {
                        "${entry.watchedCount} de ${entry.totalCount} episodios vistos"
                    } else null,
                ).joinToString(" · "),
                style = t.labelSmall,
                color = XuperColors.TextoApagado,
            )
            if (entry.progressFraction > 0f) {
                XuperProgressBar(
                    progress = entry.progressFraction,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
            }
        }
        XuperButton(
            text = HistoryPresentation.ACTION_RESUME,
            onClick = onResume,
            enabled = entry.target != null,
        )
        Box {
            TextButton(onClick = { menu = true }) { Text("Opciones") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(HistoryPresentation.ACTION_RESUME) },
                    enabled = entry.target != null,
                    onClick = { menu = false; onResume() },
                )
                DropdownMenuItem(
                    text = { Text(HistoryPresentation.ACTION_WATCH_SERIES) },
                    onClick = { menu = false; onMarcarSerie() },
                )
                DropdownMenuItem(
                    text = { Text(HistoryPresentation.ACTION_REMOVE) },
                    onClick = { menu = false; onEliminar() },
                )
            }
        }
    }
}

@Composable
private fun DetalleSerie(
    entry: HistoryTitleView,
    errorMsg: String?,
    resolviendo: Boolean,
    onVolver: () -> Unit,
    onResumeSerie: () -> Unit,
    onMarcarSerie: () -> Unit,
    onEliminarSerie: () -> Unit,
    onResumeEpisodio: (HistoryEpisodeView) -> Unit,
    onMarcarEpisodio: (HistoryEpisodeView) -> Unit,
    onDesmarcarEpisodio: (HistoryEpisodeView) -> Unit,
    onEliminarEpisodio: (HistoryEpisodeView) -> Unit,
) {
    val t = xuperType()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        XuperButton(text = "← Volver al historial", onClick = onVolver, primary = false)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.width(110.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))) {
                PosterImage(asset = entry.posterAsset, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    entry.title.title.fixDisplayText(),
                    style = t.headline,
                    color = XuperColors.Texto,
                )
                if (entry.latestLabel != null) {
                    Text(
                        entry.subtitle.fixDisplayText(),
                        style = t.body,
                        color = XuperColors.TextoSecundario,
                    )
                }
                Text(
                    listOfNotNull(
                        entry.statusText,
                        if (entry.totalCount > 0) "${entry.watchedCount} de ${entry.totalCount} episodios vistos" else null,
                    ).joinToString(" · "),
                    style = t.meta,
                    color = XuperColors.TextoSecundario,
                )
                if (entry.progressFraction > 0f) {
                    XuperProgressBar(progress = entry.progressFraction, modifier = Modifier.fillMaxWidth(0.5f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    XuperButton(
                        text = HistoryPresentation.ACTION_RESUME,
                        onClick = onResumeSerie,
                        enabled = entry.target != null && !resolviendo,
                    )
                    XuperButton(
                        text = if (entry.title.kind == com.xuperclean.core.history.HistoryKind.SERIES) {
                            HistoryPresentation.ACTION_WATCH_SERIES
                        } else {
                            HistoryPresentation.ACTION_WATCH
                        },
                        onClick = onMarcarSerie,
                        primary = false,
                    )
                    XuperButton(
                        text = HistoryPresentation.ACTION_REMOVE,
                        onClick = onEliminarSerie,
                        primary = false,
                    )
                }
            }
        }
        if (!errorMsg.isNullOrBlank()) {
            Text(errorMsg, style = t.bodySmall, color = XuperColors.Error)
        }
        Text(
            "Episodios en tu historial",
            style = t.section,
            color = XuperColors.Texto,
        )
        if (entry.episodes.isEmpty()) {
            Text(HistoryPresentation.EPISODES_EMPTY, style = t.body, color = XuperColors.TextoSecundario)
        } else {
            entry.episodes.forEach { ep ->
                FilaEpisodio(
                    ep = ep,
                    resolviendo = resolviendo,
                    onResume = { onResumeEpisodio(ep) },
                    onMarcar = { onMarcarEpisodio(ep) },
                    onDesmarcar = { onDesmarcarEpisodio(ep) },
                    onEliminar = { onEliminarEpisodio(ep) },
                )
            }
        }
    }
}

@Composable
private fun FilaEpisodio(
    ep: HistoryEpisodeView,
    resolviendo: Boolean,
    onResume: () -> Unit,
    onMarcar: () -> Unit,
    onDesmarcar: () -> Unit,
    onEliminar: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val t = xuperType()
    val visto = ep.status == HistoryItemStatus.WATCHED
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(XuperColors.SuperficieAlta)
            .clickable(onClick = onResume)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(ep.label, style = t.label, color = XuperColors.Texto)
            Text(
                ep.name?.fixDisplayText().orEmpty(),
                style = t.bodySmall,
                color = XuperColors.TextoSecundario,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(ep.statusText, style = t.meta, color = XuperColors.TextoSecundario)
            XuperButton(
                text = HistoryPresentation.ACTION_RESUME,
                onClick = onResume,
                enabled = !resolviendo,
                primary = false,
                modifier = Modifier.height(34.dp),
            )
            Box {
                TextButton(onClick = { menu = true }) { Text("Opciones") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(HistoryPresentation.ACTION_RESUME) },
                        onClick = { menu = false; onResume() },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (visto) HistoryPresentation.ACTION_UNWATCH
                                else HistoryPresentation.ACTION_WATCH,
                            )
                        },
                        onClick = {
                            menu = false
                            if (visto) onDesmarcar() else onMarcar()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(HistoryPresentation.ACTION_REMOVE) },
                        onClick = { menu = false; onEliminar() },
                    )
                }
            }
        }
        if (ep.progressFraction > 0f) {
            XuperProgressBar(progress = ep.progressFraction, modifier = Modifier.fillMaxWidth())
        }
    }
}
