package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import com.hayesbh.averyscoloringbook.engine.ArtworkCheckpointRenderer
import com.hayesbh.averyscoloringbook.engine.ArtworkHistory
import com.hayesbh.averyscoloringbook.engine.ArtworkPreviewRenderer
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointDelta
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class RecoveredArtworkSession(
    val session: ArtworkSession,
    val wasRepaired: Boolean,
    val checkpointBitmap: Bitmap? = null,
)

class FileProgressRepository private constructor(
    private val progressRoot: File,
    private val database: DrawingProgressDatabase,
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

    fun reconcileCatalogAsync(definitions: Collection<DrawingDefinition>) {
        worker.execute {
            for (definition in definitions) {
                runCatching {
                    requireSafeDrawingId(definition.id)
                    if (
                        sessionFile(definition.id).exists() ||
                        journalFile(definition.id).exists()
                    ) {
                        val recovered = loadBlocking(definition)
                        previewWriter.execute {
                            try {
                                runCatching {
                                    ensurePreview(
                                        definition,
                                        recovered.session,
                                        recovered.checkpointBitmap,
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
                previewWriter.execute {
                    val previewRelativePath = runCatching {
                        writePreview(
                            definition = definition,
                            session = session,
                            expectedRevision = session.revision,
                            checkpointBitmap = checkpointBitmap,
                        )
                    }.getOrNull()
                    if (previewRelativePath != null) {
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
    ) {
        if (existingPreviewRelativePath(definition.id, session.revision) != null) return
        val previewRelativePath = writePreview(
            definition = definition,
            session = session,
            expectedRevision = session.revision,
            checkpointBitmap = checkpointBitmap,
        ) ?: return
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
    ): String? {
        val queuedRevision = latestQueuedRevision[definition.id] ?: expectedRevision
        if (queuedRevision != expectedRevision) return null

        val target = previewFile(definition.id, expectedRevision)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create preview directory for ${definition.id}"
        }
        val temporary = File(drawingDirectory, "${target.name}.tmp")
        val bitmap = if (checkpointBitmap != null) {
            synchronized(checkpointBitmap) {
                val latestRevision =
                    latestQueuedRevision[definition.id] ?: expectedRevision
                if (latestRevision != expectedRevision) return null
                ArtworkPreviewRenderer.render(
                    definition = definition,
                    session = session,
                    checkpointBitmap = checkpointBitmap,
                )
            }
        } else {
            ArtworkPreviewRenderer.render(
                definition = definition,
                session = session,
            )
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
            if (latestRevision != expectedRevision) return null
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
        private val SAFE_DRAWING_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

        @Volatile
        private var instance: FileProgressRepository? = null

        fun from(context: Context): FileProgressRepository =
            instance ?: synchronized(this) {
                instance ?: FileProgressRepository(
                    progressRoot = File(context.applicationContext.filesDir, "progress"),
                    database = DrawingProgressDatabase.from(context.applicationContext),
                ).also { instance = it }
            }

        internal fun createForTesting(
            progressRoot: File,
            database: DrawingProgressDatabase,
        ): FileProgressRepository = FileProgressRepository(
            progressRoot = progressRoot,
            database = database,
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
