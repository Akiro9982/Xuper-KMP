package com.xuperclean.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.xuperclean.core.model.VodAsset

/**
 * Delegado en la implementación común del core. El orden de preferencia de tipos
 * («icon» en tarjetas, «poster» en heroes) ya está unificado en el core para las
 * tres apps: «stage» (~3 MB) queda solo como último recurso.
 */
@Composable
fun PosterImage(
    asset: VodAsset,
    modifier: Modifier = Modifier,
    showTitle: Boolean = false,
    light: Boolean = true,
    subtitle: String? = null,
) = com.xuperclean.core.ui.PosterImage(
    asset = asset,
    modifier = modifier,
    showTitle = showTitle,
    light = light,
    subtitle = subtitle,
)
