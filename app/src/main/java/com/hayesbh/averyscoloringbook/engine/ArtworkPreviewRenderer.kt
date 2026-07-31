package com.hayesbh.averyscoloringbook.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingPoint

/**
 * Replays a saved session into a small catalog bitmap. It deliberately shares
 * the interactive renderer's draw order: definition fills, stroke-only layer,
 * then line art.
 */
object ArtworkPreviewRenderer {
    private data class CompiledRegion(
        val id: String,
        val path: Path,
        val defaultColor: Int,
        val isBackground: Boolean,
    )

    private data class PreviewStroke(
        val path: Path,
        val points: List<DrawingPoint>,
        val color: Int,
        val width: Float,
        val clippedRegionId: String?,
        val erasing: Boolean,
        val effectStyle: ArtworkEffectStyle?,
    )

    fun render(
        definition: DrawingDefinition,
        session: ArtworkSession,
        checkpointBitmap: Bitmap? = null,
        rasterLineArtBitmap: Bitmap? = null,
        widthPx: Int = DEFAULT_WIDTH_PX,
        heightPx: Int = DEFAULT_HEIGHT_PX,
    ): Bitmap {
        require(widthPx > 0 && heightPx > 0)

        val regions = compileRegionPaths(definition).map { compiled ->
            val region = compiled.region
            CompiledRegion(
                id = region.id,
                path = compiled.path,
                defaultColor = region.defaultColor,
                isBackground = region.isBackground,
            )
        }
        val regionsById = regions.associateBy(CompiledRegion::id)
        val outlines = definition.outlinePaths.mapIndexed { index, pathData ->
            requireNotNull(PathParser.createPathFromPathData(pathData)) {
                "Invalid outline $index for ${definition.id}"
            }
        }
        val regionColors = session.checkpoint.regionColors.toMutableMap()
        val regionEffects = session.checkpoint.regionEffects.toMutableMap()
        val strokes = mutableListOf<PreviewStroke>()
        var showCheckpointStrokes =
            session.checkpoint.revision > 0 && checkpointBitmap != null

        for (command in session.commands) {
            when (command) {
                is ArtworkCommand.AddStroke -> {
                    createStroke(
                        points = command.points,
                        color = command.color,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = false,
                        effectStyle = null,
                        regionsById = regionsById,
                    )?.let(strokes::add)
                }

                is ArtworkCommand.AddEffectStroke -> {
                    createStroke(
                        points = command.points,
                        color = command.style.primaryColor,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = false,
                        effectStyle = command.style,
                        regionsById = regionsById,
                    )?.let(strokes::add)
                }

                is ArtworkCommand.EraseStroke -> {
                    createStroke(
                        points = command.points,
                        color = Color.TRANSPARENT,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = true,
                        effectStyle = null,
                        regionsById = regionsById,
                    )?.let(strokes::add)
                }

                is ArtworkCommand.SetRegionColor -> {
                    if (command.regionId in regionsById) {
                        regionColors[command.regionId] = command.color
                        regionEffects.remove(command.regionId)
                    }
                }

                is ArtworkCommand.SetRegionEffect -> {
                    if (command.regionId in regionsById) {
                        regionColors.remove(command.regionId)
                        regionEffects[command.regionId] = command.style
                    }
                }

                ArtworkCommand.ClearPage -> {
                    regionColors.clear()
                    regionEffects.clear()
                    strokes.clear()
                    showCheckpointStrokes = false
                }
            }
        }

        val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(PAGE_SURROUND_COLOR)

        val viewBox = definition.viewBox
        val placement = calculateViewportPlacement(
            viewWidth = widthPx.toFloat(),
            viewHeight = heightPx.toFloat(),
            contentWidth = viewBox.width,
            contentHeight = viewBox.height,
        )
        val transform = Matrix().apply {
            setRectToRect(
                RectF(0f, 0f, viewBox.width, viewBox.height),
                RectF(
                    placement.left,
                    placement.top,
                    placement.left + placement.width,
                    placement.top + placement.height,
                ),
                Matrix.ScaleToFit.FILL,
            )
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = LINE_COLOR
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val lineArtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
        }

        canvas.save()
        canvas.concat(transform)
        canvas.clipRect(0f, 0f, viewBox.width, viewBox.height)
        canvas.drawColor(Color.WHITE)

        for (region in regions) {
            val effectStyle = regionEffects[region.id]
            if (effectStyle != null) {
                ArtworkEffectRenderer.configureFillPaint(
                    fillPaint,
                    region.path,
                    effectStyle,
                )
            } else {
                fillPaint.color = regionColors[region.id] ?: region.defaultColor
                fillPaint.shader = null
            }
            canvas.drawPath(region.path, fillPaint)
            if (effectStyle != null) {
                ArtworkEffectRenderer.drawFillSparkles(
                    canvas,
                    region.path,
                    effectStyle,
                )
            }
        }
        fillPaint.shader = null

        if (showCheckpointStrokes || strokes.isNotEmpty()) {
            val layerSaveCount = canvas.saveLayer(
                0f,
                0f,
                viewBox.width,
                viewBox.height,
                null,
            )
            if (showCheckpointStrokes) {
                checkpointBitmap?.let { checkpoint ->
                    synchronized(checkpoint) {
                        canvas.drawBitmap(
                            checkpoint,
                            null,
                            RectF(0f, 0f, viewBox.width, viewBox.height),
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                isFilterBitmap = true
                            },
                        )
                    }
                }
            }
            for (stroke in strokes) {
                val clippedRegion = stroke.clippedRegionId?.let(regionsById::get)
                val clipSaveCount = if (clippedRegion != null) canvas.save() else null
                if (clippedRegion != null) {
                    canvas.clipPath(clippedRegion.path)
                }

                if (stroke.effectStyle != null) {
                    ArtworkEffectRenderer.configureStrokePaint(
                        strokePaint,
                        stroke.points,
                        stroke.width,
                        stroke.effectStyle,
                    )
                } else {
                    strokePaint.color = stroke.color
                    strokePaint.shader = null
                }
                strokePaint.strokeWidth = stroke.width
                strokePaint.blendMode = if (stroke.erasing) BlendMode.CLEAR else null
                canvas.drawPath(stroke.path, strokePaint)
                if (stroke.effectStyle != null) {
                    ArtworkEffectRenderer.drawStrokeSparkles(
                        canvas = canvas,
                        points = stroke.points,
                        width = stroke.width,
                        style = stroke.effectStyle,
                    )
                }
                strokePaint.shader = null

                if (clipSaveCount != null) {
                    canvas.restoreToCount(clipSaveCount)
                }
            }
            strokePaint.blendMode = null
            canvas.restoreToCount(layerSaveCount)
        }

