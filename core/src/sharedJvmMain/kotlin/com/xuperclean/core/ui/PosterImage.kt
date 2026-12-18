package com.xuperclean.core.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.fixDisplayText
import com.xuperclean.core.tmdb.TmdbInfo
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType

/**
 * PÃ³ster con degradado inferior (para leer el tÃ­tulo) y fallback tipogrÃ¡fico.
 *
 * Calidad: "icon" (262x370, ligero) para tarjetas/filas â€” los "stage" completos
 * pesan ~3 MB y arruinan el rendimiento en gama baja. En modo Â«completoÂ» (hero y
 * cabecera de detalle) se pide "poster" (640x956, ~150 KB) antes que "stage":
 * con el degradado encima la nitidez es equivalente y la descarga pesa ~20Ã— menos.
 * Mientras la imagen carga se muestra la superficie contenedora plana para que la
 * tarjeta nunca quede en blanco (sin animaciÃ³n infinita por tarjeta).
 * Sin crossfade; el degradado es un Brush precalculado.
 */

private val PosterScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.55f to Color.Black.copy(alpha = 0.10f),
    1f to Color.Black.copy(alpha = 0.65f),
)

/**
 * Scrims compartidos para texto sobre arte (hero de inicio y cabecera de ficha).
 * Son sombra tipogrÃ¡fica sobre el contenido, no decoraciÃ³n: un solo juego de paradas
 * para las tres apps en vez de tres copias divergentes.
 */
public val XuperHeroScrim: Brush = Brush.verticalGradient(
    0f to XuperColors.Fondo.copy(alpha = 0.05f),
    0.42f to XuperColors.Fondo.copy(alpha = 0.28f),
    0.78f to XuperColors.Fondo.copy(alpha = 0.82f),
    1f to XuperColors.Fondo,
)

/** Scrim lateral para texto sobre arte a la izquierda (héroe ancho). */
public val XuperHeroScrimLateral: Brush = Brush.horizontalGradient(
    0f to XuperColors.Fondo.copy(alpha = 0.88f),
    0.42f to XuperColors.Fondo.copy(alpha = 0.42f),
    0.72f to XuperColors.Fondo.copy(alpha = 0.0f),
)

public val XuperDetailScrim: Brush = Brush.verticalGradient(
    0f to XuperColors.Fondo.copy(alpha = 0.20f),
    0.50f to XuperColors.Fondo.copy(alpha = 0.45f),
    1f to XuperColors.Fondo.copy(alpha = 0.97f),
)

/**
 * El portal sirve las mismas imÃ¡genes (`/public/images/<uuid>`) desde varios alias
 * CDN y a veces entrega hosts muertos: p. ej. assets cuyos pÃ³steres apuntan a
 * `jhxdvb.o8za4kpx.xyz`, un dominio que ya no resuelve, mientras la misma ruta
 * responde 200 en el host vigente. Este respaldo reescribe el host de la mejor
 * candidata y se prueba cuando la URL original falla. Si el host de respaldo rota
 * en el futuro, solo deja de ayudar a las fichas viejas: las URLs nuevas ya
 * traerÃ¡n el host nuevo y cargarÃ¡n a la primera.
 */
private const val HOST_IMAGEN_RESPALDO = "cftpbe.39114gi1.com"
private const val HOST_TMDB = "image.tmdb.org"

private fun esTmdb(url: String): Boolean = runCatching {
    java.net.URI(url).host.equals(HOST_TMDB, ignoreCase = true)
}.getOrDefault(false)

/**
 * ReputaciÃ³n por host de imagen dentro de la sesiÃ³n: el portal rota hosts CDN y
 * algunos mueren (no resuelven o cuelan). Tras un fallo se anota el host y sus
 * URLs pasan al final de la cadena, de modo que cada tarjeta solo paga el intento
 * muerto una vez; un host con Ã©xitos recientes sube al principio.
 */
private object ReputacionHosts {
    private const val VIGENCIA_MS = 10 * 60_000L
    private val exitos = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val fallos = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun hostDe(url: String): String = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()

    fun registrarExito(host: String) {
        if (host.isEmpty()) return
        exitos[host] = System.currentTimeMillis()
        fallos.remove(host)
    }

    fun registrarFallo(host: String) {
        if (host.isEmpty()) return
        fallos[host] = System.currentTimeMillis()
    }

    /** 0 = sano con Ã©xitos recientes, 1 = desconocido, 2 = fallÃ³ hace poco. */
    fun peso(url: String): Int {
        val host = hostDe(url)
        val ahora = System.currentTimeMillis()
        if (fallos[host]?.let { ahora - it < VIGENCIA_MS } == true) return 2
        if (exitos[host]?.let { ahora - it < VIGENCIA_MS } == true) return 0
        return 1
    }
}

