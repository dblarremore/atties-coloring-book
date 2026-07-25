package com.hayesbh.averyscoloringbook.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ViewportMathTest {
    @Test
    fun `wide view centers content horizontally`() {
        val placement = calculateViewportPlacement(
            viewWidth = 1000f,
            viewHeight = 500f,
            contentWidth = 400f,
            contentHeight = 400f,
        )

        assertEquals(1.25f, placement.scale, 0.001f)
        assertEquals(250f, placement.left, 0.001f)
        assertEquals(0f, placement.top, 0.001f)
        assertEquals(500f, placement.width, 0.001f)
        assertEquals(500f, placement.height, 0.001f)
    }

    @Test
    fun `tall view centers content vertically`() {
        val placement = calculateViewportPlacement(
            viewWidth = 600f,
            viewHeight = 900f,
            contentWidth = 600f,
            contentHeight = 300f,
        )

        assertEquals(1f, placement.scale, 0.001f)
        assertEquals(0f, placement.left, 0.001f)
        assertEquals(300f, placement.top, 0.001f)
    }

    @Test
    fun `invalid content dimensions fail fast`() {
        assertThrows(IllegalArgumentException::class.java) {
            calculateViewportPlacement(
                viewWidth = 600f,
                viewHeight = 900f,
                contentWidth = 0f,
                contentHeight = 300f,
            )
        }
    }
}

