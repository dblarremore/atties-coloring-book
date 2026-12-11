import test from "node:test";
import assert from "node:assert/strict";
import { ArtworkHistory, CommandType } from "../../src/model/commands.js";

test("ArtworkHistory commits, undoes, and redoes up to 30 actions", () => {
  const history = new ArtworkHistory(30);
  assert.equal(history.canUndo, false);
  assert.equal(history.canRedo, false);

  for (let i = 0; i < 30; i += 1) {
    const res = history.commitWithCheckpoint({
      type: CommandType.SET_REGION_COLOR,
      regionId: `r_${i}`,
      color: "#FF4D5A",
    });
    assert.equal(res.checkpointDeltas.length, 0);
  }

  assert.equal(history.snapshot().commands.length, 30);
  assert.equal(history.canUndo, true);
  assert.equal(history.canRedo, false);

  // 31st action compacts oldest into checkpoint
  const res31 = history.commitWithCheckpoint({
    type: CommandType.SET_REGION_COLOR,
    regionId: "r_30",
    color: "#3C8DFF",
  });
  assert.equal(res31.checkpointDeltas.length, 1);
  assert.equal(res31.checkpointDeltas[0].command.regionId, "r_0");
  assert.equal(res31.session.commands.length, 30);
  assert.equal(res31.session.checkpoint.regionColors.r_0, "#FF4D5A");

  // Undo & redo round trip
  const undone = history.undo();
  assert.ok(undone);
  assert.equal(undone.commands.length, 29);
  assert.equal(undone.redoCommands.length, 1);
  assert.equal(history.canRedo, true);

  const redone = history.redo();
  assert.ok(redone);
  assert.equal(redone.commands.length, 30);
  assert.equal(redone.redoCommands.length, 0);

  // New commit clears redo tail
  history.undo();
  assert.equal(history.canRedo, true);
  history.commitWithCheckpoint({ type: CommandType.CLEAR_PAGE });
  assert.equal(history.canRedo, false);
});

test("ArtworkHistory compacts ClearPage into empty checkpoint state", () => {
  const history = new ArtworkHistory(2);
  history.commitWithCheckpoint({
    type: CommandType.SET_REGION_COLOR,
    regionId: "head",
    color: "#FF4D5A",
  });
  history.commitWithCheckpoint({ type: CommandType.CLEAR_PAGE });
  history.commitWithCheckpoint({
    type: CommandType.SET_REGION_COLOR,
    regionId: "body",
    color: "#3C8DFF",
  });
  // head compacted first
  assert.equal(history.snapshot().checkpoint.regionColors.head, "#FF4D5A");

  history.commitWithCheckpoint({
    type: CommandType.SET_REGION_COLOR,
    regionId: "arms",
    color: "#FFD447",
  });
  // ClearPage compacted next, wiping head from checkpoint
  assert.deepEqual(history.snapshot().checkpoint.regionColors, {});
});
