package com.xuperclean.core.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Sistema de diseño Xuper, compartido por móvil, TV y escritorio.
 *
 * Identidad: sala de cine oscura. Neutros cálidos de butaca, marfil de proyector
 * para las acciones y un rojo de telón reservado para EN VIVO, selección y
 * progreso. Sin resplandores ni degradados de color.
 *
 * Los tokens son constantes planas para que las tres apps pinten exactamente el
 * mismo color aunque cada una use una versión distinta de Material.
 */
public object XuperColors {
    val Fondo = Color(0xFF0B0A0A)
    val Superficie = Color(0xFF141110)
    val SuperficieAlta = Color(0xFF1C1817)
    val SuperficieMax = Color(0xFF262120)
    val Hairline = Color(0x16F5EFE6)
    val HairlineFuerte = Color(0x33F5EFE6)
    val Texto = Color(0xFFF5EFE6)
    val TextoSecundario = Color(0xFFB8AFA4)
    val TextoApagado = Color(0xFF7D746B)
    val Marfil = Color(0xFFF5EFE6)
    val SobreMarfil = Color(0xFF121010)
    /** Rojo de telón: solo señal (EN VIVO, selección, progreso). */
    val Telon = Color(0xFFE5483D)
    val TelonClaro = Color(0xFFFF8B80)
    val SobreTelon = Color(0xFF1B0806)
    val Error = Color(0xFFFF8A80)
    val ErrorFondo = Color(0xFF3A1512)
    /** Sombra neutra para separar superficies flotantes de una imagen. */
    val Sombra = Color(0xB3000000)
}

/** Radios anidados: control 10, tarjeta 12, panel 16, héroe 20 (interior = exterior - relleno). */
public object XuperShapes {
    val Control = RoundedCornerShape(10.dp)
    val Chip = RoundedCornerShape(8.dp)
    val Card = RoundedCornerShape(12.dp)
    val Panel = RoundedCornerShape(16.dp)
    val Hero = RoundedCornerShape(20.dp)
    val Badge = RoundedCornerShape(6.dp)
}

/** Rejilla de 4 dp. */
public object XuperSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** Movimiento: una curva de salida fuerte y duraciones cortas. */
public object XuperMotion {
    const val FEEDBACK_MS = 120
    const val FAST_MS = 160
    const val BASE_MS = 220
    const val PAGE_MS = 280

    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

    fun <T> out(durationMs: Int = BASE_MS, delayMs: Int = 0): TweenSpec<T> =
        tween(durationMs, delayMillis = delayMs, easing = EaseOut)

    fun <T> inOut(durationMs: Int = BASE_MS, delayMs: Int = 0): TweenSpec<T> =
        tween(durationMs, delayMillis = delayMs, easing = EaseInOut)
}

/** Familias empaquetadas en cada app (display para titulares, UI para el resto). */
public data class XuperFonts(
    val display: FontFamily = FontFamily.SansSerif,
    val ui: FontFamily = FontFamily.SansSerif,
)

public val LocalXuperFonts = staticCompositionLocalOf { XuperFonts() }

/** Escala tipográfica única. Pesos 400–600; jerarquía por tamaño y color, no por grosor. */
public data class XuperType(
    val hero: TextStyle,
    val heroSmall: TextStyle,
    val display: TextStyle,
    val headline: TextStyle,
    val section: TextStyle,
    val title: TextStyle,
    val titleSmall: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val label: TextStyle,
    val labelSmall: TextStyle,
    val meta: TextStyle,
    val nav: TextStyle,
)

@Composable
public fun xuperType(): XuperType {
    val fonts = LocalXuperFonts.current
    return remember(fonts) {
        XuperType(
            hero = TextStyle(
                fontFamily = fonts.display,
                fontWeight = FontWeight.SemiBold,
                fontSize = 44.sp,
                lineHeight = 46.sp,
                letterSpacing = (-0.5).sp,
            ),
            heroSmall = TextStyle(
                fontFamily = fonts.display,
                fontWeight = FontWeight.SemiBold,
                fontSize = 34.sp,
                lineHeight = 38.sp,
                letterSpacing = (-0.4).sp,
            ),
            display = TextStyle(
                fontFamily = fonts.display,
                fontWeight = FontWeight.SemiBold,
                fontSize = 30.sp,
                lineHeight = 34.sp,
                letterSpacing = (-0.3).sp,
            ),
            headline = TextStyle(
                fontFamily = fonts.display,
                fontWeight = FontWeight.SemiBold,
                fontSize = 24.sp,
                lineHeight = 28.sp,
                letterSpacing = (-0.2).sp,
            ),
            section = TextStyle(
                fontFamily = fonts.display,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                letterSpacing = (-0.1).sp,
            ),
            title = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                lineHeight = 24.sp,
            ),
            titleSmall = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            ),
            body = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                lineHeight = 22.sp,
            ),
            bodySmall = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            label = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 18.sp,
            ),
            labelSmall = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
            meta = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontFeatureSettings = "tnum",
            ),
            nav = TextStyle(
                fontFamily = fonts.ui,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
        )
    }
}

/** Destinos de primer nivel, idénticos y en el mismo orden en las tres apps. */
public enum class XuperTab(public val label: String) {
    Inicio("Inicio"),
    Live("TV en vivo"),
    Peliculas("Películas"),
    Series("Series"),
    Historial("Historial"),
    Kids("Kids"),
    Anime("Anime"),
    Buscar("Buscar"),
    Ajustes("Ajustes"),
}
