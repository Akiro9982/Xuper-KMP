package com.xuperclean.desktop.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.xuperclean.core.model.VodAsset
import com.xuperclean.core.ui.PosterImage
import com.xuperclean.core.ui.rememberAssetEnriquecidoEstado
import com.xuperclean.desktop.data.XuperRepository
import com.xuperclean.desktop.ui.theme.XuperTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sonda de escritorio del enriquecimiento TMDB y de portadas.
 *
 * Se lanza en un escritorio oculto con `:desktop:tmdbProbe` (ver [DesktopProbeLauncher]):
 * valida contra la red real que las credenciales embebidas del build funcionan, que
 * llegan títulos/sinopsis/episodios en español con capturas, que la portada de TMDB
 * queda delante del portal y que `PosterImage` se compone de verdad en una ventana
 * Compose. Nunca muestra nada en el escritorio visible.
 */
private var fallos = 0
private val informe = StringBuilder()

private fun linea(texto: String) {
    println(texto)
    informe.appendLine(texto)
}

private fun comprobar(ok: Boolean, descripcion: String, detalle: String = "") {
    if (!ok) fallos++
    linea("${if (ok) "OK  " else "FALLO"} $descripcion${if (detalle.isBlank()) "" else "  [$detalle]"}")
}

private fun httpOk(url: String): Int = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 10_000
    c.readTimeout = 10_000
    c.requestMethod = "HEAD"
    c.setRequestProperty("User-Agent", "XuperProbe")
    try {
        c.responseCode
    } finally {
        c.disconnect()
    }
}.getOrDefault(-1)

