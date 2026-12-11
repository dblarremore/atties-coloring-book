import test from "node:test";
import assert from "node:assert/strict";
import {
  PALM_GRACE_MS,
  PointerInputController,
  computeEffectiveStrokeWidth,
} from "../../src/engine/pointerInput.js";

const identityMap = (x, y) => ({ x, y });

test("computeEffectiveStrokeWidth applies gentle pressure curve for Apple Pencil only", () => {
  assert.equal(computeEffectiveStrokeWidth(36, 0.2, "touch", true), 36);
  assert.equal(computeEffectiveStrokeWidth(36, 0.2, "pen", false), 36);

  const light = computeEffectiveStrokeWidth(36, 0.1, "pen", true);
  const medium = computeEffectiveStrokeWidth(36, 0.5, "pen", true);
  const firm = computeEffectiveStrokeWidth(36, 1.0, "pen", true);

  assert.ok(light >= 36 * 0.76, `light stroke ${light} should stay toddler-visible`);
  assert.ok(light < medium && medium < firm);
  assert.ok(firm <= 36 * 1.25);
});

test("PointerInputController enforces Pencil-only mode", () => {
  const events = [];
  const ctrl = new PointerInputController({
    onStart: (pt, type) => {
      events.push({ kind: "start", type, pt });
      return true;
    },
    onMove: (pts, type) => events.push({ kind: "move", type, count: pts.length }),
    onEnd: (_pt, type) => events.push({ kind: "end", type }),
    onCancel: () => events.push({ kind: "cancel" }),
  });

  ctrl.configure({ pencilOnly: true, baseWidth: 36 });

  const touchAccepted = ctrl.handlePointerDown(
    { pointerId: 1, pointerType: "touch", clientX: 50, clientY: 50, pressure: 0.5 },
    identityMap,
    1000,
  );
  assert.equal(touchAccepted, false);
  assert.equal(events.length, 0);

  const penAccepted = ctrl.handlePointerDown(
    { pointerId: 2, pointerType: "pen", clientX: 60, clientY: 60, pressure: 0.7 },
    identityMap,
    1010,
  );
  assert.equal(penAccepted, true);
  assert.equal(events[0].type, "pen");
});

test("PointerInputController rejects palm touches during pen stroke, post-pen grace window, and fast handoff", () => {
  const log = [];
  const ctrl = new PointerInputController({
    onStart: (_pt, type) => {
      log.push(`start:${type}`);
      return true;
    },
    onMove: (pts) => log.push(`move:${pts.length}`),
    onEnd: (_pt, type) => log.push(`end:${type}`),
    onCancel: () => log.push("cancel"),
  });

  // 1) Accidental palm touch lands, then Apple Pencil lands 40ms later -> cancels touch, starts pen
  assert.equal(
    ctrl.handlePointerDown(
      { pointerId: 1, pointerType: "touch", clientX: 100, clientY: 100, pressure: 0.5 },
      identityMap,
      1000,
    ),
    true,
  );
  assert.equal(
    ctrl.handlePointerDown(
      { pointerId: 2, pointerType: "pen", clientX: 200, clientY: 200, pressure: 0.6 },
      identityMap,
      1040,
    ),
    true,
  );
  assert.deepEqual(log, ["start:touch", "cancel", "start:pen"]);

  // 2) Secondary touch while pen is active is rejected
  assert.equal(
    ctrl.handlePointerDown(
      { pointerId: 3, pointerType: "touch", clientX: 300, clientY: 300, pressure: 0.5 },
      identityMap,
      1100,
    ),
    false,
  );

  // 3) Coalesced high-frequency events are extracted on pen move
  ctrl.handlePointerMove(
    {
      pointerId: 2,
      pointerType: "pen",
      clientX: 230,
      clientY: 230,
      pressure: 0.7,
      getCoalescedEvents: () => [
        { clientX: 210, clientY: 210, pressure: 0.65 },
        { clientX: 220, clientY: 220, pressure: 0.68 },
        { clientX: 230, clientY: 230, pressure: 0.7 },
      ],
    },
    identityMap,
  );
  assert.equal(log[log.length - 1], "move:3");

  // 4) Lift pen, then touch within PALM_GRACE_MS is rejected
  ctrl.handlePointerUp(
    { pointerId: 2, pointerType: "pen", clientX: 230, clientY: 230, pressure: 0.7 },
    identityMap,
    1200,
  );
  assert.equal(
    ctrl.handlePointerDown(
      { pointerId: 4, pointerType: "touch", clientX: 120, clientY: 120, pressure: 0.5 },
      identityMap,
      1200 + PALM_GRACE_MS - 50,
    ),
    false,
  );

  // 5) Large contact-area palm touch after grace window is still rejected once pen was seen
  assert.equal(
    ctrl.handlePointerDown(
      { pointerId: 5, pointerType: "touch", clientX: 120, clientY: 120, width: 64, height: 64 },
      identityMap,
      1200 + PALM_GRACE_MS + 100,
    ),
    false,
  );

  // 6) Normal finger touch after grace window is accepted
  assert.equal(
    ctrl.handlePointerDown(
      { pointerId: 6, pointerType: "touch", clientX: 120, clientY: 120, width: 20, height: 20 },
      identityMap,
      1200 + PALM_GRACE_MS + 100,
    ),
    true,
  );
});
