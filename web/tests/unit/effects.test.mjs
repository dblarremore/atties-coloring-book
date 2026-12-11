import test from "node:test";
import assert from "node:assert/strict";
import { DrawingEffect } from "../../src/model/constants.js";
import {
  StableEffectRandom,
  calculateRadialGradientGeometry,
  computeEffectSeed,
  createArtworkEffectStyle,
  generateFillSparkles,
  generateStrokeSparkles,
  lightenHex,
} from "../../src/engine/effects.js";

test("StableEffectRandom is deterministic and bounded in [0, 1)", () => {
  const a = new StableEffectRandom("12345678901234567");
  const b = new StableEffectRandom("12345678901234567");

  for (let i = 0; i < 50; i += 1) {
    const va = a.nextFloat();
    const vb = b.nextFloat();
    assert.equal(va, vb);
    assert.ok(va >= 0 && va < 1);
  }
});

test("lightenHex produces lighter colors without overflow", () => {
  assert.equal(lightenHex("#000000", 0.5), "#7F7F7F");
  assert.equal(lightenHex("#FFFFFF", 0.72), "#FFFFFF");
  assert.notEqual(lightenHex("#FF4D5A", 0.62), "#FF4D5A");
});

test("radial gradient geometry and sparkles are deterministic across replays", () => {
  const seed = computeEffectSeed({
    drawingId: "friendly_robot",
    scope: "head",
    colorHex: "#3C8DFF",
    effect: DrawingEffect.SPARKLE,
  });
  const style = createArtworkEffectStyle(DrawingEffect.SPARKLE, "#3C8DFF", seed);
  const bounds = { left: 100, top: 100, right: 500, bottom: 400, width: 400, height: 300 };

  const s1 = generateFillSparkles(bounds, style);
  const s2 = generateFillSparkles(bounds, style);
  assert.equal(s1.length, 54);
  assert.deepEqual(s1, s2);
  for (const sp of s1) {
    assert.ok(sp.x >= bounds.left && sp.x <= bounds.right);
    assert.ok(sp.y >= bounds.top && sp.y <= bounds.bottom);
    assert.ok(sp.radius >= 5);
  }

  const rad1 = calculateRadialGradientGeometry(bounds, seed);
  const rad2 = calculateRadialGradientGeometry(bounds, seed);
  assert.deepEqual(rad1, rad2);
  assert.ok(rad1.radius >= 1);

  const pts = [
    { x: 10, y: 10 },
    { x: 50, y: 50 },
    { x: 90, y: 90 },
    { x: 130, y: 130 },
  ];
  assert.deepEqual(
    generateStrokeSparkles(pts, 36, style),
    generateStrokeSparkles(pts, 36, style),
  );
});
