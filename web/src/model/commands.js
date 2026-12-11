import { MAX_UNDOABLE_ACTIONS } from "./constants.js";

export const CommandType = Object.freeze({
  ADD_STROKE: "AddStroke",
  ADD_EFFECT_STROKE: "AddEffectStroke",
  ERASE_STROKE: "EraseStroke",
  SET_REGION_COLOR: "SetRegionColor",
  SET_REGION_EFFECT: "SetRegionEffect",
  CLEAR_PAGE: "ClearPage",
});

export function createEmptyCheckpoint() {
  return {
    revision: 0,
    regionColors: {},
    regionEffects: {},
    strokeTouchedRegionIds: [],
    hasVisibleStroke: false,
  };
}

export function createEmptySession() {
  return {
    revision: 0,
    checkpoint: createEmptyCheckpoint(),
    commands: [],
    redoCommands: [],
  };
}

export function cloneCheckpoint(checkpoint) {
  return {
    revision: checkpoint.revision || 0,
    regionColors: { ...(checkpoint.regionColors || {}) },
    regionEffects: Object.fromEntries(
      Object.entries(checkpoint.regionEffects || {}).map(([k, v]) => [k, { ...v }]),
    ),
    strokeTouchedRegionIds: [...(checkpoint.strokeTouchedRegionIds || [])],
    hasVisibleStroke: Boolean(checkpoint.hasVisibleStroke),
  };
}

export function cloneCommand(command) {
  if (!command) return command;
  switch (command.type) {
    case CommandType.ADD_STROKE:
    case CommandType.ERASE_STROKE:
      return {
        ...command,
        points: command.points.map((pt) => ({ ...pt })),
      };
    case CommandType.ADD_EFFECT_STROKE:
      return {
        ...command,
        points: command.points.map((pt) => ({ ...pt })),
        style: { ...command.style },
      };
    case CommandType.SET_REGION_EFFECT:
      return {
        ...command,
        style: { ...command.style },
      };
    case CommandType.SET_REGION_COLOR:
    case CommandType.CLEAR_PAGE:
    default:
      return { ...command };
  }
}

export function applyCommandToCheckpoint(checkpoint, command, resultingRevision) {
  const next = cloneCheckpoint(checkpoint);
  next.revision = resultingRevision;

  switch (command.type) {
    case CommandType.ADD_STROKE:
    case CommandType.ADD_EFFECT_STROKE:
      if (command.clippedRegionId && !next.strokeTouchedRegionIds.includes(command.clippedRegionId)) {
        next.strokeTouchedRegionIds.push(command.clippedRegionId);
      }
      next.hasVisibleStroke = true;
      return next;

    case CommandType.ERASE_STROKE:
      return next;

    case CommandType.SET_REGION_COLOR:
      next.regionColors[command.regionId] = command.color;
      delete next.regionEffects[command.regionId];
      return next;

    case CommandType.SET_REGION_EFFECT:
      delete next.regionColors[command.regionId];
      next.regionEffects[command.regionId] = { ...command.style };
      return next;

    case CommandType.CLEAR_PAGE:
      return {
        revision: resultingRevision,
        regionColors: {},
        regionEffects: {},
        strokeTouchedRegionIds: [],
        hasVisibleStroke: false,
      };

    default:
      return next;
  }
}

export class ArtworkHistory {
  constructor(maxUndoableActions = MAX_UNDOABLE_ACTIONS) {
    this.maxUndoableActions = maxUndoableActions;
    this.commands = [];
    this.redoCommands = [];
    this.checkpoint = createEmptyCheckpoint();
    this.revision = 0;
  }

  get canUndo() {
    return this.commands.length > 0;
  }

  get canRedo() {
    return this.redoCommands.length > 0;
  }

  restore(session) {
    const safe = session || createEmptySession();
    this.commands = (safe.commands || []).map(cloneCommand);
    this.redoCommands = (safe.redoCommands || []).map(cloneCommand);
    this.checkpoint = cloneCheckpoint(safe.checkpoint || createEmptyCheckpoint());
    this.revision = Number(safe.revision) || 0;
  }

  commitWithCheckpoint(command) {
    this.commands.push(cloneCommand(command));
    this.redoCommands = [];
    this.revision += 1;
    return this.compactAppliedTail();
  }

  undo() {
    if (this.commands.length === 0) return null;
    const cmd = this.commands.pop();
    this.redoCommands.push(cmd);
    this.revision += 1;
    return this.snapshot();
  }

  redo() {
    if (this.redoCommands.length === 0) return null;
    const cmd = this.redoCommands.pop();
    this.commands.push(cmd);
    this.revision += 1;
    return this.snapshot();
  }

  compactAppliedTail() {
    const checkpointDeltas = [];
    while (this.commands.length > this.maxUndoableActions) {
      const oldest = this.commands.shift();
      this.checkpoint = applyCommandToCheckpoint(this.checkpoint, oldest, this.revision);
      checkpointDeltas.push({
        resultingRevision: this.revision,
        command: oldest,
      });
    }
    const redoCapacity = Math.max(0, this.maxUndoableActions - this.commands.length);
    while (this.redoCommands.length > redoCapacity) {
      this.redoCommands.shift();
    }
    return {
      session: this.snapshot(),
      checkpointDeltas,
    };
  }

  snapshot() {
    return {
      revision: this.revision,
      checkpoint: cloneCheckpoint(this.checkpoint),
      commands: this.commands.map(cloneCommand),
      redoCommands: this.redoCommands.map(cloneCommand),
    };
  }
}
