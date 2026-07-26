package com.hayesbh.averyscoloringbook.engine

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointDelta
import com.hayesbh.averyscoloringbook.model.ArtworkCheckpointState
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.MAX_UNDOABLE_ACTIONS
import com.hayesbh.averyscoloringbook.model.apply

data class ArtworkHistoryTransition(
    val session: ArtworkSession,
    val checkpointDeltas: List<ArtworkCheckpointDelta> = emptyList(),
)

class ArtworkHistory {
    private val commands = mutableListOf<ArtworkCommand>()
    private val redoCommands = mutableListOf<ArtworkCommand>()
    private var checkpoint = ArtworkCheckpointState.Empty
    private var revision: Long = 0

    val canUndo: Boolean
        get() = commands.isNotEmpty()

    val canRedo: Boolean
        get() = redoCommands.isNotEmpty()

    fun restore(session: ArtworkSession) {
        commands.clear()
        commands += session.commands
        redoCommands.clear()
        redoCommands += session.redoCommands
        checkpoint = session.checkpoint
        revision = session.revision
    }

    fun commit(command: ArtworkCommand): ArtworkSession =
        commitWithCheckpoint(command).session

    fun commitWithCheckpoint(command: ArtworkCommand): ArtworkHistoryTransition {
        commands += command
        redoCommands.clear()
        revision += 1
        return compactAppliedTail()
    }

    fun undo(): ArtworkSession? {
        val command = commands.removeLastOrNull() ?: return null
        redoCommands += command
        revision += 1
        return snapshot()
    }

    fun redo(): ArtworkSession? {
        val command = redoCommands.removeLastOrNull() ?: return null
        commands += command
        revision += 1
        return snapshot()
    }

    fun apply(mutation: ArtworkMutation): ArtworkSession? =
        applyWithCheckpoint(mutation)?.session

    fun applyWithCheckpoint(
        mutation: ArtworkMutation,
    ): ArtworkHistoryTransition? =
        when (mutation) {
            is ArtworkMutation.Commit -> commitWithCheckpoint(mutation.command)
            ArtworkMutation.Undo -> undo()?.let(::ArtworkHistoryTransition)
            ArtworkMutation.Redo -> redo()?.let(::ArtworkHistoryTransition)
        }

    fun compactAppliedTail(): ArtworkHistoryTransition {
        val compacted = ArrayList<ArtworkCheckpointDelta>()
        while (commands.size > MAX_UNDOABLE_ACTIONS) {
            val command = commands.removeAt(0)
            checkpoint = checkpoint.apply(command, revision)
            compacted += ArtworkCheckpointDelta(
                resultingRevision = revision,
                command = command,
            )
        }
        val redoCapacity = (MAX_UNDOABLE_ACTIONS - commands.size).coerceAtLeast(0)
        while (redoCommands.size > redoCapacity) {
            redoCommands.removeAt(0)
        }
        return ArtworkHistoryTransition(
            session = snapshot(),
            checkpointDeltas = compacted,
        )
    }

    fun snapshot(): ArtworkSession = ArtworkSession(
        revision = revision,
        checkpoint = checkpoint,
        commands = commands.toList(),
        redoCommands = redoCommands.toList(),
    )
}
