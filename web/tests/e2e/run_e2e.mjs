#!/usr/bin/env node
/**
 * End-to-end automated browser test suite for Attie's Coloring Book (iPad landscape).
 * Runs headless Chrome over CDP using Node 26's native WebSocket (zero external deps).
 */

import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import { createStaticServer } from "../../scripts/serve.mjs";
import { CdpClient } from "./cdp.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webDir = path.resolve(__dirname, "..", "..");

const CHROME_CANDIDATES = [
  "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
  "/Applications/Chromium.app/Contents/MacOS/Chromium",
];
const chromeBin = CHROME_CANDIDATES.find((p) => fs.existsSync(p));
if (!chromeBin) {
  console.error("Google Chrome not found for E2E tests.");
  process.exit(1);
}

const screenshotDir = process.env.E2E_SCREENSHOT_DIR || null;
if (screenshotDir) {
  fs.mkdirSync(screenshotDir, { recursive: true });
}

async function waitForDebuggerUrl(port, timeoutMs = 10000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(`http://127.0.0.1:${port}/json/list`);
      if (res.ok) {
        const targets = await res.json();
        const page = targets.find((t) => t.type === "page" && t.webSocketDebuggerUrl);
        if (page) return page.webSocketDebuggerUrl;
      }
    } catch {
      // Retry
    }
    await new Promise((r) => setTimeout(r, 150));
  }
  throw new Error("Timed out waiting for Chrome DevTools endpoint");
}

function rgbDist(a, b) {
  return Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
}

async function saveScreenshot(cdp, name) {
  if (!screenshotDir) return;
  const { data } = await cdp.send("Page.captureScreenshot", { format: "png" });
  fs.writeFileSync(path.join(screenshotDir, name), Buffer.from(data, "base64"));
}

