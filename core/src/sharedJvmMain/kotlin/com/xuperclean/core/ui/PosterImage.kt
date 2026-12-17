package com.xuperclean.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xuperclean.core.model.Poster
import com.xuperclean.core.model.VodAsset

/**
 * Póster con degradado inferior (para leer el título) y fallback tipográfico.
 *
 * Calidad: "icon" (262x370, ligero) para tarjetas/filas — los "stage" completos
 * pesan ~3 MB y arruinan el rendimiento en gama baja. En modo «completo» (hero y
 * cabecera de detalle) se pide "poster" (640x956, ~150 KB) antes que "stage":
 * con el degradado encima la nitidez es equivalente y la descarga pesa ~20× menos.
 * Mientras la imagen carga se muestra una banda de brillo (mismo lenguaje visual
 * que el esqueleto de pantalla) para que la tarjeta nunca quede en blanco.
 * Sin crossfade; el degradado es un Brush precalculado.
 */

private val PosterScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.55f to Color.Black.copy(alpha = 0.10f),
    1f to Color.Black.copy(alpha = 0.65f),
)

/**
 * El portal sirve las mismas imágenes (`/public/images/<uuid>`) desde varios alias
 * CDN y a veces entrega hosts muertos: p. ej. assets cuyos pósteres apuntan a
 * `jhxdvb.o8za4kpx.xyz`, un dominio que ya no resuelve, mientras la misma ruta
 * responde 200 en el host vigente. Este respaldo reescribe el host de la mejor
 * candidata y se prueba cuando la URL original falla. Si el host de respaldo rota
 * en el futuro, solo deja de ayudar a las fichas viejas: las URLs nuevas ya
 * traerán el host nuevo y cargarán a la primera.
 */
private const val HOST_IMAGEN_RESPALDO = "cftpbe.39114gi1.com"
private const val HOST_TMDB = "image.tmdb.org"

private fun esTmdb(url: String): Boolean = runCatching {
    java.net.URI(url).host.equals(HOST_TMDB, ignoreCase = true)
}.getOrDefault(false)

/**
 * Reputación por host de imagen dentro de la sesión: el portal rota hosts CDN y
 * algunos mueren (no resuelven o cuelan). Tras un fallo se anota el host y sus
 * URLs pasan al final de la cadena, de modo que cada tarjeta solo paga el intento
 * muerto una vez; un host con éxitos recientes sube al principio.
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

    /** 0 = sano con éxitos recientes, 1 = desconocido, 2 = falló hace poco. */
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
 *  - primero los pósters de TMDB (host `image.tmdb.org`), siempre por delante y sin
 *    reescritura de host;
 *  - después los del portal como respaldo: primero los tipos preferidos, luego el
 *    resto, ordenados por reputación de host y con su misma ruta en el host de
 *    respaldo tras cada URL.
 * Intercalar el respaldo (y no solo respaldar la primera) hace falta porque no todas
 * las rutas están replicadas en el host de respaldo: p. ej. el «icon» de un evento
 * devuelve 403 allí mientras su «poster» responde 200.
 */
