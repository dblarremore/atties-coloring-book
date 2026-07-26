package com.hayesbh.averyscoloringbook.data.progress

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hayesbh.averyscoloringbook.data.settings.AppSettings
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal data class BackupDrawingRecord(
    val drawingId: String,
    val contentVersion: Int,
    val updatedAtEpochMs: Long,
)

internal data class BackupFileRecord(
    val path: String,
    val size: Long,
    val sha256: String,
)

internal data class BackupManifest(
    val schemaVersion: Int,
    val appVersion: String,
    val createdAtEpochMs: Long,
    val drawings: List<BackupDrawingRecord>,
    val files: List<BackupFileRecord>,
)

internal data class BackupArchiveSource(
    val path: String,
    val file: File,
)

internal data class ExtractedBackup(
    val manifest: BackupManifest,
    val stagingDirectory: File,
)

internal object BackupArchive {
    const val FILE_EXTENSION = "acbbackup"
    const val MIME_TYPE = "application/zip"

    private const val SCHEMA_VERSION = 1
    private const val MANIFEST_PATH = "manifest.json"
    private const val DATABASE_PATH = "database.json"
    private const val SETTINGS_PATH = "settings.json"
    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val MAX_ARCHIVE_BYTES = 512L * 1024L * 1024L
    private const val MAX_TOTAL_EXPANDED_BYTES = 1024L * 1024L * 1024L
    private const val MAX_ENTRY_BYTES = 128L * 1024L * 1024L
    private const val MAX_ENTRY_COUNT = 1_024
    private const val MAX_DRAWING_COUNT = 500
    private const val MAX_COMPRESSION_RATIO = 200L
    private const val COMPRESSION_RATIO_MIN_SIZE = 1024L * 1024L
    private val SAFE_DRAWING_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    private val SAFE_CHECKPOINT_PATH = Regex(
        "drawings/([A-Za-z0-9][A-Za-z0-9._-]{0,127})/" +
            "stroke-checkpoint-([1-9][0-9]*)\\.webp",
    )
    private val SAFE_PROGRESS_PATH = Regex(
        "drawings/([A-Za-z0-9][A-Za-z0-9._-]{0,127})/" +
            "(session\\.acbs|journal\\.acbj)",
    )

