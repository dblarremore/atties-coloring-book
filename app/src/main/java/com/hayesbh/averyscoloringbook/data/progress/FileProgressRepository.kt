package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import android.os.Handler
import android.os.Looper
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
                        loadBlocking(definition)
                    }
                }
            }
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
            val result = runCatching {
                val latestRevision = latestQueuedRevision[drawingId] ?: session.revision
                if (session.revision >= latestRevision) {
                    writeSnapshot(definition, session)
                    writeSummary(definition, session)
                }
                session.revision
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

    private fun writeSummary(
        definition: DrawingDefinition,
        session: ArtworkSession,
        needsRepair: Boolean = false,
        updatedAtEpochMs: Long = System.currentTimeMillis(),
    ) {
        val summary = calculateProgressSummary(
            definition = definition,
            session = session,
            updatedAtEpochMs = updatedAtEpochMs,
            needsRepair = needsRepair,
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

    private fun requireSafeDrawingId(drawingId: String) {
        require(SAFE_DRAWING_ID.matches(drawingId)) {
            "Unsafe drawing id"
        }
    }

    companion object {
        private const val SESSION_FILE_NAME = "session.acbs"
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