internal fun VodAsset.candidatasPoster(preferTypes: List<String>): List<String> {
    val ordenadas = buildList {
        preferTypes.forEach { tipo ->
            posterList.filter { it.fileType == tipo }.forEach { add(it.fileUrl) }
        }
        posterList.forEach { add(it.fileUrl) }
    }.filterNotNull().distinct()
    val tmdb = ordenadas.filter(::esTmdb)
    // Solo los hosts del portal se ordenan por reputación (los de TMDB van siempre primero).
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
) {
    // Título y póster enriquecidos con TMDB cuando hay match: toda tarjeta de
    // catálogo, búsqueda y relacionados queda en español y con la misma portada.
    // Mientras TMDB resuelve no se pide el póster del portal: solo se usa como
    // respaldo cuando no hay match (o si el póster de TMDB falla al cargar).
    val estado = rememberAssetEnriquecidoEstado(asset)
    val asset = estado.asset
    val preferTypes = if (light) listOf("icon", "poster", "stage")
                      else listOf("poster", "stage", "icon")
    val candidatas = if (estado.cargando) emptyList() else asset.candidatasPoster(preferTypes)
    // Si una URL falla (host muerto del portal, corte transitorio…) se prueba la
    // siguiente de la cadena en vez de rendirse: antes el fallo se recordaba por
    // contentId y el póster no volvía a aparecer en toda la sesión de esa tarjeta.
    var intento by remember(asset.contentId, candidatas) { mutableIntStateOf(0) }
    val urlActual = candidatas.getOrNull(intento)
    // Brillo de «cargando»: empieza con cada URL (recuerda al cambiarla) y se apaga
    // al terminar con éxito. Al fallar, `intento` avanza y la nueva URL rearma el brillo.
    var cargando by remember(urlActual) { mutableStateOf(true) }

    Box(modifier.clip(RoundedCornerShape(8.dp))) {
        if (urlActual != null) {
            if (cargando) {
                PosterBrillo(Modifier.matchParentSize())
            }
            AsyncImage(
                model = urlActual,
                // Con título visible junto al póster, la imagen es decorativa para lectores de pantalla.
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
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.80f),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = asset.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 2,
                    )
                }
            }
        } else if (estado.cargando) {
            // Esperando la ficha de TMDB: no se dispara la descarga lenta del portal.
            PosterBrillo(Modifier.matchParentSize())
        } else {
            // Fallback tipográfico: superficie contenedora + iniciales
            Box(
                Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            Text(
                text = asset.name.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(8.dp),
            )
        }
    }
}

public data class AssetEnriquecido(
    val asset: VodAsset,
    /** true mientras se consulta TMDB y aún no se sabe si hay póster/título propio. */
    val cargando: Boolean = false,
)

/**
 * Versión del asset con el título canónico de TMDB (en español) y su póster delante.
 * Best-effort: parte de la caché (sin petición) y solo lanza una consulta ligera
 * ([EnriquecimientoTMDB.fetch]) si aún no hay ficha; el encolado interno de TMDB
 * evita marear la API con las ~90 tarjetas del home a la vez.
 */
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
 * Imagen genérica por URL con fondo de carga (capturas de episodio de TMDB).
 * Mismo lenguaje visual que los pósters: esquinas redondeadas y superficie
 * contenedora mientras la imagen no llega.
 */
@Composable
public fun ImagenRemote(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    cornerRadius: Dp = 8.dp,
) {
    Box(modifier.clip(RoundedCornerShape(cornerRadius))) {
        Box(
            Modifier
                .matchParentSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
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
 * Indicador de «cargando» del póster: la misma banda de brillo diagonal que el
 * esqueleto de pantalla, a escala de tarjeta. Solo está en composición mientras
 * la imagen no ha terminado, así la animación no sigue corriendo (invalide
 * dibujos cada frame) debajo de un póster ya cargado: barato en gama baja.
 */
@Composable
private fun PosterBrillo(modifier: Modifier) {
    val paso = rememberInfiniteTransition(label = "brillo-poster")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(1300, easing = LinearEasing),
                RepeatMode.Restart,
            ),
            label = "paso",
        )
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val brillo = lerp(base, MaterialTheme.colorScheme.onSurface, 0.16f)
    Box(
        modifier
            .background(base)
            .drawBehind {
                val ancho = size.width
                val centro = -ancho * 0.6f + paso.value * ancho * 2.2f
                drawRect(
                    Brush.linearGradient(
                        colors = listOf(base, brillo, base),
                        start = Offset(centro - ancho * 0.55f, 0f),
                        end = Offset(centro + ancho * 0.55f, size.height * 0.4f),
                    ),
                )
            },
    )
}
