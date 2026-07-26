package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import com.hayesbh.averyscoloringbook.engine.ArtworkPreviewRenderer
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class RecoveredArtworkSession(
    val session: ArtworkSession,
    val wasRepaired: Boolean,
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
                    if (sessionFile(definition.id).exists()) {
                        val recovered = loadBlocking(definition)
                        previewWriter.execute {
                            runCatching {
                                ensurePreview(definition, recovered.session)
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
        callback: (Result<Long>) -> Unit = {},
    ) {
        val drawingId = definition.id
        requireSafeDrawingId(drawingId)
        latestQueuedRevision.merge(drawingId, session.revision, ::maxOf)
        worker.execute {
            var wroteSession = false
            val result = runCatching {
                val latestRevision = latestQueuedRevision[drawingId] ?: session.revision
                if (session.revision >= latestRevision) {
                    writeSnapshot(definition, session)
                    writeSummary(
                        definition = definition,
                        session = session,
                        previewRelativePath = existingPreviewRelativePath(
                            definition.id,
                            session.revision,
                        ),
                    )
                    wroteSession = true
                }
                session.revision
            }
            mainHandler.post { callback(result) }
            if (result.isSuccess && wroteSession) {
                previewWriter.execute {
                    val previewRelativePath = runCatching {
                        writePreview(
                            definition = definition,
                            session = session,
                            expectedRevision = session.revision,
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
        }
    }

    private fun loadBlocking(
        definition: DrawingDefinition,
    ): RecoveredArtworkSession {
        val drawingId = definition.id
        val sessionFile = sessionFile(drawingId)
        if (!sessionFile.exists()) {
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = false,
            )
        }

        val decoded = try {
            ArtworkSessionCodec.decode(sessionFile.readBytes())
        } catch (_: Exception) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(definition, ArtworkSession.Empty)
            writeSummary(definition, ArtworkSession.Empty, needsRepair = true)
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = true,
            )
        }

        if (decoded.drawingId != drawingId) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(definition, ArtworkSession.Empty)
            writeSummary(definition, ArtworkSession.Empty, needsRepair = true)
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = true,
            )
        }

        if (decoded.needsRepair) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(definition, decoded.session)
        }
        writeSummary(
            definition = definition,
            session = decoded.session,
            needsRepair = decoded.needsRepair,
            previewRelativePath = existingPreviewRelativePath(
                drawingId,
                decoded.session.revision,
            ),
            updatedAtEpochMs = sessionFile.lastModified()
                .takeIf { it > 0 }
                ?: System.currentTimeMillis(),
        )
        latestQueuedRevision[drawingId] = decoded.session.revision
        return RecoveredArtworkSession(
            session = decoded.session,
            wasRepaired = decoded.needsRepair,
        )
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
    ) {
        if (existingPreviewRelativePath(definition.id, session.revision) != null) return
        val previewRelativePath = writePreview(
            definition = definition,
            session = session,
            expectedRevision = session.revision,
        ) ?: return
        writeSummary(
            definition = definition,
            session = session,
            previewRelativePath = previewRelativePath,
            updatedAtEpochMs = sessionFile(definition.id).lastModified()
                .takeIf { it > 0 }
                ?: System.currentTimeMillis(),
        )
    }

    private fun writePreview(
        definition: DrawingDefinition,
        session: ArtworkSession,
        expectedRevision: Long,
    ): String? {
        val target = previewFile(definition.id, expectedRevision)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create preview directory for ${definition.id}"
        }
        val temporary = File(drawingDirectory, "${target.name}.tmp")
        val bitmap = ArtworkPreviewRenderer.render(definition, session)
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
        val summary = calculateProgressSummary(
            definition = definition,
            session = session,
            updatedAtEpochMs = updatedAtEpochMs,
            needsRepair = needsRepair,
            previewRelativePath = previewRelativePath,
        )
        database.progressDao().upsert(summary.toEntity())
    }

    private fun preserveDamagedFile(sessionFile: File) {
        val diagnostic = File(
            sessionFile.parentFile,
            "$SESSION_FILE_NAME.damaged",
        )
        sessionFile.copyTo(diagnostic, overwrite = true)
    }

    private fun sessionFile(drawingId: String): File =
        File(File(progressRoot, drawingId), SESSION_FILE_NAME)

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
    }
}