private fun conHostRespaldo(url: String): String? = runCatching {
    val uri = java.net.URI(url)
    val ruta = uri.rawPath ?: return null
    val query = uri.rawQuery?.let { "?$it" }.orEmpty()
    "https://$HOST_IMAGEN_RESPALDO$ruta$query"
}.getOrNull()

/**
 * Cadena de URLs a probar en orden:
 *  - primero los pÃ³sters de TMDB (host `image.tmdb.org`), siempre por delante y sin
 *    reescritura de host;
 *  - despuÃ©s los del portal como respaldo: primero los tipos preferidos, luego el
 *    resto, ordenados por reputaciÃ³n de host y con su misma ruta en el host de
 *    respaldo tras cada URL.
 * Intercalar el respaldo (y no solo respaldar la primera) hace falta porque no todas
 * las rutas estÃ¡n replicadas en el host de respaldo: p. ej. el Â«iconÂ» de un evento
 * devuelve 403 allÃ­ mientras su Â«posterÂ» responde 200.
 */
internal fun VodAsset.candidatasPoster(preferTypes: List<String>): List<String> {
    val ordenadas = buildList {
        preferTypes.forEach { tipo ->
            posterList.filter { it.fileType == tipo }.forEach { add(it.fileUrl) }
        }
        posterList.forEach { add(it.fileUrl) }
    }.filterNotNull().distinct()
    val tmdb = ordenadas.filter(::esTmdb)
    // Solo los hosts del portal se ordenan por reputaciÃ³n (los de TMDB van siempre primero).
    val portal = ordenadas.filterNot(::esTmdb).sortedBy { ReputacionHosts.peso(it) }
    return buildList {
        tmdb.forEach { add(it) }
        portal.forEach { url ->
            add(url)
            conHostRespaldo(url)?.let { add(it) }
        }
    }.distinct()
}

@Composable
public fun PosterImage(
    asset: VodAsset,
    modifier: Modifier = Modifier,
    showTitle: Boolean = false,
    light: Boolean = true,
    subtitle: String? = null,
    shape: Shape? = null,
) {
    val forma = shape ?: XuperShapes.Card
    // TÃ­tulo y pÃ³ster enriquecidos con TMDB cuando hay match: toda tarjeta de
    // catÃ¡logo, bÃºsqueda y relacionados queda en espaÃ±ol y con la misma portada.
    // Mientras TMDB resuelve no se pide el pÃ³ster del portal: solo se usa como
    // respaldo cuando no hay match (o si el pÃ³ster de TMDB falla al cargar).
    val estado = rememberAssetEnriquecidoEstado(asset)
    val asset = estado.asset
    val preferTypes = if (light) listOf("icon", "poster", "stage")
                      else listOf("poster", "stage", "icon")
    val candidatas = if (estado.cargando) emptyList() else asset.candidatasPoster(preferTypes)
    // Si una URL falla (host muerto del portal, corte transitorioâ€¦) se prueba la
    // siguiente de la cadena en vez de rendirse: antes el fallo se recordaba por
    // contentId y el pÃ³ster no volvÃ­a a aparecer en toda la sesiÃ³n de esa tarjeta.
    var intento by remember(asset.contentId, candidatas) { mutableIntStateOf(0) }
    val urlActual = candidatas.getOrNull(intento)
    // Brillo de Â«cargandoÂ»: empieza con cada URL (recuerda al cambiarla) y se apaga
    // al terminar con Ã©xito. Al fallar, `intento` avanza y la nueva URL rearma el brillo.
    var cargando by remember(urlActual) { mutableStateOf(true) }

    Box(modifier.clip(forma)) {
        if (urlActual != null) {
            if (cargando) {
                // Carga en calma: superficie plana (sin brillo infinito por tarjeta).
                Box(
                    Modifier
                        .matchParentSize()
                        .background(XuperColors.SuperficieAlta),
                )
            }
            AsyncImage(
                model = urlActual,
                // Con tÃ­tulo visible junto al pÃ³ster, la imagen es decorativa para lectores de pantalla.
                contentDescription = if (showTitle) null else asset.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                onSuccess = {
                    cargando = false
                    ReputacionHosts.registrarExito(ReputacionHosts.hostDe(urlActual))
                },
                onError = {
                    ReputacionHosts.registrarFallo(ReputacionHosts.hostDe(urlActual))
                    intento++
                },
            )
            if (showTitle) {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(PosterScrim),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                ) {
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = xuperType().labelSmall,
                            color = XuperColors.Texto,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = asset.name.fixDisplayText(),
                        style = xuperType().titleSmall,
                        color = XuperColors.Texto,
                        maxLines = 2,
                    )
                }
            }
        } else if (estado.cargando) {
            // Esperando la ficha de TMDB: superficie plana mientras no se dispara la
            // descarga lenta del portal (sin brillo infinito por tarjeta).
            Box(
                Modifier
                    .matchParentSize()
                    .background(XuperColors.SuperficieAlta),
            )
        } else {
            // Fallback tipogrÃ¡fico: superficie contenedora + iniciales
            Box(
                Modifier
                    .matchParentSize()
                    .background(XuperColors.SuperficieAlta),
            )
            Text(
                text = asset.name.fixDisplayText(),
                style = xuperType().labelSmall,
                color = XuperColors.TextoApagado,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(8.dp),
            )
        }
    }
}

