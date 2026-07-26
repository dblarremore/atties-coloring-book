package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.engine.ArtworkHistory
import com.hayesbh.averyscoloringbook.model.ARTWORK_MUTATION_SCHEMA_VERSION
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointDelta
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.zip.CRC32

data class ArtworkJournalRecord(
    val resultingRevision: Long,
    val mutation: ArtworkMutation,
)

data class DecodedArtworkJournal(
    val drawingId: String,
    val contentVersion: Int,
    val baseRevision: Long,
    val records: List<ArtworkJournalRecord>,
    val needsRepair: Boolean,
)

data class ReplayedArtworkJournal(
    val session: ArtworkSession,
    val appliedRecords: List<ArtworkJournalRecord>,
    val checkpointDeltas: List<ArtworkCheckpointDelta>,
    val needsRepair: Boolean,
)

object ArtworkJournalCodec {
    private val MAGIC = byteArrayOf(
        'A'.code.toByte(),
        'C'.code.toByte(),
        'B'.code.toByte(),
        'J'.code.toByte(),
    )

    private const val JOURNAL_SCHEMA_VERSION = 1
    private const val TYPE_COMMIT = 1
    private const val TYPE_UNDO = 2
    private const val TYPE_REDO = 3
    private const val MAX_RECORDS = 100_000
    private const val MAX_RECORD_BYTES = 4 * 1024 * 1024

