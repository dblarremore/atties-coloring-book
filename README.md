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
- CRC-checked recovery from a truncated final command
- Room-backed `New`, percentage, and completed catalog badges
- Recently updated in-progress drawings sorted before untouched drawings
- Saved-artwork WebP previews displayed in catalog cards
- Persistent stay-within-lines preference using DataStore
- Line art rendered above color
- Host-side catalog validation

Gradient and sparkle effects, parental settings, journal checkpoint
compaction, and the expanded content catalog are planned but not implemented
yet.

## Saved progress

Every completed fill, brush stroke, eraser stroke, clear, undo, or redo queues
an app-private save. Session files use canonical drawing coordinates and are
written to `files/progress/<drawing-id>/session.acbs` using a temporary file,
an `fsync`, and an atomic replacement. Each command record has a CRC32 so a
damaged final record can be discarded while preserving the valid prefix.

After the durable command save finishes, a background renderer generates
`preview-<revision>.webp` at 512×384. Room publishes that path only after the
WebP has been synced and atomically renamed. Catalog cards fall back to the
packaged definition preview while a current saved preview is unavailable.

This is the first persistence layer. The implementation plan's Room catalog
summary and saved preview are now implemented. The append-only journal and
old-command checkpoint compaction are still required before M3 is complete.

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