public data class AssetEnriquecido(
    val asset: VodAsset,
    /** true mientras se consulta TMDB y aÃºn no se sabe si hay pÃ³ster/tÃ­tulo propio. */
    val cargando: Boolean = false,
)

/**
 * VersiÃ³n del asset con el tÃ­tulo canÃ³nico de TMDB (en espaÃ±ol) y su pÃ³ster delante.
 * Best-effort: parte de la cachÃ© (sin peticiÃ³n) y solo lanza una consulta ligera
 * ([EnriquecimientoTMDB.fetch]) si aÃºn no hay ficha; el encolado interno de TMDB
 * evita marear la API con las ~90 tarjetas del home a la vez.
 */
/**
 * Ficha TMDB del asset (caché primero y consulta best-effort después). Null si aún
 * no está o no hay coincidencia. Compartida por tarjetas, hero y backdrops.
 */
@Composable
public fun rememberTmdbInfo(asset: VodAsset): TmdbInfo? {
    val prov = EnriquecimientoTMDB
    val peek = prov.peek
    val fetch = prov.fetch
    var info by remember(asset.contentId) {
        mutableStateOf(runCatching { peek?.invoke(asset) }.getOrNull())
    }
    var resuelto by remember(asset.contentId) {
        mutableStateOf(info != null || peek == null || fetch == null)
    }
    LaunchedEffect(asset.contentId) {
        if (info == null && !resuelto) {
            info = runCatching { fetch?.invoke(asset) }.getOrNull()
            resuelto = true
        }
    }
    return info
}

@Composable
public fun rememberAssetEnriquecidoEstado(asset: VodAsset): AssetEnriquecido {
    val prov = EnriquecimientoTMDB
    val peek = prov.peek
    val fetch = prov.fetch
    var info by remember(asset.contentId) {
        mutableStateOf(runCatching { peek?.invoke(asset) }.getOrNull())
    }
    var resuelto by remember(asset.contentId) {
        mutableStateOf(info != null || peek == null || fetch == null)
    }
    LaunchedEffect(asset.contentId) {
        if (info == null && !resuelto) {
            info = runCatching { fetch?.invoke(asset) }.getOrNull()
            resuelto = true
        }
    }
    val base = info
    val enriquecido = remember(asset, base) {
        if (base == null) return@remember asset
        val titulo = base.tituloVisible(asset.name).trim().ifEmpty { asset.name }
        val poster = base.posterUrl?.trim()?.takeIf { it.isNotEmpty() }
        val yaPrimero = poster != null && asset.posterList.firstOrNull()?.fileUrl == poster
        if (titulo == asset.name && (poster == null || yaPrimero)) return@remember asset
        asset.copy(
            name = titulo,
            posterList = if (poster == null) asset.posterList
            else listOf(Poster(fileUrl = poster, fileType = "poster")) +
                asset.posterList.filterNot { it.fileUrl == poster },
        )
    }
    return AssetEnriquecido(enriquecido, cargando = !resuelto && base == null)
}

/** Atajo de [rememberAssetEnriquecidoEstado] cuando solo interesa el asset. */
@Composable
public fun rememberAssetEnriquecido(asset: VodAsset): VodAsset =
    rememberAssetEnriquecidoEstado(asset).asset

/**
 * Imagen genÃ©rica por URL con fondo de carga (capturas de episodio de TMDB).
 * Mismo lenguaje visual que los pÃ³sters: esquinas redondeadas y superficie
 * contenedora mientras la imagen no llega.
 */
@Composable
public fun ImagenRemote(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    shape: Shape? = null,
) {
    val forma = shape ?: XuperShapes.Card
    Box(modifier.clip(forma)) {
        Box(
            Modifier
                .matchParentSize()
                .background(XuperColors.SuperficieAlta),
        )
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
    }
}

/**
 * Fondo horizontal del héroe: backdrop de TMDB (w1280) si existe; si no, el
 * póster del portal. Nunca deja el hueco en blanco: la superficie es la del tema.
 */
@Composable
public fun XuperBackdrop(
    asset: VodAsset,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val info = rememberTmdbInfo(asset)
    val backdrop = info?.backdropUrl?.trim()?.takeIf { it.isNotEmpty() }
    var fallo by remember(backdrop) { mutableStateOf(false) }
    if (backdrop != null && !fallo) {
        Box(modifier.background(XuperColors.SuperficieAlta)) {
            AsyncImage(
                model = backdrop,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                onError = { fallo = true },
            )
        }
    } else {
        PosterImage(
            asset = asset,
            modifier = modifier,
            showTitle = false,
            light = false,
        )
    }
}