    fun encodeHeader(
        drawingId: String,
        contentVersion: Int,
        baseRevision: Long,
    ): ByteArray {
        require(drawingId.isNotBlank())
        require(contentVersion > 0)
        require(baseRevision >= 0)
        return ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.write(MAGIC)
                output.writeInt(JOURNAL_SCHEMA_VERSION)
                output.writeUTF(drawingId)
                output.writeInt(contentVersion)
                output.writeLong(baseRevision)
            }
            bytes.toByteArray()
        }
    }

    fun encodeRecord(record: ArtworkJournalRecord): ByteArray {
        val payload = encodeRecordPayload(record)
        require(payload.size <= MAX_RECORD_BYTES)
        val checksum = CRC32().apply { update(payload) }.value.toInt()
        return ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.writeInt(payload.size)
                output.write(payload)
                output.writeInt(checksum)
            }
            bytes.toByteArray()
        }
    }

    fun encode(
        drawingId: String,
        contentVersion: Int,
        baseRevision: Long,
        records: List<ArtworkJournalRecord>,
    ): ByteArray {
        require(records.size <= MAX_RECORDS)
        return ByteArrayOutputStream().use { bytes ->
            bytes.write(encodeHeader(drawingId, contentVersion, baseRevision))
            for (record in records) {
                bytes.write(encodeRecord(record))
            }
            bytes.toByteArray()
        }
    }

    fun decode(bytes: ByteArray): DecodedArtworkJournal {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Invalid artwork journal magic" }

            val schemaVersion = input.readInt()
            require(schemaVersion == JOURNAL_SCHEMA_VERSION) {
                "Unsupported artwork journal schema $schemaVersion"
            }
            val drawingId = input.readUTF()
            val contentVersion = input.readInt()
            val baseRevision = input.readLong()
            require(drawingId.isNotBlank()) { "Drawing id is empty" }
            require(contentVersion > 0) { "Content version must be positive" }
            require(baseRevision >= 0) { "Base revision cannot be negative" }

            val records = ArrayList<ArtworkJournalRecord>()
            var needsRepair = false
            while (input.available() > 0) {
                if (records.size >= MAX_RECORDS) {
                    needsRepair = true
                    break
                }
                val record = readRecord(input)
                if (record == null) {
                    needsRepair = true
                    break
                }
                records += record
            }
            return DecodedArtworkJournal(
                drawingId = drawingId,
                contentVersion = contentVersion,
                baseRevision = baseRevision,
                records = records,
                needsRepair = needsRepair,
            )
        }
    }

    fun replay(
        baseSession: ArtworkSession,
        records: List<ArtworkJournalRecord>,
    ): ReplayedArtworkJournal {
        val history = ArtworkHistory().apply { restore(baseSession) }
        val appliedRecords = ArrayList<ArtworkJournalRecord>(records.size)
        val checkpointDeltas = ArrayList<ArtworkCheckpointDelta>()
        var expectedRevision = baseSession.revision + 1

        for (record in records) {
            if (record.resultingRevision < expectedRevision) {
                continue
            }
            if (record.resultingRevision != expectedRevision) {
                return ReplayedArtworkJournal(
                    session = history.snapshot(),
                    appliedRecords = appliedRecords,
                    checkpointDeltas = checkpointDeltas,
                    needsRepair = true,
                )
            }
            val transition = history.applyWithCheckpoint(record.mutation)
                ?: return ReplayedArtworkJournal(
                    session = history.snapshot(),
                    appliedRecords = appliedRecords,
                    checkpointDeltas = checkpointDeltas,
                    needsRepair = true,
                )
            val resultingSession = transition.session
            if (resultingSession.revision != record.resultingRevision) {
                return ReplayedArtworkJournal(
                    session = history.snapshot(),
                    appliedRecords = appliedRecords,
                    checkpointDeltas = checkpointDeltas,
                    needsRepair = true,
                )
            }
            appliedRecords += record
            checkpointDeltas += transition.checkpointDeltas
            expectedRevision += 1
        }
        return ReplayedArtworkJournal(
            session = history.snapshot(),
            appliedRecords = appliedRecords,
            checkpointDeltas = checkpointDeltas,
            needsRepair = false,
        )
    }

    private fun encodeRecordPayload(record: ArtworkJournalRecord): ByteArray {
        require(record.resultingRevision > 0)
        return ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.writeInt(ARTWORK_MUTATION_SCHEMA_VERSION)
                output.writeLong(record.resultingRevision)
                when (val mutation = record.mutation) {
                    is ArtworkMutation.Commit -> {
                        output.writeByte(TYPE_COMMIT)
                        val command = ArtworkSessionCodec.encodeCommand(mutation.command)
                        output.writeInt(command.size)
                        output.write(command)
                    }

                    ArtworkMutation.Undo -> output.writeByte(TYPE_UNDO)
                    ArtworkMutation.Redo -> output.writeByte(TYPE_REDO)
                }
            }
            bytes.toByteArray()
        }
    }

    private fun readRecord(input: DataInputStream): ArtworkJournalRecord? =
        try {
            val payloadLength = input.readInt()
            if (payloadLength !in 1..MAX_RECORD_BYTES) return null
            val payload = ByteArray(payloadLength)
            input.readFully(payload)
            val expectedChecksum = input.readInt()
            val actualChecksum = CRC32().apply { update(payload) }.value.toInt()
            if (actualChecksum != expectedChecksum) return null
            decodeRecordPayload(payload)
        } catch (_: EOFException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }

    private fun decodeRecordPayload(payload: ByteArray): ArtworkJournalRecord {
        DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val schemaVersion = input.readInt()
            require(schemaVersion == ARTWORK_MUTATION_SCHEMA_VERSION) {
                "Unsupported artwork mutation schema $schemaVersion"
            }
            val resultingRevision = input.readLong()
            require(resultingRevision > 0)
            val mutation = when (val type = input.readUnsignedByte()) {
                TYPE_COMMIT -> {
                    val commandLength = input.readInt()
                    require(commandLength in 1..MAX_RECORD_BYTES)
                    val command = ByteArray(commandLength)
                    input.readFully(command)
                    ArtworkMutation.Commit(ArtworkSessionCodec.decodeCommand(command))
                }

                TYPE_UNDO -> ArtworkMutation.Undo
                TYPE_REDO -> ArtworkMutation.Redo
                else -> throw IllegalArgumentException("Unknown mutation type $type")
            }
            require(input.available() == 0) { "Unexpected mutation payload data" }
            return ArtworkJournalRecord(
                resultingRevision = resultingRevision,
                mutation = mutation,
            )
        }
    }
}
