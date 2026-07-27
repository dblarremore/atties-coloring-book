package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hayesbh.averyscoloringbook.engine.ArtworkHistory
import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingEffect
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingTool
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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

    @Test
    fun backupRoundTripRestoresProgressAndSettings() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceRoot = File(context.cacheDir, "backup-source-${System.nanoTime()}")
        val targetRoot = File(context.cacheDir, "backup-target-${System.nanoTime()}")
        val sourceDatabase = Room.inMemoryDatabaseBuilder(
            context,
            DrawingProgressDatabase::class.java,
        ).allowMainThreadQueries().build()
        val targetDatabase = Room.inMemoryDatabaseBuilder(
            context,
            DrawingProgressDatabase::class.java,
        ).allowMainThreadQueries().build()
        val sourceRepository = FileProgressRepository.createForTesting(
            sourceRoot,
            sourceDatabase,
        )
        val targetRepository = FileProgressRepository.createForTesting(
            targetRoot,
            targetDatabase,
        )
        try {
            val definition = definition()
            val command = ArtworkCommand.SetRegionColor(
                regionId = "body",
                color = 0xFFFF0000.toInt(),
            )
            val session = ArtworkHistory().commit(command)
            awaitSave(
                repository = sourceRepository,
                definition = definition,
                session = session,
                mutation = ArtworkMutation.Commit(command),
            )
            val settings = AppSettings(
                strictMode = false,
                soundEnabled = true,
                immersiveMode = true,
                defaultTool = DefaultDrawingTool.FILL,
                defaultEffect = DefaultDrawingEffect.SPARKLE,
            )
            val bytes = ByteArrayOutputStream()
            val exportResult = awaitBackupExport(
                repository = sourceRepository,
                definitions = mapOf(definition.id to definition),
                settings = settings,
                output = bytes,
            )

            assertEquals(1, exportResult.drawingCount)
            val importResult = awaitBackupImport(
                repository = targetRepository,
                definitions = mapOf(definition.id to definition),
                bytes = bytes.toByteArray(),
            )
            val restored = awaitLoad(targetRepository, definition)

            assertEquals(1, importResult.restoredDrawingCount)
            assertEquals(0, importResult.skippedDrawingCount)
            assertEquals(settings, importResult.settings)
            assertEquals(session, restored.session)
            restored.checkpointBitmap?.recycle()

            val repeatedImport = awaitBackupImport(
                repository = targetRepository,
                definitions = mapOf(definition.id to definition),
                bytes = bytes.toByteArray(),
            )
            assertEquals(0, repeatedImport.restoredDrawingCount)
            assertEquals(1, repeatedImport.skippedDrawingCount)
        } finally {
            sourceRepository.closeForTesting()
            targetRepository.closeForTesting()
            sourceDatabase.close()
            targetDatabase.close()
            sourceRoot.deleteRecursively()
            targetRoot.deleteRecursively()
        }
    }

    @Test
    fun pngExportRendersCurrentArtwork() {
        withRepository { _, _, repository ->
            val definition = definition()
            val red = 0xFFFF0000.toInt()
            val command = ArtworkCommand.SetRegionColor("body", red)
            val session = ArtworkHistory().commit(command)
            awaitSave(
                repository = repository,
                definition = definition,
                session = session,
                mutation = ArtworkMutation.Commit(command),
            )
            val output = ByteArrayOutputStream()
            val latch = CountDownLatch(1)
            var result: Result<ArtworkExportResult>? = null
            repository.exportPngAsync(
                definition = definition,
                openOutput = { output },
            ) {
                result = it
                latch.countDown()
            }
            assertTrue(
                "Timed out exporting PNG",
                latch.await(15, TimeUnit.SECONDS),
            )
            val exported = requireNotNull(result).getOrThrow()
            val bitmap = BitmapFactory.decodeByteArray(
                output.toByteArray(),
                0,
                output.size(),
            )
            try {
                assertEquals(2048, exported.widthPx)
                assertEquals(2048, exported.heightPx)
                assertEquals(red, bitmap.getPixel(1024, 1024))
            } finally {
                bitmap.recycle()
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

    private fun awaitBackupExport(
        repository: FileProgressRepository,
        definitions: Map<String, DrawingDefinition>,
        settings: AppSettings,
        output: ByteArrayOutputStream,
    ): BackupExportResult {
        val latch = CountDownLatch(1)
        var result: Result<BackupExportResult>? = null
        repository.exportBackupAsync(
            knownDrawingIds = definitions.keys,
            loadDefinition = { drawingId ->
                requireNotNull(definitions[drawingId])
            },
            settings = settings,
            appVersion = "test",
            openOutput = { output },
        ) {
            result = it
            latch.countDown()
        }
        assertTrue("Timed out exporting backup", latch.await(15, TimeUnit.SECONDS))
        return requireNotNull(result).getOrThrow()
    }

    private fun awaitBackupImport(
        repository: FileProgressRepository,
        definitions: Map<String, DrawingDefinition>,
        bytes: ByteArray,
    ): BackupImportResult {
        val latch = CountDownLatch(1)
        var result: Result<BackupImportResult>? = null
        repository.importBackupAsync(
            knownDrawingIds = definitions.keys,
            loadDefinition = { drawingId ->
                requireNotNull(definitions[drawingId])
            },
            openInput = { ByteArrayInputStream(bytes) },
        ) {
            result = it
            latch.countDown()
        }
        assertTrue("Timed out importing backup", latch.await(15, TimeUnit.SECONDS))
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
