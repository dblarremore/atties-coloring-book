import test from "node:test";
import assert from "node:assert/strict";
import { parseDrawingDefinition } from "../../src/model/drawing.js";
import { CommandType, createEmptySession } from "../../src/model/commands.js";
import { DrawingProgressState, calculateProgressSummary } from "../../src/model/progress.js";

const sampleDef = parseDrawingDefinition({
  id: "test_pic",
  title: "Test Pic",
  viewBox: { width: 1000, height: 1000 },
  regions: [
    { id: "r1", path: "M 10 10 H 100 V 100 H 10 Z", defaultColor: "#FFFDF8" },
    { id: "r2", path: "M 200 10 H 300 V 100 H 200 Z", defaultColor: "#FFFDF8" },
  ],
  outlines: [],
});

test("calculateProgressSummary transitions Untouched -> InProgress -> Complete -> Untouched", () => {
  // 3 total regions: page_background, r1, r2
  const untouched = calculateProgressSummary(sampleDef, createEmptySession(), 1000);
  assert.equal(untouched.state, DrawingProgressState.UNTOUCHED);
  assert.equal(untouched.completionPercent, 0);
  assert.equal(untouched.totalProgressRegionCount, 3);

  const partial = calculateProgressSummary(
    sampleDef,
    {
      ...createEmptySession(),
      revision: 1,
      commands: [{ type: CommandType.SET_REGION_COLOR, regionId: "r1", color: "#FF4D5A" }],
    },
    2000,
  );
  assert.equal(partial.state, DrawingProgressState.IN_PROGRESS);
  assert.equal(partial.touchedRegionCount, 1);
  assert.equal(partial.completionPercent, 33);

  const complete = calculateProgressSummary(
    sampleDef,
    {
      ...createEmptySession(),
      revision: 3,
      commands: [
        { type: CommandType.SET_REGION_COLOR, regionId: "page_background", color: "#3C8DFF" },
        { type: CommandType.SET_REGION_COLOR, regionId: "r1", color: "#FF4D5A" },
        {
          type: CommandType.ADD_STROKE,
          points: [{ x: 250, y: 50 }],
          color: "#44C767",
          width: 36,
          clippedRegionId: "r2",
        },
      ],
    },
    3000,
  );
  assert.equal(complete.state, DrawingProgressState.COMPLETE);
  assert.equal(complete.completionPercent, 100);

  const cleared = calculateProgressSummary(
    sampleDef,
    {
      ...createEmptySession(),
      revision: 4,
      commands: [
        { type: CommandType.SET_REGION_COLOR, regionId: "r1", color: "#FF4D5A" },
        { type: CommandType.CLEAR_PAGE },
      ],
    },
    4000,
  );
  assert.equal(cleared.state, DrawingProgressState.UNTOUCHED);
  assert.equal(cleared.completionPercent, 0);
});
