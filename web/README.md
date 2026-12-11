# Attie's Coloring Book (Offline-First iPad Web App / PWA)

An offline-first coloring book built for iPad Safari (with Apple Pencil + finger support), ported from the Android app in this repository with **16 curated coloring pages** (8 custom storybook illustrations + 8 clean vector classics).

## Features

- **16 curated coloring pages** featuring Paddington Bear, Smiling Collie, Stuffed Moose, Classic Sailboat, Ferdinand the Bull, Dad & Son T-Rex, Steam Locomotive, and a Boeing 737 alongside 8 classic vector pages.
- **First-class Apple Pencil support**:
  - High-rate `getCoalescedEvents()` sampling for smooth curves.
  - Automatic palm rejection (ignores resting palm touches while drawing with Pencil and briefly after lifting).
  - Optional gentle pressure sensitivity so light touches stay visible for young hands.
  - Parent Setting for **Apple Pencil only on canvas** (while UI buttons remain finger-tappable).
- **Coloring tools**: Brush, tap-to-fill, stroke-only eraser, colorable background, 12-color palette, 3 brush sizes, and 4 styles (Solid, Linear gradient, Radial gradient, deterministic Sparkles), with optional **stay-within-lines** clipping and 30-step Undo/Redo.
- **Offline & Airplane Mode ready**:
  - Service Worker (`sw.js`) precaches the entire app and all 42 drawing JSONs on first load.
  - IndexedDB auto-saves artwork sessions, thumbnail previews, progress badges (`New`, `%`, `★ Done`), and Parent Settings locally on the iPad.
- **Parent controls**: 3-second hold + larger-number check guards Parent Settings, Clear Page (with named confirmation), and full-resolution PNG export.

---

## 1. Test Locally on Your Mac

From the repository root:

```bash
node web/scripts/serve.mjs
```

Then open **http://localhost:8080** in Chrome or Safari.

---

## 2. Install on an iPad for an Airplane Ride (100% Offline)

Because Safari requires **HTTPS** (or `localhost`) to activate a Service Worker for full Airplane Mode caching, the easiest permanent way to install on your iPad with **$0 Apple fees** is **GitHub Pages** (or any static HTTPS host like Netlify/Cloudflare Pages):

### Recommended: GitHub Pages (Free, Permanent, Works in Airplane Mode)
1. Push your fork to GitHub.
2. In your GitHub repo, go to **Settings → Pages → Build and deployment**.
3. Serve the `web/` folder (e.g., via a quick GitHub Actions Pages workflow or copying `web/` to a `gh-pages` branch).
4. On your iPad, open your `https://<username>.github.io/<repo>/` URL in **Safari**.
5. Wait ~2 seconds until the header pill reads **`✈️ Ready offline`**.
6. Tap the **Share** button (square with arrow) → **Add to Home Screen** → **Add**.
7. Launch **Attie's Coloring** from the Home Screen!

> **Pre-flight check:** Before boarding, turn on **Airplane Mode** on the iPad, open **Attie's Coloring** from the Home Screen, and tap a couple of drawings to confirm everything loads instantly offline.

### Quick Wi-Fi Preview on iPad (Same Network, Online Preview)
When you run `node web/scripts/serve.mjs`, it prints a local Wi-Fi URL like `http://192.168.x.x:8080`. You can open that directly in iPad Safari to test Apple Pencil feel right away (note: Safari only enables Service Worker offline caching over HTTPS, so use HTTPS/GitHub Pages before the flight).

---

## Running Tests & Regenerating Assets

```bash
# Run unit tests (history, effects, progress, parent gate, Apple Pencil pointer logic, all 42 drawings)
node --test web/tests/unit/*.test.mjs

# Run automated headless Chrome iPad E2E tests (canvas pixels, pen/touch, IndexedDB reload, offline mode)
node web/tests/e2e/run_e2e.mjs

# Re-sync drawings or regenerate sw.js + PNG icons after adding new pages
node web/scripts/sync_assets.mjs
node web/scripts/generate_pwa_assets.mjs
```
