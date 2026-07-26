package com.hayesbh.averyscoloringbook.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointDelta
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingPoint
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Maintains the transparent, memory-bounded stroke layer beneath the undo
 * tail. Region colors live in [ArtworkCheckpointState]; only brush and eraser
 * pixels are flattened here.
 */
class ArtworkCheckpointRenderer(
    private val definition: DrawingDefinition,
) {
    private data class CompiledRegion(
        val path: Path,
    )

    private val regionsById = definition.regions.associate { region ->
        region.id to CompiledRegion(
            path = requireNotNull(PathParser.createPathFromPathData(region.pathData)) {
                "Invalid path for ${definition.id}/${region.id}"
            },
        )
    }
    private val bitmapWidth: Int
    private val bitmapHeight: Int
    private val drawingToBitmap = Matrix()
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        val viewBox = definition.viewBox
        val scale = (MAX_LONG_EDGE_PX / max(viewBox.width, viewBox.height))
            .coerceAtMost(1f)
        bitmapWidth = (viewBox.width * scale).roundToInt().coerceAtLeast(1)
        bitmapHeight = (viewBox.height * scale).roundToInt().coerceAtLeast(1)
        drawingToBitmap.setScale(
            bitmapWidth / viewBox.width,
            bitmapHeight / viewBox.height,
        )
    }

    fun createBitmap(): Bitmap =
        createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)

    fun isCompatible(bitmap: Bitmap): Boolean =
        bitmap.width == bitmapWidth && bitmap.height == bitmapHeight

    fun apply(
        bitmap: Bitmap,
        deltas: List<ArtworkCheckpointDelta>,
    ) {
        require(isCompatible(bitmap)) { "Checkpoint bitmap dimensions do not match" }
        synchronized(bitmap) {
            val canvas = Canvas(bitmap)
            for (delta in deltas) {
                when (val command = delta.command) {
                    is ArtworkCommand.AddStroke -> drawStroke(
                        canvas = canvas,
                        points = command.points,
                        color = command.color,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = false,
                        effectStyle = null,
                    )

                    is ArtworkCommand.AddEffectStroke -> drawStroke(
                        canvas = canvas,
                        points = command.points,
                        color = command.style.primaryColor,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = false,
                        effectStyle = command.style,
                    )

                    is ArtworkCommand.EraseStroke -> drawStroke(
                        canvas = canvas,
                        points = command.points,
                        color = Color.TRANSPARENT,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = true,
                        effectStyle = null,
                    )

                    is ArtworkCommand.SetRegionColor -> Unit
                    is ArtworkCommand.SetRegionEffect -> Unit
                    ArtworkCommand.ClearPage -> bitmap.eraseColor(Color.TRANSPARENT)
                }
            }
        }
    }

    private fun drawStroke(
        canvas: Canvas,
        points: List<DrawingPoint>,
        color: Int,
        width: Float,
        clippedRegionId: String?,
        erasing: Boolean,
        effectStyle: ArtworkEffectStyle?,
    ) {
        if (points.isEmpty()) return
        if (clippedRegionId != null && clippedRegionId !in regionsById) return
        val clippedRegion = clippedRegionId?.let(regionsById::get)
        val saveCount = canvas.save()
        canvas.concat(drawingToBitmap)
        if (clippedRegion != null) {
            canvas.clipPath(clippedRegion.path)
        }
        if (effectStyle != null) {
            ArtworkEffectRenderer.configureStrokePaint(
                strokePaint,
                points,
                width,
                effectStyle,
            )
        } else {
            strokePaint.color = color
            strokePaint.shader = null
        }
        strokePaint.strokeWidth = width
        strokePaint.blendMode = if (erasing) BlendMode.CLEAR else null
        canvas.drawPath(points.toPath(), strokePaint)
        if (effectStyle != null) {
            ArtworkEffectRenderer.drawStrokeSparkles(
                canvas = canvas,
                points = points,
                width = width,
                style = effectStyle,
            )
        }
        strokePaint.blendMode = null
        strokePaint.shader = null
        canvas.restoreToCount(saveCount)
    }

    private fun List<DrawingPoint>.toPath(): Path {
        val first = first()
        return Path().apply {
            moveTo(first.x, first.y)
            if (size == 1) {
                lineTo(first.x + DOT_EPSILON, first.y)
            } else {
                for (index in 1 until size) {
                    val point = this@toPath[index]
                    lineTo(point.x, point.y)
                }
            }
        }
    }

    companion object {
        const val MAX_LONG_EDGE_PX = 1600f
        private const val DOT_EPSILON = 0.1f
    }
}
