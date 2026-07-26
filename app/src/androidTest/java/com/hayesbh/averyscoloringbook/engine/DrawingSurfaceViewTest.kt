package com.hayesbh.averyscoloringbook.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import org.junit.Assert.assertEquals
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
