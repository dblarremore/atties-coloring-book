package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hayesbh.averyscoloringbook.engine.ArtworkHistory
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileProgressRepositoryTest {
    @Test
    fun truncatedJournalTailRecoversLastCompleteMutation() {
        withRepository { root, database, repository ->
            val definition = definition()
            val command = ArtworkCommand.SetRegionColor("body", 0xFFFF0000.toInt())
            val session = ArtworkHistory().commit(command)
            awaitSave(
                repository = repository,
                definition = definition,
                session = session,
                mutation = ArtworkMutation.Commit(command),
            )
            repository.closeForTesting()

            FileOutputStream(
                File(root, "${definition.id}/journal.acbj"),
                true,
            ).use { output ->
                output.write(byteArrayOf(0, 0, 0, 32, 1, 2, 3))
                output.fd.sync()
            }

            val recoveringRepository = FileProgressRepository.createForTesting(
                progressRoot = root,
                database = database,
            )
            try {
                val recovered = awaitLoad(recoveringRepository, definition)

                assertEquals(session, recovered.session)
                assertTrue(recovered.wasRepaired)
                assertTrue(
                    File(root, "${definition.id}/journal.acbj.damaged").isFile,
                )
            } finally {
                recoveringRepository.closeForTesting()
            }
        }
    }

    @Test
    fun hundredMutationsCompactIntoNewCheckpoint() {
        withRepository { root, database, repository ->
            val definition = definition()
            val history = ArtworkHistory()
            val saves = List(100) { index ->
                val command = ArtworkCommand.SetRegionColor(
                    regionId = "body",
                    color = 0xFF000000.toInt() or index,
                )
                history.commit(command) to ArtworkMutation.Commit(command)
            }
            val latch = CountDownLatch(saves.size)
            val failures = mutableListOf<Throwable>()
            for ((session, mutation) in saves) {
                repository.saveAsync(definition, session, mutation) { result ->
                    result.exceptionOrNull()?.let { failure ->
                        synchronized(failures) { failures += failure }
                    }
                    latch.countDown()
                }
            }
            assertTrue(
                "Timed out saving progress",
                latch.await(30, TimeUnit.SECONDS),
            )
            synchronized(failures) {
                if (failures.isNotEmpty()) {
                    throw AssertionError(
                        "Progress save failed",
                        failures.first(),
                    )
                }
            }

            val decodedCheckpoint = ArtworkSessionCodec.decode(
                File(root, "${definition.id}/session.acbs").readBytes(),
            )
            val decodedJournal = ArtworkJournalCodec.decode(
                File(root, "${definition.id}/journal.acbj").readBytes(),
            )
            val storedSummary = database.progressDao()
                .observeAll()
                .blockingFirst()
                .single()

            assertEquals(100L, decodedCheckpoint.session.revision)
            assertEquals(30, decodedCheckpoint.session.commands.size)
            assertEquals(100L, decodedCheckpoint.session.checkpoint.revision)
            assertEquals(100L, decodedJournal.baseRevision)
            assertTrue(decodedJournal.records.isEmpty())
            assertFalse(decodedJournal.needsRepair)
            assertEquals(100L, storedSummary.checkpointRevision)
            assertTrue(
                File(root, "${definition.id}/stroke-checkpoint-100.webp").isFile,
            )

            repository.closeForTesting()
            val reopeningRepository = FileProgressRepository.createForTesting(
                progressRoot = root,
                database = database,
            )
            try {
                val reopened = awaitLoad(reopeningRepository, definition)
                assertEquals(100L, reopened.session.revision)
                assertEquals(30, reopened.session.commands.size)
                assertEquals(100L, reopened.session.checkpoint.revision)
                assertTrue(reopened.checkpointBitmap != null)
                assertFalse(reopened.wasRepaired)
                reopened.checkpointBitmap?.recycle()
            } finally {
                reopeningRepository.closeForTesting()
            }
        }
    }

    private fun awaitSave(
        repository: FileProgressRepository,
        definition: DrawingDefinition,
        session: ArtworkSession,
        mutation: ArtworkMutation,
    ) {
        val latch = CountDownLatch(1)
        var result: Result<Long>? = null
        repository.saveAsync(definition, session, mutation) {
            result = it
            latch.countDown()
        }
        assertTrue("Timed out saving progress", latch.await(15, TimeUnit.SECONDS))
        assertEquals(session.revision, requireNotNull(result).getOrThrow())
    }

    private fun awaitLoad(
        repository: FileProgressRepository,
        definition: DrawingDefinition,
    ): RecoveredArtworkSession {
        val latch = CountDownLatch(1)
        var result: Result<RecoveredArtworkSession>? = null
        repository.loadAsync(definition) {
            result = it
            latch.countDown()
        }
        assertTrue("Timed out loading progress", latch.await(15, TimeUnit.SECONDS))
        return requireNotNull(result).getOrThrow()
    }

    private fun withRepository(
        block: (
            root: File,
            database: DrawingProgressDatabase,
            repository: FileProgressRepository,
        ) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = File(context.cacheDir, "progress-${System.nanoTime()}")
        val database = Room.inMemoryDatabaseBuilder(
            context,
            DrawingProgressDatabase::class.java,
        ).allowMainThreadQueries().build()
        val repository = FileProgressRepository.createForTesting(root, database)
        try {
            block(root, database, repository)
        } finally {
            repository.closeForTesting()
            database.close()
            root.deleteRecursively()
        }
    }

    private fun definition() = DrawingDefinition(
        id = "journal_test",
        title = "Journal test",
        contentVersion = 1,
        viewBox = DrawingViewBox(100f, 100f),
        regions = listOf(
            DrawingRegion(
                id = "body",
                pathData = "M 0 0 L 100 0 L 100 100 L 0 100 Z",
                defaultColor = 0xFFFFFFFF.toInt(),
            ),
        ),
        outlinePaths = emptyList(),
    )

    private fun <T> kotlinx.coroutines.flow.Flow<T>.blockingFirst(): T =
        kotlinx.coroutines.runBlocking { first() }
}
