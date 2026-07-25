package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingPoint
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
}

