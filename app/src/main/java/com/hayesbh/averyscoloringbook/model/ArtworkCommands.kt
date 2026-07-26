package com.hayesbh.averyscoloringbook.model

const val ARTWORK_COMMAND_SCHEMA_VERSION = 1
const val ARTWORK_SESSION_SCHEMA_VERSION = 1
const val ARTWORK_MUTATION_SCHEMA_VERSION = 1

data class DrawingPoint(
    val x: Float,
    val y: Float,
)

sealed interface ArtworkCommand {
    val schemaVersion: Int
        get() = ARTWORK_COMMAND_SCHEMA_VERSION

    data class AddStroke(
        val points: List<DrawingPoint>,
        val color: Int,
        val width: Float,
        val clippedRegionId: String?,
    ) : ArtworkCommand

    data class EraseStroke(
        val points: List<DrawingPoint>,
        val width: Float,
        val clippedRegionId: String?,
    ) : ArtworkCommand

    data class SetRegionColor(
        val regionId: String,
        val color: Int,
    ) : ArtworkCommand

    data object ClearPage : ArtworkCommand
}

sealed interface ArtworkMutation {
    data class Commit(
        val command: ArtworkCommand,
    ) : ArtworkMutation

    data object Undo : ArtworkMutation

    data object Redo : ArtworkMutation
}

data class ArtworkSession(
    val revision: Long = 0,
    val commands: List<ArtworkCommand> = emptyList(),
    val redoCommands: List<ArtworkCommand> = emptyList(),
) {
    val canUndo: Boolean
        get() = commands.isNotEmpty()

    val canRedo: Boolean
        get() = redoCommands.isNotEmpty()

    companion object {
        val Empty = ArtworkSession()
    }
}
