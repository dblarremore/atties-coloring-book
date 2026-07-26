package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ARTWORK_COMMAND_SCHEMA_VERSION
import com.hayesbh.averyscoloringbook.model.ARTWORK_SESSION_SCHEMA_VERSION
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.ArtworkEffectType
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingPoint
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.zip.CRC32

data class DecodedArtworkSession(
    val drawingId: String,
    val contentVersion: Int,
    val session: ArtworkSession,
    val needsRepair: Boolean,
)

object ArtworkSessionCodec {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'C'.code.toByte(), 'B'.code.toByte(), 'S'.code.toByte())

    private const val TYPE_ADD_STROKE = 1
    private const val TYPE_ERASE_STROKE = 2
    private const val TYPE_SET_REGION_COLOR = 3
    private const val TYPE_CLEAR_PAGE = 4
    private const val TYPE_ADD_EFFECT_STROKE = 5
    private const val TYPE_SET_REGION_EFFECT = 6
    private const val EFFECT_LINEAR_GRADIENT = 1
    private const val EFFECT_SPARKLE = 2
    private const val EFFECT_RADIAL_GRADIENT = 3

    private const val MAX_COMMANDS_PER_LIST = 100_000
    private const val MAX_CHECKPOINT_REGIONS = 100_000
    private const val MAX_POINTS_PER_STROKE = 100_000
    private const val MAX_RECORD_BYTES = 4 * 1024 * 1024

    fun encode(
        drawingId: String,
        contentVersion: Int,
        session: ArtworkSession,
    ): ByteArray {
        require(drawingId.isNotBlank())
        require(contentVersion > 0)
        require(session.revision >= 0)
        require(session.checkpoint.revision in 0..session.revision)
        require(session.commands.size <= MAX_COMMANDS_PER_LIST)
        require(session.redoCommands.size <= MAX_COMMANDS_PER_LIST)

        return ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.write(MAGIC)
                output.writeInt(ARTWORK_SESSION_SCHEMA_VERSION)
                output.writeUTF(drawingId)
                output.writeInt(contentVersion)
                output.writeLong(session.revision)
                output.writeCheckpoint(session.checkpoint)
                writeCommandList(output, session.commands)
                writeCommandList(output, session.redoCommands)
            }
            bytes.toByteArray()
        }
    }

    fun decode(bytes: ByteArray): DecodedArtworkSession {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Invalid artwork session magic" }

            val sessionSchema = input.readInt()
            require(sessionSchema in 1..ARTWORK_SESSION_SCHEMA_VERSION) {
                "Unsupported artwork session schema $sessionSchema"
            }

            val drawingId = input.readUTF()
            val contentVersion = input.readInt()
            val revision = input.readLong()
            require(drawingId.isNotBlank()) { "Drawing id is empty" }
            require(contentVersion > 0) { "Content version must be positive" }
            require(revision >= 0) { "Revision cannot be negative" }
            val checkpoint = if (sessionSchema >= 2) {
                input.readCheckpoint(revision, sessionSchema)
            } else {
                ArtworkCheckpointState.Empty
            }

            val commandResult = readCommandList(input)
            if (commandResult.needsRepair) {
                return DecodedArtworkSession(
                    drawingId = drawingId,
                    contentVersion = contentVersion,
                    session = ArtworkSession(
                        revision = revision,
                        checkpoint = checkpoint,
                        commands = commandResult.commands,
                    ),
                    needsRepair = true,
                )
            }

            val redoResult = readCommandList(input)
            val hasUnexpectedTail = input.available() > 0
            return DecodedArtworkSession(
                drawingId = drawingId,
                contentVersion = contentVersion,
                session = ArtworkSession(
                    revision = revision,
                    checkpoint = checkpoint,
                    commands = commandResult.commands,
                    redoCommands = redoResult.commands,
                ),
                needsRepair = redoResult.needsRepair || hasUnexpectedTail,
            )
        }
    }

    private fun writeCommandList(
        output: DataOutputStream,
        commands: List<ArtworkCommand>,
    ) {
        output.writeInt(commands.size)
        for (command in commands) {
            val payload = encodeCommand(command)
            val checksum = CRC32().apply { update(payload) }.value.toInt()
            output.writeInt(payload.size)
            output.write(payload)
            output.writeInt(checksum)
        }
    }

    private fun DataOutputStream.writeCheckpoint(
        checkpoint: ArtworkCheckpointState,
    ) {
        require(checkpoint.regionColors.size <= MAX_CHECKPOINT_REGIONS)
        require(checkpoint.regionEffects.size <= MAX_CHECKPOINT_REGIONS)
        require(checkpoint.strokeTouchedRegionIds.size <= MAX_CHECKPOINT_REGIONS)
        writeLong(checkpoint.revision)
        writeInt(checkpoint.regionColors.size)
        for ((regionId, color) in checkpoint.regionColors.toSortedMap()) {
            require(regionId.isNotBlank())
            writeUTF(regionId)
            writeInt(color)
        }
        writeInt(checkpoint.regionEffects.size)
        for ((regionId, style) in checkpoint.regionEffects.toSortedMap()) {
            require(regionId.isNotBlank())
            writeUTF(regionId)
            writeEffectStyle(style)
        }
        writeInt(checkpoint.strokeTouchedRegionIds.size)
        for (regionId in checkpoint.strokeTouchedRegionIds.sorted()) {
            require(regionId.isNotBlank())
            writeUTF(regionId)
        }
        writeBoolean(checkpoint.hasVisibleStroke)
    }

    private fun DataInputStream.readCheckpoint(
        sessionRevision: Long,
        sessionSchema: Int,
    ): ArtworkCheckpointState {
        val checkpointRevision = readLong()
        require(checkpointRevision in 0..sessionRevision)

        val colorCount = readInt()
        require(colorCount in 0..MAX_CHECKPOINT_REGIONS)
        val regionColors = LinkedHashMap<String, Int>(colorCount.coerceAtMost(1_000))
        repeat(colorCount) {
            val regionId = readUTF().also { require(it.isNotBlank()) }
            require(regionColors.put(regionId, readInt()) == null) {
                "Duplicate checkpoint region color"
            }
        }

        val regionEffects = if (sessionSchema >= 3) {
            val effectCount = readInt()
            require(effectCount in 0..MAX_CHECKPOINT_REGIONS)
            LinkedHashMap<String, ArtworkEffectStyle>(
                effectCount.coerceAtMost(1_000),
            ).apply {
                repeat(effectCount) {
                    val regionId = readUTF().also { require(it.isNotBlank()) }
                    require(put(regionId, readEffectStyle()) == null) {
                        "Duplicate checkpoint region effect"
                    }
                }
            }
        } else {
            emptyMap()
        }

        val touchedCount = readInt()
        require(touchedCount in 0..MAX_CHECKPOINT_REGIONS)
        val touchedRegions = LinkedHashSet<String>(touchedCount.coerceAtMost(1_000))
        repeat(touchedCount) {
            require(touchedRegions.add(readUTF().also { require(it.isNotBlank()) })) {
                "Duplicate checkpoint touched region"
            }
        }
        return ArtworkCheckpointState(
            revision = checkpointRevision,
            regionColors = regionColors,
            regionEffects = regionEffects,
            strokeTouchedRegionIds = touchedRegions,
            hasVisibleStroke = readBoolean(),
        )
    }

    private fun readCommandList(input: DataInputStream): CommandListResult {
        val count = try {
            input.readInt()
        } catch (_: EOFException) {
            return CommandListResult(emptyList(), needsRepair = true)
        }
        if (count !in 0..MAX_COMMANDS_PER_LIST) {
            return CommandListResult(emptyList(), needsRepair = true)
        }

        val commands = ArrayList<ArtworkCommand>(count.coerceAtMost(1_000))
        repeat(count) {
            val command = readCommandRecord(input)
                ?: return CommandListResult(commands, needsRepair = true)
            commands += command
        }
        return CommandListResult(commands, needsRepair = false)
    }

    private fun readCommandRecord(input: DataInputStream): ArtworkCommand? {
        return try {
            val payloadLength = input.readInt()
            if (payloadLength !in 1..MAX_RECORD_BYTES) return null

            val payload = ByteArray(payloadLength)
            input.readFully(payload)
            val expectedChecksum = input.readInt()
            val actualChecksum = CRC32().apply { update(payload) }.value.toInt()
            if (actualChecksum != expectedChecksum) return null

            decodeCommand(payload)
        } catch (_: EOFException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    internal fun encodeCommand(command: ArtworkCommand): ByteArray =
        ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.writeInt(command.schemaVersion)
                when (command) {
                    is ArtworkCommand.AddStroke -> {
                        output.writeByte(TYPE_ADD_STROKE)
                        output.writeInt(command.color)
                        output.writeFloat(command.width)
                        output.writeNullableString(command.clippedRegionId)
                        output.writePoints(command.points)
                    }

                    is ArtworkCommand.EraseStroke -> {
                        output.writeByte(TYPE_ERASE_STROKE)
                        output.writeFloat(command.width)
                        output.writeNullableString(command.clippedRegionId)
                        output.writePoints(command.points)
                    }

                    is ArtworkCommand.SetRegionColor -> {
                        output.writeByte(TYPE_SET_REGION_COLOR)
                        output.writeUTF(command.regionId)
                        output.writeInt(command.color)
                    }

                    is ArtworkCommand.AddEffectStroke -> {
                        output.writeByte(TYPE_ADD_EFFECT_STROKE)
                        output.writeFloat(command.width)
                        output.writeNullableString(command.clippedRegionId)
                        output.writePoints(command.points)
                        output.writeEffectStyle(command.style)
                    }

                    is ArtworkCommand.SetRegionEffect -> {
                        output.writeByte(TYPE_SET_REGION_EFFECT)
                        output.writeUTF(command.regionId)
                        output.writeEffectStyle(command.style)
                    }

                    ArtworkCommand.ClearPage -> {
                        output.writeByte(TYPE_CLEAR_PAGE)
                    }
                }
            }
            bytes.toByteArray()
        }

    internal fun decodeCommand(payload: ByteArray): ArtworkCommand {
        DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val commandSchema = input.readInt()
            require(commandSchema == ARTWORK_COMMAND_SCHEMA_VERSION) {
                "Unsupported command schema $commandSchema"
            }
            val command = when (val type = input.readUnsignedByte()) {
                TYPE_ADD_STROKE -> ArtworkCommand.AddStroke(
                    color = input.readInt(),
                    width = input.readValidWidth(),
                    clippedRegionId = input.readNullableString(),
                    points = input.readPoints(),
                )

                TYPE_ERASE_STROKE -> ArtworkCommand.EraseStroke(
                    width = input.readValidWidth(),
                    clippedRegionId = input.readNullableString(),
                    points = input.readPoints(),
                )

                TYPE_SET_REGION_COLOR -> ArtworkCommand.SetRegionColor(
                    regionId = input.readUTF().also { require(it.isNotBlank()) },
                    color = input.readInt(),
                )

                TYPE_ADD_EFFECT_STROKE -> ArtworkCommand.AddEffectStroke(
                    width = input.readValidWidth(),
                    clippedRegionId = input.readNullableString(),
                    points = input.readPoints(),
                    style = input.readEffectStyle(),
                )

                TYPE_SET_REGION_EFFECT -> ArtworkCommand.SetRegionEffect(
                    regionId = input.readUTF().also { require(it.isNotBlank()) },
                    style = input.readEffectStyle(),
                )

                TYPE_CLEAR_PAGE -> ArtworkCommand.ClearPage
                else -> throw IllegalArgumentException("Unknown command type $type")
            }
            require(input.available() == 0) { "Unexpected command payload data" }
            return command
        }
    }

    private fun DataOutputStream.writeNullableString(value: String?) {
        writeBoolean(value != null)
        if (value != null) writeUTF(value)
    }

    private fun DataOutputStream.writeEffectStyle(style: ArtworkEffectStyle) {
        writeByte(
            when (style.type) {
                ArtworkEffectType.LINEAR_GRADIENT -> EFFECT_LINEAR_GRADIENT
                ArtworkEffectType.SPARKLE -> EFFECT_SPARKLE
                ArtworkEffectType.RADIAL_GRADIENT -> EFFECT_RADIAL_GRADIENT
            },
        )
        writeInt(style.primaryColor)
        writeInt(style.secondaryColor)
        writeLong(style.seed)
    }

    private fun DataInputStream.readEffectStyle(): ArtworkEffectStyle =
        ArtworkEffectStyle(
            type = when (val effectType = readUnsignedByte()) {
                EFFECT_LINEAR_GRADIENT -> ArtworkEffectType.LINEAR_GRADIENT
                EFFECT_SPARKLE -> ArtworkEffectType.SPARKLE
                EFFECT_RADIAL_GRADIENT -> ArtworkEffectType.RADIAL_GRADIENT
                else -> throw IllegalArgumentException(
                    "Unknown artwork effect $effectType",
                )
            },
            primaryColor = readInt(),
            secondaryColor = readInt(),
            seed = readLong(),
        )

    private fun DataInputStream.readNullableString(): String? =
        if (readBoolean()) readUTF().also { require(it.isNotBlank()) } else null

    private fun DataOutputStream.writePoints(points: List<DrawingPoint>) {
        require(points.isNotEmpty())
        require(points.size <= MAX_POINTS_PER_STROKE)
        writeInt(points.size)
        for (point in points) {
            require(point.x.isFinite() && point.y.isFinite())
            writeFloat(point.x)
            writeFloat(point.y)
        }
    }

    private fun DataInputStream.readPoints(): List<DrawingPoint> {
        val count = readInt()
        require(count in 1..MAX_POINTS_PER_STROKE)
        return List(count) {
            DrawingPoint(
                x = readFloat().also { require(it.isFinite()) },
                y = readFloat().also { require(it.isFinite()) },
            )
        }
    }

    private fun DataInputStream.readValidWidth(): Float =
        readFloat().also { require(it.isFinite() && it > 0f) }

    private data class CommandListResult(
        val commands: List<ArtworkCommand>,
        val needsRepair: Boolean,
    )
}
