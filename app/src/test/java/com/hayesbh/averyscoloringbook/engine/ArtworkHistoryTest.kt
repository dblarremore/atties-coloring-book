package com.hayesbh.averyscoloringbook.engine

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.MAX_UNDOABLE_ACTIONS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkHistoryTest {
    private val redFill = ArtworkCommand.SetRegionColor("body", 0xFFFF0000.toInt())
    private val blueFill = ArtworkCommand.SetRegionColor("body", 0xFF0000FF.toInt())

    @Test
    fun `undo and redo retain deterministic command order`() {
        val history = ArtworkHistory()
        history.commit(redFill)
        history.commit(blueFill)

        val afterUndo = requireNotNull(history.undo())
        assertEquals(listOf(redFill), afterUndo.commands)
        assertEquals(listOf(blueFill), afterUndo.redoCommands)
        assertTrue(afterUndo.canUndo)
        assertTrue(afterUndo.canRedo)

        val afterRedo = requireNotNull(history.redo())
        assertEquals(listOf(redFill, blueFill), afterRedo.commands)
        assertTrue(afterRedo.redoCommands.isEmpty())
    }

    @Test
    fun `new action after undo clears redo tail`() {
        val history = ArtworkHistory()
        history.commit(redFill)
        history.commit(blueFill)
        history.undo()

        val afterNewAction = history.commit(ArtworkCommand.ClearPage)

        assertEquals(listOf(redFill, ArtworkCommand.ClearPage), afterNewAction.commands)
        assertFalse(afterNewAction.canRedo)
        assertNull(history.redo())
    }

    @Test
    fun `revision advances for every state-changing history operation`() {
        val history = ArtworkHistory()

        assertEquals(1L, history.commit(redFill).revision)
        assertEquals(2L, history.undo()?.revision)
        assertEquals(3L, history.redo()?.revision)
    }

    @Test
    fun `mutation replay uses the same history transitions as the editor`() {
        val history = ArtworkHistory()

        assertEquals(
            listOf(redFill),
            history.apply(ArtworkMutation.Commit(redFill))?.commands,
        )
        assertTrue(requireNotNull(history.apply(ArtworkMutation.Undo)).commands.isEmpty())
        assertEquals(
            listOf(redFill),
            history.apply(ArtworkMutation.Redo)?.commands,
        )
    }

    @Test
    fun `history flattens old commands and retains exactly thirty undo steps`() {
        val history = ArtworkHistory()
        var lastTransition: ArtworkHistoryTransition? = null
        repeat(MAX_UNDOABLE_ACTIONS + 1) { index ->
            lastTransition = history.commitWithCheckpoint(
                ArtworkCommand.SetRegionColor("body", index),
            )
        }

        val transition = requireNotNull(lastTransition)
        assertEquals(MAX_UNDOABLE_ACTIONS, transition.session.commands.size)
        assertEquals(1, transition.checkpointDeltas.size)
        assertEquals(0, transition.session.checkpoint.regionColors["body"])

        repeat(MAX_UNDOABLE_ACTIONS) {
            assertTrue(history.undo() != null)
        }
        assertNull(history.undo())
        repeat(MAX_UNDOABLE_ACTIONS) {
            assertTrue(history.redo() != null)
        }
        assertNull(history.redo())
    }
}
