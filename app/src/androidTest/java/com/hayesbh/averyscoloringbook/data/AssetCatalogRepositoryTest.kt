package com.hayesbh.averyscoloringbook.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hayesbh.averyscoloringbook.model.PAGE_BACKGROUND_REGION_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssetCatalogRepositoryTest {
    @Test
    fun loadsPackagedRasterFamilyTemplates() {
        val repository = AssetCatalogRepository(
            ApplicationProvider.getApplicationContext<android.content.Context>().assets,
        )

        val catalog = repository.load()
        val drawing = repository.loadDrawing("two_kids_holding_hands")

        assertEquals(30, catalog.entries.size)
        assertNotNull(drawing.rasterLineArt)
        assertEquals(
            "line_art/two-kids-holding-hands-coloring-page.png",
            drawing.rasterLineArt?.assetPath,
        )
        assertEquals(PAGE_BACKGROUND_REGION_ID, drawing.regions.first().id)
        assertTrue(drawing.regions.size > 100)
    }
}
