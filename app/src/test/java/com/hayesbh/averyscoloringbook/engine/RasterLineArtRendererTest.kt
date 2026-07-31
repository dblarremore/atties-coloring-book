package com.hayesbh.averyscoloringbook.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class RasterLineArtRendererTest {
    @Test
    fun keepsFullResolutionWhenSourceIsNearTargetSize() {
        assertEquals(
            1,
            calculateSampleSize(
                sourceWidth = 1346,
                sourceHeight = 1168,
                targetWidth = 800,
                targetHeight = 600,
            ),
        )
    }

    @Test
    fun choosesLargestPowerOfTwoThatStillCoversTarget() {
        assertEquals(
            4,
            calculateSampleSize(
                sourceWidth = 4096,
                sourceHeight = 3072,
                targetWidth = 800,
                targetHeight = 600,
            ),
        )
    }

    @Test
    fun respectsTheMoreConstrainedDimension() {
        assertEquals(
            2,
            calculateSampleSize(
                sourceWidth = 4096,
                sourceHeight = 1200,
                targetWidth = 512,
                targetHeight = 400,
            ),
        )
    }
}
