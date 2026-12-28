package com.xuperclean.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface as TvSurface
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.history.HistoryData
import com.xuperclean.core.history.HistoryEpisodeView
import com.xuperclean.core.history.HistoryItemStatus
import com.xuperclean.core.history.HistoryKind
import com.xuperclean.core.history.HistoryPlaybackResolver
import com.xuperclean.core.history.HistoryPresentation
import com.xuperclean.core.history.HistoryRuntime
import com.xuperclean.core.history.HistoryTarget
import com.xuperclean.core.history.HistoryTitle
import com.xuperclean.core.history.HistoryTitleView
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperEmptyState
import com.xuperclean.core.ui.design.XuperProgressBar
import com.xuperclean.core.ui.design.xuperType
import com.xuperclean.tv.data.XuperRepository
import com.xuperclean.tv.ui.common.PosterImage
import com.xuperclean.tv.ui.player.PlayerPayload
import com.xuperclean.tv.ui.theme.tvFocusBorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalTvMaterial3Api::class)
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

    LaunchedEffect(entries.map { it.title.id }) {
        if (seleccionada == null || entries.none { it.title.id == seleccionada }) {
            seleccionada = entries.firstOrNull()?.title?.id
        }
    }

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
            if (resuelto == null || (title.kind == HistoryKind.SERIES && episodio == null)) {
                errorMsg = HistoryPresentation.unavailableMessage(title.title)
                return@launch
            }
            val payload = if (title.kind == HistoryKind.SERIES) {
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

    val t = xuperType()
    Row(Modifier.fillMaxSize().background(XuperColors.Fondo)) {
        Column(
            Modifier.width(380.dp).fillMaxHeight().background(XuperColors.Superficie).padding(20.dp),
        ) {
            Text(
                HistoryPresentation.SECTION_HISTORY,
                style = t.headline,
                color = XuperColors.Texto,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            if (entries.isEmpty()) {
                XuperEmptyState(
                    title = HistoryPresentation.EMPTY_TITLE,
                    message = HistoryPresentation.EMPTY_MESSAGE,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(entries, key = { it.title.id }) { entry ->
                        val activa = entry.title.id == seleccionada
                        TvSurface(
                            onClick = {
                                seleccionada = entry.title.id
                                errorMsg = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            border = tvFocusBorder(),
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (activa) XuperColors.SuperficieMax else XuperColors.SuperficieAlta,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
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
                                    entry.statusText,
                                    style = t.labelSmall,
                                    color = if (entry.status == HistoryItemStatus.WATCHED) {
                                        XuperColors.TelonClaro
                                    } else {
                                        XuperColors.TextoApagado
                                    },
                                )
                                if (entry.progressFraction > 0f) {
                                    XuperProgressBar(
                                        progress = entry.progressFraction,
                                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        val entry = entries.firstOrNull { it.title.id == seleccionada }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (entry == null) {
                if (entries.isEmpty()) {
                    XuperEmptyState(
                        title = HistoryPresentation.EMPTY_TITLE,
                        message = HistoryPresentation.EMPTY_MESSAGE,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(Modifier.width(92.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp))) {
                            PosterImage(asset = entry.posterAsset, modifier = Modifier.fillMaxSize())
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                entry.title.title.fixDisplayText(),
                                style = t.headline,
                                color = XuperColors.Texto,
                            )
                            Text(
                                entry.subtitle.fixDisplayText(),
                                style = t.bodySmall,
                                color = XuperColors.TextoSecundario,
                            )
                            Text(
                                listOfNotNull(
                                    entry.statusText,
                                    if (entry.title.kind == HistoryKind.SERIES && entry.totalCount > 0) {
                                        "${entry.watchedCount} de ${entry.totalCount} episodios vistos"
                                    } else null,
                                ).joinToString(" · "),
                                style = t.meta,
                                color = XuperColors.TextoSecundario,
                            )
                            if (entry.progressFraction > 0f) {
                                XuperProgressBar(progress = entry.progressFraction, modifier = Modifier.fillMaxWidth(0.5f))
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TvButton(
                                    onClick = { reproducir(entry.title, entry.target) },
                                    enabled = entry.target != null && !resolviendo,
                                ) {
                                    Text(HistoryPresentation.ACTION_RESUME)
                                }
                                TvButton(onClick = { marcarSerieVista(entry) }) {
                                    Text(
                                        if (entry.title.kind == HistoryKind.SERIES) {
                                            HistoryPresentation.ACTION_WATCH_SERIES
                                        } else {
                                            HistoryPresentation.ACTION_WATCH
                                        },
                                    )
                                }
                                TvButton(onClick = { repo?.removeTitle(entry.title.id); seleccionada = null }) {
                                    Text(HistoryPresentation.ACTION_REMOVE)
                                }
                            }
                        }
                    }
                    if (!errorMsg.isNullOrBlank()) {
                        Text(
                            errorMsg ?: "",
                            style = t.bodySmall,
                            color = XuperColors.Error,
                        )
                    }
                    Text(
                        "Episodios en tu historial",
                        style = t.title,
                        color = XuperColors.Texto,
                    )
                    if (entry.episodes.isEmpty()) {
                        Text(
                            HistoryPresentation.EPISODES_EMPTY,
                            style = t.bodySmall,
                            color = XuperColors.TextoSecundario,
                        )
                    } else {
                        entry.episodes.forEach { ep ->
                            FilaEpisodio(
                                ep = ep,
                                resolviendo = resolviendo,
                                onResume = { reproducir(entry.title, ep.target) },
                                onMarcar = { repo?.markWatched(entry.title.id, ep.episode.key) },
                                onDesmarcar = { repo?.markUnwatched(entry.title.id, ep.episode.key) },
                                onEliminar = { repo?.removeEpisode(entry.title.id, ep.episode.key) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FilaEpisodio(
    ep: HistoryEpisodeView,
    resolviendo: Boolean,
    onResume: () -> Unit,
    onMarcar: () -> Unit,
    onDesmarcar: () -> Unit,
    onEliminar: () -> Unit,
) {
    val t = xuperType()
    val visto = ep.status == HistoryItemStatus.WATCHED
    Column(
        Modifier
            .fillMaxWidth()
            .background(XuperColors.SuperficieAlta, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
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
        }
        if (ep.progressFraction > 0f) {
            XuperProgressBar(progress = ep.progressFraction, modifier = Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvButton(onClick = onResume, enabled = !resolviendo) {
                Text(HistoryPresentation.ACTION_RESUME)
            }
            TvButton(onClick = { if (visto) onDesmarcar() else onMarcar() }) {
                Text(if (visto) HistoryPresentation.ACTION_UNWATCH else HistoryPresentation.ACTION_WATCH)
            }
            TvButton(onClick = onEliminar) {
                Text(HistoryPresentation.ACTION_REMOVE)
            }
        }
    }
}
