package com.hayesbh.averyscoloringbook.engine

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import com.hayesbh.averyscoloringbook.model.RasterLineArt

internal fun decodeRasterLineArt(
    assets: AssetManager,
    lineArt: RasterLineArt,
    targetWidth: Int,
    targetHeight: Int,
): Bitmap {
    require(targetWidth > 0 && targetHeight > 0)
    val sampleSize = calculateSampleSize(
        sourceWidth = lineArt.width,
        sourceHeight = lineArt.height,
        targetWidth = targetWidth,
        targetHeight = targetHeight,
    )
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return assets.open(lineArt.assetPath).use { input ->
        requireNotNull(BitmapFactory.decodeStream(input, null, options)) {
            "Cannot decode raster line art ${lineArt.assetPath}"
        }
    }
}

internal fun Canvas.drawRasterLineArt(
    bitmap: Bitmap,
    viewBox: DrawingViewBox,
    paint: Paint,
) {
    paint.blendMode = BlendMode.MULTIPLY
    drawBitmap(
        bitmap,
        null,
        RectF(0f, 0f, viewBox.width, viewBox.height),
        paint,
    )
    paint.blendMode = null
}

internal fun calculateSampleSize(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
): Int {
    require(sourceWidth > 0 && sourceHeight > 0)
    require(targetWidth > 0 && targetHeight > 0)
    var sampleSize = 1
    while (
        sourceWidth / (sampleSize * 2) >= targetWidth &&
        sourceHeight / (sampleSize * 2) >= targetHeight
    ) {
        sampleSize *= 2
    }
    return sampleSize
}
