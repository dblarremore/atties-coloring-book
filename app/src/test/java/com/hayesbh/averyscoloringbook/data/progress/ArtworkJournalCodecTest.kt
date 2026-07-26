package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.MAX_UNDOABLE_ACTIONS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkJournalCodecTest {
    private val redFill = ArtworkCommand.SetRegionColor(
        regionId = "body",
        color = 0xFFFF0000.toInt(),
    )

    @Test
    fun `commit undo and redo records round trip and replay`() {
        val records = listOf(
            ArtworkJournalRecord(1, ArtworkMutation.Commit(redFill)),
            ArtworkJournalRecord(2, ArtworkMutation.Undo),
            ArtworkJournalRecord(3, ArtworkMutation.Redo),
        )

        val decoded = ArtworkJournalCodec.decode(
            ArtworkJournalCodec.encode(
                drawingId = "happy_fish",
                contentVersion = 2,
                baseRevision = 0,
                records = records,
            ),
        )
        val replayed = ArtworkJournalCodec.replay(ArtworkSession.Empty, decoded.records)

        assertEquals("happy_fish", decoded.drawingId)
        assertEquals(2, decoded.contentVersion)
        assertEquals(0L, decoded.baseRevision)
        assertEquals(records, decoded.records)
        assertFalse(decoded.needsRepair)
        assertEquals(
            ArtworkSession(revision = 3, commands = listOf(redFill)),
            replayed.session,
        )
        assertEquals(records, replayed.appliedRecords)
        assertFalse(replayed.needsRepair)
    }

    @Test
    fun `truncated tail preserves complete records`() {
        val first = ArtworkJournalRecord(1, ArtworkMutation.Commit(redFill))
        val encoded = ArtworkJournalCodec.encode(
            drawingId = "happy_fish",
            contentVersion = 1,
            baseRevision = 0,
            records = listOf(
                first,
                ArtworkJournalRecord(2, ArtworkMutation.Undo),
            ),
        )

        val decoded = ArtworkJournalCodec.decode(encoded.copyOf(encoded.size - 3))
        val replayed = ArtworkJournalCodec.replay(ArtworkSession.Empty, decoded.records)

        assertEquals(listOf(first), decoded.records)
        assertTrue(decoded.needsRepair)
        assertEquals(1L, replayed.session.revision)
        assertEquals(listOf(redFill), replayed.session.commands)
    }

    @Test
    fun `replay tolerates records already included in a newer checkpoint`() {
        val records = listOf(
            ArtworkJournalRecord(1, ArtworkMutation.Commit(redFill)),
            ArtworkJournalRecord(2, ArtworkMutation.Undo),
            ArtworkJournalRecord(3, ArtworkMutation.Redo),
        )
        val checkpoint = ArtworkSession(
            revision = 2,
            redoCommands = listOf(redFill),
        )

        val replayed = ArtworkJournalCodec.replay(checkpoint, records)

        assertEquals(
            ArtworkSession(revision = 3, commands = listOf(redFill)),
            replayed.session,
        )
        assertEquals(listOf(records.last()), replayed.appliedRecords)
        assertFalse(replayed.needsRepair)
    }

    @Test
    fun `revision gap stops replay at valid prefix`() {
        val replayed = ArtworkJournalCodec.replay(
            baseSession = ArtworkSession.Empty,
            records = listOf(
                ArtworkJournalRecord(1, ArtworkMutation.Commit(redFill)),
                ArtworkJournalRecord(3, ArtworkMutation.Undo),
            ),
        )

        assertEquals(1L, replayed.session.revision)
        assertEquals(listOf(redFill), replayed.session.commands)
        assertEquals(1, replayed.appliedRecords.size)
        assertTrue(replayed.needsRepair)
    }

    @Test
    fun `journal replay emits checkpoint deltas beyond undo window`() {
        val records = List(MAX_UNDOABLE_ACTIONS + 1) { index ->
            ArtworkJournalRecord(
                resultingRevision = index + 1L,
                mutation = ArtworkMutation.Commit(
                    ArtworkCommand.SetRegionColor("body", index),
                ),
            )
        }

        val replayed = ArtworkJournalCodec.replay(ArtworkSession.Empty, records)

        assertEquals(MAX_UNDOABLE_ACTIONS, replayed.session.commands.size)
        assertEquals(1, replayed.checkpointDeltas.size)
        assertEquals(0, replayed.session.checkpoint.regionColors["body"])
        assertEquals(31L, replayed.session.checkpoint.revision)
        assertFalse(replayed.needsRepair)
    }
}
