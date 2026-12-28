package com.xuperclean.core.history

import com.xuperclean.core.model.AssetData
import com.xuperclean.core.model.EpisodeInfo
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset

/** Resultado de resolver una entrada del historial en datos reproducibles. */
public data class ResolvedHistoryPlayback(
    val asset: VodAsset,
    val episode: EpisodeInfo?,
    val tituloSerie: String?,
    val temporada: Int?,
    val serieKey: String?,
    val startsFromZero: Boolean,
)

/**
 * Convierte una entrada del historial en el asset y el episodio que necesita el
 * reproductor. La lectura del historial es local; solo al pulsar «Reanudar» se consulta
 * la ficha al portal. Si la serie ya no existe, devuelve `null` y el registro se queda.
 */
public object HistoryPlaybackResolver {

    public suspend fun resolve(
        title: HistoryTitle,
        target: HistoryTarget,
        itemData: suspend (contentId: String, type: String) -> AssetData?,
    ): ResolvedHistoryPlayback? {
        if (title.kind == HistoryKind.MOVIE) {
            val assetId = title.assetIds.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val asset = VodAsset(
                contentId = assetId,
                name = title.title,
                type = "1",
                programType = "movie",
                alias = title.originalTitle,
                posterList = title.posterUrls.map { Poster(fileUrl = it, fileType = "poster") },
            )
            return ResolvedHistoryPlayback(
                asset = asset,
                episode = null,
                tituloSerie = null,
                temporada = null,
                serieKey = null,
                startsFromZero = target.startsFromZero,
            )
        }
        val candidatos = buildList {
            target.assetId?.takeIf { it.isNotBlank() }?.let { add(it) }
            title.assetIds.filter { it.isNotBlank() }.forEach { if (it !in this) add(it) }
        }
        for (assetId in candidatos) {
            val data = runCatching { itemData(assetId, "0") }.getOrNull() ?: continue
            val episodio = buscarEpisodio(data.simpleProgramList, target) ?: continue
            return ResolvedHistoryPlayback(
                asset = data.toVodAsset(),
                episode = episodio,
                tituloSerie = title.title,
                temporada = target.seasonNumber,
                serieKey = title.originalTitle ?: title.title,
                startsFromZero = target.startsFromZero,
            )
        }
        return null
    }

    private fun buscarEpisodio(
        lista: List<EpisodeInfo>,
        target: HistoryTarget,
    ): EpisodeInfo? {
        val id = target.episodeId?.trim().orEmpty()
        if (id.isNotEmpty()) {
            lista.firstOrNull { it.contentId == id }?.let { return it }
        }
        val numero = target.episodeNumber
        if (numero != null) {
            lista.firstOrNull { it.seriesNumber == numero }?.let { return it }
        }
        val nombre = target.episodeTitle?.trim().orEmpty()
        if (nombre.isNotEmpty()) {
            val normalizado = com.xuperclean.core.SeriesGrouping.normalize(nombre)
            lista.firstOrNull {
                val actual = it.name?.trim().orEmpty()
                actual.isNotEmpty() &&
                    com.xuperclean.core.SeriesGrouping.normalize(actual) == normalizado
            }?.let { return it }
        }
        return null
    }
}
