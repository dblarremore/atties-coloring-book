package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.ArtworkEffectType
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingPoint
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import com.hayesbh.averyscoloringbook.model.PAGE_BACKGROUND_REGION_ID
import com.hayesbh.averyscoloringbook.model.withColorableBackground
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressSummaryTest {
    @Test
    fun `empty session is untouched`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession.Empty,
            updatedAtEpochMs = 100,
        )

        assertEquals(DrawingProgressState.UNTOUCHED, summary.state)
        assertEquals(0, summary.touchedRegionCount)
        assertEquals(0, summary.completionPercent)
    }

    @Test
    fun `fills and region-attributed strokes count distinct touched regions`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionColor("one", 0xFFFF0000.toInt()),
                    ArtworkCommand.AddStroke(
                        points = listOf(DrawingPoint(10f, 10f)),
                        color = 0xFF0000FF.toInt(),
                        width = 36f,
                        clippedRegionId = "two",
                    ),
                    ArtworkCommand.SetRegionColor("one", 0xFF00FF00.toInt()),
                ),
            ),
            updatedAtEpochMs = 200,
        )

        assertEquals(DrawingProgressState.IN_PROGRESS, summary.state)
        assertEquals(2, summary.touchedRegionCount)
        assertEquals(66, summary.completionPercent)
    }

    @Test
    fun `touching every region is complete`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionColor("one", 0xFFFF0000.toInt()),
                    ArtworkCommand.SetRegionColor("two", 0xFF00FF00.toInt()),
                    ArtworkCommand.SetRegionColor("three", 0xFF0000FF.toInt()),
                ),
            ),
            updatedAtEpochMs = 300,
        )

        assertEquals(DrawingProgressState.COMPLETE, summary.state)
        assertEquals(100, summary.completionPercent)
    }

    @Test
    fun `clear page resets current completion`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionColor("one", 0xFFFF0000.toInt()),
                    ArtworkCommand.ClearPage,
                ),
            ),
            updatedAtEpochMs = 400,
        )

        assertEquals(DrawingProgressState.UNTOUCHED, summary.state)
        assertEquals(0, summary.touchedRegionCount)
    }

    @Test
    fun `checkpoint state and current undo tail produce one completion result`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession(
                checkpoint = ArtworkCheckpointState(
                    revision = 31,
                    regionColors = mapOf("one" to 0xFFFF0000.toInt()),
                    strokeTouchedRegionIds = setOf("two"),
                    hasVisibleStroke = true,
                ),
                commands = listOf(
                    ArtworkCommand.SetRegionColor("three", 0xFF0000FF.toInt()),
                ),
            ),
            updatedAtEpochMs = 450,
        )

        assertEquals(DrawingProgressState.COMPLETE, summary.state)
        assertEquals(3, summary.touchedRegionCount)
        assertEquals(100, summary.completionPercent)
    }

    @Test
    fun `preview metadata survives Room entity mapping`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession.Empty,
            updatedAtEpochMs = 500,
            previewRelativePath = "progress_test/preview.webp",
            checkpointRevision = 42,
        )

        val restored = summary.toEntity().toSummary()

        assertEquals("progress_test/preview.webp", restored.previewRelativePath)
        assertEquals(42L, restored.checkpointRevision)
        assertEquals(summary, restored)
    }

    @Test
    fun `effect fill counts as touched even when base color matches default`() {
        val summary = calculateProgressSummary(
            definition = definition(),
            session = ArtworkSession(
                commands = listOf(
                    ArtworkCommand.SetRegionEffect(
                        regionId = "one",
                        style = ArtworkEffectStyle(
                            type = ArtworkEffectType.SPARKLE,
                            primaryColor = 0xFFFFFFFF.toInt(),
                            secondaryColor = 0xFFFFFF00.toInt(),
                            seed = 7,
                        ),
                    ),
                ),
            ),
            updatedAtEpochMs = 600,
        )

        assertEquals(DrawingProgressState.IN_PROGRESS, summary.state)
        assertEquals(1, summary.touchedRegionCount)
    }

    @Test
    fun `background participates in drawing completion`() {
        val definition = definition().withColorableBackground()
        val foregroundOnly = ArtworkSession(
            commands = listOf(
                ArtworkCommand.SetRegionColor("one", 0xFFFF0000.toInt()),
                ArtworkCommand.SetRegionColor("two", 0xFF00FF00.toInt()),
                ArtworkCommand.SetRegionColor("three", 0xFF0000FF.toInt()),
            ),
        )
        val foregroundSummary = calculateProgressSummary(
            definition = definition,
            session = foregroundOnly,
            updatedAtEpochMs = 700,
        )
        val completeSummary = calculateProgressSummary(
            definition = definition,
            session = foregroundOnly.copy(
                commands = foregroundOnly.commands +
                    ArtworkCommand.SetRegionColor(
                        PAGE_BACKGROUND_REGION_ID,
                        0xFFFFFF00.toInt(),
                    ),
            ),
            updatedAtEpochMs = 800,
        )

        assertEquals(DrawingProgressState.IN_PROGRESS, foregroundSummary.state)
        assertEquals(75, foregroundSummary.completionPercent)
        assertEquals(DrawingProgressState.COMPLETE, completeSummary.state)
        assertEquals(100, completeSummary.completionPercent)
    }

    private fun definition() = DrawingDefinition(
        id = "progress_test",
        title = "Progress test",
        viewBox = DrawingViewBox(100f, 100f),
        regions = listOf(
            region("one"),
            region("two"),
            region("three"),
        ),
        outlinePaths = emptyList(),
    )

    private fun region(id: String) = DrawingRegion(
        id = id,
        pathData = "M 0 0 L 10 0 L 10 10 L 0 10 Z",
        defaultColor = 0xFFFFFFFF.toInt(),
    )
}
