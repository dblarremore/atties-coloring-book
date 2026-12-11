import { CommandType } from "./commands.js";

export const DrawingProgressState = Object.freeze({
  UNTOUCHED: "UNTOUCHED",
  IN_PROGRESS: "IN_PROGRESS",
  COMPLETE: "COMPLETE",
});

/**
 * Calculates progress summary matching Android's ProgressSummary.kt logic.
 */
export function calculateProgressSummary(definition, session, updatedAtEpochMs = Date.now()) {
  const defaultColors = new Map();
  for (const region of definition.regions) {
    defaultColors.set(region.id, region.defaultColor);
  }

  const checkpoint = session?.checkpoint || {};
  const currentColors = new Map();
  for (const [regionId, color] of Object.entries(checkpoint.regionColors || {})) {
    if (defaultColors.has(regionId)) {
      currentColors.set(regionId, color);
    }
  }

  const currentEffects = new Map();
  for (const [regionId, style] of Object.entries(checkpoint.regionEffects || {})) {
    if (defaultColors.has(regionId)) {
      currentEffects.set(regionId, style);
    }
  }

  const strokeTouchedRegions = new Set();
  for (const regionId of checkpoint.strokeTouchedRegionIds || []) {
    if (defaultColors.has(regionId)) {
      strokeTouchedRegions.add(regionId);
    }
  }

  let hasVisibleStroke = Boolean(checkpoint.hasVisibleStroke);

  for (const command of session?.commands || []) {
    switch (command.type) {
      case CommandType.ADD_STROKE:
      case CommandType.ADD_EFFECT_STROKE:
        hasVisibleStroke = true;
        if (command.clippedRegionId && defaultColors.has(command.clippedRegionId)) {
          strokeTouchedRegions.add(command.clippedRegionId);
        }
        break;

      case CommandType.ERASE_STROKE:
        break;

      case CommandType.SET_REGION_COLOR:
        if (defaultColors.has(command.regionId)) {
          currentColors.set(command.regionId, command.color);
          currentEffects.delete(command.regionId);
        }
        break;

      case CommandType.SET_REGION_EFFECT:
        if (defaultColors.has(command.regionId)) {
          currentColors.delete(command.regionId);
          currentEffects.set(command.regionId, command.style);
        }
        break;

      case CommandType.CLEAR_PAGE:
        currentColors.clear();
        currentEffects.clear();
        strokeTouchedRegions.clear();
        hasVisibleStroke = false;
        break;

      default:
        break;
    }
  }

  const touchedRegions = new Set(strokeTouchedRegions);
  for (const [regionId, color] of currentColors.entries()) {
    if (color !== defaultColors.get(regionId)) {
      touchedRegions.add(regionId);
    }
  }
  for (const regionId of currentEffects.keys()) {
    touchedRegions.add(regionId);
  }

  const totalProgressRegionCount = defaultColors.size;
  const touchedRegionCount = touchedRegions.size;
  const completionPercent =
    totalProgressRegionCount === 0
      ? 0
      : Math.max(0, Math.min(100, Math.floor((touchedRegionCount * 100) / totalProgressRegionCount)));

  let state = DrawingProgressState.UNTOUCHED;
  if (touchedRegionCount === totalProgressRegionCount && totalProgressRegionCount > 0) {
    state = DrawingProgressState.COMPLETE;
  } else if (touchedRegionCount > 0 || hasVisibleStroke) {
    state = DrawingProgressState.IN_PROGRESS;
  }

  return {
    drawingId: definition.id,
    contentVersion: definition.contentVersion,
    updatedAtEpochMs,
    touchedRegionCount,
    totalProgressRegionCount,
    completionPercent,
    actionCount: (session?.commands || []).length,
    revision: Number(session?.revision) || 0,
    state,
  };
}
