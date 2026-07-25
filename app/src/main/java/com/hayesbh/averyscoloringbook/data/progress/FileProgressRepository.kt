package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class RecoveredArtworkSession(
    val session: ArtworkSession,
    val wasRepaired: Boolean,
)

class FileProgressRepository private constructor(
    private val progressRoot: File,
) {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "coloring-progress").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val latestQueuedRevision = ConcurrentHashMap<String, Long>()

    fun loadAsync(
        drawingId: String,
        contentVersion: Int,
        callback: (Result<RecoveredArtworkSession>) -> Unit,
    ) {
        requireSafeDrawingId(drawingId)
        worker.execute {
            val result = runCatching { loadBlocking(drawingId, contentVersion) }
            mainHandler.post { callback(result) }
        }
    }

    fun saveAsync(
        drawingId: String,
        contentVersion: Int,
        session: ArtworkSession,
        callback: (Result<Long>) -> Unit = {},
    ) {
        requireSafeDrawingId(drawingId)
        latestQueuedRevision.merge(drawingId, session.revision, ::maxOf)
        worker.execute {
            val result = runCatching {
                val latestRevision = latestQueuedRevision[drawingId] ?: session.revision
                if (session.revision >= latestRevision) {
                    writeSnapshot(drawingId, contentVersion, session)
                }
                session.revision
            }
            mainHandler.post { callback(result) }
        }
    }

    private fun loadBlocking(
        drawingId: String,
        contentVersion: Int,
    ): RecoveredArtworkSession {
        val sessionFile = sessionFile(drawingId)
        if (!sessionFile.exists()) {
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = false,
            )
        }

        val decoded = try {
            ArtworkSessionCodec.decode(sessionFile.readBytes())
        } catch (exception: Exception) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(drawingId, contentVersion, ArtworkSession.Empty)
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = true,
            )
        }

        if (decoded.drawingId != drawingId) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(drawingId, contentVersion, ArtworkSession.Empty)
            return RecoveredArtworkSession(
                session = ArtworkSession.Empty,
                wasRepaired = true,
            )
        }

        if (decoded.needsRepair) {
            preserveDamagedFile(sessionFile)
            writeSnapshot(drawingId, contentVersion, decoded.session)
        }
        latestQueuedRevision[drawingId] = decoded.session.revision
        return RecoveredArtworkSession(
            session = decoded.session,
            wasRepaired = decoded.needsRepair,
        )
    }

    private fun writeSnapshot(
        drawingId: String,
        contentVersion: Int,
        session: ArtworkSession,
    ) {
        val target = sessionFile(drawingId)
        val drawingDirectory = requireNotNull(target.parentFile)
        check(drawingDirectory.isDirectory || drawingDirectory.mkdirs()) {
            "Cannot create progress directory for $drawingId"
        }
        val temporary = File(target.parentFile, "$SESSION_FILE_NAME.tmp")
        val encoded = ArtworkSessionCodec.encode(
            drawingId = drawingId,
            contentVersion = contentVersion,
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
                ).also { instance = it }
            }
    }
}
