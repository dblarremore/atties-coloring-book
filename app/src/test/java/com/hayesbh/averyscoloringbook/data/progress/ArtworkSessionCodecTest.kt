package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingPoint
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkSessionCodecTest {
    @Test
    fun `all command types and redo tail round trip`() {
        val session = ArtworkSession(
            revision = 42,
            checkpoint = ArtworkCheckpointState(
                revision = 12,
                regionColors = mapOf("body" to 0xFF102030.toInt()),
                strokeTouchedRegionIds = setOf("body", "tail"),
                hasVisibleStroke = true,
            ),
            commands = listOf(
                ArtworkCommand.AddStroke(
                    points = listOf(
                        DrawingPoint(10.5f, 20.25f),
                        DrawingPoint(30f, 40f),
                    ),
                    color = 0xFFAABBCC.toInt(),
                    width = 36f,
                    clippedRegionId = "body",
                ),
                ArtworkCommand.EraseStroke(
                    points = listOf(DrawingPoint(22f, 33f)),
                    width = 64f,
                    clippedRegionId = null,
                ),
                ArtworkCommand.SetRegionColor(
                    regionId = "tail",
                    color = 0xFF123456.toInt(),
                ),
                ArtworkCommand.ClearPage,
            ),
            redoCommands = listOf(
                ArtworkCommand.SetRegionColor(
                    regionId = "eye",
                    color = 0xFFFFFFFF.toInt(),
                ),
            ),
        )

        val encoded = ArtworkSessionCodec.encode(
            drawingId = "happy_fish",
            contentVersion = 3,
            session = session,
        )
        val decoded = ArtworkSessionCodec.decode(encoded)

        assertEquals("happy_fish", decoded.drawingId)
        assertEquals(3, decoded.contentVersion)
        assertEquals(session, decoded.session)
        assertFalse(decoded.needsRepair)
    }

    @Test
    fun `truncated final command recovers valid prefix`() {
        val first = ArtworkCommand.SetRegionColor("body", 0xFFFF0000.toInt())
        val second = ArtworkCommand.SetRegionColor("tail", 0xFF0000FF.toInt())
        val encoded = ArtworkSessionCodec.encode(
            drawingId = "happy_fish",
            contentVersion = 1,
            session = ArtworkSession(
                revision = 2,
                commands = listOf(first, second),
            ),
        )

        val truncated = encoded.copyOf(encoded.size - 6)
        val decoded = ArtworkSessionCodec.decode(truncated)

        assertEquals(listOf(first), decoded.session.commands)
        assertTrue(decoded.session.redoCommands.isEmpty())
        assertTrue(decoded.needsRepair)
    }

    @Test
    fun `invalid file header is rejected`() {
        val invalid = byteArrayOf(
            'N'.code.toByte(),
            'O'.code.toByte(),
            'P'.code.toByte(),
            'E'.code.toByte(),
            0,
            0,
            0,
            1,
        )

        assertThrows(IllegalArgumentException::class.java) {
            ArtworkSessionCodec.decode(invalid)
        }
    }

    @Test
    fun `schema one snapshot remains readable with an empty checkpoint`() {
        val command = ArtworkCommand.SetRegionColor("body", 0xFFFF0000.toInt())
        val payload = ArtworkSessionCodec.encodeCommand(command)
        val checksum = CRC32().apply { update(payload) }.value.toInt()
        val encoded = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.write(byteArrayOf('A'.code.toByte(), 'C'.code.toByte(), 'B'.code.toByte(), 'S'.code.toByte()))
                output.writeInt(1)
                output.writeUTF("legacy_fish")
                output.writeInt(1)
                output.writeLong(1)
                output.writeInt(1)
                output.writeInt(payload.size)
                output.write(payload)
                output.writeInt(checksum)
                output.writeInt(0)
            }
            bytes.toByteArray()
        }

        val decoded = ArtworkSessionCodec.decode(encoded)

        assertEquals(ArtworkCheckpointState.Empty, decoded.session.checkpoint)
        assertEquals(listOf(command), decoded.session.commands)
        assertFalse(decoded.needsRepair)
    }
}