fun main(args: Array<String>) {
    val destino = args.firstOrNull { it.startsWith("--report=") }
        ?.substringAfter('=')?.takeIf { it.isNotBlank() }?.let(::File)
    val esperaMuestra = CompletableDeferred<Unit>()
    linea("== Sonda TMDB de escritorio (escritorio oculto) ==")

    application {
        val estado = rememberWindowState(size = DpSize(1000.dp, 640.dp))
        Window(
            onCloseRequest = { exitApplication() },
            state = estado,
            title = "Xuper TMDB probe",
        ) {
            var assetMuestra by remember { mutableStateOf<VodAsset?>(null) }

            LaunchedEffect(Unit) {
                var muestraElegida: VodAsset? = null
                try {
                    // 1) Datos reales del portal
                    val filas = XuperRepository.homeRows()
                    val assets = filas.recommendList.flatMap { it.assetList }
                        .filter { !it.isSeries && it.name.isNotBlank() }
                        .distinctBy { it.contentId }
                    comprobar(assets.isNotEmpty(), "El portal devuelve catálogo para la sonda")

                    val todosHome = filas.recommendList.flatMap { it.assetList }
                    val seriesHome = todosHome.filter { it.isSeries }
                    comprobar(
                        todosHome.map { it.contentId }.toSet().size == todosHome.size,
                        "El home no repite contenido entre filas",
                        "${todosHome.size} tarjetas únicas",
                    )
                    comprobar(
                        com.xuperclean.core.SeriesGrouping.group(seriesHome).size == seriesHome.size,
                        "Cada serie aparece una sola vez en el home (agrupadas sus temporadas)",
                        "${seriesHome.size} series únicas",
                    )
                    val pelisHome = todosHome.filter { !it.isSeries }
                    comprobar(
                        pelisHome.groupingBy { com.xuperclean.core.CatalogGrouping.movieKey(it) }.eachCount().values.all { it == 1 },
                        "Cada película aparece una sola vez en el home",
                        "${pelisHome.size} películas únicas",
                    )
                    val estrella = seriesHome.firstOrNull {
                        it.name.contains("Star", true) || it.alias?.contains("Star", true) == true
                    }
                    comprobar(estrella != null, "La serie Star vs. las fuerzas del mal está en el home")
                    if (estrella != null) {
                        val temporadas = XuperRepository.seasonsFor(estrella)
                        comprobar(
                            temporadas.size >= 2 && temporadas.map { it.number }.toSet().size == temporadas.size,
                            "La ficha de Star reúne todas sus temporadas para navegar",
                            "temporadas=${temporadas.map { it.number }}",
                        )
                    }

                    // 1b) Películas: duplicados con mismo alias/año se unen; remakes no.
                    suspend fun resultadosPeliculas(q: String) = com.xuperclean.core.SeriesGrouping.searchResults(
                        XuperRepository.search(q, pageSize = 50).searchItemList
                            .flatMap { it.itemList }
                            .map { it.toVodAsset() },
                    ).filter { !it.asset.isSeries }

                    val toy = resultadosPeliculas("toy story")
                    val toy4 = toy.count { it.asset.name.equals("Toy Story 4", ignoreCase = true) }
                    comprobar(toy4 == 1, "Toy Story 4 se muestra una sola vez en la búsqueda", "veces=$toy4")
                    val clavesToy = toy.groupingBy { com.xuperclean.core.CatalogGrouping.movieKey(it.asset) }.eachCount()
                    comprobar(
                        clavesToy.values.all { it == 1 },
                        "La búsqueda de Toy Story no repite películas",
                        "${toy.size} películas únicas",
                    )

                    val avengers = resultadosPeliculas("avengers")
                    val clavesAv = avengers.groupingBy { com.xuperclean.core.CatalogGrouping.movieKey(it.asset) }.eachCount()
                    comprobar(
                        clavesAv.values.all { it == 1 },
                        "La búsqueda de Avengers agrupa las copias duplicadas",
                        "${avengers.size} películas",
                    )
                    comprobar(
                        clavesAv["the avengers|2012"] == 1 && clavesAv["the avengers|1998"] == 1,
                        "Remakes con el mismo título y distinto año no se fusionan",
                    )

                    // 2) Primer contenido con match en TMDB: título/sinopsis/póster
                    var elegido: VodAsset? = null
                    var info: com.xuperclean.core.tmdb.TmdbInfo? = null
                    for (a in assets.take(20)) {
                        val r = XuperRepository.enrich(a)
                        if (r != null && !r.posterUrl.isNullOrBlank()) {
                            if (info == null) {
                                elegido = a
                                info = r
                            }
                            if (!r.sinopsis.isNullOrBlank()) {
                                elegido = a
                                info = r
                                break
                            }
                        }
                    }
                    comprobar(elegido != null, "TMDB empareja contenido del catálogo desde el build de escritorio")
                    if (elegido != null && info != null) {
                        val poster = info.posterUrl.orEmpty()
                        comprobar(
                            poster.startsWith("https://image.tmdb.org/"),
                            "La portada enriquecida apunta a TMDB",
                            poster.take(72),
                        )
                        val codigo = httpOk(poster)
                        comprobar(codigo == 200, "La portada de TMDB responde 200", "HTTP $codigo")
                        comprobar(
                            info.titulo.isNotBlank() && !info.sinopsis.isNullOrBlank(),
                            "La ficha TMDB trae título y sinopsis en español",
                            "titulo='${info.titulo}' sinopsis=${info.sinopsis?.length ?: 0}",
                        )
                        comprobar(
                            XuperRepository.enrichCachedPeek(elegido) != null,
                            "La ficha TMDB queda en la caché persistente",
                        )
                        muestraElegida = elegido
                        assetMuestra = elegido
                    }

                    // 3) Serie con temporada, episodios, sinopsis y capturas
                    val busqueda = XuperRepository.search("Breaking Bad")
                    val resultados = busqueda.searchItemList
                        .flatMap { it.itemList }
                        .map { it.toVodAsset() }
                    val serie = resultados.firstOrNull { it.isSeries && it.name.contains("Breaking", true) }
                        ?: resultados.firstOrNull { it.isSeries }
                    comprobar(serie != null, "La búsqueda del portal devuelve \"Breaking Bad\"")
                    if (serie != null) {
                        val completo = XuperRepository.enrich(serie)
                        comprobar(
                            completo?.serie == true && completo.temporada != null,
                            "La serie se enriquece con su temporada",
                            "temporada=${completo?.temporada?.numero}",
                        )
                        val eps = completo?.temporada?.episodios.orEmpty()
                        comprobar(eps.isNotEmpty(), "La temporada trae episodios de TMDB", "${eps.size} episodios")
                        val conDatos = eps.firstOrNull { !it.titulo.isNullOrBlank() && !it.sinopsis.isNullOrBlank() && !it.imagenUrl.isNullOrBlank() }
                        comprobar(conDatos != null, "Los episodios traen título, sinopsis y captura")
                        if (conDatos != null) {
                            val c = httpOk(conDatos.imagenUrl!!)
                            comprobar(c == 200, "La captura del episodio responde 200", "HTTP $c")
                            linea("  episodio: ${conDatos.titulo} | sinopsis=${conDatos.sinopsis?.length ?: 0} chars")
                        }
                    }
                } catch (e: Throwable) {
                    fallos++
                    linea("FALLO excepción: ${e::class.simpleName}: ${e.message}")
                }

                // 4) Composición real de PosterImage en la ventana oculta
                if (muestraElegida != null) {
                    esperaMuestra.await()
                } else {
                    fallos++
                    linea("FALLO no hay asset para probar la composición de PosterImage")
                }
                linea(if (fallos == 0) "RESULTADO: OK" else "RESULTADO: $fallos fallo(s)")
                destino?.writeText(informe.toString(), Charsets.UTF_8)
                exitApplication()
            }

            val muestra = assetMuestra
            if (muestra != null) {
                SondaPoster(muestra, esperaMuestra)
            } else {
                Box(Modifier.size(320.dp, 180.dp).background(Color.Black))
            }
        }
    }
    kotlin.system.exitProcess(if (fallos == 0) 0 else 1)
}

@Composable
private fun SondaPoster(asset: VodAsset, alListo: CompletableDeferred<Unit>?) {
    var reportado by remember(asset.contentId) { mutableStateOf(false) }
    val estado = rememberAssetEnriquecidoEstado(asset)
    LaunchedEffect(estado.cargando, estado.asset) {
        if (!estado.cargando && !reportado) {
            reportado = true
            val tmdb = estado.asset.posterList.firstOrNull()?.fileUrl.orEmpty()
            comprobar(
                tmdb.startsWith("https://image.tmdb.org/"),
                "PosterImage usa la portada de TMDB como primera candidata en Compose",
                tmdb.take(72),
            )
            delay(1200) // deja que Compose pinte y Coil pida la imagen en la ventana oculta
            alListo?.complete(Unit)
        }
    }
    XuperTheme {
        Box(Modifier.background(Color(0xFF0E0E12))) {
            PosterImage(
                asset = asset,
                modifier = Modifier.size(260.dp, 390.dp),
                showTitle = true,
                light = false,
            )
            Text("sonda TMDB", color = Color.White)
        }
    }
}