    fun write(
        output: OutputStream,
        appVersion: String,
        createdAtEpochMs: Long,
        drawings: List<BackupDrawingRecord>,
        sources: List<BackupArchiveSource>,
    ): BackupManifest {
        require(appVersion.isNotBlank() && appVersion.length <= 100)
        require(createdAtEpochMs >= 0)
        validateDrawingRecords(drawings)
        require(sources.size in 2..MAX_ENTRY_COUNT - 1)

        val sourcePaths = HashSet<String>(sources.size)
        val fileRecords = sources.map { source ->
            require(sourcePaths.add(source.path)) {
                "Duplicate backup path ${source.path}"
            }
            require(isAllowedPayloadPath(source.path)) {
                "Unsupported backup path ${source.path}"
            }
            require(source.file.isFile) {
                "Backup source is missing: ${source.path}"
            }
            val size = source.file.length()
            require(size in 0..MAX_ENTRY_BYTES) {
                "Backup source is too large: ${source.path}"
            }
            BackupFileRecord(
                path = source.path,
                size = size,
                sha256 = sha256(source.file),
            )
        }.sortedBy(BackupFileRecord::path)

        require(DATABASE_PATH in sourcePaths) { "Backup database export is missing" }
        require(SETTINGS_PATH in sourcePaths) { "Backup settings export is missing" }
        validateDrawingFileCoverage(drawings, sourcePaths)

        val manifest = BackupManifest(
            schemaVersion = SCHEMA_VERSION,
            appVersion = appVersion,
            createdAtEpochMs = createdAtEpochMs,
            drawings = drawings.sortedBy(BackupDrawingRecord::drawingId),
            files = fileRecords,
        )
        val manifestBytes = BackupJsonCodec.encodeManifest(manifest)
        require(manifestBytes.size <= MAX_MANIFEST_BYTES)

        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            zip.putNextEntry(stableZipEntry(MANIFEST_PATH))
            zip.write(manifestBytes)
            zip.closeEntry()

            val sourcesByPath = sources.associateBy(BackupArchiveSource::path)
            for (record in fileRecords) {
                val source = checkNotNull(sourcesByPath[record.path])
                zip.putNextEntry(stableZipEntry(record.path))
                FileInputStream(source.file).use { input ->
                    input.copyTo(zip, DEFAULT_BUFFER_SIZE)
                }
                zip.closeEntry()
            }
        }
        return manifest
    }

    fun extractAndValidate(
        archiveFile: File,
        stagingDirectory: File,
    ): ExtractedBackup {
        require(archiveFile.isFile) { "Backup file is unavailable" }
        require(archiveFile.length() in 1..MAX_ARCHIVE_BYTES) {
            "Backup file is too large"
        }
        require(
            !stagingDirectory.exists() ||
                stagingDirectory.listFiles().isNullOrEmpty(),
        ) {
            "Backup staging directory is not empty"
        }
        check(stagingDirectory.isDirectory || stagingDirectory.mkdirs()) {
            "Cannot create backup staging directory"
        }

        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries().asSequence().toList()
            require(entries.size in 3..MAX_ENTRY_COUNT) {
                "Backup contains an invalid number of files"
            }

            val entriesByName = LinkedHashMap<String, ZipEntry>(entries.size)
            var expandedBytes = 0L
            for (entry in entries) {
                require(!entry.isDirectory) { "Backup directories are not supported" }
                require(isAllowedArchivePath(entry.name)) {
                    "Unsupported backup path ${entry.name}"
                }
                require(entriesByName.put(entry.name, entry) == null) {
                    "Duplicate backup path ${entry.name}"
                }
                require(entry.size in 0..MAX_ENTRY_BYTES) {
                    "Backup entry is too large: ${entry.name}"
                }
                expandedBytes = Math.addExact(expandedBytes, entry.size)
                require(expandedBytes <= MAX_TOTAL_EXPANDED_BYTES) {
                    "Backup expands beyond the size limit"
                }
                if (
                    entry.size >= COMPRESSION_RATIO_MIN_SIZE &&
                    entry.compressedSize > 0
                ) {
                    require(entry.size / entry.compressedSize <= MAX_COMPRESSION_RATIO) {
                        "Backup entry has an unsafe compression ratio"
                    }
                }
            }

            val manifestEntry = requireNotNull(entriesByName[MANIFEST_PATH]) {
                "Backup manifest is missing"
            }
            val manifestBytes = zip.getInputStream(manifestEntry).use { input ->
                readBounded(input, MAX_MANIFEST_BYTES)
            }
            val manifest = BackupJsonCodec.decodeManifest(manifestBytes)
            require(manifest.schemaVersion == SCHEMA_VERSION) {
                "Unsupported backup schema ${manifest.schemaVersion}"
            }
            require(manifest.appVersion.isNotBlank() && manifest.appVersion.length <= 100)
            require(manifest.createdAtEpochMs >= 0)
            validateDrawingRecords(manifest.drawings)

            val expectedPaths = manifest.files.mapTo(HashSet()) { record ->
                require(isAllowedPayloadPath(record.path)) {
                    "Unsupported manifest path ${record.path}"
                }
                require(record.size in 0..MAX_ENTRY_BYTES)
                require(SHA_256.matches(record.sha256)) {
                    "Invalid checksum for ${record.path}"
                }
                record.path
            }
            require(expectedPaths.size == manifest.files.size) {
                "Backup manifest contains duplicate paths"
            }
            require(DATABASE_PATH in expectedPaths) {
                "Backup database export is missing"
            }
            require(SETTINGS_PATH in expectedPaths) {
                "Backup settings export is missing"
            }
            validateDrawingFileCoverage(manifest.drawings, expectedPaths)
            require(entriesByName.keys == expectedPaths + MANIFEST_PATH) {
                "Backup files do not match the manifest"
            }

            val stagingRoot = stagingDirectory.canonicalFile
            for (record in manifest.files) {
                val entry = checkNotNull(entriesByName[record.path])
                require(entry.size == record.size) {
                    "Backup entry size does not match the manifest"
                }
                val target = File(stagingRoot, record.path).canonicalFile
                require(target.toPath().startsWith(stagingRoot.toPath())) {
                    "Backup path escapes staging"
                }
                val parent = requireNotNull(target.parentFile)
                check(parent.isDirectory || parent.mkdirs()) {
                    "Cannot create backup staging path"
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                BufferedInputStream(zip.getInputStream(entry)).use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            written = Math.addExact(written, count.toLong())
                            require(written <= record.size) {
                                "Backup entry exceeds its declared size"
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                require(written == record.size) {
                    "Backup entry ended before its declared size"
                }
                require(digest.digest().toHex() == record.sha256) {
                    "Backup checksum failed for ${record.path}"
                }
            }
            return ExtractedBackup(manifest, stagingDirectory)
        }
    }

    fun copyInputToFile(input: InputStream, target: File) {
        val parent = requireNotNull(target.parentFile)
        check(parent.isDirectory || parent.mkdirs()) {
            "Cannot create backup import directory"
        }
        var written = 0L
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                written = Math.addExact(written, count.toLong())
                require(written <= MAX_ARCHIVE_BYTES) {
                    "Backup file is too large"
                }
                output.write(buffer, 0, count)
            }
            output.fd.sync()
        }
        require(written > 0) { "Backup file is empty" }
    }

    fun drawingPath(drawingId: String, fileName: String): String {
        require(SAFE_DRAWING_ID.matches(drawingId))
        val path = "drawings/$drawingId/$fileName"
        require(isAllowedPayloadPath(path))
        return path
    }

    private fun validateDrawingRecords(drawings: List<BackupDrawingRecord>) {
        require(drawings.size <= MAX_DRAWING_COUNT)
        val drawingIds = HashSet<String>(drawings.size)
        for (drawing in drawings) {
            require(SAFE_DRAWING_ID.matches(drawing.drawingId))
            require(drawing.contentVersion > 0)
            require(drawing.updatedAtEpochMs >= 0)
            require(drawingIds.add(drawing.drawingId)) {
                "Duplicate drawing ${drawing.drawingId}"
            }
        }
    }

    private fun validateDrawingFileCoverage(
        drawings: List<BackupDrawingRecord>,
        paths: Set<String>,
    ) {
        val drawingIds = drawings.mapTo(HashSet(), BackupDrawingRecord::drawingId)
        val pathsByDrawing = paths
            .mapNotNull(::drawingIdFromPath)
            .groupingBy { it }
            .eachCount()
        require(pathsByDrawing.keys == drawingIds) {
            "Backup drawing records do not match drawing files"
        }
        for (drawingId in drawingIds) {
            require("drawings/$drawingId/session.acbs" in paths) {
                "Backup session is missing for $drawingId"
            }
            require("drawings/$drawingId/journal.acbj" in paths) {
                "Backup journal is missing for $drawingId"
            }
        }
    }

    private fun drawingIdFromPath(path: String): String? =
        SAFE_PROGRESS_PATH.matchEntire(path)?.groupValues?.get(1)
            ?: SAFE_CHECKPOINT_PATH.matchEntire(path)?.groupValues?.get(1)

    private fun isAllowedArchivePath(path: String): Boolean =
        path == MANIFEST_PATH || isAllowedPayloadPath(path)

    private fun isAllowedPayloadPath(path: String): Boolean {
        if (
            path.isBlank() ||
            path.startsWith("/") ||
            '\\' in path ||
            path.split('/').any { segment -> segment.isBlank() || segment == ".." }
        ) {
            return false
        }
        return path == DATABASE_PATH ||
            path == SETTINGS_PATH ||
            SAFE_PROGRESS_PATH.matches(path) ||
            SAFE_CHECKPOINT_PATH.matches(path)
    }

    private fun stableZipEntry(path: String): ZipEntry =
        ZipEntry(path).apply { time = 0L }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String =
        joinToString(separator = "") { byte ->
            "%02x".format(byte.toInt() and 0xFF)
        }

    private fun readBounded(input: InputStream, maximumBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maximumBytes, 32 * 1024))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total = Math.addExact(total, count)
            require(total <= maximumBytes) { "Backup manifest is too large" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private val SHA_256 = Regex("[0-9a-f]{64}")
}

