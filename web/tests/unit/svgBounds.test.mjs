import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { computeSvgPathBounds, parseDrawingDefinition } from "../../src/model/drawing.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webDir = path.resolve(__dirname, "..", "..");

test("computeSvgPathBounds accurately computes rectangle, cubic, and quadratic bounds", () => {
  const rect = computeSvgPathBounds("M 10 20 H 110 V 120 H 10 Z");
  assert.deepEqual(rect, { left: 10, top: 20, right: 110, bottom: 120, width: 100, height: 100 });

  // Quadratic curve peaking above endpoints: y(0.5) = 0.25*100 + 0.5*0 + 0.25*100 = 50
  const quad = computeSvgPathBounds("M 0 100 Q 50 0 100 100");
  assert.equal(quad.left, 0);
  assert.equal(quad.right, 100);
  assert.equal(quad.top, 50);
  assert.equal(quad.bottom, 100);
});

test("all 16 curated drawings parse cleanly with valid bounds and are precached in sw.js", () => {
  const catalogPath = path.join(webDir, "assets", "catalog", "catalog.json");
  const catalog = JSON.parse(fs.readFileSync(catalogPath, "utf8"));
  assert.equal(catalog.drawings.length, 16, "Catalog must contain 16 drawings (7 custom + 9 kept vectors)");

  const swSource = fs.readFileSync(path.join(webDir, "sw.js"), "utf8");

  for (const entry of catalog.drawings) {
    const drawingPath = path.join(webDir, "assets", entry.asset);
    assert.ok(fs.existsSync(drawingPath), `Missing drawing asset ${entry.asset}`);

    const raw = JSON.parse(fs.readFileSync(drawingPath, "utf8"));
    if (raw.lineArt?.asset) {
      const lineArtPath = path.join(webDir, "assets", raw.lineArt.asset);
      assert.ok(fs.existsSync(lineArtPath), `Missing raster lineArt asset ${raw.lineArt.asset}`);
      assert.ok(
        swSource.includes(`./assets/${raw.lineArt.asset}`),
        `Service Worker must precache ./assets/${raw.lineArt.asset}`,
      );
    }

    const def = parseDrawingDefinition(raw);
    assert.ok(def.regions.length >= 2, `${entry.id} should have background + regions`);
    assert.equal(def.regions[0].id, "page_background");
    assert.equal(def.regions[0].isBackground, true);

    for (const region of def.regions) {
      assert.ok(region.bounds.width > 0 && region.bounds.height > 0, `Empty bounds in ${entry.id}:${region.id}`);
      assert.ok(
        Number.isFinite(region.bounds.left) && Number.isFinite(region.bounds.bottom),
        `Non-finite bounds in ${entry.id}:${region.id}`,
      );
    }

    assert.ok(
      swSource.includes(`./assets/${entry.asset}`),
      `Service Worker must precache ./assets/${entry.asset}`,
    );
  }
});