async function run() {
  const server = createStaticServer(webDir);
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}/`;

  const userDataDir = fs.mkdtempSync(path.join(os.tmpdir(), "attie-e2e-chrome-"));
  const debugPort = 9222 + Math.floor(Math.random() * 500);
  const chrome = spawn(
    chromeBin,
    [
      "--headless=new",
      "--disable-gpu",
      "--no-first-run",
      "--no-default-browser-check",
      `--user-data-dir=${userDataDir}`,
      `--remote-debugging-port=${debugPort}`,
      "--window-size=1180,820",
      "about:blank",
    ],
    { stdio: "pipe" },
  );

  let chromeStderr = "";
  chrome.stderr.on("data", (d) => {
    chromeStderr += String(d);
  });

  const pageErrors = [];
  let cdp = null;

  try {
    const wsUrl = await waitForDebuggerUrl(debugPort);
    cdp = new CdpClient(wsUrl);
    await cdp.connect();

    await cdp.send("Page.enable");
    await cdp.send("Runtime.enable");
    await cdp.send("Network.enable");
    await cdp.send("Emulation.setDeviceMetricsOverride", {
      width: 1180,
      height: 820,
      deviceScaleFactor: 2,
      mobile: true,
      screenOrientation: { type: "landscapePrimary", angle: 90 },
    });

    cdp.on("Runtime.exceptionThrown", (params) => {
      pageErrors.push(params.exceptionDetails?.exception?.description || params.exceptionDetails?.text);
    });

    // 1. Load app & verify catalog + 16 curated drawings (7 custom + 9 kept vectors)
    await cdp.send("Page.navigate", { url: baseUrl });
    await cdp.waitFor(`document.querySelectorAll('.drawing-card').length === 16`, 15000);

    const headerTitle = await cdp.evaluate(`document.querySelector('.app-title')?.textContent`);
    assert.equal(headerTitle, "Attie's Coloring Book");

    // Verify category filtering works (Favorites, Dinosaurs, Things That Go)
    await cdp.evaluate(`document.querySelector('[data-category="Favorites"]').click()`);
    assert.equal(await cdp.evaluate(`document.querySelectorAll('.drawing-card').length`), 5, "Favorites should have 5 custom pages");
    await cdp.evaluate(`document.querySelector('[data-category="Dinosaurs"]').click()`);
    assert.equal(await cdp.evaluate(`document.querySelectorAll('.drawing-card').length`), 1, "Dinosaurs should have Dad & Son T-Rex");
    await cdp.evaluate(`document.querySelector('[data-category="Things That Go"]').click()`);
    assert.equal(await cdp.evaluate(`document.querySelectorAll('.drawing-card').length`), 4, "Things That Go should have 4 pages");
    await cdp.evaluate(`document.querySelector('[data-category="All"]').click()`);
    assert.equal(await cdp.evaluate(`document.querySelectorAll('.drawing-card').length`), 16);

    // 2. Verify Service Worker & full offline precache (48 URLs: 24 shell + 16 drawings + 8 raster PNGs)
    const cacheInfo = await cdp.waitFor(
      `(async () => {
        if (!navigator.serviceWorker) return null;
        await navigator.serviceWorker.ready;
        const cache = await caches.open('atties-coloring-book-v4');
        const keys = await cache.keys();
        return keys.length >= 48 ? { count: keys.length } : null;
      })()`,
      15000,
    );
    assert.ok(cacheInfo.count >= 48, `Expected >= 48 precached URLs, got ${cacheInfo.count}`);
    const offlineText = await cdp.waitFor(
      `document.querySelector('[data-testid="offline-pill"]')?.textContent?.includes('Ready offline')`,
      5000,
    );
    assert.ok(offlineText);

    // Let first visible cards finish rendering previews, then screenshot catalog
    await cdp.waitFor(`document.querySelectorAll('.card-preview-canvas').length >= 8`, 10000);
    await saveScreenshot(cdp, "01-catalog.png");
    console.log("PASS 1: Catalog renders 16 curated drawings (7 custom + 9 vectors) and SW precached all 47 assets.");

    // 3. Open Moon Rocket & verify Canvas rendering + Tap-to-Fill + Clipped Pen Stroke + Eraser + Undo/Redo
    await cdp.evaluate(`document.querySelector('[data-testid="drawing-card-moon_rocket"]').click()`);
    await cdp.waitFor(`Boolean(window.__ATTIE_APP__?.activeWorkspace?.controller?.getCompiledDrawing())`, 10000);

    // Helper inside page to convert drawing coords -> client coords & read pixel RGBA
    const pixelAt = async (dx, dy) =>
      cdp.evaluate(`(() => {
        const ctrl = window.__ATTIE_APP__.activeWorkspace.controller;
        const p = ctrl.getViewportPlacement();
        const px = Math.round((p.left + ${dx} * p.scale) * ctrl.dpr);
        const py = Math.round((p.top + ${dy} * p.scale) * ctrl.dpr);
        const d = ctrl.ctx.getImageData(px, py, 1, 1).data;
        return [d[0], d[1], d[2], d[3]];
      })()`);

    const dispatchCanvasPointer = async (type, dx, dy, opts = {}) =>
      cdp.evaluate(`(() => {
        const ctrl = window.__ATTIE_APP__.activeWorkspace.controller;
        const canvas = ctrl.canvas;
        const rect = canvas.getBoundingClientRect();
        const p = ctrl.getViewportPlacement();
        const clientX = rect.left + p.left + ${dx} * p.scale;
        const clientY = rect.top + p.top + ${dy} * p.scale;
        const ev = new PointerEvent('${type}', {
          bubbles: true,
          cancelable: true,
          pointerId: ${opts.pointerId ?? 1},
          pointerType: '${opts.pointerType ?? "pen"}',
          pressure: ${opts.pressure ?? 0.65},
          button: 0,
          buttons: ${type === "pointerup" ? 0 : 1},
          clientX,
          clientY,
          width: ${opts.width ?? 4},
          height: ${opts.height ?? 4},
        });
        canvas.dispatchEvent(ev);
      })()`);

    // 3a) Tap-to-fill Blue on rocket_body (1024, 1020)
    await cdp.evaluate(`document.querySelector('[data-testid="tool-fill"]').click()`);
    await cdp.evaluate(`document.querySelector('[data-testid="color-blue"]').click()`);
    await dispatchCanvasPointer("pointerdown", 1024, 1020, { pointerType: "pen" });
    await dispatchCanvasPointer("pointerup", 1024, 1020, { pointerType: "pen" });

    const bodyRgb = await pixelAt(1024, 1020);
    assert.ok(rgbDist(bodyRgb, [0x3c, 0x8d, 0xff]) < 15, `Expected Blue fill on rocket body, got ${bodyRgb}`);

    // 3b) Colorable page background with Sparkles + Yellow at (100, 100)
    await cdp.evaluate(`document.querySelector('[data-testid="color-yellow"]').click()`);
    await cdp.evaluate(`document.querySelector('[data-testid="style-sparkle"]').click()`);
    await dispatchCanvasPointer("pointerdown", 100, 100, { pointerType: "pen" });
    await dispatchCanvasPointer("pointerup", 100, 100, { pointerType: "pen" });
    const bgRgb = await pixelAt(120, 120);
    assert.ok(
      rgbDist(bgRgb, [0xff, 0xd4, 0x47]) < 25 || rgbDist(bgRgb, [0xff, 0xfa, 0xd2]) < 25,
      `Expected Yellow/Sparkle background, got ${bgRgb}`,
    );

    // 3c) Strict stay-within-lines clipped Apple Pencil brush stroke:
    // Start inside rocket window (1024, 681), drag way outside into background (300, 681)
    await cdp.evaluate(`document.querySelector('[data-testid="tool-brush"]').click()`);
    await cdp.evaluate(`document.querySelector('[data-testid="style-solid"]').click()`);
    await cdp.evaluate(`document.querySelector('[data-testid="color-red"]').click()`);
    await cdp.evaluate(`document.querySelector('[data-testid="size-thick"]').click()`);

    await dispatchCanvasPointer("pointerdown", 1024, 681, { pointerType: "pen", pressure: 0.85, pointerId: 10 });
    await dispatchCanvasPointer("pointermove", 920, 681, { pointerType: "pen", pressure: 0.85, pointerId: 10 });
    await dispatchCanvasPointer("pointermove", 600, 681, { pointerType: "pen", pressure: 0.85, pointerId: 10 });
    await dispatchCanvasPointer("pointermove", 300, 681, { pointerType: "pen", pressure: 0.85, pointerId: 10 });
    await dispatchCanvasPointer("pointerup", 300, 681, { pointerType: "pen", pressure: 0.85, pointerId: 10 });

    const insideWindowRgb = await pixelAt(960, 681);
    const outsideWindowRgb = await pixelAt(300, 681);
    assert.ok(rgbDist(insideWindowRgb, [0xff, 0x4d, 0x5a]) < 20, `Expected Red stroke inside window, got ${insideWindowRgb}`);
    assert.ok(
      rgbDist(outsideWindowRgb, [0xff, 0x4d, 0x5a]) > 80,
      `Strict clipping failed: stroke leaked outside window (${outsideWindowRgb})`,
    );

    // 3d) Stroke-only eraser: add Red stroke on Blue rocket body, then erase it -> Blue fill remains!
    await dispatchCanvasPointer("pointerdown", 960, 1020, { pointerType: "pen", pressure: 0.7, pointerId: 11 });
    await dispatchCanvasPointer("pointermove", 1080, 1020, { pointerType: "pen", pressure: 0.7, pointerId: 11 });
    await dispatchCanvasPointer("pointerup", 1080, 1020, { pointerType: "pen", pressure: 0.7, pointerId: 11 });
    assert.ok(rgbDist(await pixelAt(1024, 1020), [0xff, 0x4d, 0x5a]) < 20);

    await cdp.evaluate(`document.querySelector('[data-testid="tool-eraser"]').click()`);
    await dispatchCanvasPointer("pointerdown", 960, 1020, { pointerType: "pen", pressure: 0.8, pointerId: 12 });
    await dispatchCanvasPointer("pointermove", 1080, 1020, { pointerType: "pen", pressure: 0.8, pointerId: 12 });
    await dispatchCanvasPointer("pointerup", 1080, 1020, { pointerType: "pen", pressure: 0.8, pointerId: 12 });
    assert.ok(
      rgbDist(await pixelAt(1024, 1020), [0x3c, 0x8d, 0xff]) < 20,
      "Stroke-only eraser should reveal Blue region fill underneath",
    );

    // 3e) Undo & Redo
    await cdp.evaluate(`document.querySelector('[data-testid="undo-btn"]').click()`);
    assert.ok(rgbDist(await pixelAt(1024, 1020), [0xff, 0x4d, 0x5a]) < 20, "Undo should restore erased stroke");
    await cdp.evaluate(`document.querySelector('[data-testid="redo-btn"]').click()`);
    assert.ok(rgbDist(await pixelAt(1024, 1020), [0x3c, 0x8d, 0xff]) < 20, "Redo should re-apply eraser");

    await saveScreenshot(cdp, "02-workspace.png");
    console.log("PASS 2: Fill, Sparkle background, strict clipped Apple Pencil stroke, stroke-only eraser, and Undo/Redo verified on actual pixels.");

    // 4. Parent Gate (3-second hold + larger-number challenge) + Pencil-only mode + PNG export
    const triggerParentHold = async (testId) => {
      await cdp.evaluate(`(() => {
        const el = document.querySelector('[data-testid="${testId}"]');
        const r = el.getBoundingClientRect();
        el.dispatchEvent(new PointerEvent('pointerdown', {
          bubbles: true, cancelable: true, pointerId: 99, pointerType: 'touch',
          clientX: r.left + r.width / 2, clientY: r.top + r.height / 2,
        }));
      })()`);
      await new Promise((r) => setTimeout(r, 3150));
      await cdp.evaluate(`(() => {
        const el = document.querySelector('[data-testid="${testId}"]');
        if (el) el.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, pointerId: 99, pointerType: 'touch' }));
      })()`);
    };

    const solveParentChallenge = async (testWrongFirst = false) => {
      await cdp.waitFor(`Boolean(document.querySelector('[data-testid="parent-challenge-modal"]'))`, 4000);
      if (testWrongFirst) {
        await cdp.evaluate(`(() => {
          const a = document.querySelector('[data-testid="challenge-choice-a"]');
          const b = document.querySelector('[data-testid="challenge-choice-b"]');
          const smaller = Number(a.dataset.value) < Number(b.dataset.value) ? a : b;
          smaller.click();
        })()`);
        const errorVisible = await cdp.evaluate(`!document.querySelector('.modal-error').hidden`);
        assert.equal(errorVisible, true, "Wrong answer should display retry feedback");
      }
      await cdp.evaluate(`(() => {
        const a = document.querySelector('[data-testid="challenge-choice-a"]');
        const b = document.querySelector('[data-testid="challenge-choice-b"]');
        const larger = Number(a.dataset.value) > Number(b.dataset.value) ? a : b;
        larger.click();
      })()`);
    };

    await triggerParentHold("workspace-parent-btn");
    await solveParentChallenge(true);
    await cdp.waitFor(`Boolean(document.querySelector('[data-testid="parent-settings-screen"]'))`, 4000);

    // Toggle Apple Pencil Only ON
    await cdp.evaluate(`document.querySelector('[data-testid="setting-pencil-only"]').click()`);
    await saveScreenshot(cdp, "03-parent-settings.png");

    // Verify PNG export works cleanly
    await cdp.evaluate(`document.querySelector('[data-testid="export-png-btn"]').click()`);
    const exportMsg = await cdp.waitFor(
      `document.querySelector('[data-testid="export-notice"]')?.textContent?.includes('2048 × 1536 PNG')`,
      5000,
    );
    assert.ok(exportMsg, "PNG export should confirm 2048 x 1536 output");

    await cdp.evaluate(`document.querySelector('[data-testid="settings-back-btn"]').click()`);
    await cdp.waitFor(`!document.querySelector('[data-testid="pencil-only-indicator"]').hidden`, 3000);

    // Test Pencil-only enforcement: touch ignored, pen accepted
    await cdp.evaluate(`document.querySelector('[data-testid="tool-brush"]').click()`);
    await cdp.evaluate(`document.querySelector('[data-testid="color-green"]').click()`);
    const revBeforeTouch = await cdp.evaluate(`window.__ATTIE_APP__.activeWorkspace.controller.getSession().revision`);
    await dispatchCanvasPointer("pointerdown", 1640, 475, { pointerType: "touch", pointerId: 30 });
    await dispatchCanvasPointer("pointermove", 1680, 475, { pointerType: "touch", pointerId: 30 });
    await dispatchCanvasPointer("pointerup", 1680, 475, { pointerType: "touch", pointerId: 30 });
    const revAfterTouch = await cdp.evaluate(`window.__ATTIE_APP__.activeWorkspace.controller.getSession().revision`);
    assert.equal(revAfterTouch, revBeforeTouch, "Touch stroke must be rejected when Apple Pencil only mode is enabled");

    await dispatchCanvasPointer("pointerdown", 1640, 475, { pointerType: "pen", pressure: 0.7, pointerId: 31 });
    await dispatchCanvasPointer("pointermove", 1680, 475, { pointerType: "pen", pressure: 0.7, pointerId: 31 });
    await dispatchCanvasPointer("pointerup", 1680, 475, { pointerType: "pen", pressure: 0.7, pointerId: 31 });
    const revAfterPen = await cdp.evaluate(`window.__ATTIE_APP__.activeWorkspace.controller.getSession().revision`);
    assert.equal(revAfterPen, revBeforeTouch + 1, "Pen stroke must be accepted in Apple Pencil only mode");

    // Wait for IndexedDB save to complete
    await cdp.waitFor(`document.querySelector('[data-testid="save-status"]')?.textContent === 'Saved'`, 5000);
    console.log("PASS 3: 3-second Parent Gate, Larger-Number challenge, PNG export, and Apple Pencil-only vs Touch handling verified.");

    // 5. Full Page Reload -> Verify IndexedDB persistence, saved preview, sorted catalog badge, and restored canvas
    await cdp.send("Page.reload", { ignoreCache: false });
    await cdp.waitFor(`document.querySelectorAll('.drawing-card').length === 16`, 15000);

    const firstCardId = await cdp.evaluate(`document.querySelector('.drawing-card')?.dataset.drawingId`);
    assert.equal(firstCardId, "moon_rocket", "Recently colored drawing should be sorted first in catalog");

    const badgeText = await cdp.evaluate(
      `document.querySelector('[data-testid="drawing-card-moon_rocket"] [data-testid="progress-badge"]')?.textContent`,
    );
    assert.match(badgeText, /^\d+%$/, `Expected percentage badge after coloring, got ${badgeText}`);

    // Verify saved thumbnail preview image loaded from IndexedDB
    const hasSavedImg = await cdp.waitFor(
      `Boolean(document.querySelector('[data-testid="drawing-card-moon_rocket"] img.card-preview-img'))`,
      5000,
    );
    assert.ok(hasSavedImg, "Catalog card should display saved preview image from IndexedDB");
    await saveScreenshot(cdp, "04-catalog-after-save.png");

    // Reopen Moon Rocket and verify artwork & settings survived reload
    await cdp.evaluate(`document.querySelector('[data-testid="drawing-card-moon_rocket"]').click()`);
    await cdp.waitFor(`Boolean(window.__ATTIE_APP__?.activeWorkspace?.controller?.getCompiledDrawing())`, 10000);
    const restoredBodyRgb = await pixelAt(1024, 1020);
    assert.ok(rgbDist(restoredBodyRgb, [0x3c, 0x8d, 0xff]) < 15, `Expected Blue body restored after reload, got ${restoredBodyRgb}`);
    const pencilSettingSurvived = await cdp.evaluate(`window.__ATTIE_APP__.settings.pencilOnly === true`);
    assert.equal(pencilSettingSurvived, true, "Parent settings must persist in IndexedDB across reload");
    console.log("PASS 4: IndexedDB persistence (artwork, saved preview, progress badge, settings) survived full reload.");

    // 6. Parent-gated Clear Page
    await triggerParentHold("clear-hold-btn");
    await solveParentChallenge(false);
    await cdp.waitFor(`Boolean(document.querySelector('[data-testid="clear-confirm-modal"]'))`, 4000);
    await cdp.evaluate(`document.querySelector('[data-testid="confirm-clear-btn"]').click()`);
    await cdp.waitFor(`document.querySelector('[data-testid="save-status"]')?.textContent === 'Saved'`, 5000);
    const clearedBodyRgb = await pixelAt(1024, 1020);
    assert.ok(rgbDist(clearedBodyRgb, [0xff, 0xfd, 0xf8]) < 15, `Expected cleared cream body, got ${clearedBodyRgb}`);
    console.log("PASS 5: Parent-gated Clear Page with named confirmation verified.");

    // 7. True Offline Airplane Mode simulation via DevTools Network emulation
    await cdp.send("Network.emulateNetworkConditions", {
      offline: true,
      latency: 0,
      downloadThroughput: 0,
      uploadThroughput: 0,
    });
    await cdp.send("Page.reload", { ignoreCache: false });
    await cdp.waitFor(`document.querySelectorAll('.drawing-card').length === 16`, 15000);
    await cdp.evaluate(`document.querySelector('[data-testid="drawing-card-boeing_737"]').click()`);
    await cdp.waitFor(`Boolean(window.__ATTIE_APP__?.activeWorkspace?.controller?.getCompiledDrawing())`, 10000);
    await saveScreenshot(cdp, "05-boeing737-offline.png");
    console.log("PASS 6: True Offline Airplane Mode reload + opening 737 Airplane (raster lineArt) from Service Worker cache verified.");

    assert.equal(pageErrors.length, 0, `Unexpected page errors: ${pageErrors.join("; ")}`);
    console.log("\nALL E2E BROWSER TESTS PASSED!");
  } catch (err) {
    console.error("E2E FAILURE:", err);
    if (chromeStderr) {
      console.error("Chrome stderr tail:", chromeStderr.slice(-800));
    }
    process.exitCode = 1;
  } finally {
    cdp?.close();
    if (chrome.exitCode === null) {
      const exitPromise = new Promise((resolve) => chrome.once("exit", resolve));
      chrome.kill("SIGTERM");
      await Promise.race([exitPromise, new Promise((r) => setTimeout(r, 2000))]);
    }
    server.close();
    try {
      fs.rmSync(userDataDir, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
    } catch {
      // Ignore transient OS temp cleanup lock
    }
  }
}

run();
