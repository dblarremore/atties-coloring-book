package com.hayesbh.averyscoloringbook.model

const val ARTWORK_COMMAND_SCHEMA_VERSION = 1
const val ARTWORK_SESSION_SCHEMA_VERSION = 3
const val ARTWORK_MUTATION_SCHEMA_VERSION = 1
const val MAX_UNDOABLE_ACTIONS = 30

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

    data class AddEffectStroke(
        val points: List<DrawingPoint>,
        val width: Float,
        val clippedRegionId: String?,
        val style: ArtworkEffectStyle,
    ) : ArtworkCommand

    data class SetRegionEffect(
        val regionId: String,
        val style: ArtworkEffectStyle,
    ) : ArtworkCommand

    data object ClearPage : ArtworkCommand
}

enum class ArtworkEffectType {
    LINEAR_GRADIENT,
    SPARKLE,
    RADIAL_GRADIENT,
}

data class ArtworkEffectStyle(
    val type: ArtworkEffectType,
    val primaryColor: Int,
    val secondaryColor: Int,
    val seed: Long,
)

sealed interface ArtworkMutation {
    data class Commit(
        val command: ArtworkCommand,
    ) : ArtworkMutation

    data object Undo : ArtworkMutation

    data object Redo : ArtworkMutation
}

data class ArtworkCheckpointState(
    val revision: Long = 0,
    val regionColors: Map<String, Int> = emptyMap(),
    val regionEffects: Map<String, ArtworkEffectStyle> = emptyMap(),
    val strokeTouchedRegionIds: Set<String> = emptySet(),
    val hasVisibleStroke: Boolean = false,
) {
    companion object {
        val Empty = ArtworkCheckpointState()
    }
}

data class ArtworkCheckpointDelta(
    val resultingRevision: Long,
    val command: ArtworkCommand,
)

fun ArtworkCheckpointState.apply(
    command: ArtworkCommand,
    resultingRevision: Long,
): ArtworkCheckpointState {
    require(resultingRevision >= revision)
    return when (command) {
        is ArtworkCommand.AddStroke -> copy(
            revision = resultingRevision,
            strokeTouchedRegionIds = command.clippedRegionId
                ?.let { strokeTouchedRegionIds + it }
                ?: strokeTouchedRegionIds,
            hasVisibleStroke = true,
        )

        is ArtworkCommand.AddEffectStroke -> copy(
            revision = resultingRevision,
            strokeTouchedRegionIds = command.clippedRegionId
                ?.let { strokeTouchedRegionIds + it }
                ?: strokeTouchedRegionIds,
            hasVisibleStroke = true,
        )

        is ArtworkCommand.EraseStroke -> copy(revision = resultingRevision)

        is ArtworkCommand.SetRegionColor -> copy(
            revision = resultingRevision,
            regionColors = regionColors + (command.regionId to command.color),
            regionEffects = regionEffects - command.regionId,
        )

        is ArtworkCommand.SetRegionEffect -> copy(
            revision = resultingRevision,
            regionColors = regionColors - command.regionId,
            regionEffects = regionEffects + (command.regionId to command.style),
        )

        ArtworkCommand.ClearPage -> ArtworkCheckpointState(
            revision = resultingRevision,
        )
    }
}

data class ArtworkSession(
    val revision: Long = 0,
    val checkpoint: ArtworkCheckpointState = ArtworkCheckpointState.Empty,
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
