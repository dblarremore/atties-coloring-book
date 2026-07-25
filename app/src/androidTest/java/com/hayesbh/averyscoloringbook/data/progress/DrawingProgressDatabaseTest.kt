package com.hayesbh.averyscoloringbook.data.progress

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawingProgressDatabaseTest {
    @Test
    fun upsertPublishesLatestSummary() {
        val database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            DrawingProgressDatabase::class.java,
        ).allowMainThreadQueries().build()

        try {
            val original = entity(
                touchedRegions = 1,
                state = DrawingProgressState.IN_PROGRESS,
            )
            database.progressDao().upsert(original)
            database.progressDao().upsert(
                original.copy(
                    touchedRegionCount = 3,
                    state = DrawingProgressState.COMPLETE.name,
                ),
            )

            val stored = runBlocking {
                database.progressDao().observeAll().first().single()
            }
            assertEquals(3, stored.touchedRegionCount)
            assertEquals(DrawingProgressState.COMPLETE.name, stored.state)
        } finally {
            database.close()
        }
    }

    private fun entity(
        touchedRegions: Int,
        state: DrawingProgressState,
    ) = DrawingProgressEntity(
        drawingId = "happy_fish",
        contentVersion = 1,
        updatedAtEpochMs = 100,
        lastOpenedAtEpochMs = 100,
        touchedRegionCount = touchedRegions,
        totalProgressRegionCount = 3,
        actionCount = 1,
        checkpointRevision = 0,
        previewRelativePath = null,
        state = state.name,
        needsRepair = false,
    )
}

