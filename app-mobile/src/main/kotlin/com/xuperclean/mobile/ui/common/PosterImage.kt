package com.xuperclean.mobile.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.xuperclean.core.model.VodAsset

/** Delegado en la implementación común del core (mismo orden de tipos que TV/desktop). */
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
