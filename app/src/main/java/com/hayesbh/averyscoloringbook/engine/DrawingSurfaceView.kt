package com.hayesbh.averyscoloringbook.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.PathParser
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingPoint
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Canvas renderer and touch interpreter. Completed gestures are immutable
 * commands in canonical drawing coordinates, so replay is independent of
 * screen density and orientation.
 */
class DrawingSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private data class CompiledRegion(
        val id: String,
        val path: Path,
        val hitRegion: Region,
        val defaultColor: Int,
    )

    private data class CompiledDrawing(
        val definition: DrawingDefinition,
        val regions: List<CompiledRegion>,
        val regionsById: Map<String, CompiledRegion>,
        val outlines: List<Path>,
    )

    private data class RenderedStroke(
        val path: Path,
        val color: Int,
        val width: Float,
        val clippedRegionId: String?,
        val erasing: Boolean,
    )

    private data class PendingStroke(
        val path: Path,
        val points: MutableList<DrawingPoint>,
        val color: Int,
        val width: Float,
        val clippedRegionId: String?,
        val erasing: Boolean,
    )

    private val drawingToView = Matrix()
    private val viewToDrawing = Matrix()
    private val pointBuffer = FloatArray(2)
    private val history = ArtworkHistory()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LINE_COLOR
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val checkpointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }

    private var compiledDrawing: CompiledDrawing? = null
    private var checkpointRenderer: ArtworkCheckpointRenderer? = null
    private var checkpointBitmap: Bitmap? = null
    private var showCheckpointStrokes: Boolean = false
    private val regionColors = mutableMapOf<String, Int>()
    private val renderedStrokes = mutableListOf<RenderedStroke>()
    private var pendingStroke: PendingStroke? = null

    var isInteractive: Boolean = true
    var selectedTool: DrawingTool = DrawingTool.BRUSH
    var selectedColor: Int = DEFAULT_BRUSH_COLOR
    var selectedBrushWidth: Float = MEDIUM_BRUSH_WIDTH
    var strictMode: Boolean = true

    var onSessionChanged: (ArtworkSession, ArtworkMutation) -> Unit = { _, _ -> }
    var onHistoryAvailabilityChanged: (canUndo: Boolean, canRedo: Boolean) -> Unit =
        { _, _ -> }

    init {
        setBackgroundColor(PAGE_SURROUND_COLOR)
        isFocusable = true
        contentDescription = "Coloring canvas"
    }

    fun setDrawing(definition: DrawingDefinition) {
        if (compiledDrawing?.definition?.id == definition.id) return

        checkpointBitmap?.recycle()
        checkpointBitmap = null
        compiledDrawing = compile(definition)
        checkpointRenderer = ArtworkCheckpointRenderer(definition)
        history.restore(ArtworkSession.Empty)
        pendingStroke = null
        rebuildDerivedState()
        updateViewport()
        notifyHistoryAvailability()
        invalidate()
    }

    fun restoreSession(
        session: ArtworkSession,
        restoredCheckpointBitmap: Bitmap? = null,
    ) {
        checkpointBitmap?.takeIf { it !== restoredCheckpointBitmap }?.recycle()
        checkpointBitmap = restoredCheckpointBitmap
        if (session.checkpoint.revision > 0 && checkpointBitmap == null) {
            checkpointBitmap = checkpointRenderer?.createBitmap()
        }
        checkpointBitmap?.let { bitmap ->
            require(checkpointRenderer?.isCompatible(bitmap) == true) {
                "Checkpoint bitmap dimensions do not match the drawing"
            }
        }
        history.restore(session)
        pendingStroke = null
        rebuildDerivedState()
        notifyHistoryAvailability()
        invalidate()
    }

    fun currentSession(): ArtworkSession = history.snapshot()

    fun releaseCheckpointBitmap() {
        checkpointBitmap?.takeUnless { it.isRecycled }?.recycle()
        checkpointBitmap = null
    }

    fun undo(): Boolean {
        pendingStroke = null
        val session = history.undo() ?: return false
        rebuildDerivedState()
        sessionDidChange(session, ArtworkMutation.Undo)
        return true
    }

    fun redo(): Boolean {
        pendingStroke = null
        val session = history.redo() ?: return false
        rebuildDerivedState()
        sessionDidChange(session, ArtworkMutation.Redo)
        return true
    }

    fun clearArtwork(): Boolean {
        if (
            regionColors.isEmpty() &&
            renderedStrokes.isEmpty() &&
            !showCheckpointStrokes
        ) {
            return false
        }
        commit(ArtworkCommand.ClearPage)
        return true
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        updateViewport()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val drawing = compiledDrawing ?: return
        val viewBox = drawing.definition.viewBox

        canvas.save()
        canvas.concat(drawingToView)
        canvas.clipRect(0f, 0f, viewBox.width, viewBox.height)
        canvas.drawColor(PAPER_COLOR)

        for (region in drawing.regions) {
            fillPaint.color = regionColors[region.id] ?: region.defaultColor
            canvas.drawPath(region.path, fillPaint)
        }

        drawStrokeLayer(canvas, drawing)

        outlinePaint.strokeWidth = OUTLINE_WIDTH
        for (region in drawing.regions) {
            canvas.drawPath(region.path, outlinePaint)
        }
        outlinePaint.strokeWidth = DETAIL_OUTLINE_WIDTH
        for (outline in drawing.outlines) {
            canvas.drawPath(outline, outlinePaint)
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isInteractive || compiledDrawing == null) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                mapToDrawing(event.x, event.y)
                val hitRegion = findRegion(pointBuffer[0], pointBuffer[1])

                if (selectedTool == DrawingTool.FILL) {
                    if (hitRegion != null) {
                        val currentColor = regionColors[hitRegion.id] ?: hitRegion.defaultColor
                        if (currentColor != selectedColor) {
                            commit(
                                ArtworkCommand.SetRegionColor(
                                    regionId = hitRegion.id,
                                    color = selectedColor,
                                ),
                            )
                        }
                    }
                    return true
                }

                if (strictMode && hitRegion == null) return true

                val firstPoint = DrawingPoint(pointBuffer[0], pointBuffer[1])
                val path = Path().apply {
                    moveTo(firstPoint.x, firstPoint.y)
                    lineTo(firstPoint.x + DOT_EPSILON, firstPoint.y)
                }
                pendingStroke = PendingStroke(
                    path = path,
                    points = mutableListOf(firstPoint),
                    color = selectedColor,
                    width = selectedBrushWidth,
                    clippedRegionId = if (strictMode) hitRegion?.id else null,
                    erasing = selectedTool == DrawingTool.ERASER,
                )
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val stroke = pendingStroke ?: return true
                for (index in 0 until event.historySize) {
                    appendPoint(
                        stroke,
                        event.getHistoricalX(index),
                        event.getHistoricalY(index),
                    )
                }
                appendPoint(stroke, event.x, event.y)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                val stroke = pendingStroke
                if (stroke != null) {
                    appendPoint(stroke, event.x, event.y)
                    pendingStroke = null
                    val command = if (stroke.erasing) {
                        ArtworkCommand.EraseStroke(
                            points = stroke.points.toList(),
                            width = stroke.width,
                            clippedRegionId = stroke.clippedRegionId,
                        )
                    } else {
                        ArtworkCommand.AddStroke(
                            points = stroke.points.toList(),
                            color = stroke.color,
                            width = stroke.width,
                            clippedRegionId = stroke.clippedRegionId,
                        )
                    }
                    commit(command)
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                pendingStroke = null
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun appendPoint(
        stroke: PendingStroke,
        viewX: Float,
        viewY: Float,
    ) {
        mapToDrawing(viewX, viewY)
        val point = DrawingPoint(pointBuffer[0], pointBuffer[1])
        stroke.points += point
        stroke.path.lineTo(point.x, point.y)
    }

    private fun commit(command: ArtworkCommand) {
        val transition = history.commitWithCheckpoint(command)
        if (transition.checkpointDeltas.isNotEmpty()) {
            val bitmap = checkpointBitmap
                ?: requireNotNull(checkpointRenderer).createBitmap().also {
                    checkpointBitmap = it
                }
            requireNotNull(checkpointRenderer).apply(
                bitmap,
                transition.checkpointDeltas,
            )
        }
        rebuildDerivedState()
        sessionDidChange(
            transition.session,
            ArtworkMutation.Commit(command),
        )
    }

    private fun sessionDidChange(
        session: ArtworkSession,
        mutation: ArtworkMutation,
    ) {
        notifyHistoryAvailability()
        invalidate()
        onSessionChanged(session, mutation)
    }

    private fun notifyHistoryAvailability() {
        onHistoryAvailabilityChanged(history.canUndo, history.canRedo)
    }

    private fun rebuildDerivedState() {
        val drawing = compiledDrawing ?: return
        val session = history.snapshot()
        regionColors.clear()
        regionColors += session.checkpoint.regionColors
        renderedStrokes.clear()
        showCheckpointStrokes =
            session.checkpoint.revision > 0 && checkpointBitmap != null

        for (command in session.commands) {
            when (command) {
                is ArtworkCommand.AddStroke -> {
                    createRenderedStroke(
                        drawing = drawing,
                        points = command.points,
                        color = command.color,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = false,
                    )?.let(renderedStrokes::add)
                }

                is ArtworkCommand.EraseStroke -> {
                    createRenderedStroke(
                        drawing = drawing,
                        points = command.points,
                        color = Color.TRANSPARENT,
                        width = command.width,
                        clippedRegionId = command.clippedRegionId,
                        erasing = true,
                    )?.let(renderedStrokes::add)
                }

                is ArtworkCommand.SetRegionColor -> {
                    if (command.regionId in drawing.regionsById) {
                        regionColors[command.regionId] = command.color
                    }
                }

                ArtworkCommand.ClearPage -> {
                    regionColors.clear()
                    renderedStrokes.clear()
                    showCheckpointStrokes = false
                }
            }
        }
    }

    private fun createRenderedStroke(
        drawing: CompiledDrawing,
        points: List<DrawingPoint>,
        color: Int,
        width: Float,
        clippedRegionId: String?,
        erasing: Boolean,
    ): RenderedStroke? {
        if (points.isEmpty()) return null
        if (clippedRegionId != null && clippedRegionId !in drawing.regionsById) return null

        return RenderedStroke(
            path = points.toPath(),
            color = color,
            width = width,
            clippedRegionId = clippedRegionId,
            erasing = erasing,
        )
    }

    private fun drawStrokeLayer(
        canvas: Canvas,
        drawing: CompiledDrawing,
    ) {
        val pending = pendingStroke
        if (!showCheckpointStrokes && renderedStrokes.isEmpty() && pending == null) return

        val viewBox = drawing.definition.viewBox
        val layerSaveCount = canvas.saveLayer(
            0f,
            0f,
            viewBox.width,
            viewBox.height,
            null,
        )
        if (showCheckpointStrokes) {
            checkpointBitmap?.let { bitmap ->
                canvas.drawBitmap(
                    bitmap,
                    null,
                    RectF(0f, 0f, viewBox.width, viewBox.height),
                    checkpointPaint,
                )
            }
        }
        for (stroke in renderedStrokes) {
            drawStroke(canvas, drawing, stroke)
        }
        if (pending != null) {
            drawStroke(
                canvas = canvas,
                drawing = drawing,
                stroke = RenderedStroke(
                    path = pending.path,
                    color = pending.color,
                    width = pending.width,
                    clippedRegionId = pending.clippedRegionId,
                    erasing = pending.erasing,
                ),
            )
        }
        brushPaint.blendMode = null
        canvas.restoreToCount(layerSaveCount)
    }

    private fun drawStroke(
        canvas: Canvas,
        drawing: CompiledDrawing,
        stroke: RenderedStroke,
    ) {
        val clippedRegion = stroke.clippedRegionId?.let(drawing.regionsById::get)
        val clipSaveCount = if (clippedRegion != null) canvas.save() else null
        if (clippedRegion != null) {
            canvas.clipPath(clippedRegion.path)
        }

        brushPaint.color = stroke.color
        brushPaint.strokeWidth = stroke.width
        brushPaint.blendMode = if (stroke.erasing) BlendMode.CLEAR else null
        canvas.drawPath(stroke.path, brushPaint)

        if (clipSaveCount != null) {
            canvas.restoreToCount(clipSaveCount)
        }
    }

    private fun updateViewport() {
        val drawing = compiledDrawing ?: return
        if (width == 0 || height == 0) return

        val viewBox = drawing.definition.viewBox
        val placement = calculateViewportPlacement(
            viewWidth = width.toFloat(),
            viewHeight = height.toFloat(),
            contentWidth = viewBox.width,
            contentHeight = viewBox.height,
        )
        val source = RectF(0f, 0f, viewBox.width, viewBox.height)
        val destination = RectF(
            placement.left,
            placement.top,
            placement.left + placement.width,
            placement.top + placement.height,
        )
        drawingToView.setRectToRect(source, destination, Matrix.ScaleToFit.FILL)
        check(drawingToView.invert(viewToDrawing)) {
            "Drawing viewport must be invertible"
        }
    }

    private fun mapToDrawing(x: Float, y: Float) {
        pointBuffer[0] = x
        pointBuffer[1] = y
        viewToDrawing.mapPoints(pointBuffer)
    }

    private fun findRegion(x: Float, y: Float): CompiledRegion? {
        val drawing = compiledDrawing ?: return null
        val integerX = floor(x.toDouble()).toInt()
        val integerY = floor(y.toDouble()).toInt()
        return drawing.regions.asReversed().firstOrNull { region ->
            region.hitRegion.contains(integerX, integerY)
        }
    }

    private fun compile(definition: DrawingDefinition): CompiledDrawing {
        val clip = definition.viewBox.toRegionClip()
        val regions = definition.regions.map { region ->
            val path = requireNotNull(PathParser.createPathFromPathData(region.pathData)) {
                "Invalid path for ${definition.id}/${region.id}"
            }
            CompiledRegion(
                id = region.id,
                path = path,
                hitRegion = Region().apply { setPath(path, clip) },
                defaultColor = region.defaultColor,
            )
        }
        val outlines = definition.outlinePaths.mapIndexed { index, pathData ->
            requireNotNull(PathParser.createPathFromPathData(pathData)) {
                "Invalid outline $index for ${definition.id}"
            }
        }
        return CompiledDrawing(
            definition = definition,
            regions = regions,
            regionsById = regions.associateBy(CompiledRegion::id),
            outlines = outlines,
        )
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

    private fun DrawingViewBox.toRegionClip(): Region = Region(
        0,
        0,
        ceil(width.toDouble()).toInt(),
        ceil(height.toDouble()).toInt(),
    )

    companion object {
        const val THIN_BRUSH_WIDTH = 18f
        const val MEDIUM_BRUSH_WIDTH = 36f
        const val THICK_BRUSH_WIDTH = 64f

        private const val OUTLINE_WIDTH = 14f
        private const val DETAIL_OUTLINE_WIDTH = 11f
        private const val DOT_EPSILON = 0.1f
        private val DEFAULT_BRUSH_COLOR = Color.RED
        private val LINE_COLOR = Color.rgb(45, 42, 50)
        private val PAPER_COLOR = Color.WHITE
        private val PAGE_SURROUND_COLOR = 0xFFFFF8EF.toInt()
    }
}
