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

        val drawing = repository.loadDrawing("two_kids_holding_hands")

        assertNotNull(drawing.rasterLineArt)
        assertEquals(
            "line_art/two-kids-holding-hands-coloring-page.png",
            drawing.rasterLineArt?.assetPath,
        )
        assertEquals(PAGE_BACKGROUND_REGION_ID, drawing.regions.first().id)
        assertTrue(drawing.regions.size > 100)
    }

    @Test
    fun loadsExpandedCatalogAndRobotCategory() {
        val repository = AssetCatalogRepository(
            ApplicationProvider.getApplicationContext<android.content.Context>().assets,
        )

        val catalog = repository.load()
        val robots = catalog.entries.filter { it.category == "Robots" }
        val expansionIds = listOf(
            "smiling_crab",
            "seahorse_friend",
            "playful_puppy",
            "sleepy_owl",
            "cheerful_astronaut",
            "little_ufo",
            "flying_pterosaur",
            "spiky_stegosaurus",
            "garden_snail",
            "happy_sun",
            "city_bus",
            "rescue_helicopter",
            "family_picnic",
            "bedtime_story",
            "friendly_robot",
            "dancing_robot",
            "helper_robot",
            "rover_robot",
        )

        assertEquals(48, catalog.entries.size)
        assertEquals(8, catalog.entries.map { it.category }.toSet().size)
        assertEquals(4, robots.size)
        expansionIds.forEach { drawingId ->
            val definition = repository.loadDrawing(drawingId)
            assertEquals(PAGE_BACKGROUND_REGION_ID, definition.regions.first().id)
            assertTrue(definition.regions.size >= 7)
        }
    }
}
