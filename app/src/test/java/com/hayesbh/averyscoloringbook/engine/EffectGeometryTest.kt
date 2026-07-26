package com.hayesbh.averyscoloringbook.engine

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectGeometryTest {
    @Test
    fun radialGeometryIsStableAndCoversEveryCorner() {
        val first = calculateRadialGradientGeometry(
            left = 0f,
            top = 0f,
            right = 200f,
            bottom = 100f,
            seed = 123456789L,
        )
        val replayed = calculateRadialGradientGeometry(
            left = 0f,
            top = 0f,
            right = 200f,
            bottom = 100f,
            seed = 123456789L,
        )

        assertEquals(first, replayed)
        assertTrue(first.centerX in 78f..122f)
        assertTrue(first.centerY in 39f..61f)
        listOf(
            0f to 0f,
            200f to 0f,
            0f to 100f,
            200f to 100f,
        ).forEach { (x, y) ->
            assertTrue(
                hypot(x - first.centerX, y - first.centerY) <=
                    first.radius + 0.001f,
            )
        }
    }

    @Test
    fun differentSeedsProduceDifferentHighlightCenters() {
        val first = calculateRadialGradientGeometry(
            left = 10f,
            top = 20f,
            right = 90f,
            bottom = 120f,
            seed = 1L,
        )
        val second = calculateRadialGradientGeometry(
            left = 10f,
            top = 20f,
            right = 90f,
            bottom = 120f,
            seed = 2L,
        )

        assertNotEquals(
            first.centerX to first.centerY,
            second.centerX to second.centerY,
        )
    }
}
