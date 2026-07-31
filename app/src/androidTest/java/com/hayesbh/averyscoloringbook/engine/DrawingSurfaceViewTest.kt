package com.hayesbh.averyscoloringbook.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointDelta
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.ArtworkEffectType
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingPoint
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import com.hayesbh.averyscoloringbook.model.PAGE_BACKGROUND_REGION_ID
import com.hayesbh.averyscoloringbook.model.withColorableBackground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawingSurfaceViewTest {
    @Test
    fun strictBrushStrokeDoesNotPaintAdjacentRegion() {
        lateinit var bitmap: Bitmap

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = DrawingSurfaceView(
                ApplicationProvider.getApplicationContext(),
            ).apply {
                setDrawing(twoRegionDrawing())
                selectedTool = DrawingTool.BRUSH
                selectedColor = Color.MAGENTA
                selectedBrushWidth = 30f
                strictMode = true
                measure(
                    ViewMeasureSpec.exactly(800),
                    ViewMeasureSpec.exactly(400),
                )
                layout(0, 0, 800, 400)
            }

            sendTouch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            sendTouch(view, MotionEvent.ACTION_MOVE, 600f, 200f)
            sendTouch(view, MotionEvent.ACTION_UP, 600f, 200f)

            bitmap = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }

        assertEquals(Color.MAGENTA, bitmap.getPixel(300, 200))
        assertEquals(RIGHT_REGION_COLOR, bitmap.getPixel(500, 200))
    }

    @Test
    fun undoAndRedoRestoreRegionFill() {
        lateinit var filled: Bitmap
        lateinit var undone: Bitmap
        lateinit var redone: Bitmap

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = measuredView().apply {
                selectedTool = DrawingTool.FILL
                selectedColor = Color.MAGENTA
            }
            sendTouch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            sendTouch(view, MotionEvent.ACTION_UP, 200f, 200f)
            filled = render(view)

            view.undo()
            undone = render(view)

            view.redo()
            redone = render(view)
        }

        assertEquals(Color.MAGENTA, filled.getPixel(200, 200))
        assertEquals(Color.WHITE, undone.getPixel(200, 200))
        assertEquals(Color.MAGENTA, redone.getPixel(200, 200))
    }

    @Test
    fun eraserClearsColorStrokeButLineArtRemainsAboveIt() {
        lateinit var bitmap: Bitmap

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = measuredView().apply {
                strictMode = false
                selectedTool = DrawingTool.BRUSH
                selectedColor = Color.MAGENTA
                selectedBrushWidth = 30f
            }
            sendTouch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            sendTouch(view, MotionEvent.ACTION_MOVE, 600f, 200f)
            sendTouch(view, MotionEvent.ACTION_UP, 600f, 200f)

            view.selectedTool = DrawingTool.ERASER
            sendTouch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            sendTouch(view, MotionEvent.ACTION_MOVE, 600f, 200f)
            sendTouch(view, MotionEvent.ACTION_UP, 600f, 200f)
            bitmap = render(view)
        }

        assertEquals(Color.WHITE, bitmap.getPixel(300, 200))
        assertEquals(LINE_COLOR, bitmap.getPixel(400, 200))
        assertEquals(RIGHT_REGION_COLOR, bitmap.getPixel(500, 200))
    }

    @Test
    fun savedPreviewReplaysFillAndLineArt() {
        val bitmap = ArtworkPreviewRenderer.render(
            definition = twoRegionDrawing(),
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionColor("left", Color.MAGENTA),
                ),
            ),
            widthPx = 800,
            heightPx = 400,
        )

        assertEquals(Color.MAGENTA, bitmap.getPixel(200, 200))
        assertEquals(LINE_COLOR, bitmap.getPixel(400, 200))
        assertEquals(RIGHT_REGION_COLOR, bitmap.getPixel(500, 200))
    }

    @Test
    fun savedPreviewMultipliesRasterLineArtAboveColoring() {
        val lineArt = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        val lineArtCanvas = Canvas(lineArt)
        lineArtCanvas.drawColor(Color.WHITE)
        lineArtCanvas.drawRect(
            98f,
            0f,
            102f,
            100f,
            Paint().apply { color = Color.BLACK },
        )

        val bitmap = ArtworkPreviewRenderer.render(
            definition = twoRegionDrawing(),
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionColor("left", Color.MAGENTA),
                ),
            ),
            rasterLineArtBitmap = lineArt,
            widthPx = 800,
            heightPx = 400,
        )

        assertEquals(Color.MAGENTA, bitmap.getPixel(200, 200))
        assertEquals(Color.BLACK, bitmap.getPixel(400, 200))
        assertEquals(RIGHT_REGION_COLOR, bitmap.getPixel(600, 200))
        lineArt.recycle()
        bitmap.recycle()
    }

    @Test
    fun savedPreviewDrawsCheckpointStrokesBelowUndoTailAndLineArt() {
        val definition = twoRegionDrawing()
        val checkpointRenderer = ArtworkCheckpointRenderer(definition)
        val checkpointBitmap = checkpointRenderer.createBitmap()
        val checkpointStroke = ArtworkCommand.AddStroke(
            points = listOf(
                DrawingPoint(20f, 50f),
                DrawingPoint(180f, 50f),
            ),
            color = Color.MAGENTA,
            width = 15f,
            clippedRegionId = null,
        )
        checkpointRenderer.apply(
            checkpointBitmap,
            listOf(ArtworkCheckpointDelta(31, checkpointStroke)),
        )

        val bitmap = ArtworkPreviewRenderer.render(
            definition = definition,
            session = ArtworkSession(
                revision = 32,
                checkpoint = ArtworkCheckpointState(
                    revision = 31,
                    hasVisibleStroke = true,
                ),
                commands = listOf(
                    ArtworkCommand.EraseStroke(
                        points = listOf(
                            DrawingPoint(50f, 50f),
                            DrawingPoint(75f, 50f),
                        ),
                        width = 20f,
                        clippedRegionId = null,
                    ),
                ),
            ),
            checkpointBitmap = checkpointBitmap,
            widthPx = 800,
            heightPx = 400,
        )

        assertEquals(Color.MAGENTA, bitmap.getPixel(200, 200))
        assertEquals(Color.WHITE, bitmap.getPixel(300, 200))
        assertEquals(LINE_COLOR, bitmap.getPixel(400, 200))
        checkpointBitmap.recycle()
    }

    @Test
    fun drawingSurfaceRestoresFlattenedCheckpointLayer() {
        lateinit var rendered: Bitmap

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val definition = twoRegionDrawing()
            val checkpointRenderer = ArtworkCheckpointRenderer(definition)
            val checkpointBitmap = checkpointRenderer.createBitmap()
            checkpointRenderer.apply(
                checkpointBitmap,
                listOf(
                    ArtworkCheckpointDelta(
                        resultingRevision = 31,
                        command = ArtworkCommand.AddStroke(
                            points = listOf(
                                DrawingPoint(20f, 50f),
                                DrawingPoint(80f, 50f),
                            ),
                            color = Color.MAGENTA,
                            width = 15f,
                            clippedRegionId = "left",
                        ),
                    ),
                ),
            )
            val view = measuredView()
            view.restoreSession(
                session = ArtworkSession(
                    revision = 31,
                    checkpoint = ArtworkCheckpointState(
                        revision = 31,
                        strokeTouchedRegionIds = setOf("left"),
                        hasVisibleStroke = true,
                    ),
                ),
                restoredCheckpointBitmap = checkpointBitmap,
            )

            rendered = render(view)
            view.releaseCheckpointBitmap()
        }

        assertEquals(Color.MAGENTA, rendered.getPixel(200, 200))
        assertEquals(RIGHT_REGION_COLOR, rendered.getPixel(600, 200))
    }

    @Test
    fun radialGradientStrokeSurvivesCheckpointFlattening() {
        val definition = twoRegionDrawing()
        val renderer = ArtworkCheckpointRenderer(definition)
        val checkpoint = renderer.createBitmap()
        renderer.apply(
            checkpoint,
            listOf(
                ArtworkCheckpointDelta(
                    resultingRevision = 31,
                    command = ArtworkCommand.AddEffectStroke(
                        points = listOf(
                            DrawingPoint(20f, 50f),
                            DrawingPoint(80f, 50f),
                        ),
                        width = 30f,
                        clippedRegionId = "left",
                        style = ArtworkEffectStyle(
                            type = ArtworkEffectType.RADIAL_GRADIENT,
                            primaryColor = Color.BLUE,
                            secondaryColor = Color.WHITE,
                            seed = 13579,
                        ),
                    ),
                ),
            ),
        )
        val preview = ArtworkPreviewRenderer.render(
            definition = definition,
            session = ArtworkSession(
                revision = 31,
                checkpoint = ArtworkCheckpointState(
                    revision = 31,
                    strokeTouchedRegionIds = setOf("left"),
                    hasVisibleStroke = true,
                ),
            ),
            checkpointBitmap = checkpoint,
            widthPx = 800,
            heightPx = 400,
        )

        assertTrue(preview.getPixel(100, 200) != preview.getPixel(200, 200))
        checkpoint.recycle()
        preview.recycle()
    }

    @Test
    fun strictSparkleStrokeDoesNotStampAdjacentRegion() {
        lateinit var bitmap: Bitmap

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = measuredView().apply {
                selectedTool = DrawingTool.BRUSH
                selectedEffect = DrawingEffect.SPARKLE
                selectedColor = Color.MAGENTA
                selectedBrushWidth = 40f
                strictMode = true
            }
            sendTouch(view, MotionEvent.ACTION_DOWN, 200f, 200f)
            sendTouch(view, MotionEvent.ACTION_MOVE, 600f, 200f)
            sendTouch(view, MotionEvent.ACTION_UP, 600f, 200f)
            bitmap = render(view)
        }

        assertEquals(RIGHT_REGION_COLOR, bitmap.getPixel(500, 200))
    }

    @Test
    fun gradientAndSparkleFillsReplayDeterministically() {
        val definition = twoRegionDrawing()
        val gradient = ArtworkEffectStyle(
            type = ArtworkEffectType.LINEAR_GRADIENT,
            primaryColor = Color.RED,
            secondaryColor = Color.YELLOW,
            seed = 1,
        )
        val sparkle = ArtworkEffectStyle(
            type = ArtworkEffectType.SPARKLE,
            primaryColor = Color.BLUE,
            secondaryColor = Color.WHITE,
            seed = 8675309,
        )
        val gradientBitmap = ArtworkPreviewRenderer.render(
            definition = definition,
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionEffect("left", gradient),
                ),
            ),
            widthPx = 800,
            heightPx = 400,
        )
        val sparkleSession = ArtworkSession(
            commands = listOf(
                ArtworkCommand.SetRegionEffect("left", sparkle),
            ),
        )
        val firstSparkle = ArtworkPreviewRenderer.render(
            definition,
            sparkleSession,
            widthPx = 800,
            heightPx = 400,
        )
        val secondSparkle = ArtworkPreviewRenderer.render(
            definition,
            sparkleSession,
            widthPx = 800,
            heightPx = 400,
        )
        val solid = ArtworkPreviewRenderer.render(
            definition = definition,
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionColor("left", Color.BLUE),
                ),
            ),
            widthPx = 800,
            heightPx = 400,
        )

        assertTrue(gradientBitmap.getPixel(100, 100) != gradientBitmap.getPixel(300, 300))
        assertTrue(firstSparkle.sameAs(secondSparkle))
        assertFalse(firstSparkle.sameAs(solid))
    }

    @Test
    fun radialGradientFillReplaysDeterministicallyWithVisibleFalloff() {
        val definition = twoRegionDrawing()
        val radial = ArtworkEffectStyle(
            type = ArtworkEffectType.RADIAL_GRADIENT,
            primaryColor = Color.BLUE,
            secondaryColor = Color.WHITE,
            seed = 24680,
        )
        val session = ArtworkSession(
            commands = listOf(
                ArtworkCommand.SetRegionEffect("left", radial),
            ),
        )

        val first = ArtworkPreviewRenderer.render(
            definition,
            session,
            widthPx = 800,
            heightPx = 400,
        )
        val second = ArtworkPreviewRenderer.render(
            definition,
            session,
            widthPx = 800,
            heightPx = 400,
        )

        assertTrue(first.sameAs(second))
        assertTrue(first.getPixel(200, 200) != first.getPixel(40, 40))
    }

    @Test
    fun backgroundFillColorsPageWithoutCoveringForeground() {
        lateinit var rendered: Bitmap
        lateinit var session: ArtworkSession

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = DrawingSurfaceView(
                ApplicationProvider.getApplicationContext(),
            ).apply {
                setDrawing(backgroundDrawing())
                selectedTool = DrawingTool.FILL
                selectedColor = Color.MAGENTA
                strictMode = true
                measure(
                    ViewMeasureSpec.exactly(800),
                    ViewMeasureSpec.exactly(400),
                )
                layout(0, 0, 800, 400)
            }

            sendTouch(view, MotionEvent.ACTION_DOWN, 80f, 200f)
            sendTouch(view, MotionEvent.ACTION_UP, 80f, 200f)
            session = view.currentSession()
            rendered = render(view)
        }

        assertEquals(
            PAGE_BACKGROUND_REGION_ID,
            (session.commands.single() as ArtworkCommand.SetRegionColor).regionId,
        )
        assertEquals(Color.MAGENTA, rendered.getPixel(80, 200))
        assertEquals(RIGHT_REGION_COLOR, rendered.getPixel(400, 200))
    }

    @Test
    fun flattenedBackgroundStrokeRemainsBehindForeground() {
        val definition = backgroundDrawing()
        val renderer = ArtworkCheckpointRenderer(definition)
        val checkpoint = renderer.createBitmap()
        renderer.apply(
            checkpoint,
            listOf(
                ArtworkCheckpointDelta(
                    resultingRevision = 31,
                    command = ArtworkCommand.AddStroke(
                        points = listOf(
                            DrawingPoint(20f, 50f),
                            DrawingPoint(180f, 50f),
                        ),
                        color = Color.MAGENTA,
                        width = 20f,
                        clippedRegionId = PAGE_BACKGROUND_REGION_ID,
                    ),
                ),
            ),
        )
        val rendered = ArtworkPreviewRenderer.render(
            definition = definition,
            session = ArtworkSession(
                revision = 31,
                checkpoint = ArtworkCheckpointState(
                    revision = 31,
                    strokeTouchedRegionIds = setOf(PAGE_BACKGROUND_REGION_ID),
                    hasVisibleStroke = true,
                ),
            ),
            checkpointBitmap = checkpoint,
            widthPx = 800,
            heightPx = 400,
        )

        assertEquals(Color.MAGENTA, rendered.getPixel(80, 200))
        assertEquals(RIGHT_REGION_COLOR, rendered.getPixel(400, 200))
        checkpoint.recycle()
        rendered.recycle()
    }

    private fun measuredView(): DrawingSurfaceView =
        DrawingSurfaceView(
            ApplicationProvider.getApplicationContext(),
        ).apply {
            setDrawing(twoRegionDrawing())
            measure(
                ViewMeasureSpec.exactly(800),
                ViewMeasureSpec.exactly(400),
            )
            layout(0, 0, 800, 400)
        }

    private fun render(view: DrawingSurfaceView): Bitmap =
        Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888).also { bitmap ->
            view.draw(Canvas(bitmap))
        }

    private fun sendTouch(
        view: DrawingSurfaceView,
        action: Int,
        x: Float,
        y: Float,
    ) {
        MotionEvent.obtain(0L, 10L, action, x, y, 0).also { event ->
            view.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun twoRegionDrawing() = DrawingDefinition(
        id = "strict_test",
        title = "Strict clipping test",
        viewBox = DrawingViewBox(width = 200f, height = 100f),
        regions = listOf(
            DrawingRegion(
                id = "left",
                pathData = "M 0 0 L 100 0 L 100 100 L 0 100 Z",
                defaultColor = Color.WHITE,
            ),
            DrawingRegion(
                id = "right",
                pathData = "M 100 0 L 200 0 L 200 100 L 100 100 Z",
                defaultColor = RIGHT_REGION_COLOR,
            ),
        ),
        outlinePaths = emptyList(),
    )

    private fun backgroundDrawing() = DrawingDefinition(
        id = "background_test",
        title = "Background test",
        viewBox = DrawingViewBox(width = 200f, height = 100f),
        regions = listOf(
            DrawingRegion(
                id = "subject",
                pathData = "M 75 20 H 125 V 80 H 75 Z",
                defaultColor = RIGHT_REGION_COLOR,
            ),
        ),
        outlinePaths = emptyList(),
    ).withColorableBackground()

    private object ViewMeasureSpec {
        fun exactly(size: Int): Int =
            android.view.View.MeasureSpec.makeMeasureSpec(
                size,
                android.view.View.MeasureSpec.EXACTLY,
            )
    }

    private companion object {
        const val RIGHT_REGION_COLOR = 0xFF22CC55.toInt()
        const val LINE_COLOR = 0xFF2D2A32.toInt()
    }
}
