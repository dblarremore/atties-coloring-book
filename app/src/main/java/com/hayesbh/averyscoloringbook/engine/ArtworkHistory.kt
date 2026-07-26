package com.hayesbh.averyscoloringbook.engine

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkMutation
import com.hayesbh.averyscoloringbook.model.ArtworkSession

class ArtworkHistory {
    private val commands = mutableListOf<ArtworkCommand>()
    private val redoCommands = mutableListOf<ArtworkCommand>()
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
        revision = session.revision
    }

    fun commit(command: ArtworkCommand): ArtworkSession {
        commands += command
        redoCommands.clear()
        revision += 1
        return snapshot()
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
        when (mutation) {
            is ArtworkMutation.Commit -> commit(mutation.command)
            ArtworkMutation.Undo -> undo()
            ArtworkMutation.Redo -> redo()
        }

    fun snapshot(): ArtworkSession = ArtworkSession(
        revision = revision,
        commands = commands.toList(),
        redoCommands = redoCommands.toList(),
    )
}
