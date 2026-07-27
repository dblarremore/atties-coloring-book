package com.hayesbh.averyscoloringbook.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
