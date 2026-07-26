# Avery's Coloring Book

An offline-first Android coloring app designed for the Amazon Fire HD 10
(2023, Fire OS 8 / Android API 30). The implementation follows
[`IMPLEMENTATION_PLAN.md`](IMPLEMENTATION_PLAN.md).

## Current vertical slice

- Five packaged drawings in a two-column-or-wider gallery
- Custom Android `View`/`Canvas` renderer embedded in Jetpack Compose
- Brush, tap-to-fill, and stroke-only eraser tools
- Twelve colors and three brush/eraser sizes
- Optional strict clipping to the segment selected on pointer down
- Undo and redo with a versioned, replayable command model
- Automatic per-drawing progress restoration, including the redo tail
- CRC-checked recovery from a truncated final journal record
- Room-backed `New`, percentage, and completed catalog badges
- Recently updated in-progress drawings sorted before untouched drawings
- Saved-artwork WebP previews displayed in catalog cards
- Persistent stay-within-lines preference using DataStore
- Line art rendered above color
- Host-side catalog validation

Gradient and sparkle effects, parental settings, the bounded raster
checkpoint/30-action undo tail, and the expanded content catalog are planned
but not implemented yet.

## Saved progress

Every completed fill, brush stroke, eraser stroke, clear, undo, or redo is
appended to `files/progress/<drawing-id>/journal.acbj` on a single background
writer. Journal records use canonical drawing coordinates, monotonic
revisions, bounded payloads, and a CRC32. Each append is flushed and synced
before Room publishes the matching catalog summary.

`session.acbs` is the atomic checkpoint beneath the journal. The repository
compacts into a synced temporary checkpoint and atomically replaces it after
100 records or 4 MiB, then resets the journal to that checkpoint revision.
Loading replays only complete records, preserves a damaged diagnostic copy,
repairs a torn tail to the valid prefix, and tolerates the overlap created if
the app stops between checkpoint replacement and journal reset. Existing
snapshot-only saves are adopted automatically.

After the durable command save finishes, a background renderer generates
`preview-<revision>.webp` at 512×384. Room publishes that path only after the
WebP has been synced and atomically renamed. Catalog cards fall back to the
packaged definition preview while a current saved preview is unavailable.

Room catalog summaries, saved previews, append-only journaling, and
full-session checkpoint compaction are implemented. M3 still needs the
memory-bounded raster checkpoint that bakes old drawing commands while
retaining the latest 30 undoable actions.

## Build

Requirements:

- Android Studio with Android SDK Platform 37 and Build Tools 37
- JDK 17 or newer (Android Studio's bundled runtime works)
- Python 3, used by the content validator

From Terminal:

```bash
./gradlew test lint assembleDebug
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
