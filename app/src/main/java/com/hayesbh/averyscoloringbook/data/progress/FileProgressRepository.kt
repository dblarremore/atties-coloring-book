package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import com.hayesbh.averyscoloringbook.engine.ArtworkCheckpointRenderer
import com.hayesbh.averyscoloringbook.engine.ArtworkHistory
import com.hayesbh.averyscoloringbook.engine.ArtworkPreviewRenderer
import com.hayesbh.averyscoloringbook.engine.decodeRasterLineArt
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointDelta
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class RecoveredArtworkSession(
    val session: ArtworkSession,
    val wasRepaired: Boolean,
    val checkpointBitmap: Bitmap? = null,
)

data class ArtworkExportResult(
    val drawingId: String,
    val widthPx: Int,
    val heightPx: Int,
)

data class BackupExportResult(
    val drawingCount: Int,
    val createdAtEpochMs: Long,
)

data class BackupImportResult(
    val restoredDrawingCount: Int,
    val skippedDrawingCount: Int,
    val settings: AppSettings,
)

class FileProgressRepository private constructor(
    private val progressRoot: File,
    private val database: DrawingProgressDatabase,
    private val assets: AssetManager?,
) {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "coloring-progress").apply { isDaemon = true }
    }
    private val previewReader = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "coloring-preview-reader").apply { isDaemon = true }
    }
    private val previewWriter = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "coloring-preview-writer").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val latestQueuedRevision = ConcurrentHashMap<String, Long>()
    private val latestUpdatedAtEpochMs = ConcurrentHashMap<String, Long>()
    private val checkpointRevisions = ConcurrentHashMap<String, Long>()
    private val previewGenerations = ConcurrentHashMap<String, Long>()
    private val durableRevisions = mutableMapOf<String, Long>()
    private val durableSessions = mutableMapOf<String, ArtworkSession>()
    private val journalRecordCounts = mutableMapOf<String, Int>()
    private val checkpointRenderers = mutableMapOf<String, ArtworkCheckpointRenderer>()
    private val durableCheckpointBitmaps =
        object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Bitmap>,
            ): Boolean = size > MAX_DURABLE_CHECKPOINT_BITMAPS
        }

    fun observeSummaries(): Flow<Map<String, DrawingProgressSummary>> =
        database.progressDao().observeAll().map { entities ->
            entities.associate { entity ->
                entity.drawingId to entity.toSummary()
            }
        }

    fun reconcileCatalogAsync(
        drawingIds: Collection<String>,
        loadDefinition: (String) -> DrawingDefinition,
    ) {
        worker.execute {
            for (drawingId in drawingIds) {
                runCatching {
                    requireSafeDrawingId(drawingId)
                    if (
                        sessionFile(drawingId).exists() ||
                        journalFile(drawingId).exists()
                    ) {
                        val definition = loadDefinition(drawingId)
                        require(definition.id == drawingId)
                        val recovered = loadBlocking(definition)
                        val previewGeneration =
                            currentPreviewGeneration(drawingId)
                        previewWriter.execute {
                            try {
                                runCatching {
                                    ensurePreview(
                                        definition,
                                        recovered.session,
                                        recovered.checkpointBitmap,
                                        previewGeneration,
                                    )
                                }
                            } finally {
                                recovered.checkpointBitmap?.recycle()
                            }
                        }
                    }
                }
            }
        }
    }

    fun loadPreviewAsync(
        relativePath: String,
        callback: (Result<Bitmap?>) -> Unit,
    ) {
        previewReader.execute {
            val result = runCatching {
                val file = resolveProgressFile(relativePath)
                if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
            }
            mainHandler.post { callback(result) }
        }
    }

    fun loadAsync(
        definition: DrawingDefinition,
        callback: (Result<RecoveredArtworkSession>) -> Unit,
    ) {
        requireSafeDrawingId(definition.id)
        worker.execute {
            val result = runCatching { loadBlocking(definition) }
            mainHandler.post { callback(result) }
        }
    }

    fun saveAsync(
        definition: DrawingDefinition,
        session: ArtworkSession,
        mutation: ArtworkMutation,
        callback: (Result<Long>) -> Unit = {},
    ) {
        val drawingId = definition.id
        requireSafeDrawingId(drawingId)
        latestQueuedRevision.merge(drawingId, session.revision, ::maxOf)
        worker.execute {
            val result = runCatching {
                persistMutation(
                    definition = definition,
                    session = session,
                    mutation = mutation,
                )
                writeSummary(
                    definition = definition,
                    session = session,
                    previewRelativePath = existingPreviewRelativePath(
                        definition.id,
                        session.revision,
                    ),
                )
                session.revision
            }
            if (result.isSuccess) {
                val checkpointBitmap = durableCheckpointBitmaps[drawingId]
                val previewGeneration = currentPreviewGeneration(drawingId)
                previewWriter.execute {
                    val previewRelativePath = runCatching {
                        writePreview(
                            definition = definition,
                            session = session,
                            expectedRevision = session.revision,
                            checkpointBitmap = checkpointBitmap,
                            expectedGeneration = previewGeneration,
                        )
                    }.getOrNull()
                    if (
                        previewRelativePath != null &&
                        currentPreviewGeneration(drawingId) == previewGeneration
                    ) {
                        runCatching {
                            writeSummary(
                                definition = definition,
                                session = session,
                                previewRelativePath = previewRelativePath,
                            )
                        }
                    }
                }
            }
            mainHandler.post { callback(result) }
        }
    }

    fun exportPngAsync(
        definition: DrawingDefinition,
        openOutput: () -> OutputStream,
        callback: (Result<ArtworkExportResult>) -> Unit,
    ) {
        requireSafeDrawingId(definition.id)
        worker.execute {
            val result = runCatching {
                val recovered = loadBlocking(definition)
                val dimensions = exportDimensions(definition)
                val rasterLineArt = loadRasterLineArt(
                    definition = definition,
                    targetWidth = dimensions.first,
                    targetHeight = dimensions.second,
                )
                val bitmap = try {
                    ArtworkPreviewRenderer.render(
                        definition = definition,
                        session = recovered.session,
                        checkpointBitmap = recovered.checkpointBitmap,
                        rasterLineArtBitmap = rasterLineArt,
                        widthPx = dimensions.first,
                        heightPx = dimensions.second,
                    )
                } finally {
                    recovered.checkpointBitmap
                        ?.takeUnless { it.isRecycled }
                        ?.recycle()
                    rasterLineArt
                        ?.takeUnless { it.isRecycled }
                        ?.recycle()
                }
                try {
                    openOutput().use { output ->
                        check(
                            bitmap.compress(
                                Bitmap.CompressFormat.PNG,
                                PNG_EXPORT_QUALITY,
                                output,
                            ),
                        ) {
                            "Cannot encode exported artwork"
                        }
                        output.flush()
                    }
                } finally {
                    bitmap.recycle()
                }
                ArtworkExportResult(
                    drawingId = definition.id,
                    widthPx = dimensions.first,
                    heightPx = dimensions.second,
                )
            }
            mainHandler.post { callback(result) }
        }
    }

    fun exportBackupAsync(
        knownDrawingIds: Set<String>,
        loadDefinition: (String) -> DrawingDefinition,
        settings: AppSettings,
        appVersion: String,
        openOutput: () -> OutputStream,
        callback: (Result<BackupExportResult>) -> Unit,
    ) {
        worker.execute {
            val result = runCatching {
                exportBackupBlocking(
                    knownDrawingIds = knownDrawingIds,
                    loadDefinition = loadDefinition,
                    settings = settings,
                    appVersion = appVersion,
                    openOutput = openOutput,
                )
            }
            mainHandler.post { callback(result) }
        }
    }

    fun importBackupAsync(
        knownDrawingIds: Set<String>,
        loadDefinition: (String) -> DrawingDefinition,
        openInput: () -> InputStream,
        callback: (Result<BackupImportResult>) -> Unit,
    ) {
        worker.execute {
            val result = runCatching {
                importBackupBlocking(
                    knownDrawingIds = knownDrawingIds,
                    loadDefinition = loadDefinition,
                    openInput = openInput,
                )
            }
            mainHandler.post { callback(result) }
        }
    }

    private fun exportBackupBlocking(
        knownDrawingIds: Set<String>,
        loadDefinition: (String) -> DrawingDefinition,
        settings: AppSettings,
        appVersion: String,
        openOutput: () -> OutputStream,
    ): BackupExportResult {
        check(progressRoot.isDirectory || progressRoot.mkdirs()) {
            "Cannot create progress directory"
        }

        for (drawingId in knownDrawingIds) {
            if (
                sessionFile(drawingId).exists() ||
                journalFile(drawingId).exists()
            ) {
                val definition = loadDefinition(drawingId)
                require(definition.id == drawingId)
                loadBlocking(definition).checkpointBitmap
                    ?.takeUnless { it.isRecycled }
                    ?.recycle()
            }
        }

        val temporaryRoot = File(
            progressRoot,
            ".backup-build-${UUID.randomUUID()}",
        )
        check(temporaryRoot.mkdirs()) { "Cannot create backup workspace" }
        try {
            val databaseEntries = database.progressDao()
                .getAllForBackup()
                .associateBy(DrawingProgressEntity::drawingId)
            val drawingRecords = mutableListOf<BackupDrawingRecord>()
            val sources = mutableListOf<BackupArchiveSource>()

            progressRoot.listFiles()
                .orEmpty()
                .filter { directory ->
                    directory.isDirectory &&
                        SAFE_DRAWING_ID.matches(directory.name)
                }
                .sortedBy(File::getName)
                .forEach { directory ->
                    val drawingId = directory.name
                    val sessionFile = File(directory, SESSION_FILE_NAME)
                    val journalFile = File(directory, JOURNAL_FILE_NAME)
                    if (!sessionFile.isFile && !journalFile.isFile) return@forEach
                    require(sessionFile.isFile && journalFile.isFile) {
                        "Progress is incomplete for $drawingId"
                    }

                    val decodedSession = ArtworkSessionCodec.decode(sessionFile.readBytes())
                    require(
                        decodedSession.drawingId == drawingId &&
                            !decodedSession.needsRepair,
                    ) {
                        "Progress session is invalid for $drawingId"
                    }
                    val decodedJournal = ArtworkJournalCodec.decode(journalFile.readBytes())
                    require(
                        decodedJournal.drawingId == drawingId &&
                            decodedJournal.contentVersion == decodedSession.contentVersion &&
                            !decodedJournal.needsRepair,
                    ) {
                        "Progress journal is invalid for $drawingId"
                    }

                    val updatedAtEpochMs = databaseEntries[drawingId]
                        ?.updatedAtEpochMs
                        ?: maxOf(sessionFile.lastModified(), journalFile.lastModified())
                    drawingRecords += BackupDrawingRecord(
                        drawingId = drawingId,
                        contentVersion = decodedSession.contentVersion,
                        updatedAtEpochMs = updatedAtEpochMs.coerceAtLeast(0),
                    )
                    sources += BackupArchiveSource(
                        path = BackupArchive.drawingPath(
                            drawingId,
                            SESSION_FILE_NAME,
                        ),
                        file = sessionFile,
                    )
                    sources += BackupArchiveSource(
                        path = BackupArchive.drawingPath(
                            drawingId,
                            JOURNAL_FILE_NAME,
                        ),
                        file = journalFile,
                    )

                    val checkpointRevision =
                        decodedSession.session.checkpoint.revision
                    if (checkpointRevision > 0) {
                        val checkpoint = checkpointFile(
                            drawingId,
                            checkpointRevision,
                        )
                        require(checkpoint.isFile) {
                            "Progress checkpoint is missing for $drawingId"
                        }
                        sources += BackupArchiveSource(
                            path = BackupArchive.drawingPath(
                                drawingId,
                                checkpoint.name,
                            ),
                            file = checkpoint,
                        )
                    }
                }

            val databaseExport = File(temporaryRoot, BACKUP_DATABASE_FILE_NAME)
            writeSyncedFile(
                databaseExport,
                BackupJsonCodec.encodeDatabase(drawingRecords),
            )
            sources += BackupArchiveSource(
                path = BACKUP_DATABASE_FILE_NAME,
                file = databaseExport,
            )
            val settingsExport = File(temporaryRoot, BACKUP_SETTINGS_FILE_NAME)
            writeSyncedFile(
                settingsExport,
                BackupJsonCodec.encodeSettings(settings),
            )
            sources += BackupArchiveSource(
                path = BACKUP_SETTINGS_FILE_NAME,
                file = settingsExport,
            )

            val createdAtEpochMs = System.currentTimeMillis()
            openOutput().use { output ->
                BackupArchive.write(
                    output = output,
                    appVersion = appVersion,
                    createdAtEpochMs = createdAtEpochMs,
                    drawings = drawingRecords,
                    sources = sources,
                )
            }
            return BackupExportResult(
                drawingCount = drawingRecords.size,
                createdAtEpochMs = createdAtEpochMs,
            )
        } finally {
            temporaryRoot.deleteRecursively()
        }
    }

    private fun importBackupBlocking(
        knownDrawingIds: Set<String>,
        loadDefinition: (String) -> DrawingDefinition,
        openInput: () -> InputStream,
    ): BackupImportResult {
        previewWriter.submit {}.get(
            PREVIEW_DRAIN_TIMEOUT_SECONDS,
            TimeUnit.SECONDS,
        )
        check(progressRoot.isDirectory || progressRoot.mkdirs()) {
            "Cannot create progress directory"
        }
        val importRoot = File(
            progressRoot,
            ".backup-import-${UUID.randomUUID()}",
        )
        check(importRoot.mkdirs()) { "Cannot create backup import workspace" }
        try {
            val archiveFile = File(importRoot, "source.${BackupArchive.FILE_EXTENSION}")
            openInput().use { input ->
                BackupArchive.copyInputToFile(input, archiveFile)
            }
            val extracted = BackupArchive.extractAndValidate(
                archiveFile = archiveFile,
                stagingDirectory = File(importRoot, "staging"),
            )
            val settings = BackupJsonCodec.decodeSettings(
                File(
                    extracted.stagingDirectory,
                    BACKUP_SETTINGS_FILE_NAME,
                ).readBytes(),
            )
            val databaseRecords = BackupJsonCodec.decodeDatabase(
                File(
                    extracted.stagingDirectory,
                    BACKUP_DATABASE_FILE_NAME,
                ).readBytes(),
            )
            require(
                databaseRecords.sortedBy(BackupDrawingRecord::drawingId) ==
                    extracted.manifest.drawings.sortedBy(
                        BackupDrawingRecord::drawingId,
                    ),
            ) {
                "Backup database export does not match the manifest"
            }

            val loadedDefinitions = mutableMapOf<String, DrawingDefinition>()
            fun definitionFor(drawingId: String): DrawingDefinition? {
                if (drawingId !in knownDrawingIds) return null
                return loadedDefinitions.getOrPut(drawingId) {
                    loadDefinition(drawingId).also { definition ->
                        require(definition.id == drawingId)
                    }
                }
            }

            for (record in extracted.manifest.drawings) {
                validateStagedDrawing(
                    record = record,
                    stagingDirectory = extracted.stagingDirectory,
                    definition = definitionFor(record.drawingId),
                )
            }

            var restoredCount = 0
            var skippedCount = 0
            for (record in extracted.manifest.drawings) {
                val targetDirectory = File(progressRoot, record.drawingId)
                val currentUpdatedAtEpochMs = database.progressDao()
                    .getByDrawingId(record.drawingId)
                    ?.updatedAtEpochMs
                    ?: targetDirectory.listFiles()
                        .orEmpty()
                        .maxOfOrNull(File::lastModified)
                        .orEmptyTimestamp()
                if (
                    targetDirectory.isDirectory &&
                    record.updatedAtEpochMs <= currentUpdatedAtEpochMs
                ) {
                    skippedCount += 1
                    continue
                }

                val stagedDirectory = File(
                    extracted.stagingDirectory,
                    "drawings/${record.drawingId}",
                )
                stagedDirectory.walkTopDown()
                    .filter(File::isFile)
                    .forEach { file ->
                        file.setLastModified(record.updatedAtEpochMs)
                    }
                installStagedDrawing(
                    drawingId = record.drawingId,
                    stagedDirectory = stagedDirectory,
                    definition = definitionFor(record.drawingId),
                )
                restoredCount += 1
            }
            return BackupImportResult(
                restoredDrawingCount = restoredCount,
                skippedDrawingCount = skippedCount,
                settings = settings,
            )
        } finally {
            importRoot.deleteRecursively()
        }
    }

    private fun validateStagedDrawing(
        record: BackupDrawingRecord,
        stagingDirectory: File,
        definition: DrawingDefinition?,
    ) {
        val drawingDirectory = File(
            stagingDirectory,
            "drawings/${record.drawingId}",
        )
        val sessionFile = File(drawingDirectory, SESSION_FILE_NAME)
        val journalFile = File(drawingDirectory, JOURNAL_FILE_NAME)
        val decodedSession = ArtworkSessionCodec.decode(sessionFile.readBytes())
        require(
            decodedSession.drawingId == record.drawingId &&
                decodedSession.contentVersion == record.contentVersion &&
                !decodedSession.needsRepair,
        ) {
            "Backup session is invalid for ${record.drawingId}"
        }
        val decodedJournal = ArtworkJournalCodec.decode(journalFile.readBytes())
        require(
            decodedJournal.drawingId == record.drawingId &&
                decodedJournal.contentVersion == record.contentVersion &&
                decodedJournal.baseRevision <= decodedSession.session.revision &&
                !decodedJournal.needsRepair,
        ) {
            "Backup journal is invalid for ${record.drawingId}"
        }
        val replay = ArtworkJournalCodec.replay(
            baseSession = decodedSession.session,
            records = decodedJournal.records,
        )
        require(
            !replay.needsRepair &&
                replay.appliedRecords.size == decodedJournal.records.size,
        ) {
            "Backup journal cannot be replayed for ${record.drawingId}"
        }

        val checkpointRevision = decodedSession.session.checkpoint.revision
        val expectedFileNames = mutableSetOf(
            SESSION_FILE_NAME,
            JOURNAL_FILE_NAME,
        )
        if (checkpointRevision > 0) {
            val checkpointFile = File(
                drawingDirectory,
                "$CHECKPOINT_FILE_PREFIX$checkpointRevision$CHECKPOINT_FILE_SUFFIX",
            )
            expectedFileNames += checkpointFile.name
            require(checkpointFile.isFile) {
                "Backup checkpoint is missing for ${record.drawingId}"
            }
            if (definition != null) {
                val bitmap = BitmapFactory.decodeFile(checkpointFile.absolutePath)
                require(bitmap != null) {
                    "Backup checkpoint cannot be decoded for ${record.drawingId}"
                }
                try {
                    require(checkpointRenderer(definition).isCompatible(bitmap)) {
                        "Backup checkpoint dimensions are incompatible"
                    }
                } finally {
                    bitmap.recycle()
                }
            } else {
                require(checkpointFile.length() > 0) {
                    "Backup checkpoint is empty for ${record.drawingId}"
                }
            }
        }
        require(
            drawingDirectory.listFiles()
                .orEmpty()
                .filter(File::isFile)
                .mapTo(mutableSetOf(), File::getName) == expectedFileNames,
        ) {
            "Backup contains unexpected files for ${record.drawingId}"
        }
    }

    private fun installStagedDrawing(
        drawingId: String,
        stagedDirectory: File,
        definition: DrawingDefinition?,
    ) {
        requireSafeDrawingId(drawingId)
        require(stagedDirectory.isDirectory)
        val targetDirectory = File(progressRoot, drawingId)
        val rollbackDirectory = File(
            progressRoot,
            ".backup-rollback-$drawingId-${UUID.randomUUID()}",
        )
        val hadExistingProgress = targetDirectory.exists()

        if (hadExistingProgress) {
            moveDirectory(targetDirectory, rollbackDirectory)
        }
        try {
            moveDirectory(stagedDirectory, targetDirectory)
            clearDurableState(drawingId)
            if (definition != null) {
                val recovered = loadBlocking(definition)
                try {
                    ensurePreview(
                        definition = definition,
                        session = recovered.session,
                        checkpointBitmap = recovered.checkpointBitmap,
                        expectedGeneration = currentPreviewGeneration(drawingId),
                    )
                } finally {
                    recovered.checkpointBitmap
                        ?.takeUnless { it.isRecycled }
                        ?.recycle()
                }
            }
            rollbackDirectory.deleteRecursively()
        } catch (exception: Exception) {
            targetDirectory.deleteRecursively()
            if (hadExistingProgress && rollbackDirectory.exists()) {
                moveDirectory(rollbackDirectory, targetDirectory)
            }
            clearDurableState(drawingId)
            if (definition != null && targetDirectory.isDirectory) {
                runCatching {
                    loadBlocking(definition).checkpointBitmap
                        ?.takeUnless { it.isRecycled }
                        ?.recycle()
                }
            }
            throw exception
        } finally {
            rollbackDirectory.deleteRecursively()
        }
    }

    private fun moveDirectory(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath())
        }
    }

    private fun clearDurableState(drawingId: String) {
        latestQueuedRevision.remove(drawingId)
        latestUpdatedAtEpochMs.remove(drawingId)
        checkpointRevisions.remove(drawingId)
        durableRevisions.remove(drawingId)
        durableSessions.remove(drawingId)
        journalRecordCounts.remove(drawingId)
        checkpointRenderers.remove(drawingId)
        previewGenerations.merge(drawingId, 1L, Long::plus)
        durableCheckpointBitmaps.remove(drawingId)
            ?.takeUnless { it.isRecycled }
            ?.recycle()
    }

    private fun writeSyncedFile(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
    }

    private fun exportDimensions(
        definition: DrawingDefinition,
    ): Pair<Int, Int> {
        val width = definition.viewBox.width
        val height = definition.viewBox.height
        require(width > 0f && height > 0f)
        return if (width >= height) {
            PNG_EXPORT_LONG_EDGE_PX to
                (PNG_EXPORT_LONG_EDGE_PX * height / width).roundToInt().coerceAtLeast(1)
        } else {
            (PNG_EXPORT_LONG_EDGE_PX * width / height).roundToInt().coerceAtLeast(1) to
                PNG_EXPORT_LONG_EDGE_PX
        }
    }

    private fun Long?.orEmptyTimestamp(): Long = this ?: 0L

    private fun loadBlocking(
        definition: DrawingDefinition,
    ): RecoveredArtworkSession {
        val drawingId = definition.id
        val sessionFile = sessionFile(drawingId)
        if (!sessionFile.exists()) {
            val orphanedJournal = journalFile(drawingId).exists()
            if (orphanedJournal) {
                preserveDamagedFile(journalFile(drawingId))
                writeJournal(definition, ArtworkSession.Empty.revision)
                writeSummary(
                    definition,
                    ArtworkSession.Empty,
                    needsRepair = true,
                )
            }
            durableRevisions[drawingId] = ArtworkSession.Empty.revision
            durableSessions[drawingId] = ArtworkSession.Empty
            durableCheckpointBitmaps.remove(drawingId)
            checkpointRevisions[drawingId] = ArtworkSession.Empty.revision
            journalRecordCounts[drawingId] = 0
            return RecoveredArtworkSession(
                ArtworkSession.Empty,
                wasRepaired = orphanedJournal,
            )
        }
        val storedUpdatedAtEpochMs = maxOf(
            sessionFile.lastModified(),
            journalFile(drawingId).lastModified(),
        ).takeIf { it > 0 } ?: System.currentTimeMillis()

        val decodedSession = try {
            ArtworkSessionCodec.decode(sessionFile.readBytes())
        } catch (_: Exception) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(definition, ArtworkSession.Empty)
            writeJournal(definition, ArtworkSession.Empty.revision)
            writeSummary(definition, ArtworkSession.Empty, needsRepair = true)
            durableRevisions[drawingId] = ArtworkSession.Empty.revision
            durableSessions[drawingId] = ArtworkSession.Empty
            durableCheckpointBitmaps.remove(drawingId)
            checkpointRevisions[drawingId] = ArtworkSession.Empty.revision
            journalRecordCounts[drawingId] = 0
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = true,
            )
        }

        if (decodedSession.drawingId != drawingId) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(definition, ArtworkSession.Empty)
            writeJournal(definition, ArtworkSession.Empty.revision)
            writeSummary(definition, ArtworkSession.Empty, needsRepair = true)
            durableRevisions[drawingId] = ArtworkSession.Empty.revision
            durableSessions[drawingId] = ArtworkSession.Empty
            durableCheckpointBitmaps.remove(drawingId)
            checkpointRevisions[drawingId] = ArtworkSession.Empty.revision
            journalRecordCounts[drawingId] = 0
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = true,
            )
        }

        if (decodedSession.needsRepair) {
            preserveDamagedFile(sessionFile)
        }
        if (
            decodedSession.needsRepair ||
            decodedSession.contentVersion != definition.contentVersion
        ) {
            writeSnapshot(definition, decodedSession.session)
        }

        val renderer = checkpointRenderer(definition)
        val checkpointLoad = loadCheckpointBitmap(
            definition = definition,
            revision = decodedSession.session.checkpoint.revision,
            renderer = renderer,
        )
        var checkpointBitmap = checkpointLoad.bitmap
        if (
            checkpointLoad.wasRepaired &&
            decodedSession.session.checkpoint.revision > 0
        ) {
            writeCheckpointBitmap(
                definition = definition,
                revision = decodedSession.session.checkpoint.revision,
                bitmap = checkNotNull(checkpointBitmap),
            )
        }
        val journalRecovery = recoverJournal(
            definition = definition,
            baseSession = decodedSession.session,
        )
        if (journalRecovery.checkpointDeltas.isNotEmpty()) {
            checkpointBitmap = checkpointBitmap
                ?: renderer.createBitmap()
            renderer.apply(checkpointBitmap, journalRecovery.checkpointDeltas)
        }

        val boundedTransition = ArtworkHistory()
            .apply { restore(journalRecovery.session) }
            .compactAppliedTail()
        if (boundedTransition.checkpointDeltas.isNotEmpty()) {
            checkpointBitmap = checkpointBitmap
                ?: renderer.createBitmap()
            renderer.apply(checkpointBitmap, boundedTransition.checkpointDeltas)
        }
        var recoveredSession = boundedTransition.session
        var recoveredRecordCount = journalRecovery.recordCount
        val representationChanged = recoveredSession != journalRecovery.session
        if (representationChanged) {
            if (recoveredSession.checkpoint.revision > 0) {
                writeCheckpointBitmap(
                    definition = definition,
                    revision = recoveredSession.checkpoint.revision,
                    bitmap = checkNotNull(checkpointBitmap),
                )
            }
            writeSnapshot(definition, recoveredSession)
            writeJournal(definition, recoveredSession.revision)
            recoveredRecordCount = 0
            deleteObsoleteCheckpoints(
                drawingDirectory = requireNotNull(sessionFile.parentFile),
                currentRevision = recoveredSession.checkpoint.revision,
            )
        }

        val wasRepaired =
            decodedSession.needsRepair ||
                journalRecovery.wasRepaired ||
                checkpointLoad.wasRepaired
        checkpointRevisions[drawingId] = if (representationChanged) {
            recoveredSession.checkpoint.revision
        } else {
            decodedSession.session.checkpoint.revision
        }
        writeSummary(
            definition = definition,
            session = recoveredSession,
            needsRepair = wasRepaired,
            previewRelativePath = existingPreviewRelativePath(
                drawingId,
                recoveredSession.revision,
            ),
            updatedAtEpochMs = storedUpdatedAtEpochMs,
        )
        latestQueuedRevision[drawingId] = recoveredSession.revision
        durableRevisions[drawingId] = recoveredSession.revision
        durableSessions[drawingId] = recoveredSession
        if (checkpointBitmap != null) {
            durableCheckpointBitmaps[drawingId] = checkpointBitmap
        } else {
            durableCheckpointBitmaps.remove(drawingId)
        }
        journalRecordCounts[drawingId] = recoveredRecordCount
        return RecoveredArtworkSession(
            session = recoveredSession,
            wasRepaired = wasRepaired,
            checkpointBitmap = checkpointBitmap?.let(::copyCheckpointBitmap),
        )
    }

    private fun persistMutation(
        definition: DrawingDefinition,
        session: ArtworkSession,
        mutation: ArtworkMutation,
    ) {
        val drawingId = definition.id
        val previousRevision = session.revision - 1
        require(previousRevision >= 0) { "Cannot persist a negative revision" }

        if (durableRevisions[drawingId] == null) {
            val recovered = loadBlocking(definition)
            check(recovered.session.revision == previousRevision) {
                "Saved revision ${recovered.session.revision} does not precede " +
                    "incoming revision ${session.revision}"
            }
        }

        check(durableRevisions[drawingId] == previousRevision) {
            "Out-of-order artwork mutation for $drawingId"
        }
        val previousSession = checkNotNull(durableSessions[drawingId]) {
            "Missing durable artwork session for $drawingId"
        }
        val transition = checkNotNull(
            ArtworkHistory()
                .apply { restore(previousSession) }
                .applyWithCheckpoint(mutation),
        ) {
            "Artwork mutation is not valid for revision $previousRevision"
        }
        check(transition.session == session) {
            "Artwork mutation does not produce revision ${session.revision}"
        }

        if (!sessionFile(drawingId).exists()) {
            check(previousRevision == 0L) {
                "Missing checkpoint for non-empty artwork"
            }
            writeSnapshot(definition, ArtworkSession.Empty)
            checkpointRevisions[drawingId] = ArtworkSession.Empty.revision
        }
        if (!journalFile(drawingId).exists()) {
            writeJournal(definition, previousRevision)
            journalRecordCounts[drawingId] = 0
        }

        val record = ArtworkJournalRecord(
            resultingRevision = session.revision,
            mutation = mutation,
        )
        appendJournalRecord(definition, record)
        if (transition.checkpointDeltas.isNotEmpty()) {
            val renderer = checkpointRenderer(definition)
            val bitmap = durableCheckpointBitmaps[drawingId]
                ?: renderer.createBitmap().also { created ->
                    durableCheckpointBitmaps[drawingId] = created
                }
            renderer.apply(bitmap, transition.checkpointDeltas)
        }
        durableRevisions[drawingId] = session.revision
        durableSessions[drawingId] = session
        val recordCount = (journalRecordCounts[drawingId] ?: 0) + 1
        journalRecordCounts[drawingId] = recordCount

        if (
            recordCount >= JOURNAL_COMPACTION_RECORD_COUNT ||
            journalFile(drawingId).length() >= JOURNAL_COMPACTION_BYTES
        ) {
            compactJournal(definition, session)
        }
    }

    private fun recoverJournal(
        definition: DrawingDefinition,
        baseSession: ArtworkSession,
    ): JournalRecovery {
        val journalFile = journalFile(definition.id)
        if (!journalFile.exists()) {
            writeJournal(definition, baseSession.revision)
            return JournalRecovery(baseSession, recordCount = 0, wasRepaired = false)
        }

        val decoded = try {
            ArtworkJournalCodec.decode(journalFile.readBytes())
        } catch (_: Exception) {
            preserveDamagedFile(journalFile)
            writeJournal(definition, baseSession.revision)
            return JournalRecovery(baseSession, recordCount = 0, wasRepaired = true)
        }

        if (
            decoded.drawingId != definition.id ||
            decoded.baseRevision > baseSession.revision
        ) {
            preserveDamagedFile(journalFile)
            writeJournal(definition, baseSession.revision)
            return JournalRecovery(baseSession, recordCount = 0, wasRepaired = true)
        }

        val replayed = ArtworkJournalCodec.replay(
            baseSession = baseSession,
            records = decoded.records,
        )
        val shouldRewrite =
            decoded.needsRepair ||
                replayed.needsRepair ||
                decoded.baseRevision != baseSession.revision ||
                decoded.contentVersion != definition.contentVersion ||
                replayed.appliedRecords.size != decoded.records.size
        if (shouldRewrite) {
            if (decoded.needsRepair || replayed.needsRepair) {
                preserveDamagedFile(journalFile)
            }
            writeJournal(
                definition = definition,
                baseRevision = baseSession.revision,
                records = replayed.appliedRecords,
            )
        }
        return JournalRecovery(
            session = replayed.session,
            recordCount = replayed.appliedRecords.size,
            checkpointDeltas = replayed.checkpointDeltas,
            wasRepaired = decoded.needsRepair || replayed.needsRepair,
        )
    }

    private fun checkpointRenderer(
        definition: DrawingDefinition,
    ): ArtworkCheckpointRenderer =
        checkpointRenderers.getOrPut(definition.id) {
            ArtworkCheckpointRenderer(definition)
        }

    private fun loadCheckpointBitmap(
        definition: DrawingDefinition,
        revision: Long,
        renderer: ArtworkCheckpointRenderer,
    ): CheckpointBitmapLoad {
        if (revision == 0L) {
            return CheckpointBitmapLoad(bitmap = null, wasRepaired = false)
        }
        val file = checkpointFile(definition.id, revision)
        val bitmap = if (file.isFile) {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inMutable = true
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        } else {
            null
        }
        if (bitmap != null && renderer.isCompatible(bitmap)) {
            return CheckpointBitmapLoad(bitmap, wasRepaired = false)
        }
        bitmap?.recycle()
        if (file.exists()) preserveDamagedFile(file)
        return CheckpointBitmapLoad(
            bitmap = renderer.createBitmap(),
            wasRepaired = true,
        )
    }

    private fun copyCheckpointBitmap(bitmap: Bitmap): Bitmap =
        synchronized(bitmap) {
            checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, true)) {
                "Cannot copy checkpoint bitmap"
            }
        }

    private fun writeCheckpointBitmap(
        definition: DrawingDefinition,
        revision: Long,
        bitmap: Bitmap,
    ) {
        require(revision > 0)
        val target = checkpointFile(definition.id, revision)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create checkpoint directory for ${definition.id}"
        }
        val temporary = File(drawingDirectory, "${target.name}.tmp")
        try {
            synchronized(bitmap) {
                FileOutputStream(temporary).use { output ->
                    check(
                        bitmap.compress(
                            Bitmap.CompressFormat.WEBP_LOSSLESS,
                            CHECKPOINT_QUALITY,
                            output,
                        ),
                    ) {
                        "Cannot encode checkpoint for ${definition.id}"
                    }
                    output.fd.sync()
                }
            }
            atomicReplace(temporary, target)
        } finally {
            temporary.delete()
        }
    }

    private fun appendJournalRecord(
        definition: DrawingDefinition,
        record: ArtworkJournalRecord,
    ) {
        val encoded = ArtworkJournalCodec.encodeRecord(record)
        FileOutputStream(journalFile(definition.id), true).use { output ->
            output.write(encoded)
            output.fd.sync()
        }
    }

    private fun compactJournal(
        definition: DrawingDefinition,
        session: ArtworkSession,
    ) {
        if (session.checkpoint.revision > 0) {
            val bitmap = checkNotNull(durableCheckpointBitmaps[definition.id]) {
                "Missing stroke bitmap for checkpoint ${session.checkpoint.revision}"
            }
            writeCheckpointBitmap(
                definition = definition,
                revision = session.checkpoint.revision,
                bitmap = bitmap,
            )
        }
        writeSnapshot(definition, session)
        checkpointRevisions[definition.id] = session.checkpoint.revision
        writeJournal(definition, session.revision)
        journalRecordCounts[definition.id] = 0
        deleteObsoleteCheckpoints(
            drawingDirectory = requireNotNull(sessionFile(definition.id).parentFile),
            currentRevision = session.checkpoint.revision,
        )
    }

    private fun writeJournal(
        definition: DrawingDefinition,
        baseRevision: Long,
        records: List<ArtworkJournalRecord> = emptyList(),
    ) {
        val target = journalFile(definition.id)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create progress directory for ${definition.id}"
        }
        val temporary = File(drawingDirectory, "$JOURNAL_FILE_NAME.tmp")
        val encoded = ArtworkJournalCodec.encode(
            drawingId = definition.id,
            contentVersion = definition.contentVersion,
            baseRevision = baseRevision,
            records = records,
        )
        FileOutputStream(temporary).use { output ->
            output.write(encoded)
            output.fd.sync()
        }
        try {
            atomicReplace(temporary, target)
        } finally {
            temporary.delete()
        }
    }

    private fun writeSnapshot(
        definition: DrawingDefinition,
        session: ArtworkSession,
    ) {
        val drawingId = definition.id
        val target = sessionFile(drawingId)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create progress directory for $drawingId"
        }
        val temporary = File(target.parentFile, "$SESSION_FILE_NAME.tmp")
        val encoded = ArtworkSessionCodec.encode(
            drawingId = drawingId,
            contentVersion = definition.contentVersion,
            session = session,
        )

        FileOutputStream(temporary).use { output ->
            output.write(encoded)
            output.fd.sync()
        }
        try {
            atomicReplace(temporary, target)
        } finally {
            temporary.delete()
        }
    }

    private fun ensurePreview(
        definition: DrawingDefinition,
        session: ArtworkSession,
        checkpointBitmap: Bitmap?,
        expectedGeneration: Long,
    ) {
        if (currentPreviewGeneration(definition.id) != expectedGeneration) return
        if (existingPreviewRelativePath(definition.id, session.revision) != null) return
        val previewRelativePath = writePreview(
            definition = definition,
            session = session,
            expectedRevision = session.revision,
            checkpointBitmap = checkpointBitmap,
            expectedGeneration = expectedGeneration,
        ) ?: return
        if (currentPreviewGeneration(definition.id) != expectedGeneration) return
        writeSummary(
            definition = definition,
            session = session,
            previewRelativePath = previewRelativePath,
            updatedAtEpochMs = latestUpdatedAtEpochMs[definition.id]
                ?: System.currentTimeMillis(),
        )
    }

    private fun writePreview(
        definition: DrawingDefinition,
        session: ArtworkSession,
        expectedRevision: Long,
        checkpointBitmap: Bitmap?,
        expectedGeneration: Long,
    ): String? {
        if (currentPreviewGeneration(definition.id) != expectedGeneration) return null
        val queuedRevision = latestQueuedRevision[definition.id] ?: expectedRevision
        if (queuedRevision != expectedRevision) return null

        val target = previewFile(definition.id, expectedRevision)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create preview directory for ${definition.id}"
        }
        val temporary = File(drawingDirectory, "${target.name}.tmp")
        val rasterLineArt = loadRasterLineArt(
            definition = definition,
            targetWidth = ArtworkPreviewRenderer.DEFAULT_WIDTH_PX,
            targetHeight = ArtworkPreviewRenderer.DEFAULT_HEIGHT_PX,
        )
        val bitmap = try {
            if (checkpointBitmap != null) {
                synchronized(checkpointBitmap) {
                    val latestRevision =
                        latestQueuedRevision[definition.id] ?: expectedRevision
                    if (
                        latestRevision != expectedRevision ||
                        currentPreviewGeneration(definition.id) != expectedGeneration
                    ) {
                        return null
                    }
                    ArtworkPreviewRenderer.render(
                        definition = definition,
                        session = session,
                        checkpointBitmap = checkpointBitmap,
                        rasterLineArtBitmap = rasterLineArt,
                    )
                }
            } else {
                ArtworkPreviewRenderer.render(
                    definition = definition,
                    session = session,
                    rasterLineArtBitmap = rasterLineArt,
                )
            }
        } finally {
            rasterLineArt
                ?.takeUnless { it.isRecycled }
                ?.recycle()
        }
        try {
            FileOutputStream(temporary).use { output ->
                check(
                    bitmap.compress(
                        Bitmap.CompressFormat.WEBP_LOSSLESS,
                        PREVIEW_QUALITY,
                        output,
                    ),
                ) {
                    "Cannot encode preview for ${definition.id}"
                }
                output.fd.sync()
            }

            val latestRevision = latestQueuedRevision[definition.id] ?: expectedRevision
            if (
                latestRevision != expectedRevision ||
                currentPreviewGeneration(definition.id) != expectedGeneration
            ) {
                return null
            }
            atomicReplace(temporary, target)
            deleteObsoletePreviews(
                drawingDirectory = drawingDirectory,
                currentPreview = target,
            )
            return previewRelativePath(definition.id, expectedRevision)
        } finally {
            bitmap.recycle()
            temporary.delete()
        }
    }

    private fun writeSummary(
        definition: DrawingDefinition,
        session: ArtworkSession,
        needsRepair: Boolean = false,
        previewRelativePath: String? = null,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        latestUpdatedAtEpochMs.merge(
            definition.id,
            updatedAtEpochMs,
            ::maxOf,
        )
        val summary = calculateProgressSummary(
            definition = definition,
            session = session,
            updatedAtEpochMs = updatedAtEpochMs,
            needsRepair = needsRepair,
            previewRelativePath = previewRelativePath,
            checkpointRevision = checkpointRevisions[definition.id] ?: 0,
        )
        database.progressDao().upsert(summary.toEntity())
    }

    private fun loadRasterLineArt(
        definition: DrawingDefinition,
        targetWidth: Int,
        targetHeight: Int,
    ): Bitmap? {
        val lineArt = definition.rasterLineArt ?: return null
        val renderScale = minOf(
            targetWidth / definition.viewBox.width,
            targetHeight / definition.viewBox.height,
        )
        return decodeRasterLineArt(
            assets = checkNotNull(assets) {
                "Asset manager is required for raster line art"
            },
            lineArt = lineArt,
            targetWidth = (definition.viewBox.width * renderScale)
                .roundToInt()
                .coerceAtLeast(1),
            targetHeight = (definition.viewBox.height * renderScale)
                .roundToInt()
                .coerceAtLeast(1),
        )
    }

    private fun preserveDamagedFile(file: File) {
        val diagnostic = File(
            file.parentFile,
            "${file.name}.damaged",
        )
        file.copyTo(diagnostic, overwrite = true)
    }

    private fun sessionFile(drawingId: String): File =
        File(File(progressRoot, drawingId), SESSION_FILE_NAME)

    private fun journalFile(drawingId: String): File =
        File(File(progressRoot, drawingId), JOURNAL_FILE_NAME)

    private fun checkpointFile(drawingId: String, revision: Long): File =
        File(
            File(progressRoot, drawingId),
            "$CHECKPOINT_FILE_PREFIX$revision$CHECKPOINT_FILE_SUFFIX",
        )

    private fun previewFile(drawingId: String, revision: Long): File =
        File(
            File(progressRoot, drawingId),
            "$PREVIEW_FILE_PREFIX$revision$PREVIEW_FILE_SUFFIX",
        )

    private fun previewRelativePath(drawingId: String, revision: Long): String =
        "$drawingId/$PREVIEW_FILE_PREFIX$revision$PREVIEW_FILE_SUFFIX"

    private fun existingPreviewRelativePath(
        drawingId: String,
        revision: Long,
    ): String? = previewRelativePath(drawingId, revision).takeIf {
        previewFile(drawingId, revision).isFile
    }

    private fun deleteObsoletePreviews(
        drawingDirectory: File,
        currentPreview: File,
    ) {
        drawingDirectory.listFiles()
            ?.filter { file ->
                file != currentPreview &&
                    file.name.startsWith(PREVIEW_FILE_PREFIX) &&
                    file.name.endsWith(PREVIEW_FILE_SUFFIX)
            }
            ?.forEach(File::delete)
    }

    private fun deleteObsoleteCheckpoints(
        drawingDirectory: File,
        currentRevision: Long,
    ) {
        val currentCheckpoint = if (currentRevision > 0) {
            File(
                drawingDirectory,
                "$CHECKPOINT_FILE_PREFIX$currentRevision$CHECKPOINT_FILE_SUFFIX",
            )
        } else {
            null
        }
        drawingDirectory.listFiles()
            ?.filter { file ->
                file != currentCheckpoint &&
                    file.name.startsWith(CHECKPOINT_FILE_PREFIX) &&
                    file.name.endsWith(CHECKPOINT_FILE_SUFFIX)
            }
            ?.forEach(File::delete)
    }

    private fun resolveProgressFile(relativePath: String): File {
        require(!File(relativePath).isAbsolute) { "Preview path must be relative" }
        val root = progressRoot.canonicalFile
        val resolved = File(root, relativePath).canonicalFile
        require(resolved.toPath().startsWith(root.toPath())) {
            "Preview path escapes progress storage"
        }
        return resolved
    }

    private fun currentPreviewGeneration(drawingId: String): Long =
        previewGenerations[drawingId] ?: 0L

    private fun atomicReplace(temporary: File, target: File) {
        try {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun requireSafeDrawingId(drawingId: String) {
        require(SAFE_DRAWING_ID.matches(drawingId)) {
            "Unsafe drawing id"
        }
    }

    companion object {
        private const val SESSION_FILE_NAME = "session.acbs"
        private const val JOURNAL_FILE_NAME = "journal.acbj"
        private const val JOURNAL_COMPACTION_RECORD_COUNT = 100
        private const val JOURNAL_COMPACTION_BYTES = 4L * 1024L * 1024L
        private const val CHECKPOINT_FILE_PREFIX = "stroke-checkpoint-"
        private const val CHECKPOINT_FILE_SUFFIX = ".webp"
        private const val CHECKPOINT_QUALITY = 100
        private const val MAX_DURABLE_CHECKPOINT_BITMAPS = 2
        private const val PREVIEW_FILE_PREFIX = "preview-"
        private const val PREVIEW_FILE_SUFFIX = ".webp"
        private const val PREVIEW_QUALITY = 100
        private const val PREVIEW_DRAIN_TIMEOUT_SECONDS = 30L
        private const val PNG_EXPORT_LONG_EDGE_PX = 2048
        private const val PNG_EXPORT_QUALITY = 100
        private const val BACKUP_DATABASE_FILE_NAME = "database.json"
        private const val BACKUP_SETTINGS_FILE_NAME = "settings.json"
        private val SAFE_DRAWING_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

        @Volatile
        private var instance: FileProgressRepository? = null

        fun from(context: Context): FileProgressRepository =
            instance ?: synchronized(this) {
                instance ?: FileProgressRepository(
                    progressRoot = File(context.applicationContext.filesDir, "progress"),
                    database = DrawingProgressDatabase.from(context.applicationContext),
                    assets = context.applicationContext.assets,
                ).also { instance = it }
            }

        internal fun createForTesting(
            progressRoot: File,
            database: DrawingProgressDatabase,
        ): FileProgressRepository = FileProgressRepository(
            progressRoot = progressRoot,
            database = database,
            assets = null,
        )
    }

    internal fun closeForTesting() {
        worker.shutdownNow()
        previewReader.shutdownNow()
        previewWriter.shutdownNow()
        worker.awaitTermination(5, TimeUnit.SECONDS)
        previewReader.awaitTermination(5, TimeUnit.SECONDS)
        previewWriter.awaitTermination(5, TimeUnit.SECONDS)
        durableCheckpointBitmaps.values.forEach { bitmap ->
            bitmap.takeUnless { it.isRecycled }?.recycle()
        }
        durableCheckpointBitmaps.clear()
    }

    private data class JournalRecovery(
        val session: ArtworkSession,
        val recordCount: Int,
        val checkpointDeltas: List<ArtworkCheckpointDelta> = emptyList(),
        val wasRepaired: Boolean,
    )

    private data class CheckpointBitmapLoad(
        val bitmap: Bitmap?,
        val wasRepaired: Boolean,
    )
}
