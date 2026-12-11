import test from "node:test";
import assert from "node:assert/strict";
import { createParentChallenge } from "../../src/model/parentGate.js";

test("createParentChallenge generates two distinct two-digit numbers and validates larger", () => {
  for (let i = 0; i < 100; i += 1) {
    const c = createParentChallenge();
    assert.ok(c.first >= 10 && c.first <= 99);
    assert.ok(c.second >= 10 && c.second <= 99);
    assert.notEqual(c.first, c.second);
    assert.equal(c.largerNumber, Math.max(c.first, c.second));
    assert.equal(c.accepts(c.largerNumber), true);
    assert.equal(c.accepts(Math.min(c.first, c.second)), false);
  }
});

test("createParentChallenge avoids infinite loop with constant random source", () => {
  const c = createParentChallenge(() => 0.5);
  assert.notEqual(c.first, c.second);
  assert.equal(c.accepts(c.largerNumber), true);
});
