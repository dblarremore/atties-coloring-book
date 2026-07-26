package com.hayesbh.averyscoloringbook.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.ArtworkEffectType
import com.hayesbh.averyscoloringbook.model.DrawingPoint

enum class DrawingEffect {
    SOLID,
    LINEAR_GRADIENT,
    SPARKLE,
}

fun createArtworkEffectStyle(
    effect: DrawingEffect,
    primaryColor: Int,
    seed: Long,
): ArtworkEffectStyle? =
    when (effect) {
        DrawingEffect.SOLID -> null
        DrawingEffect.LINEAR_GRADIENT -> ArtworkEffectStyle(
            type = ArtworkEffectType.LINEAR_GRADIENT,
            primaryColor = primaryColor,
            secondaryColor = lighten(primaryColor, 0.62f),
            seed = seed,
        )

        DrawingEffect.SPARKLE -> ArtworkEffectStyle(
            type = ArtworkEffectType.SPARKLE,
            primaryColor = primaryColor,
            secondaryColor = SPARKLE_COLOR,
            seed = seed,
        )
    }

object ArtworkEffectRenderer {
    fun configureFillPaint(
        paint: Paint,
        regionPath: Path,
        style: ArtworkEffectStyle,
    ) {
        paint.color = style.primaryColor
        paint.shader = when (style.type) {
            ArtworkEffectType.LINEAR_GRADIENT -> {
                val bounds = RectF()
                regionPath.computeBounds(bounds, true)
                LinearGradient(
                    bounds.left,
                    bounds.top,
                    bounds.right.coerceAtLeast(bounds.left + 1f),
                    bounds.bottom.coerceAtLeast(bounds.top + 1f),
                    style.primaryColor,
                    style.secondaryColor,
                    Shader.TileMode.CLAMP,
                )
            }

            ArtworkEffectType.SPARKLE -> null
        }
    }

    fun configureStrokePaint(
        paint: Paint,
        points: List<DrawingPoint>,
        style: ArtworkEffectStyle,
    ) {
        paint.color = style.primaryColor
        paint.shader = when (style.type) {
            ArtworkEffectType.LINEAR_GRADIENT -> {
                val bounds = points.bounds()
                LinearGradient(
                    bounds.left,
                    bounds.top,
                    bounds.right.coerceAtLeast(bounds.left + 1f),
                    bounds.bottom.coerceAtLeast(bounds.top + 1f),
                    style.primaryColor,
                    style.secondaryColor,
                    Shader.TileMode.CLAMP,
                )
            }

            ArtworkEffectType.SPARKLE -> null
        }
    }

    fun drawFillSparkles(
        canvas: Canvas,
        regionPath: Path,
        style: ArtworkEffectStyle,
    ) {
        if (style.type != ArtworkEffectType.SPARKLE) return
        val bounds = RectF()
        regionPath.computeBounds(bounds, true)
        if (bounds.isEmpty) return

        val random = StableRandom(style.seed)
        val paint = sparklePaint(style.secondaryColor)
        val saveCount = canvas.save()
        canvas.clipPath(regionPath)
        repeat(FILL_SPARKLE_COUNT) {
            val x = bounds.left + random.nextFloat() * bounds.width()
            val y = bounds.top + random.nextFloat() * bounds.height()
            val radius = MIN_FILL_SPARKLE_RADIUS +
                random.nextFloat() * FILL_SPARKLE_RADIUS_RANGE
            drawSparkle(canvas, x, y, radius, paint)
        }
        canvas.restoreToCount(saveCount)
    }

    fun drawStrokeSparkles(
        canvas: Canvas,
        points: List<DrawingPoint>,
        width: Float,
        style: ArtworkEffectStyle,
    ) {
        if (style.type != ArtworkEffectType.SPARKLE || points.isEmpty()) return
        val random = StableRandom(style.seed)
        val paint = sparklePaint(style.secondaryColor)
        val targetCount = (points.size / 2).coerceIn(1, MAX_STROKE_SPARKLES)
        val stride =
            ((points.size + targetCount - 1) / targetCount).coerceAtLeast(1)
        var index = random.nextInt(stride)
        while (index < points.size) {
            val point = points[index]
            val jitter = (random.nextFloat() - 0.5f) * width * 0.45f
            val radius = width * (0.10f + random.nextFloat() * 0.08f)
            drawSparkle(
                canvas = canvas,
                x = point.x + jitter,
                y = point.y - jitter,
                radius = radius.coerceAtLeast(2f),
                paint = paint,
            )
            index += stride
        }
    }

    private fun drawSparkle(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        paint: Paint,
    ) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (radius * 0.28f).coerceAtLeast(1f)
        canvas.drawLine(x - radius, y, x + radius, y, paint)
        canvas.drawLine(x, y - radius, x, y + radius, paint)
        val diagonal = radius * 0.58f
        canvas.drawLine(x - diagonal, y - diagonal, x + diagonal, y + diagonal, paint)
        canvas.drawLine(x - diagonal, y + diagonal, x + diagonal, y - diagonal, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, (radius * 0.22f).coerceAtLeast(1f), paint)
    }

    private fun sparklePaint(color: Int): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeCap = Paint.Cap.ROUND
        }

    private fun List<DrawingPoint>.bounds(): RectF {
        var left = first().x
        var top = first().y
        var right = left
        var bottom = top
        for (index in 1 until size) {
            val point = this[index]
            left = minOf(left, point.x)
            top = minOf(top, point.y)
            right = maxOf(right, point.x)
            bottom = maxOf(bottom, point.y)
        }
        return RectF(left, top, right, bottom)
    }

    private class StableRandom(seed: Long) {
        private var state = seed.takeIf { it != 0L } ?: NON_ZERO_SEED

        fun nextFloat(): Float {
            var value = state
            value = value xor (value shl 13)
            value = value xor (value ushr 7)
            value = value xor (value shl 17)
            state = value
            return ((value ushr 40) and 0xFFFFFF).toFloat() / 0x1000000
        }

        fun nextInt(bound: Int): Int =
            (nextFloat() * bound).toInt().coerceIn(0, bound - 1)
    }

    private const val FILL_SPARKLE_COUNT = 54
    private const val MAX_STROKE_SPARKLES = 32
    private const val MIN_FILL_SPARKLE_RADIUS = 5f
    private const val FILL_SPARKLE_RADIUS_RANGE = 8f
    private const val NON_ZERO_SEED = -7046029254386353131L
}

private fun lighten(color: Int, amount: Float): Int {
    fun channel(value: Int): Int =
        (value + (255 - value) * amount).toInt().coerceIn(0, 255)

    return Color.argb(
        Color.alpha(color),
        channel(Color.red(color)),
        channel(Color.green(color)),
        channel(Color.blue(color)),
    )
}

private val SPARKLE_COLOR = Color.rgb(255, 250, 210)