        outlinePaint.strokeWidth = OUTLINE_WIDTH
        for (region in regions) {
            if (!region.isBackground) {
                canvas.drawPath(region.path, outlinePaint)
            }
        }
        outlinePaint.strokeWidth = DETAIL_OUTLINE_WIDTH
        for (outline in outlines) {
            canvas.drawPath(outline, outlinePaint)
        }
        rasterLineArtBitmap?.let { lineArt ->
            canvas.drawRasterLineArt(
                bitmap = lineArt,
                viewBox = viewBox,
                paint = lineArtPaint,
            )
        }
        canvas.restore()
        return bitmap
    }

    private fun createStroke(
        points: List<DrawingPoint>,
        color: Int,
        width: Float,
        clippedRegionId: String?,
        erasing: Boolean,
        effectStyle: ArtworkEffectStyle?,
        regionsById: Map<String, CompiledRegion>,
    ): PreviewStroke? {
        if (points.isEmpty()) return null
        if (clippedRegionId != null && clippedRegionId !in regionsById) return null
        val first = points.first()
        val path = Path().apply {
            moveTo(first.x, first.y)
            if (points.size == 1) {
                lineTo(first.x + DOT_EPSILON, first.y)
            } else {
                for (index in 1 until points.size) {
                    val point = points[index]
                    lineTo(point.x, point.y)
                }
            }
        }
        return PreviewStroke(
            path = path,
            points = points,
            color = color,
            width = width,
            clippedRegionId = clippedRegionId,
            erasing = erasing,
            effectStyle = effectStyle,
        )
    }

    const val DEFAULT_WIDTH_PX = 512
    const val DEFAULT_HEIGHT_PX = 384

    private const val OUTLINE_WIDTH = 14f
    private const val DETAIL_OUTLINE_WIDTH = 11f
    private const val DOT_EPSILON = 0.1f
    private val PAGE_SURROUND_COLOR = 0xFFFFF8EF.toInt()
    private val LINE_COLOR = 0xFF2D2A32.toInt()
}
