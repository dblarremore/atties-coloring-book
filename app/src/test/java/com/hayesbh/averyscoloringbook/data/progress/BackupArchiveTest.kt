package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingEffect
import com.hayesbh.averyscoloringbook.data.settings.DefaultDrawingTool
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupArchiveTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun archiveRoundTripValidatesAndExtractsEveryFile() {
        val sourceRoot = temporaryFolder.newFolder("source")
        val settings = AppSettings(
            strictMode = false,
            soundEnabled = true,
            immersiveMode = true,
            defaultTool = DefaultDrawingTool.FILL,
            defaultEffect = DefaultDrawingEffect.RADIAL_GRADIENT,
        )
        val drawing = BackupDrawingRecord(
            drawingId = "friendly_lion",
            contentVersion = 3,
            updatedAtEpochMs = 123_456L,
        )
        val files = linkedMapOf(
            "database.json" to BackupJsonCodec.encodeDatabase(listOf(drawing)),
            "settings.json" to BackupJsonCodec.encodeSettings(settings),
            "drawings/friendly_lion/session.acbs" to byteArrayOf(1, 2, 3),
            "drawings/friendly_lion/journal.acbj" to byteArrayOf(4, 5, 6),
        )
        val sources = files.map { (path, bytes) ->
            BackupArchiveSource(
                path = path,
                file = File(sourceRoot, path.replace('/', '_')).apply {
                    writeBytes(bytes)
                },
            )
        }
        val archive = temporaryFolder.newFile("round-trip.acbbackup")
        FileOutputStream(archive).use { output ->
            BackupArchive.write(
                output = output,
                appVersion = "0.1.0",
                createdAtEpochMs = 999L,
                drawings = listOf(drawing),
                sources = sources,
            )
        }

        val extracted = BackupArchive.extractAndValidate(
            archiveFile = archive,
            stagingDirectory = temporaryFolder.newFolder("extracted"),
        )

        assertEquals(listOf(drawing), extracted.manifest.drawings)
        assertEquals(
            settings,
            BackupJsonCodec.decodeSettings(
                File(extracted.stagingDirectory, "settings.json").readBytes(),
            ),
        )
        for ((path, bytes) in files) {
            assertArrayEquals(
                bytes,
                File(extracted.stagingDirectory, path).readBytes(),
            )
        }
    }

    @Test
    fun writerRejectsPathTraversal() {
        val source = temporaryFolder.newFile("source").apply {
            writeText("unsafe")
        }

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.write(
                output = ByteArrayOutputStream(),
                appVersion = "0.1.0",
                createdAtEpochMs = 1L,
                drawings = emptyList(),
                sources = listOf(
                    BackupArchiveSource("../database.json", source),
                    BackupArchiveSource("settings.json", source),
                ),
            )
        }
    }

    @Test
    fun extractorRejectsChecksumMismatch() {
        val database = "{}".toByteArray(StandardCharsets.UTF_8)
        val settings = "{}".toByteArray(StandardCharsets.UTF_8)
        val manifest = BackupManifest(
            schemaVersion = 1,
            appVersion = "0.1.0",
            createdAtEpochMs = 1L,
            drawings = emptyList(),
            files = listOf(
                BackupFileRecord(
                    path = "database.json",
                    size = database.size.toLong(),
                    sha256 = "0".repeat(64),
                ),
                BackupFileRecord(
                    path = "settings.json",
                    size = settings.size.toLong(),
                    sha256 = sha256(settings),
                ),
            ),
        )
        val archive = temporaryFolder.newFile("bad-checksum.acbbackup")
        ZipOutputStream(FileOutputStream(archive)).use { zip ->
            writeEntry(zip, "manifest.json", BackupJsonCodec.encodeManifest(manifest))
            writeEntry(zip, "database.json", database)
            writeEntry(zip, "settings.json", settings)
        }

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.extractAndValidate(
                archiveFile = archive,
                stagingDirectory = temporaryFolder.newFolder("bad-checksum"),
            )
        }
    }

    @Test
    fun extractorRejectsFilesNotListedInManifest() {
        val database = "{}".toByteArray(StandardCharsets.UTF_8)
        val settings = "{}".toByteArray(StandardCharsets.UTF_8)
        val manifest = BackupManifest(
            schemaVersion = 1,
            appVersion = "0.1.0",
            createdAtEpochMs = 1L,
            drawings = emptyList(),
            files = listOf(
                BackupFileRecord(
                    "database.json",
                    database.size.toLong(),
                    sha256(database),
                ),
                BackupFileRecord(
                    "settings.json",
                    settings.size.toLong(),
                    sha256(settings),
                ),
            ),
        )
        val archive = temporaryFolder.newFile("extra-file.acbbackup")
        ZipOutputStream(FileOutputStream(archive)).use { zip ->
            writeEntry(zip, "manifest.json", BackupJsonCodec.encodeManifest(manifest))
            writeEntry(zip, "database.json", database)
            writeEntry(zip, "settings.json", settings)
            writeEntry(zip, "drawings/unlisted/session.acbs", byteArrayOf(1))
        }

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.extractAndValidate(
                archiveFile = archive,
                stagingDirectory = temporaryFolder.newFolder("extra-file"),
            )
        }
    }

    @Test
    fun extractorRejectsTraversalBeforeWritingPayload() {
        val archive = temporaryFolder.newFile("traversal.acbbackup")
        ZipOutputStream(FileOutputStream(archive)).use { zip ->
            writeEntry(zip, "manifest.json", "{}".toByteArray())
            writeEntry(zip, "database.json", "{}".toByteArray())
            writeEntry(zip, "../settings.json", "{}".toByteArray())
        }
        val staging = temporaryFolder.newFolder("traversal")

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.extractAndValidate(
                archiveFile = archive,
                stagingDirectory = staging,
            )
        }
        assertEquals(0, staging.listFiles().orEmpty().size)
    }

    @Test
    fun extractorRejectsUnknownBackupSchema() {
        val database = "{}".toByteArray()
        val settings = "{}".toByteArray()
        val manifest = BackupManifest(
            schemaVersion = 2,
            appVersion = "future",
            createdAtEpochMs = 1L,
            drawings = emptyList(),
            files = listOf(
                BackupFileRecord(
                    "database.json",
                    database.size.toLong(),
                    sha256(database),
                ),
                BackupFileRecord(
                    "settings.json",
                    settings.size.toLong(),
                    sha256(settings),
                ),
            ),
        )
        val archive = temporaryFolder.newFile("future-schema.acbbackup")
        ZipOutputStream(FileOutputStream(archive)).use { zip ->
            writeEntry(zip, "manifest.json", BackupJsonCodec.encodeManifest(manifest))
            writeEntry(zip, "database.json", database)
            writeEntry(zip, "settings.json", settings)
        }

        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.extractAndValidate(
                archiveFile = archive,
                stagingDirectory = temporaryFolder.newFolder("future-schema"),
            )
        }
    }

    private fun writeEntry(
        zip: ZipOutputStream,
        path: String,
        bytes: ByteArray,
    ) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { byte ->
                "%02x".format(byte.toInt() and 0xFF)
            }
}
