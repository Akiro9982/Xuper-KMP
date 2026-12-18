package com.xuperclean.desktop.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import com.xuperclean.core.ui.design.LocalXuperFonts
import com.xuperclean.core.ui.design.XuperColors
import com.xuperclean.core.ui.design.XuperFonts
import com.xuperclean.core.ui.design.XuperShapes
import com.xuperclean.core.ui.design.xuperType

/** Compatibilidad con pantallas existentes: el acento de Xuper es ahora marfil. */
val XuperAccent = XuperColors.Marfil
val XuperAccentSoft = XuperColors.TextoSecundario
val XuperLive = XuperColors.Telon

private val Manrope = FontFamily(
    Font(resource = "fonts/manrope_400.ttf", weight = FontWeight.Normal),
    Font(resource = "fonts/manrope_500.ttf", weight = FontWeight.Medium),
    Font(resource = "fonts/manrope_600.ttf", weight = FontWeight.SemiBold),
)

private val Bricolage = FontFamily(
    Font(resource = "fonts/bricolage_600.ttf", weight = FontWeight.SemiBold),
)

private val Fuentes = XuperFonts(display = Bricolage, ui = Manrope)

private val Esquema = darkColorScheme(
    primary = XuperColors.Marfil,
    onPrimary = XuperColors.SobreMarfil,
    primaryContainer = XuperColors.SuperficieMax,
    onPrimaryContainer = XuperColors.Texto,
    secondary = XuperColors.TextoSecundario,
    onSecondary = XuperColors.SobreMarfil,
    secondaryContainer = XuperColors.SuperficieAlta,
    onSecondaryContainer = XuperColors.Texto,
    tertiary = XuperColors.TelonClaro,
    onTertiary = XuperColors.SobreTelon,
    background = XuperColors.Fondo,
    onBackground = XuperColors.Texto,
    surface = XuperColors.Fondo,
    onSurface = XuperColors.Texto,
    surfaceVariant = XuperColors.SuperficieAlta,
    onSurfaceVariant = XuperColors.TextoSecundario,
    outline = XuperColors.HairlineFuerte,
    outlineVariant = XuperColors.Hairline,
    surfaceDim = XuperColors.Fondo,
    surfaceContainerLowest = XuperColors.Fondo,
    surfaceContainerLow = XuperColors.Superficie,
    surfaceContainer = XuperColors.Superficie,
    surfaceContainerHigh = XuperColors.SuperficieAlta,
    surfaceContainerHighest = XuperColors.SuperficieMax,
    error = XuperColors.Error,
    onError = XuperColors.SobreTelon,
    errorContainer = XuperColors.ErrorFondo,
    onErrorContainer = XuperColors.Error,
)

private val Formas = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = XuperShapes.Chip,
    medium = XuperShapes.Card,
    large = XuperShapes.Panel,
    extraLarge = XuperShapes.Hero,
)

@Composable
fun XuperTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalXuperFonts provides Fuentes) {
        TemaMaterial(content)
    }
}

@Composable
private fun TemaMaterial(content: @Composable () -> Unit) {
    val t = xuperType()
    val tipografia = remember(t) {
        Typography(
            displayLarge = t.hero,
            displayMedium = t.heroSmall,
            displaySmall = t.heroSmall,
            headlineLarge = t.display,
            headlineMedium = t.display,
            headlineSmall = t.headline,
            titleLarge = t.section,
            titleMedium = t.title,
            titleSmall = t.titleSmall,
            bodyLarge = t.body,
            bodyMedium = t.body,
            bodySmall = t.bodySmall,
            labelLarge = t.label,
            labelMedium = t.labelSmall,
            labelSmall = t.labelSmall,
        )
    }
    MaterialTheme(
        colorScheme = Esquema,
        typography = tipografia,
        shapes = Formas,
        content = content,
    )
}