internal object BackupJsonCodec {
    private const val FORMAT = "averys-coloring-book-backup"
    private const val MAX_JSON_STRING_LENGTH = 1_024
    private const val MAX_JSON_ARRAY_LENGTH = 2_000

    fun encodeManifest(manifest: BackupManifest): ByteArray {
        val root = JsonObject().apply {
            addProperty("format", FORMAT)
            addProperty("schemaVersion", manifest.schemaVersion)
            addProperty("appVersion", manifest.appVersion)
            addProperty("createdAtEpochMs", manifest.createdAtEpochMs)
            add(
                "drawings",
                JsonArray().apply {
                    manifest.drawings.forEach { drawing ->
                        add(
                            JsonObject().apply {
                                addProperty("drawingId", drawing.drawingId)
                                addProperty("contentVersion", drawing.contentVersion)
                                addProperty(
                                    "updatedAtEpochMs",
                                    drawing.updatedAtEpochMs,
                                )
                            },
                        )
                    }
                },
            )
            add(
                "files",
                JsonArray().apply {
                    manifest.files.forEach { file ->
                        add(
                            JsonObject().apply {
                                addProperty("path", file.path)
                                addProperty("size", file.size)
                                addProperty("sha256", file.sha256)
                            },
                        )
                    }
                },
            )
        }
        return root.toString().toByteArray(StandardCharsets.UTF_8)
    }

