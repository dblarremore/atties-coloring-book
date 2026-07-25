package com.hayesbh.averyscoloringbook.engine

import kotlin.math.min

data class ViewportPlacement(
    val scale: Float,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

fun calculateViewportPlacement(
    viewWidth: Float,
    viewHeight: Float,
    contentWidth: Float,
    contentHeight: Float,
): ViewportPlacement {
    require(viewWidth >= 0f && viewHeight >= 0f)
    require(contentWidth > 0f && contentHeight > 0f)

    val scale = min(viewWidth / contentWidth, viewHeight / contentHeight)
    val placedWidth = contentWidth * scale
    val placedHeight = contentHeight * scale
    return ViewportPlacement(
        scale = scale,
        left = (viewWidth - placedWidth) / 2f,
        top = (viewHeight - placedHeight) / 2f,
        width = placedWidth,
        height = placedHeight,
    )
}

