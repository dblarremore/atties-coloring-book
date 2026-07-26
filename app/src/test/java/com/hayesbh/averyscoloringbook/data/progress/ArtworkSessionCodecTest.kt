package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkEffectStyle
import com.hayesbh.averyscoloringbook.model.ArtworkEffectType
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
                regionEffects = mapOf(
                    "fin" to ArtworkEffectStyle(
                        type = ArtworkEffectType.SPARKLE,
                        primaryColor = 0xFF445566.toInt(),
                        secondaryColor = 0xFFFFFFFF.toInt(),
                        seed = 99,
                    ),
                ),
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
                ArtworkCommand.AddEffectStroke(
                    points = listOf(
                        DrawingPoint(5f, 6f),
                        DrawingPoint(7f, 8f),
                    ),
                    width = 18f,
                    clippedRegionId = "fin",
                    style = ArtworkEffectStyle(
                        type = ArtworkEffectType.LINEAR_GRADIENT,
                        primaryColor = 0xFFFF0000.toInt(),
                        secondaryColor = 0xFFFFFF00.toInt(),
                        seed = 1234,
                    ),
                ),
                ArtworkCommand.SetRegionEffect(
                    regionId = "body",
                    style = ArtworkEffectStyle(
                        type = ArtworkEffectType.SPARKLE,
                        primaryColor = 0xFF00FF00.toInt(),
                        secondaryColor = 0xFFFFFFFF.toInt(),
                        seed = -55,
                    ),
                ),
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
    fun `radial gradient strokes fills and checkpoint state round trip`() {
        val radial = ArtworkEffectStyle(
            type = ArtworkEffectType.RADIAL_GRADIENT,
            primaryColor = 0xFF2255CC.toInt(),
            secondaryColor = 0xFFDDE8FF.toInt(),
            seed = 0x1234ABCD,
        )
        val session = ArtworkSession(
            revision = 33,
            checkpoint = ArtworkCheckpointState(
                revision = 31,
                regionEffects = mapOf("sky" to radial),
            ),
            commands = listOf(
                ArtworkCommand.AddEffectStroke(
                    points = listOf(
                        DrawingPoint(10f, 20f),
                        DrawingPoint(80f, 90f),
                    ),
                    width = 40f,
                    clippedRegionId = "sky",
                    style = radial,
                ),
                ArtworkCommand.SetRegionEffect("cloud", radial),
            ),
        )

        val decoded = ArtworkSessionCodec.decode(
            ArtworkSessionCodec.encode(
                drawingId = "radial_scene",
                contentVersion = 1,
                session = session,
            ),
        )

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

    @Test
    fun `schema two checkpoint remains readable without effect metadata`() {
        val encoded = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.write(byteArrayOf('A'.code.toByte(), 'C'.code.toByte(), 'B'.code.toByte(), 'S'.code.toByte()))
                output.writeInt(2)
                output.writeUTF("checkpoint_fish")
                output.writeInt(1)
                output.writeLong(31)
                output.writeLong(31)
                output.writeInt(1)
                output.writeUTF("body")
                output.writeInt(0xFFFF0000.toInt())
                output.writeInt(1)
                output.writeUTF("body")
                output.writeBoolean(true)
                output.writeInt(0)
                output.writeInt(0)
            }
            bytes.toByteArray()
        }

        val decoded = ArtworkSessionCodec.decode(encoded)

        assertEquals(31L, decoded.session.checkpoint.revision)
        assertEquals(
            0xFFFF0000.toInt(),
            decoded.session.checkpoint.regionColors["body"],
        )
        assertTrue(decoded.session.checkpoint.regionEffects.isEmpty())
        assertEquals(setOf("body"), decoded.session.checkpoint.strokeTouchedRegionIds)
        assertTrue(decoded.session.checkpoint.hasVisibleStroke)
        assertFalse(decoded.needsRepair)
    }
}