    fun decodeManifest(bytes: ByteArray): BackupManifest {
        val root = parseObject(bytes)
        require(root.requiredString("format") == FORMAT) {
            "Unsupported backup format"
        }
        val drawingsJson = root.requiredArray("drawings")
        val filesJson = root.requiredArray("files")
        require(drawingsJson.size() <= MAX_JSON_ARRAY_LENGTH)
        require(filesJson.size() <= MAX_JSON_ARRAY_LENGTH)

        return BackupManifest(
            schemaVersion = root.requiredInt("schemaVersion"),
            appVersion = root.requiredString("appVersion"),
            createdAtEpochMs = root.requiredLong("createdAtEpochMs"),
            drawings = drawingsJson.mapObjects { drawing ->
                BackupDrawingRecord(
                    drawingId = drawing.requiredString("drawingId"),
                    contentVersion = drawing.requiredInt("contentVersion"),
                    updatedAtEpochMs = drawing.requiredLong("updatedAtEpochMs"),
                )
            },
            files = filesJson.mapObjects { file ->
                BackupFileRecord(
                    path = file.requiredString("path"),
                    size = file.requiredLong("size"),
                    sha256 = file.requiredString("sha256"),
                )
            },
        )
    }

    fun encodeSettings(settings: AppSettings): ByteArray =
        JsonObject().apply {
            addProperty("strictMode", settings.strictMode)
            addProperty("soundEnabled", settings.soundEnabled)
            addProperty("immersiveMode", settings.immersiveMode)
            addProperty("defaultTool", settings.defaultTool.name)
            addProperty("defaultEffect", settings.defaultEffect.name)
        }.toString().toByteArray(StandardCharsets.UTF_8)

