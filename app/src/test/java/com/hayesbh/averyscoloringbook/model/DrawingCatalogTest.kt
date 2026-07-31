package com.hayesbh.averyscoloringbook.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingCatalogTest {
    @Test
    fun indexes250LightweightEntriesById() {
        val entries = List(250) { index ->
            DrawingCatalogEntry(
                id = "capacity_$index",
                title = "Capacity ${index + 1}",
                category = "Category ${index % 12 + 1}",
                assetPath = "drawings/capacity_$index.json",
            )
        }

        val catalog = DrawingCatalog(entries)

        assertEquals(entries.last(), catalog.entry("capacity_249"))
        assertNull(catalog.entry("missing"))
    }

    @Test
    fun addsReservedBackgroundBeforeForegroundRegions() {
        val definition = DrawingDefinition(
            id = "background_test",
            title = "Background test",
            viewBox = DrawingViewBox(200f, 100f),
            regions = listOf(
                DrawingRegion(
                    id = "subject",
                    pathData = "M 50 20 H 150 V 80 H 50 Z",
                    defaultColor = 0xFFFFFFFF.toInt(),
                ),
            ),
            outlinePaths = emptyList(),
        ).withColorableBackground()

        assertEquals(PAGE_BACKGROUND_REGION_ID, definition.regions.first().id)
        assertTrue(definition.regions.first().isBackground)
        assertFalse(definition.regions.last().isBackground)
    }
}
