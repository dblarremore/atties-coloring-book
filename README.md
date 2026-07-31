# Avery's Coloring Book

An offline-first Android coloring app designed for the Amazon Fire HD 10
(2023, Fire OS 8 / Android API 30). The implementation follows
[`IMPLEMENTATION_PLAN.md`](IMPLEMENTATION_PLAN.md).

## Current vertical slice

- Forty-eight packaged drawings across eight categories: 42 original vector
  pictures plus six supplied Family coloring pages, including a four-picture
  Robots category
- Lazy drawing-definition loading with an eight-item LRU memory bound
- Custom Android `View`/`Canvas` renderer embedded in Jetpack Compose
- Brush, tap-to-fill, and stroke-only eraser tools
- A colorable page background that always stays behind the picture
- Twelve colors and three brush/eraser sizes
- Solid, linear-gradient, radial-gradient, and deterministic sparkle styles
  for brushes and fills
- Optional strict clipping to the segment selected on pointer down
- Undo and redo with a versioned, replayable command model
- Automatic per-drawing progress restoration, including the redo tail
- CRC-checked recovery from a truncated final journal record
- Room-backed `New`, percentage, and completed catalog badges
- Recently updated in-progress drawings sorted before untouched drawings
- Saved-artwork WebP previews displayed in catalog cards
- Parent settings for stay-within-lines, drawing sounds, immersive mode, and
  default tool/style, persisted with DataStore
- Three-second Parent hold plus randomized larger-number challenge
- Parent-gated page clearing with a named second confirmation
- Parent-gated PNG export through Android's document picker
- Checksummed `.acbbackup` export and staged newer-wins restore
- Line art rendered above color
- Sampled high-resolution raster line art supported consistently in the live
  canvas, saved previews, checkpoints, and PNG exports
- Host-side catalog validation plus a generated 250-entry capacity fixture

## Saved progress

Every completed fill, brush stroke, eraser stroke, clear, undo, or redo is
appended to `files/progress/<drawing-id>/journal.acbj` on a single background
writer. Journal records use canonical drawing coordinates, monotonic
revisions, bounded payloads, and a CRC32. Each append is flushed and synced
before Room publishes the matching catalog summary.

Only the latest 30 actions remain in the undo/redo tail. Older fills collapse
into checkpoint region state, while older brush and eraser commands flatten
into a transparent `stroke-checkpoint-<revision>.webp` capped at 1600 pixels
on its long edge. `session.acbs` stores that checkpoint state and the bounded
tail. After 100 journal records or 4 MiB, the repository syncs and atomically
replaces the checkpoint files, then resets the journal.

Loading replays only complete records, preserves a damaged diagnostic copy,
repairs a torn tail to the valid prefix, and tolerates the overlap created if
the app stops between checkpoint replacement and journal reset. Existing
schema-v1 snapshot-only saves are adopted and migrated automatically.

After the durable command save finishes, a background renderer generates
`preview-<revision>.webp` at 512×384. Room publishes that path only after the
WebP has been synced and atomically renamed. Catalog cards fall back to the
packaged definition preview while a current saved preview is unavailable.

Room catalog summaries, saved previews, append-only journaling, bounded
raster checkpoints, and 30-action undo/redo persistence are implemented.
Emulator and Fire-tablet execution evidence remains intentionally deferred to
the device-validation phase.

Gradient and sparkle commands store both colors and a 64-bit seed. The
interactive canvas, checkpoint renderer, saved preview, undo/redo replay, and
post-restart recovery therefore use the same shader and sparkle placement.
Radial gradients use that seed to reproduce the same subtly offset highlight
center across live drawing, checkpoints, previews, PNG export, and restart.

Parent settings are reached by holding the Parent control for three seconds
and answering which of two two-digit numbers is larger. Clearing a page uses
the same hold and number check, followed by a confirmation naming the drawing.
The gate prevents accidental toddler access; it is not intended as
authentication.

Backups are ZIP-based `.acbbackup` files containing a versioned manifest,
database metadata, parent settings, and the current session, journal, and
checkpoint for each saved drawing. Restore validates bounded entry sizes,
paths, SHA-256 checksums, schemas, replay, and checkpoint dimensions in
staging before replacing progress. Existing drawings with newer timestamps
are kept.

## Build

Requirements:

- Android Studio with Android SDK Platform 37 and Build Tools 37
- JDK 17 or newer (Android Studio's bundled runtime works)
- Python 3, used by the content validator

From Terminal:

```bash
./gradlew check assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install it on a connected Fire tablet with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The manifest intentionally requests no network or storage permissions.

## Importing a raster coloring page

`tools/content-validator/import_raster_template.py` converts the enclosed
white surfaces in a black-and-white PNG into stable closed fill paths while
preserving the supplied PNG as the line-art overlay. This authoring-only tool
requires `opencv-python-headless` and NumPy; neither library is shipped in the
Android app. Always review its optional debug overlay before adding the
generated definition to the catalog.

`tools/content-validator/generate_catalog_expansion.py` reproducibly authors
the 18-picture vector expansion. Pass `--preview-directory` to emit distinct-
color SVGs for region-boundary QA before packaging the generated JSON.