    fun decodeSettings(bytes: ByteArray): AppSettings {
        val root = parseObject(bytes)
        return AppSettings(
            strictMode = root.requiredBoolean("strictMode"),
            soundEnabled = root.requiredBoolean("soundEnabled"),
            immersiveMode = root.requiredBoolean("immersiveMode"),
            defaultTool = enumValueOf(root.requiredString("defaultTool")),
            defaultEffect = enumValueOf(root.requiredString("defaultEffect")),
        )
    }

    fun encodeDatabase(records: List<BackupDrawingRecord>): ByteArray =
        JsonObject().apply {
            addProperty("schemaVersion", 1)
            add(
                "drawings",
                JsonArray().apply {
                    records.forEach { record ->
                        add(
                            JsonObject().apply {
                                addProperty("drawingId", record.drawingId)
                                addProperty("contentVersion", record.contentVersion)
                                addProperty(
                                    "updatedAtEpochMs",
                                    record.updatedAtEpochMs,
                                )
                            },
                        )
                    }
                },
            )
        }.toString().toByteArray(StandardCharsets.UTF_8)

    fun decodeDatabase(bytes: ByteArray): List<BackupDrawingRecord> {
        val root = parseObject(bytes)
        require(root.requiredInt("schemaVersion") == 1) {
            "Unsupported database export schema"
        }
        val drawings = root.requiredArray("drawings")
        require(drawings.size() <= MAX_JSON_ARRAY_LENGTH)
        return drawings.mapObjects { drawing ->
            BackupDrawingRecord(
                drawingId = drawing.requiredString("drawingId"),
                contentVersion = drawing.requiredInt("contentVersion"),
                updatedAtEpochMs = drawing.requiredLong("updatedAtEpochMs"),
            )
        }
    }

    private fun parseObject(bytes: ByteArray): JsonObject {
        val json = bytes.toString(StandardCharsets.UTF_8)
        require(json.length <= 2 * 1024 * 1024) { "Backup JSON is too large" }
        val element = JsonParser.parseString(json)
        require(element.isJsonObject) { "Backup JSON root must be an object" }
        return element.asJsonObject
    }

    private fun JsonObject.requiredString(name: String): String {
        val element = requireNotNull(get(name)) { "Missing $name" }
        require(element.isJsonPrimitive && element.asJsonPrimitive.isString) {
            "$name must be a string"
        }
        return element.asString.also { value ->
            require(value.isNotBlank() && value.length <= MAX_JSON_STRING_LENGTH) {
                "$name has an invalid length"
            }
        }
    }

    private fun JsonObject.requiredBoolean(name: String): Boolean {
        val element = requireNotNull(get(name)) { "Missing $name" }
        require(element.isJsonPrimitive && element.asJsonPrimitive.isBoolean) {
            "$name must be a boolean"
        }
        return element.asBoolean
    }

    private fun JsonObject.requiredInt(name: String): Int {
        val value = requiredLong(name)
        require(value in Int.MIN_VALUE..Int.MAX_VALUE) { "$name is out of range" }
        return value.toInt()
    }

    private fun JsonObject.requiredLong(name: String): Long {
        val element = requireNotNull(get(name)) { "Missing $name" }
        require(element.isJsonPrimitive && element.asJsonPrimitive.isNumber) {
            "$name must be a number"
        }
        return element.asString.toLongOrNull()
            ?: throw IllegalArgumentException("$name must be an integer")
    }

    private fun JsonObject.requiredArray(name: String): JsonArray {
        val element = requireNotNull(get(name)) { "Missing $name" }
        require(element.isJsonArray) { "$name must be an array" }
        return element.asJsonArray
    }

    private fun <T> JsonArray.mapObjects(transform: (JsonObject) -> T): List<T> =
        map { element ->
            require(element.isJsonObject) { "Backup array item must be an object" }
            transform(element.asJsonObject)
        }
}
