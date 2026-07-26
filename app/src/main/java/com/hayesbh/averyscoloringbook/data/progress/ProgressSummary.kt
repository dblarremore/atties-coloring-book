package com.hayesbh.averyscoloringbook.data.progress

import com.hayesbh.averyscoloringbook.model.ArtworkCommand
import com.hayesbh.averyscoloringbook.model.ArtworkSession
import com.hayesbh.averyscoloringbook.model.DrawingDefinition

enum class DrawingProgressState {
    UNTOUCHED,
    IN_PROGRESS,
    COMPLETE,
}

data class DrawingProgressSummary(
    val drawingId: String,
    val contentVersion: Int,
    val updatedAtEpochMs: Long,
    val touchedRegionCount: Int,
    val totalProgressRegionCount: Int,
    val actionCount: Long,
    val checkpointRevision: Long,
    val state: DrawingProgressState,
    val needsRepair: Boolean,
    val previewRelativePath: String?,
) {
    val completionPercent: Int
        get() = if (totalProgressRegionCount == 0) {
            0
        } else {
            (touchedRegionCount * 100 / totalProgressRegionCount).coerceIn(0, 100)
        }
}

fun calculateProgressSummary(
    definition: DrawingDefinition,
    session: ArtworkSession,
    updatedAtEpochMs: Long,
    needsRepair: Boolean = false,
    previewRelativePath: String? = null,
    checkpointRevision: Long = 0,
): DrawingProgressSummary {
    val defaultColors = definition.regions.associate { it.id to it.defaultColor }
    val currentColors = session.checkpoint.regionColors
        .filterKeys(defaultColors::containsKey)
        .toMutableMap()
    val currentEffects = session.checkpoint.regionEffects
        .filterKeys(defaultColors::containsKey)
        .toMutableMap()
    val strokeTouchedRegions = session.checkpoint.strokeTouchedRegionIds
        .filterTo(mutableSetOf(), defaultColors::containsKey)
    var hasVisibleStroke = session.checkpoint.hasVisibleStroke

    for (command in session.commands) {
        when (command) {
            is ArtworkCommand.AddStroke -> {
                hasVisibleStroke = true
                command.clippedRegionId
                    ?.takeIf(defaultColors::containsKey)
                    ?.let(strokeTouchedRegions::add)
            }

            is ArtworkCommand.AddEffectStroke -> {
                hasVisibleStroke = true
                command.clippedRegionId
                    ?.takeIf(defaultColors::containsKey)
                    ?.let(strokeTouchedRegions::add)
            }

            is ArtworkCommand.EraseStroke -> Unit

            is ArtworkCommand.SetRegionColor -> {
                if (command.regionId in defaultColors) {
                    currentColors[command.regionId] = command.color
                    currentEffects.remove(command.regionId)
                }
            }

            is ArtworkCommand.SetRegionEffect -> {
                if (command.regionId in defaultColors) {
                    currentColors.remove(command.regionId)
                    currentEffects[command.regionId] = command.style
                }
            }

            ArtworkCommand.ClearPage -> {
                currentColors.clear()
                currentEffects.clear()
                strokeTouchedRegions.clear()
                hasVisibleStroke = false
            }
        }
    }

    val filledRegions = currentColors
        .filter { (regionId, color) -> color != defaultColors[regionId] }
        .keys
    val touchedRegions =
        strokeTouchedRegions + filledRegions + currentEffects.keys
    val totalRegions = defaultColors.size
    val state = when {
        touchedRegions.size == totalRegions && totalRegions > 0 ->
            DrawingProgressState.COMPLETE

        touchedRegions.isNotEmpty() || hasVisibleStroke ->
            DrawingProgressState.IN_PROGRESS

        else -> DrawingProgressState.UNTOUCHED
    }

    return DrawingProgressSummary(
        drawingId = definition.id,
        contentVersion = definition.contentVersion,
        updatedAtEpochMs = updatedAtEpochMs,
        touchedRegionCount = touchedRegions.size,
        totalProgressRegionCount = totalRegions,
        actionCount = session.commands.size.toLong(),
        checkpointRevision = checkpointRevision,
        state = state,
        needsRepair = needsRepair,
        previewRelativePath = previewRelativePath,
    )
}

fun DrawingProgressSummary.toEntity(
    lastOpenedAtEpochMs: Long = updatedAtEpochMs,
): DrawingProgressEntity = DrawingProgressEntity(
    drawingId = drawingId,
    contentVersion = contentVersion,
    updatedAtEpochMs = updatedAtEpochMs,
    lastOpenedAtEpochMs = lastOpenedAtEpochMs,
    touchedRegionCount = touchedRegionCount,
    totalProgressRegionCount = totalProgressRegionCount,
    actionCount = actionCount,
    checkpointRevision = checkpointRevision,
    previewRelativePath = previewRelativePath,
    state = state.name,
    needsRepair = needsRepair,
)

fun DrawingProgressEntity.toSummary(): DrawingProgressSummary =
    DrawingProgressSummary(
        drawingId = drawingId,
        contentVersion = contentVersion,
        updatedAtEpochMs = updatedAtEpochMs,
        touchedRegionCount = touchedRegionCount,
        totalProgressRegionCount = totalProgressRegionCount,
        actionCount = actionCount,
        checkpointRevision = checkpointRevision,
        state = runCatching { DrawingProgressState.valueOf(state) }
            .getOrDefault(DrawingProgressState.UNTOUCHED),
        needsRepair = needsRepair,
        previewRelativePath = previewRelativePath,
    )
