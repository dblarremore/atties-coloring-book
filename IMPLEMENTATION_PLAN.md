# Avery's Coloring Book

## Software design baseline and implementation-plan basis

Offline toddler coloring app for Amazon Fire HD 10 (2023, 13th generation).

> **Recommended implementation:** Native Kotlin Android app with a Jetpack Compose UI shell, a custom Canvas-based drawing surface, versioned vector drawing packages, and crash-safe local progress. The app has no ads, accounts, analytics, or network dependency.

**Document version:** 1.0

**Status:** Implementation baseline

**Prepared:** 25 July 2026

**Target device:** Amazon Fire HD 10 (2023), model KFTUWI

**Target runtime:** Fire OS 8 / Android 11 / API level 30

**Working package:** com.hayesbh.averyscoloringbook

**Primary orientation:** Adaptive; landscape-optimized 16:10 workspace

> **Build goal: a signed APK that can be installed and updated on the tablet with ADB.**

## Planning workflow

Use this document as both the technical contract and the source for the implementation backlog:

1. Create one epic for each milestone M0-M7 in the [implementation sequence](#implementation-sequence).
2. Create one work item for each P0 requirement and each P1 requirement selected for the family release. Preserve the requirement ID in the issue title.
3. Link every work item to one or more critical acceptance scenarios (AT-01 through AT-15).
4. Treat a milestone's exit gate as its completion criterion; attach test output, screenshots, traces, or APK metadata as evidence.
5. Record design changes in `docs/architecture-decisions/` and update this document when an accepted decision changes a requirement, invariant, data format, or budget.

### Milestone planning status

| Milestone | Primary scope | Depends on | Current status |
|---|---|---|---|
| M0 - Device spike | Rendering, clipping, profiling on KFTUWI | None | In progress - build complete; physical device gate pending |
| M1 - Catalog shell | Categories, thumbnails, navigation, 250-item capacity | M0 project baseline | In progress - navigation, recent sorting, and progress badges complete; scale gate pending |
| M2 - Core engine | Brush, fill, eraser, palette, width, undo/redo | M0 | Feature-complete locally - renderer golden and device gates pending |
| M3 - Persistence | Journal, checkpoints, previews, recovery | M2 command model | Implemented locally - journal, bounded checkpoints/tail, Room summaries, previews, recovery, and autosave complete; device evidence deferred |
| M4 - Effects/parent | Gradients, sparkles, settings, gate, export | M2-M3 | Implemented locally - all four styles, parent controls, PNG export, and backup/restore complete; device evidence deferred |
| M5 - Content pipeline | SVG/raster conversion, validation, 24 usability drawings | M0 definition format; M2 renderer | Automated scope complete - validator, authoring routes, and 48 packaged drawings complete; usability evidence deferred |
| M6 - Family content | 100 licensed drawings in 10 categories | M5 | In progress - 48 drawings across eight categories packaged |
| M7 - Release hardening | Signing, backup, migration, full device evidence | M1-M6 | Not started |

### Implementation checkpoint - 25 July 2026 (foundation)

The first runnable vertical slice is now present in the repository:

- Android application module using AGP 9.2.1, Gradle 9.4.1, built-in Kotlin, Jetpack Compose, and Material 3.
- Custom Android `View`/`Canvas` engine using canonical drawing coordinates, cached paths and hit regions, pointer-down region selection, strict clip paths, and line-art-last rendering.
- Five packaged, validator-approved drawings across five categories.
- Adaptive Compose gallery, drawing navigation, brush and fill tools, eight colors, three brush widths, strict/free drawing toggle, and guarded clear action.
- No `INTERNET` or broad storage permission; app backup and device-transfer extraction are disabled.
- Host content validator, three passing viewport unit tests, and a compiled strict-clipping instrumentation pixel test.
- Passing `assembleDebug`, `assembleDebugAndroidTest`, `testDebugUnitTest`, and `lintDebug` builds. The debug APK is produced at `app/build/outputs/apk/debug/app-debug.apk`.

Open gates for this checkpoint:

- Run the strict-clipping instrumentation test on an emulator or connected tablet.
- Install on model KFTUWI and capture M0 memory and frame traces.

### Implementation checkpoint - 25 July 2026 (commands and progress)

The second local implementation slice adds:

- Versioned immutable `AddStroke`, `EraseStroke`, `SetRegionColor`, and `ClearPage` commands using canonical coordinates.
- Deterministic command replay, undo, redo, and redo-tail invalidation after a new action.
- A stroke-only eraser rendered with a clear blend layer; region fills and line art remain intact.
- Twelve curated colors, three shared brush/eraser widths, top-bar Undo/Redo controls, and a visible save indicator.
- Automatic per-drawing save and restore, including undo/redo state, on an application-owned background worker.
- A binary `ACBS` session format with bounded record parsing, per-command CRC32, content version, atomic temp-file replacement, `fsync`, valid-prefix recovery, and preservation of a damaged diagnostic copy.
- Nine passing JVM tests covering viewport placement, history semantics, all command codecs, and truncated-tail recovery.
- Three compiled renderer instrumentation pixel tests for strict clipping, fill undo/redo, and eraser/line-art behavior. Execution is intentionally deferred until an emulator or the Fire tablet is used.

Open gates after this slice:

- Keep physical-device and emulator execution deferred until the device-validation phase.
- Add generated catalog progress previews.
- Replace full-session rewrites with the final append-only journal plus 30-action undo tail and checkpoint compaction.
- Add the remaining parent preferences and settings screen.
- Add gradient and sparkle commands without changing the version-1 command records already shipped.

### Implementation checkpoint - 25 July 2026 (catalog state and settings)

The third local implementation slice adds:

- Room 2.8.4 progress metadata with an exported version-1 schema and no destructive migration fallback.
- A pure completion reducer that derives untouched, in-progress, and complete states from current replayed commands.
- Transaction ordering that writes and syncs the command snapshot before updating the Room row that references it.
- Live catalog progress badges, completion percentages, and recent-first ordering for active drawings.
- Background reconciliation that backfills Room summaries from pre-database `session.acbs` files after an app update.
- Preferences DataStore 1.2.1 for the persistent stay-within-lines setting, including optimistic UI updates.
- Thirteen passing JVM tests and four compiled deferred instrumentation tests, including a Room upsert/Flow test.

Open gates after this slice:

- Add append-only command journaling and checkpoint compaction while retaining the current `ACBS` recovery reader.
- Exercise database, DataStore, renderer, and lifecycle behavior during the deferred emulator/device phase.

### Implementation checkpoint - 25 July 2026 (saved previews)

The fourth local implementation slice adds:

- A shared offscreen renderer that replays region fills, brush strokes, erasures, strict clips, clear commands, and line-art overlays into a 512 × 384 bitmap.
- Lossless WebP previews written with `fsync` and atomic rename after the command snapshot and summary are already durable.
- Revision-specific preview filenames, stale-render suppression, and cleanup of superseded preview revisions.
- Dedicated preview writer and reader executors so preview work cannot block command durability or drawing load.
- Room metadata publication only after the referenced WebP is stable, plus startup backfill for sessions created before previews existed.
- Asynchronous catalog image decoding with definition-only fallback and no network/image-loader dependency.
- Fourteen passing JVM tests and five compiled deferred instrumentation tests, including saved-preview pixel replay.

Open gates after this slice:

- Implement append-only journal records and bounded checkpoint compaction.
- Generate migration/recovery tests that cross snapshot, journal, and checkpoint boundaries.
- Execute renderer and lifecycle tests during the deferred emulator/device phase.

### Implementation checkpoint - 25 July 2026 (append-only progress journal)

The fifth local implementation slice adds:

- Explicit immutable `Commit`, `Undo`, and `Redo` mutations emitted by the same history transitions used by the editor.
- A binary `ACBJ` journal with drawing/content identity, checkpoint revision, bounded records, monotonic resulting revisions, and per-record CRC32.
- A single ordered progress writer that appends and `fsync`s every completed mutation before updating Room or reporting the revision saved.
- Startup replay from the `ACBS` checkpoint, valid-prefix recovery for truncated or corrupt tails, preserved `.damaged` diagnostics, and atomic journal repair.
- Recovery across the checkpoint-reset crash window by ignoring journal records already represented by the newer atomic checkpoint.
- Automatic adoption of existing snapshot-only saves and normalization when packaged content versions advance with stable IDs.
- Full-session checkpoint compaction after 100 journal records or 4 MiB, with the current checkpoint revision published through Room.
- Nineteen passing JVM tests, including mutation codec/replay, torn-tail recovery, revision-gap rejection, and checkpoint-overlap replay.
- Seven compiled deferred instrumentation tests, including repository-level torn-tail recovery and 100-action compaction.

Open gates after this slice:

- Replace the interim full-command `ACBS` checkpoint with the bounded raster/current-region checkpoint while retaining only the latest 30 undoable actions.
- Execute repository, renderer, Room, DataStore, and lifecycle instrumentation during the deferred emulator/device phase.

### Implementation checkpoint - 25 July 2026 (bounded raster checkpoint)

The sixth local implementation slice completes the planned M3 storage model:

- `ACBS` schema 2 checkpoint metadata with backward decoding and automatic migration of schema-1 snapshot-only progress.
- A hard 30-action combined undo/redo window; older applied commands reduce into immutable current-region/progress state.
- A transparent stroke checkpoint capped at 1600 pixels on its long edge, with brush, strict clipping, eraser, and clear commands flattened in canonical drawing coordinates.
- Revision-specific lossless WebP checkpoint files so the previous checkpoint remains recoverable throughout atomic replacement and journal reset.
- Journal replay that deterministically emits missing checkpoint deltas, allowing a process stop before raster compaction to rebuild the exact flattened layer.
- Interactive and saved-preview rendering that draws checkpoint fills/strokes below the bounded command tail and keeps line art above both.
- A two-bitmap repository LRU bound plus one UI-owned copy for the open drawing, avoiding catalog-wide retention of full checkpoint rasters.
- Room publication of the last durable raster checkpoint revision and schema-compatible completion calculation across checkpoint plus tail.
- Twenty-three passing JVM tests, including the 30-step undo boundary, schema-1 decoding, checkpoint state serialization, and journal-driven checkpoint reduction.
- Nine compiled deferred instrumentation tests, including checkpoint pixel replay, interactive checkpoint restoration, torn-tail recovery, 100-action raster compaction, and repository reopen.

Open gates after this slice:

- Execute repository, renderer, Room, DataStore, lifecycle, and 30-minute memory/frame scenarios during the deferred emulator/device phase.
- Continue product functionality with gradient and sparkle commands, then the remaining parent settings.

### Implementation checkpoint - 25 July 2026 (deterministic effects)

The seventh local implementation slice starts M4:

- New `AddEffectStroke` and `SetRegionEffect` commands without changing the payload layout of the existing version-1 solid command types.
- Fully stored primary/secondary colors, effect type, and 64-bit seed for replay-safe linear gradients and sparkles.
- A small version-independent xorshift generator so sparkle positions remain identical across live rendering, undo/redo, restart, checkpoint flattening, and saved previews.
- Linear-gradient brush shaders aligned to saved stroke bounds and region shaders aligned to stable region bounds.
- Sparkle fills clipped to their region and sparkle brush stamps covered by the same strict-region clip as the base stroke.
- Schema-3 checkpoint effect metadata with explicit schema-1 and schema-2 backward-read tests.
- Large Solid, Gradient, and Sparkles controls that style the next brush or fill action; erasing remains effect-independent.
- Completion, clear, undo/redo, journaling, raster compaction, and catalog preview reducers extended for both effect commands.
- Twenty-five passing JVM tests and eleven compiled deferred instrumentation tests, including deterministic sparkle replay, visible gradient variation, and strict sparkle clipping.

Open gates after this slice:

- Add the P1 radial-gradient variant and parent-controlled defaults.
- Add the parent gate, remaining settings, backup/export flow, and their tests.
- Execute effect pixel, lifecycle, and performance scenarios during the deferred emulator/device phase.

### Implementation checkpoint - 26 July 2026 (parent gate and settings)

The eighth local implementation slice completes the parent-control portion of M4:

- A three-second hold control on the catalog and drawing top bars, followed by a randomized larger-number challenge using distinct values from 10 through 99.
- An accessibility long-click action that still requires the number challenge, avoiding a gesture-only dead end for assistive input.
- A parent settings screen for stay-within-lines behavior, gentle drawing sounds, immersive full screen, default tool, and default style.
- DataStore persistence for all five settings, safe defaults, and fallback when an app update encounters an unknown stored enum value.
- Immediate system-bar hide/show behavior for immersive mode and drawing-view sound feedback controlled by the saved preference.
- Default Brush/Fill/Eraser and Solid/Gradient/Sparkles selection whenever a drawing workspace initializes.
- Removal of the stay-within-lines toggle from toddler-facing controls so settings can only change after the parent gate.
- Full-page clearing protected by the three-second hold, the number challenge, and a second confirmation that names the affected drawing.
- Thirty-one passing JVM tests, including parent-challenge invariants and complete settings round-trip coverage.
- Eleven existing instrumentation tests still compile successfully; execution remains deferred to the device-validation phase.

Open gates after this slice:

- Add parent-gated PNG export and `.acbbackup` backup/restore through the Storage Access Framework.
- Add the P1 radial-gradient variant and expand the validated drawing catalog.
- Execute parent-flow, immersive-mode, sound, renderer, lifecycle, and performance scenarios during the deferred emulator/device phase.

### Implementation checkpoint - 26 July 2026 (export, backup, and restore)

The ninth local implementation slice completes the transfer portion of M4:

- Parent-gated 2048-pixel PNG export of the current drawing through Android's Storage Access Framework, using the same deterministic replay renderer as saved previews.
- `.acbbackup` ZIP creation through the system document picker without storage permissions.
- Mandatory `manifest.json`, database export JSON, parent-settings JSON, per-drawing session/journal/checkpoint files, app/schema versions, entry sizes, timestamps, and SHA-256 checksums.
- Bounded import with a 512 MiB archive limit, 1 GiB expanded limit, 128 MiB per-entry limit, 1,024-entry limit, and 500-drawing limit.
- Rejection of absolute/traversal paths, duplicate or unlisted paths, unsafe drawing IDs, unsupported schemas, mismatched database metadata, invalid checksums, excessive expansion, corrupt sessions/journals, failed journal replay, and incompatible checkpoint dimensions.
- Full archive extraction and validation in an internal staging directory before any live progress is considered for replacement.
- Newer-wins merge by drawing ID and saved timestamp, per-drawing atomic directory replacement with rollback, and preservation of unknown drawing IDs for compatibility with other catalog versions.
- A second restore confirmation naming the selected backup; restored settings are written in one DataStore transaction.
- Thirty-eight passing JVM tests, including archive round-trip, traversal, checksum, schema, unlisted-entry, settings restore, journal, checkpoint, and command coverage.
- Thirteen compiled deferred instrumentation tests, including PNG pixel output and repository-to-repository backup/restore with newer-progress preservation.
- Passing catalog validation, debug and minified release APK assembly, and lint with no errors; no network or broad storage permission was added.

Open gates after this slice:

- Add the P1 radial-gradient variant.
- Expand the validated drawing catalog and exercise its scale target.
- Execute document-picker, backup/restore, parent-flow, renderer, lifecycle, and performance scenarios during the deferred emulator/device phase.

### Implementation checkpoint - 26 July 2026 (radial gradients)

The tenth local implementation slice completes the functional scope of M4:

- A fourth Radial style for both brush strokes and region fills alongside Solid, Linear, and Sparkles.
- Radial effect persistence using a new stable effect discriminator while retaining the existing command and effect payload layout for all previously saved actions.
- Fully stored primary/secondary colors and seed; the seed deterministically offsets the radial center within geometry bounds.
- Radius calculation that covers the complete region or padded stroke bounds, keeping the selected color at the perimeter and a lighter highlight near the center.
- Shared shader construction across the interactive canvas, pending-stroke preview, raster checkpoint renderer, catalog preview renderer, PNG export renderer, undo/redo, journal replay, and post-restart recovery.
- Radial selection in toddler-facing style controls and the parent default-style setting, including DataStore and `.acbbackup` settings round trips.
- Forty-one passing JVM tests, including deterministic radial geometry, corner coverage, radial stroke/fill/checkpoint codec coverage, and all prior archive, recovery, command, and settings checks.
- Fifteen compiled deferred instrumentation tests, including deterministic radial falloff and radial stroke checkpoint flattening.
- Passing catalog validation, debug and minified release APK assembly, and lint with no errors.

Open gates after this slice:

- Expand the validated drawing catalog toward the M5 usability set and M1 scale target.
- Execute radial pixel, document-picker, backup/restore, parent-flow, renderer, lifecycle, and performance scenarios during the deferred emulator/device phase.

### Implementation checkpoint - 27 July 2026 (lazy usability catalog)

The eleventh local implementation slice completes the automated portion of
M5 and removes the catalog-wide definition retention that blocked M1 scale:

- Twenty-four original packaged drawings, with four pictures in each of
  Animals, Dinosaurs, Nature, Ocean, Space, and Things That Go.
- Build-blocking validation for drawing identity, version, dimensions, region
  IDs, colors, supported path commands, closed fill regions, and the complete
  24-picture usability set.
- A lightweight startup index that reads only drawing ID, title, category,
  and asset path; complete region and outline paths are loaded off the main
  thread only for visible cards or the selected drawing.
- An eight-definition access-ordered LRU cache, with catalog cards releasing
  their Compose-owned definitions when they scroll out of composition.
- Progress reconciliation that loads definitions only for drawing IDs with
  on-disk progress, instead of parsing every packaged drawing at launch.
- Backup export and restore definition lookups that remain lazy while
  retaining validation and forward-compatible preservation of unknown IDs.
- Friendly per-card and open-drawing failure states so one unreadable
  definition cannot make the catalog unusable.
- A generated 250-drawing, 12-category host fixture that passes the same
  content validator, plus a JVM regression test proving only eight of 250
  accessed definitions remain cached.
- Forty-four passing JVM tests, one passing host capacity test, and fifteen
  compiled deferred instrumentation tests.
- Passing catalog validation, debug APK assembly, and lint with no errors.

Open gates after this slice:

- Review the 24 drawings in the emulator and with toddler/parent users, then
  revise line art and touch targets from observed usability.
- Run the 250-entry catalog on the Fire HD 10 to capture startup, scroll-frame,
  and memory evidence; host tests prove bounded architecture, not device
  performance.
- Grow from the usability set to the 100-drawing family catalog after the
  content style is approved.
- Execute all deferred renderer, document-picker, backup/restore, parent-flow,
  lifecycle, soak, and release-install scenarios during device validation.

### Implementation checkpoint - 31 July 2026 (colorable backgrounds)

The twelfth local implementation slice makes the page around every drawing a
first-class colorable surface:

- Every packaged definition receives a stable synthetic `page_background`
  region spanning its canonical view box; the reserved ID cannot collide with
  authored content.
- Shared geometry compilation subtracts the union of all foreground regions
  from the page, so background taps and strict strokes target only visible
  space around the picture.
- Background solid, linear, radial, and sparkle fills use the existing command
  and persistence formats, including undo/redo, journal replay, backup/restore,
  catalog previews, and PNG export.
- Background brush and eraser strokes use the same strict clip in the live
  canvas and raster checkpoint renderer, preventing them from covering a
  foreground region even after checkpoint compaction.
- The synthetic region is drawn first and omitted from line-art strokes, while
  all authored region and detail outlines remain above every color layer.
- Background activity contributes one surface to progress and completion.
- All 24 definitions advance to content version 2 so older saved sessions are
  normalized through the existing stable-ID migration path.
- Forty-six passing JVM tests, one passing host capacity test, and seventeen
  compiled deferred instrumentation tests.
- Passing catalog validation, debug and minified release APK assembly, and lint
  with no errors.

Open gates after this slice:

- Exercise background fills, effects, strict strokes, undo/redo, restart, and
  export on the Fire HD 10 during the deferred device-validation phase.
- Continue release hardening and visual review of the 24-picture usability set.

### Implementation checkpoint - 31 July 2026 (supplied Family templates)

The thirteenth local implementation slice adds the six supplied coloring
pages without changing or regenerating their visible line art:

- A new Family category containing Two Kids Holding Hands, Frog Mask Fun,
  Seated Siblings, Baby in a Bouncer, Sunglasses with Dad, and Airplane
  Adventure, bringing the packaged catalog to 30 drawings in seven
  categories.
- An authoring-only OpenCV tracer that identifies enclosed white components,
  retains cropped foreground components touching the canvas boundary,
  simplifies their contours into closed Android paths, and emits a colored
  diagnostic overlay for visual QA.
- Between 30 and 115 stable fill surfaces per supplied page, plus the existing
  synthetic colorable page background.
- An optional versioned `lineArt` drawing field that references the original
  PNG and declares its pixel dimensions and multiply blend mode.
- Sampled raster decoding with a 512-pixel catalog-preview bound and
  source-resolution interactive rendering suitable for the Fire HD 10 memory
  budget.
- Multiply-blended line art rendered last in the interactive canvas, generated
  catalog previews, durable saved previews, checkpoint replay, and parent PNG
  export, preserving black outlines while white pixels reveal the coloring
  underneath.
- Build-blocking checks for safe line-art asset paths, PNG type and dimensions,
  view-box agreement, and the supported blend mode.
- Forty-nine passing JVM tests, one passing host capacity/asset test, and
  nineteen compiled deferred instrumentation tests, including raster
  catalog parsing and multiply-blended preview pixels.
- Passing catalog validation, debug and minified release APK assembly, and
  lint with no errors; the unsigned release APK remains under 10 MiB.

Open gates after this slice:

- Exercise all six templates on the Fire HD 10, including small-region hit
  targets, strict clipping, long-session memory, saved preview restore, and PNG
  export.
- Refine automatically traced boundaries only where observed toddler use shows
  a meaningful missed or overly small surface.
- Continue growing the Family catalog toward 100 authorized drawings.

### Implementation checkpoint - 31 July 2026 (broader catalog and Robots)

The fourteenth local implementation slice grows every catalog category and
adds a dedicated Robots category:

- Eighteen new original vector drawings bring the packaged catalog from 30 to
  48 drawings across eight categories.
- Ocean adds Smiling Crab and Seahorse Friend; Animals adds Playful Puppy and
  Sleepy Owl; Space adds Cheerful Astronaut and Little UFO.
- Dinosaurs adds Flying Pterosaur and Spiky Stegosaurus; Nature adds Garden
  Snail and Happy Sun; Things That Go adds City Bus and Rescue Helicopter.
- Family adds Family Picnic and Bedtime Story.
- The new Robots category launches with Friendly Robot, Dancing Robot, Helper
  Robot, and Rover Robot.
- Every new template uses a 2048 × 1536 canonical view box, stable semantic
  region IDs, broad closed touch surfaces, line-art-last rendering, and the
  synthetic colorable background introduced in the prior slice.
- Repeated parts such as wheels, rays, eyes, and robot limbs are intentionally
  grouped into shared multi-part regions where one toddler tap should color
  the set together.
- A reproducible vector authoring script writes all 18 JSON definitions and
  can emit distinct-color SVG previews for geometry and overlap review.
- Packaged validation covers all new paths, colors, IDs, and definitions; a
  host regression locks the 18 unique generated IDs and bounded region counts,
  while an instrumentation regression loads every new definition and verifies
  the 48-drawing/eight-category catalog contract.
- Forty-nine JVM tests and two host authoring/catalog tests pass; twenty
  instrumentation tests compile for deferred device execution.
- Catalog validation, lint with no errors, debug APK assembly, and minified
  release APK assembly all pass; the unsigned release APK remains under
  10 MiB.

Open gates after this slice:

- Review the new templates at full size on the Fire HD 10 and adjust only
  observed small-target or composition issues.
- Continue toward the planned 100 authorized drawings and ten categories.

### Work-item template

```markdown
### <Requirement ID>: <short outcome>

- Milestone:
- Priority:
- Dependencies:
- Design references:
- Acceptance scenarios:

### Implementation

- [ ] Production code
- [ ] Unit or golden tests
- [ ] Fire HD 10 verification
- [ ] Documentation or ADR update

### Acceptance evidence

- Result:
- Artifact or trace:
- Device/Fire OS build:
- Commit:
```

## Document guide

This SDD is the implementation contract for the first family release. It specifies observable behavior, module boundaries, content formats, persistence, performance budgets, verification, and tablet installation. When implementation reveals a conflict, record the decision in an architecture decision record and update this document before changing the contract.

> **Scope convention:** P0 is required for a usable first release, P1 is the next family-ready increment, and P2 is optional. The engine must be capable of a 250-item catalog, while the content plan may grow in stages.

### Revision history

| **Version** | **Date** | **Status** | **Summary** |
|----|----|----|----|
| 1.0 | 25 Jul 2026 | Baseline | Initial comprehensive design for implementation and tablet sideloading. |

### Contents

1. [Executive summary](#executive-summary)
2. [Product definition](#product-definition)
3. [Platform baseline and constraints](#platform-baseline-and-constraints)
4. [Users, experience principles, and journeys](#users-experience-principles-and-journeys)
5. [Functional requirements](#functional-requirements)
6. [UX and interaction specification](#ux-and-interaction-specification)
7. [System architecture](#system-architecture)
8. [Coloring engine design](#coloring-engine-design)
9. [Content model and authoring pipeline](#content-model-and-authoring-pipeline)
10. [Persistence, progress, and recovery](#persistence-progress-and-recovery)
11. [Security, privacy, and child safety](#security-privacy-and-child-safety)
12. [Performance and resource budgets](#performance-and-resource-budgets)
13. [Testing and verification](#testing-and-verification)
14. [Build, signing, and Fire tablet installation](#build-signing-and-fire-tablet-installation)
15. [Delivery plan, risks, and definition of done](#delivery-plan-risks-and-definition-of-done)
16. [Appendices](#appendices)

## Executive summary

Avery's Coloring Book is a private, offline Android application optimized for a toddler using a 2023 Amazon Fire HD 10. The child chooses a category and drawing, colors with a brush or tap-to-fill tool, selects large color/thickness/effect controls, and can resume every drawing exactly where it was left. A parent controls settings, backup, content import, and destructive actions.

The core technical choice is a segmented drawing format. Every fillable area is a closed vector path with a stable region ID, while line art is a separate vector or packaged raster overlay. In stay-within-lines mode, a stroke is assigned to the region touched at pointer-down and rendered through that region's clip path. Runtime behavior remains deterministic and avoids pixel flood-fill; raster coloring pages are traced into paths by an authoring-time tool and visually reviewed before packaging.

> **Release strategy:** Prove the engine with 24 drawings in 6 categories, then reach a family release of 100 authorized drawings in 10 categories. Test catalog performance with 250 synthetic entries so adding art does not require an architectural change.

### Success measures

- A toddler can open the app, choose a picture, make a visible mark, undo it, and return to the catalog without adult instruction.

- Every completed action is recovered after app backgrounding, force-stop, or a simulated truncated journal write.

- Brush feedback remains visually immediate on the target Fire HD 10 during a 30-minute stress session.

- Stay-within-lines mode never paints outside the selected region except beneath the final outline anti-alias fringe.

- A signed release APK installs with ADB, and an update signed by the same key preserves all progress.

- The release manifest contains no INTERNET, advertising ID, contacts, location, camera, or microphone permission.

## Product definition

### Goals

- Provide a calm, forgiving, offline coloring experience with large touch targets and minimal reading.

- Support freehand coloring, tap-to-fill, solid colors, gradients, sparkles, multiple thicknesses, erasing, undo, and redo.

- Allow a parent to switch between free drawing and strict region clipping.

- Preserve independent progress and a live preview for every drawing.

- Scale the catalog by adding validated content packages instead of changing application code.

- Run reliably within the target device's 128 MB default heap without requesting largeHeap.

- Produce a reproducible, signed APK that can be sideloaded and updated on the family's tablet.

### Non-goals for the first release

- Cloud accounts, cloud sync, social sharing, leaderboards, chat, ads, subscriptions, or in-app purchases.

- On-device generative AI, camera-based drawing capture, handwriting recognition, or multiplayer drawing.

- A full vector editor for creating new line art on the tablet.

- Support for Fire OS versions below 8 or phones smaller than a 7-inch tablet.

- Amazon Appstore publication; the architecture allows it later, but the first delivery is a privately signed APK.

- Animated GPU shaders as a dependency for correctness. Sparkles are deterministic static marks in P0/P1; subtle animation is P2.

### Catalog content plan

| **Stage** | **Drawing count** | **Categories** | **Purpose** |
|----|----|----|----|
| Engine prototype | 8 | 3 | Validate path clipping, persistence, and device performance. |
| Usability build | 24 | 6 | Toddler/parent testing and content-authoring feedback. |
| Family release | 100 | 10 | Large everyday catalog with saved progress on every item. |
| Capacity test | 250 synthetic | 12 | Verify catalog scrolling, indexing, storage, and startup. |

Suggested categories are Animals, Dinosaurs, Vehicles, Ocean, Space, Nature, Food, Shapes, Fantasy, and Seasonal. All artwork must be original, public domain, or licensed for the intended distribution.

## Platform baseline and constraints

The following device facts are the performance and compatibility baseline, verified against Amazon's developer documentation on 25 July 2026. Source identifiers are listed in the appendix.

| **Constraint** | **Verified target value** | **Design implication** |
|----|----|----|
| Device | Fire HD 10 (2023), 13th Gen; KFTUWI \[S1\] | Use the physical tablet as the release gate. |
| Display | 10.1 in; 1920 x 1200; 16:10; 224 PPI \[S1\] | Landscape workspace, adaptive layout, 64 dp minimum child targets. |
| CPU/GPU | 2 x A76 + 6 x A55; ARM G52; OpenGL ES 3.2 \[S1\] | Android Canvas is sufficient; avoid a game engine. |
| Memory | 3 GB RAM; 128 MB default app heap \[S1\] | Cap bitmaps/caches; no largeHeap; stream and checkpoint. |
| Touch | Five simultaneous touch points \[S1\] | Track one drawing pointer; reserve multi-touch for optional zoom. |
| OS | Fire OS 8; Android 11; API 30 \[S1\]\[S2\] | minSdk 30; test feature parity on hardware. |
| Services | Google services unavailable on Fire OS \[S2\] | No Play Services, Firebase, Play Billing, or Google sign-in. |
| Storage | 32/64 GB internal; microSD up to 1 TB \[S1\] | Keep critical state internal; use SAF for explicit export/import. |

> **SDK baseline:** Set minSdk = 30. Baseline compileSdk/targetSdk = 37 with Android Gradle Plugin 9.2.x, Gradle 9.4.1, and JDK 17 as of this document date. Pin exact stable versions in libs.versions.toml at project creation; do not accept dependency upgrades during the MVP unless they fix a blocking defect. \[S9\]\[S10\]

### Compatibility principles

- Use AndroidX libraries that run locally; their Maven origin does not imply a Google service dependency at runtime.

- Declare only android.permission.VIBRATE if haptics are used and hardware supports them. Do not declare INTERNET.

- Use app-specific internal files and Room for progress; no broad storage permission is required. \[S5\]\[S6\]

- Use the Storage Access Framework only after a parent explicitly chooses Export, Import, or Backup.

- Support both arm64-v8a and armeabi-v7a only if native code is introduced. The proposed implementation is Kotlin-only and needs no ABI split.

- Treat Fire OS feature parity as something verified on KFTUWI, not inferred solely from an Android emulator.

## Users, experience principles, and journeys

### Primary user: toddler

The child may not read, may rest a palm on the screen, may tap repeatedly, and may leave the app unexpectedly. The interface therefore prioritizes visual recognition, immediate feedback, forgiveness, and the absence of irreversible actions.

### Secondary user: parent or caregiver

The adult installs and updates the app, changes stay-within-lines behavior, manages content and backups, and recovers from errors. Parent actions may use text and denser controls, but must be behind an age gate.

### Experience principles

- One obvious action per screen: choose a picture in the catalog; color it in the workspace.

- No dead taps: every enabled control gives visible state feedback within 100 ms.

- No punishment: undo is always available, leaving always saves, and accidental taps cannot delete work.

- Prefer icons plus shape/color previews; use short labels only as reinforcement.

- Keep child controls at least 64 dp, with 12 dp separation and no tiny overflow menus.

- Use low-motion transitions and optional sound; never use flashing or reward loops that block coloring.

### Core child journey

1.  Launch directly into the category catalog; show recent drawings first if progress exists.

2.  Tap a category tile, then a drawing thumbnail. The thumbnail visibly indicates untouched, in progress, or completed.

3.  Open the coloring workspace with Brush selected, a cheerful default color, medium thickness, and the entire drawing fitted.

4.  Draw or switch to Fill. If strict mode is enabled, marks stay inside the first region touched.

5.  Use Undo/Redo as needed. The app saves after every completed action without showing a blocking dialog.

6.  Tap Home. The catalog immediately displays the updated preview and progress badge.

### Core parent journey

1.  Long-press the Parent control for three seconds and answer a randomized two-number comparison, or enter the optional four-digit parent PIN.

2.  Change stay-within-lines, sound, immersive mode, default tool, zoom availability, and backup settings.

3.  Import a validated content pack, export a progress backup, or clear one drawing after an explicit confirmation.

4.  Exit parent mode; child controls return to their simplified layout.

## Functional requirements

Acceptance is based on observable behavior. P0 requirements are mandatory for the first usable build; P1 completes the family release; P2 may be deferred without changing saved-data compatibility.

| **ID** | **Priority** | **Requirement** | **Acceptance signal** |
|----|----|----|----|
| FR-CAT-001 | P0 | Show an offline category catalog with thumbnail, title, and item count. | Cold start works in airplane mode. |
| FR-CAT-002 | P0 | Show recent/in-progress drawings before untouched items. | Most recent progress appears within 1 s. |
| FR-CAT-003 | P0 | Show untouched, in-progress, and complete state per drawing. | State survives force-stop/relaunch. |
| FR-CAT-004 | P1 | Allow parent-managed favorites without typing. | Favorite filter is deterministic and persistent. |
| FR-CAT-005 | P0 | Index at least 250 catalog entries without loading full artwork. | Capacity catalog scroll passes performance test. |
| FR-DRW-001 | P0 | Draw continuous freehand strokes from touch input. | No visible gaps at normal toddler speed. |
| FR-DRW-002 | P0 | Tap a fillable region to apply the active fill style. | Only the selected region changes. |
| FR-DRW-003 | P0 | Offer at least 12 curated colors and 3 visual thickness presets. | Active choices remain visibly selected. |
| FR-DRW-004 | P0 | Undo and redo at least the latest 30 completed actions. | Result matches deterministic replay. |
| FR-DRW-005 | P0 | Erase strokes without removing line art. | Outline remains intact after erase. |
| FR-DRW-006 | P0 | Keep line art above fills, effects, and strokes. | Black edges remain crisp at all times. |
| FR-DRW-007 | P1 | Support solid, linear-gradient, radial-gradient, and sparkle styles. | Styles render consistently after reload/export. |
| FR-DRW-008 | P1 | Clear a region or full page only through a parent-gated confirmation. | Child controls cannot invoke deletion. |
| FR-DRW-009 | P0 | Treat visible page space behind the drawing as a colorable background surface. | Fill/effects and strict strokes color the background without covering foreground regions. |
| FR-LIN-001 | P0 | Provide a persistent stay-within-lines setting. | Setting applies to new strokes immediately. |
| FR-LIN-002 | P0 | In strict mode, bind a stroke to the region hit at pointer-down and clip every segment. | Crossing an outline produces no outside pixels. |
| FR-LIN-003 | P0 | In free mode, allow a stroke to cross region boundaries. | Same gesture visibly crosses outlines. |
| FR-SAV-001 | P0 | Journal each completed action and save on lifecycle stop. | Last completed action survives force-stop. |
| FR-SAV-002 | P0 | Resume region styles, strokes, erasures, undo tail, and completion. | Reloaded image is pixel-equivalent within tolerance. |
| FR-SAV-003 | P0 | Generate a progress preview for the catalog. | Preview updates within 1 s of leaving workspace. |
| FR-SAV-004 | P0 | Recover from an incomplete journal tail or missing preview. | Drawing opens; bad tail is ignored and repaired. |
| FR-SAV-005 | P1 | Export/import a parent-gated .acbbackup file. | Round trip preserves all compatible progress. |
| FR-SAV-006 | P1 | Export a finished drawing to a parent-selected PNG destination. | No broad storage permission is requested. |
| FR-SET-001 | P0 | Protect settings and destructive actions with a parent gate. | Toddler test cannot open settings accidentally. |
| FR-SET-002 | P0 | Persist sound, immersive mode, strict mode, and default tool. | Settings survive restart and app update. |
| FR-UX-001 | P0 | Use child touch targets \>=64 dp and avoid text-only tool icons. | Layout audit passes on 1920 x 1200. |
| FR-UX-002 | P0 | Autosave and return home without blocking confirmation dialogs. | Home transition completes in \<=300 ms. |
| FR-UX-003 | P0 | Handle system back and lifecycle changes without data loss. | Back/home/lock stress sequence passes. |
| FR-CNT-001 | P0 | Load versioned drawing definitions with stable drawing/region IDs. | Validator rejects missing/duplicate IDs. |
| FR-CNT-002 | P0 | Reject invalid or oversized content before it reaches runtime. | Build/import validation reports actionable errors. |
| FR-CNT-003 | P1 | Import signed or checksum-verified local content packs. | Corrupt pack is rejected without altering catalog. |
| FR-PRV-001 | P0 | Operate without network, accounts, ads, telemetry, or PII. | Manifest/network inspection confirms zero requests. |
| FR-ACC-001 | P0 | Expose parent controls to accessibility services with labels and state. | TalkBack audit covers all parent screens. |
| FR-ERR-001 | P0 | Show a friendly fallback card for unavailable/corrupt artwork. | Catalog remains usable and repair is parent-gated. |

### Requirement planning map

| Requirement group | Owning milestone | Primary verification |
|---|---|---|
| FR-CAT-* | M1; favorites finalized in M4 | AT-01, AT-09 |
| FR-DRW-* | M2; effects and destructive actions finalized in M4 | AT-02 through AT-05, AT-14 |
| FR-LIN-* | M0 spike, production implementation in M2 | AT-02, AT-03 |
| FR-SAV-* | M3; backup/export finalized in M4 and hardened in M7 | AT-04, AT-06 through AT-08, AT-11, AT-12 |
| FR-SET-* | M4 | AT-08, AT-15 |
| FR-UX-* | M1-M4 as their owning screens are built | AT-08, AT-14, AT-15 |
| FR-CNT-* | Definition contract in M0; pipeline and import in M5 | AT-09, AT-10 |
| FR-PRV-* | Enforced continuously; release gate in M7 | AT-01, AT-13 |
| FR-ACC-* | M4; release audit in M7 | Parent-screen accessibility audit |
| FR-ERR-* | M1 runtime fallback; M5 validator integration | AT-07, AT-10 |

## UX and interaction specification

![Landscape coloring workspace wireframe](docs/assets/sdd/wireframe.png)

_Figure 1. Landscape-optimized workspace; portrait uses the same controls in collapsible bottom sheets._

### Catalog screen

- Top row: Recent, All, and large category tiles; no search box in child mode.

- Drawing cards: 2-4 columns depending on width, 4:3 preview, short title, progress ring, and completed star.

- Only thumbnail-sized images are decoded. Full path data is loaded after a drawing is selected.

- A long press on a drawing has no destructive behavior. Parent mode adds Favorite, Export, and Reset.

- If a content item fails validation, show a neutral puzzle-piece placeholder; do not crash or leave a blank screen.

### Coloring workspace

- Top bar: Home, drawing title, save indicator, Undo, Redo, and Parent. Home saves and returns immediately.

- Left rail: Brush, Fill, Eraser, and Effects. The active tool uses color plus a thick selection ring.

- Right rail: large swatches, three stroke previews, and effect choices. Swatches remain reachable without scrolling for the base palette.

- Center: fitted 4:3 drawing surface with a neutral, colorable paper background. The child can color immediately after load.

- Optional two-finger pan/zoom is disabled by default. If enabled by a parent, one-finger input always colors and two-finger input only transforms.

- Ignore additional pointers while a drawing stroke is active to avoid palm/pinch corruption.

### Tool behavior

| **Tool** | **Pointer-down** | **Move** | **Pointer-up / tap** |
|----|----|----|----|
| Brush | Hit-test region if strict; start smoothed path. | Append coalesced points; draw preview. | Commit AddStroke command and journal it. |
| Fill | Hit-test topmost region. | No drag action. | Commit SetRegionStyle if a region was hit. |
| Eraser | Start clear stroke; region-clip if strict. | Clear stroke-raster pixels. | Commit EraseStroke command. |
| Effects | Select effect; no drawing by itself. | N/A | Next brush/fill command uses selected effect. |

### Parent gate and destructive actions

Default gate: hold Parent for three seconds, then tap the larger of two numbers from 10-99. A parent may instead configure a four-digit PIN. This is an accidental-use barrier, not an authentication system. Reset, import, and restore require a second confirmation that names the affected drawing or backup.

### Accessibility and comfort

- Do not encode selected state by color alone; use border, check, scale, and content description.

- Respect system font scale on parent screens while keeping the canvas controls usable.

- Offer sound off by default or remembered, with no startling effects and no repeated reward loop.

- Avoid rapid flashing, strong parallax, or mandatory animation. Respect reduced-motion settings where available.

- Maintain 4.5:1 text contrast in parent UI and 3:1 for large labels; art colors are creative content, not status indicators.

## System architecture

![Layered runtime architecture and offline content toolchain](docs/assets/sdd/architecture.png)

_Figure 2. Layered runtime architecture and offline content toolchain._

### Architecture style

Use a single Android application module for the first release, organized by feature and layer. The UI follows unidirectional data flow: composables send events to ViewModels, ViewModels execute use cases, repositories expose Flows, and immutable UI state returns to the screen. The drawing surface is an Android custom View embedded in Compose with AndroidView so low-level Canvas and MotionEvent behavior remains explicit.

### Technology decisions

| **Decision** | **Choice** | **Reason / consequence** |
|----|----|----|
| Language/platform | Kotlin, native Android | Smallest platform gap for Fire OS; direct Canvas, storage, and ADB tooling. |
| UI | Jetpack Compose + Material 3 | Fast adaptive UI development; no Google service required at runtime. |
| Drawing surface | Custom View + android.graphics.Canvas | Predictable pointer dispatch, clipPath, bitmap reuse, and profiling. |
| Rendering | Hardware Canvas with reusable offscreen bitmap | Meets effects needs without Unity/OpenGL engine overhead. |
| State | ViewModel + StateFlow + reducer | Testable state transitions and lifecycle survival. |
| Structured data | Room 2.8.x | Compile-time query checks and migrations; store metadata, not large bitmaps. \[S5\]\[S11\] |
| Preferences | DataStore Preferences 1.2.x | Asynchronous persistent settings; no SharedPreferences races. \[S8\] |
| Files | Internal app-specific storage | No permission; private and reliable while installed. \[S6\] |
| Content | Build-time SVG conversion or raster tracing -\> versioned drawing JSON | Stable fill IDs and a simple runtime parser; preserve packaged source line art and reject invalid art early. |
| Dependency injection | Manual AppContainer | Avoid unnecessary framework/plugin complexity for one app module. |
| Networking | None; omit INTERNET permission | Privacy, reliability, and Fire compatibility. |

### Modules and responsibilities

| **Package** | **Primary types** | **Responsibility** |
|----|----|----|
| app | ColoringApplication, AppContainer | Dependency creation, process lifecycle, database, dispatchers. |
| ui.catalog | CatalogScreen, CatalogViewModel | Category filters, previews, open-drawing events. |
| ui.drawing | DrawingScreen, DrawingViewModel | Toolbar state, parent gate, surface lifecycle. |
| engine | DrawingSurface, Renderer, HitTester | Pointer input, transforms, clipping, rasterization, export replay. |
| domain | DrawingDefinition, DrawingCommand, ToolStyle | Pure models and reducers; no Android UI dependency where practical. |
| data.catalog | CatalogRepository, DefinitionParser | Index packaged/imported content and lazily load definitions. |
| data.progress | ProgressRepository, JournalCodec | Atomic state, checkpoint, preview, recovery, backup. |
| data.settings | SettingsRepository | DataStore-backed parent/child preferences. |
| contentvalidator | Host-side script/tool | Convert/validate SVG, render debug overlays, generate catalog index. |

### Core interfaces

Representative contracts; names may change, responsibilities may not.

```kotlin
interface CatalogRepository {
    fun observeCatalog(): Flow<Catalog>
    suspend fun loadDefinition(drawingId: DrawingId): DrawingDefinition
}

interface ProgressRepository {
    fun observeSummaries(): Flow<Map<DrawingId, ProgressSummary>>
    suspend fun open(drawingId: DrawingId): RecoveredSession
    suspend fun append(drawingId: DrawingId, command: DrawingCommand)
    suspend fun checkpoint(drawingId: DrawingId, state: DrawingState)
    suspend fun exportBackup(destination: Uri)
}

interface DrawingRenderer {
    fun attach(definition: DrawingDefinition, recovered: DrawingState)
    fun render(canvas: Canvas, viewport: IntSize)
    fun apply(command: DrawingCommand): DirtyRect
    suspend fun renderExport(widthPx: Int, heightPx: Int): Bitmap
}
```

## Coloring engine design

![Per-frame rendering stack](docs/assets/sdd/render_stack.png)

_Figure 3. Draw order and persistence boundary._

### Coordinate system and viewport

- Author every drawing in a canonical 2048 x 1536 (4:3) viewBox; allow another viewBox only when declared explicitly.

- Compute one uniform scale and translation to fit the viewBox in the available viewport; retain the inverse Matrix for hit testing.

- Store all command points in canonical coordinates, not pixels, so progress survives orientation, density, and export size changes.

- The interactive stroke bitmap matches the visible drawing viewport and is capped at 1600 px on its long edge.

- Export replays state at 2048 x 1536 in a temporary bitmap after evicting catalog thumbnails and reusable scratch buffers.

### Region representation and hit testing

Each authored fillable segment is a closed Android Path with a stable region ID, explicit zIndex/hitOrder, fill rule, bounds, and progress flag. At load, the engine prepends a reserved `page_background` region and subtracts the union of all authored regions from its view-box rectangle. PathParser converts pathData and a HitTester creates integer Regions inside the canonical clip bounds. A pointer coordinate is inverse-transformed, candidates are filtered by bounding box, then tested from highest hitOrder to lowest. For nested shapes, explicit hitOrder wins; area heuristics are not part of correctness.

Hit-test sketch.

```kotlin
fun regionAt(screenPoint: Offset): RegionId? {
    val p = inverseViewportMatrix.map(screenPoint)
    return hitOrderedRegions.firstOrNull { region ->
        region.bounds.contains(p.x, p.y) &&
            region.integerRegion.contains(p.x.roundToInt(), p.y.roundToInt())
    }?.id
}
```

### Stay-within-lines algorithm

1.  On ACTION_DOWN, map the pointer to canonical coordinates and resolve regionId. If no region is hit in strict mode, consume the gesture but create no command.

2.  Create a PendingStroke containing regionId, tool style, deterministic seed, and the first point.

3.  On ACTION_MOVE, consume historical/coalesced points, reject points closer than the resampling threshold, and smooth with a quadratic midpoint path.

4.  For preview and commit, save Canvas state, apply the viewport Matrix, clipPath(region.path) when strict, draw the stroke, and restore.

5.  On ACTION_UP, serialize a single command. Overlay line art is rendered after the stroke, hiding minor anti-alias seams at boundaries.

6.  If strict mode is off, regionId is null and no clip is applied. Changing the setting affects new commands only; old marks are not rewritten.

> **Invariant:** In strict mode, a completed stroke may affect pixels only inside the clip path selected at pointer-down. The stroke does not jump to a neighboring region when the pointer crosses an outline.

### Brush and effect model

| **Style** | **Stored parameters** | **Rendering rule** |
|----|----|----|
| Solid brush | ARGB color, width, alpha, cap/join | Round cap/join Paint; smoothed Path. |
| Gradient brush | Two colors, direction, width, seed | LinearGradient in canonical coordinates along stroke bounds. |
| Sparkle brush | Base color, density, radius, seed | Deterministic star/dot stamps sampled along path; static after commit. |
| Solid fill | Region ID, ARGB color | drawPath with solid Paint. |
| Linear/radial fill | Region ID, colors, angle/center/radius | Shader clipped by region path. |
| Sparkle fill | Region ID, base style, density, seed | Fill base then deterministic stamps clipped to region. |
| Eraser | Width, points, optional region ID | BlendMode.CLEAR on stroke bitmap only; never on outline. |

Seeds derive from a saved 64-bit command seed, not from wall-clock time during replay. Thus resume, undo/redo, preview, and PNG export produce the same sparkle placement.

### Command and undo model

- DrawingCommand is a versioned sealed hierarchy: AddStroke, EraseStroke, SetRegionStyle, ClearRegion, ClearPage, and RestoreState.

- Commands are immutable. A reducer applies them to DrawingState and records the minimal inverse data needed for the undo tail.

- Keep 30 committed commands/inverses in memory and persistence. Redo is cleared when a new command follows an undo.

- When the journal exceeds 100 commands or 4 MB, bake commands older than the 30-action tail into the stroke checkpoint and current region-style state.

- Undo re-renders the checkpoint plus the remaining tail. Do not retain 30 full-screen bitmap copies.

### Rendering invalidation and threading

- Pointer handling and visible Canvas mutation occur on the main thread.

- Parsing, journal I/O, thumbnail decode, preview compression, backup, and export preparation run on bounded Dispatchers.IO/Default work.

- Each command reports a dirty rectangle inflated by brush radius and effect size; invalidate only that rectangle when practical.

- Never allocate Paint, PathEffect, Shader arrays, or temporary bitmaps in onDraw. Pool or recreate only when style changes.

- If frame time degrades, reduce live sparkle preview density first; committed output remains deterministic at the saved quality level.

## Content model and authoring pipeline

### Runtime package

Authoring normally starts with SVG because illustrators can edit and inspect it,
but runtime does not parse arbitrary SVG. Existing black-and-white PNG coloring
pages use an authoring-only contour tracer that emits the same closed region
paths while retaining the original PNG as a multiply-blended overlay. Built-in
packages live in assets; parent-imported packages are copied to app-specific
storage only after full validation.

Drawing definition example (abbreviated).

```json
{
  "schemaVersion": 1,
  "id": "animals.friendly_lion.001",
  "contentVersion": 3,
  "title": "Friendly Lion",
  "categoryIds": ["animals"],
  "viewBox": [0, 0, 2048, 1536],
  "lineArt": {
    "asset": "line_art/animals.friendly_lion.001.png",
    "width": 2048,
    "height": 1536,
    "blendMode": "multiply"
  },
  "thumbnail": "thumbnails/animals.friendly_lion.001.webp",
  "regions": [
    {
      "id": "mane",
      "zIndex": 10,
      "hitOrder": 10,
      "pathData": "M ... Z",
      "fillRule": "EVEN_ODD",
      "defaultColor": "#FFF8E8",
      "excludeFromProgress": false
    }
  ],
  "outlinePaths": [
    {"pathData": "M ...", "strokeWidth": 14.0}
  ],
  "license": {
    "source": "Original artwork",
    "owner": "Family project",
    "licenseId": "PRIVATE"
  }
}
```

### Authoring rules

- Use unique stable IDs. Never reuse a removed drawingId or regionId for different geometry.

- Every fillable region must be a closed, non-empty path. Holes use EVEN_ODD fill; open decorative lines belong in outlinePaths.

- The SVG route must not depend on filters, masks, text, external images, CSS,
  embedded scripts, or runtime fonts. The raster route permits exactly one
  packaged PNG line-art asset declared by the definition.

- Place the outline on a separate layer and design it to cover tiny seams between adjacent fills.

- Prefer 10-80 fillable regions per toddler drawing; hard limit 250. Keep silhouettes broad enough for finger input.

- Limit total path commands per drawing to 12,000 and normalized JSON to 1 MB before compression.

- Generate a 512 x 384 WebP thumbnail and a debug thumbnail that colors each region with a distinct validation color.

- For traced raster art, discard only the connected outer page background;
  keep separately enclosed foreground components even when the subject is
  cropped at an image edge.

- Include content provenance/license metadata even for private artwork.

### Validator gate

| **Check** | **Failure condition** | **Output** |
|----|----|----|
| Schema | Unknown major version, missing required field, invalid type | Reject with JSON pointer and message. |
| Identity | Duplicate drawing/region ID or illegal ID characters | Reject; show duplicate values. |
| Geometry | Open/empty region, NaN, extreme bounds, unsupported command | Reject and render offending path. |
| Complexity | Region/path/command/byte limits exceeded | Reject with measured vs allowed. |
| Hit map | No selectable area or unintended complete overlap | Warn/error with region debug image. |
| Outline | Missing outline or invalid width/color | Reject P0 art. |
| Assets | Missing thumbnail/line art, unsafe path, wrong PNG dimensions, unsupported blend mode, checksum mismatch | Reject. |
| License | Missing source/owner/licenseId | Reject family-release pack. |
| Render smoke | Reference render fails at 1x or 2x | Reject and retain diagnostic PNG. |

### Catalog index and lazy loading

catalog.json contains only IDs, titles, categories, content version, thumbnail path, checksum, and lightweight metadata. The catalog screen loads this index once, then decodes sampled thumbnails into an 8 MB LRU cache. Definition path data loads only after selection and is released when a different drawing opens.

### Content version migration

- A content update with unchanged geometry may increment contentVersion and keep all region IDs.

- If geometry changes but IDs still represent the same semantic regions, existing region styles and attributed strokes remain valid.

- If a region is removed, ignore its saved style/commands but retain them in backup for downgrade safety.

- If a drawing changes incompatibly, provide regionIdMap and a migration mode, or publish it under a new drawingId.

- Never silently map by region order; only stable IDs or an explicit migration map are valid.

## Persistence, progress, and recovery

![Durable save and recovery flow](docs/assets/sdd/save_flow.png)

_Figure 4. Save, checkpoint, and crash-recovery sequence._

### Storage allocation

| **Store** | **Contents** | **Why** |
|----|----|----|
| Room database | Progress summary, timestamps, content version, paths, flags | Queryable catalog state and transactional migrations. |
| DataStore | Strict mode, sound, immersive UI, default tool, parent-gate config | Small asynchronous preferences. |
| Internal files | Journal, checkpoint, region state, preview, backups being built | Efficient sequential I/O; no permission. |
| Cache directory | Decoded/download-style scratch and failed export temp files | Safe to recreate; never sole copy of progress. |
| SAF destination | Parent-requested PNG or .acbbackup | Persists outside app after explicit user choice. |

### Progress entity

Room stores summary metadata, not full drawing state.

```kotlin
@Entity(tableName = "drawing_progress")
data class DrawingProgressEntity(
    @PrimaryKey val drawingId: String,
    val contentVersion: Int,
    val updatedAtEpochMs: Long,
    val lastOpenedAtEpochMs: Long,
    val touchedRegionCount: Int,
    val totalProgressRegionCount: Int,
    val actionCount: Long,
    val checkpointRevision: Long,
    val previewRelativePath: String?,
    val state: String, // UNTOUCHED | IN_PROGRESS | COMPLETE
    val needsRepair: Boolean
)
```

### Per-drawing file layout

```text
files/
└── progress/
    └── animals.friendly_lion.001/
        ├── session.acbs
        ├── journal.acbj
        ├── region_state.json
        ├── stroke-checkpoint-<revision>.webp
        ├── preview-<revision>.webp
        ├── session_meta.json
        └── tmp/
```

### Journal format and durability

- Header: ASCII ACBJ, journal schema, drawingId, contentVersion, checkpoint revision.

- Record: mutation schema, monotonic resulting revision, mutation/command payload, payload length, CRC32.

- Append, flush, and sync on the ordered background writer after every completed action.

- During load, stop at the first incomplete/invalid record, preserve the bad file for diagnostics, and repair from the valid prefix.

- Write JSON/state/checkpoint/preview to a sibling .tmp file, fsync, then atomically rename over the previous file.

- Update Room metadata only after the referenced files are stable. A metadata mismatch sets needsRepair and triggers reconstruction.

### Completion calculation

A region counts as touched when it receives a non-default fill or any committed brush/effect command. Completion percentage is touched progress regions divided by total non-excluded regions. This deliberately measures exploration, not pixel coverage. The page background counts as one progress region; very small decorative regions may be excluded. A child is never blocked from leaving or shown failure for incomplete work.

### Backup and restore

- The .acbbackup container is a ZIP with manifest.json, database export JSON, per-drawing files, and SHA-256 checksums.

- Backup schema and app version are mandatory. Restore validates all entries before changing live data.

- Restore first writes to an import staging directory, then transactionally merges by drawingId and updatedAt.

- Reject path traversal, duplicate paths, oversized entries, excessive expansion ratio, and unknown required major versions.

- Because app-specific files are deleted on uninstall, the parent should export a backup before uninstalling or changing signing identity. \[S6\]

## Security, privacy, and child safety

> **Privacy posture:** The release is offline by construction. It collects no child name, account, voice, location, contacts, photos, advertising identifier, or behavioral analytics, and sends no data from the device.

### Manifest and dependency rules

- Do not declare INTERNET, ACCESS_NETWORK_STATE, camera, microphone, contacts, location, Bluetooth, or broad storage permissions.

- If optional haptics are included, declare VIBRATE only and feature-detect the service.

- Set android:allowBackup deliberately. Recommended: false for the private MVP; use explicit encrypted/validated .acbbackup export.

- Set exported=false for all internal activities/providers/receivers unless an Android framework contract requires otherwise.

- Do not include ad, analytics, crash-upload, remote-config, or social SDKs.

- Generate a dependency inventory and review transitive manifests before each release.

### Child-safety interaction rules

- No external links, purchases, ratings prompts, notifications, or content downloads in child mode.

- Parent gate protects settings, import/export, reset, backup restore, licensing/source screens, and app exit confirmation if provided.

- Home and system lifecycle transitions always save; a child cannot be trapped behind a save dialog.

- Immersive mode may hide system bars, but the app must not claim kiosk security; Fire OS gestures can still expose system UI.

- Imported art is a parent-only local action. The app does not browse the web or accept content from another app automatically.

### Threats and mitigations

| **Threat / failure** | **Mitigation** |
|----|----|
| Corrupt imported pack | Stage, checksum, bound sizes/counts, reject unsupported schema, never execute embedded content. |
| ZIP path traversal / decompression bomb | Normalize paths under staging root; enforce count, byte, and expansion limits. |
| Accidental reset | Parent gate, named confirmation, optional automatic pre-reset backup. |
| Keystore loss / signature mismatch | Back up release keystore securely; export progress before uninstall/re-sign. |
| Partial write / power loss | Append+CRC journal, temp+fsync+rename snapshots, repair flag. |
| Unsupported path complexity | Host validator limits; runtime defensive limits and friendly fallback. |
| Sensitive logs | No PII exists; release logging omits file paths and command payloads; debug logging disabled in release. |

## Performance and resource budgets

The Fire HD 10 default heap is 128 MB, so the app must operate comfortably without android:largeHeap. Budgets are design limits and release-test assertions, not estimates to be ignored.

### Memory budget

| **Area** | **Steady target** | **Peak rule** |
|----|----|----|
| Compose/UI and models | \< 22 MB | No full definitions retained for closed drawings. |
| Interactive stroke bitmap | 6-8 MB | One ARGB_8888 viewport bitmap; cap long edge at 1600 px. |
| Reusable scratch/masks | \< 12 MB | Reuse; ALPHA_8 where possible; no per-region bitmap cache. |
| Current paths/hit regions | \< 10 MB | Reject art above complexity limits. |
| Thumbnail LRU | 8 MB | Sampled decode; clear before export/low-memory. |
| Database/journal buffers | \< 6 MB | Stream commands and backups; bounded buffers. |
| Export temporary bitmap | 0 steady / ~13 MB peak | Allocate only after cache eviction; release immediately. |
| Headroom | \>= 35 MB | Measured app heap stays \<100 MB during worst-case session. |

### Performance service levels on KFTUWI

| **Metric** | **Target** | **Measurement** |
|----|----|----|
| Cold launch to usable catalog | p95 \<= 2.5 s | 30 airplane-mode launches, release build. |
| Open drawing after tap | p95 \<= 1.5 s | 10 simple + 10 complex drawings. |
| Touch-to-visible mark | p95 \<= 50 ms | Frame timeline / high-speed observation. |
| Interactive frame time | \>=95% frames \<= 16.7 ms; none \>100 ms | 30-minute scribble trace. |
| Catalog scroll | \>=55 fps median with 250 entries | Release build, cold thumbnail cache then warm. |
| Action durable | \<=750 ms after ACTION_UP | Injected process kill after save acknowledgement. |
| Return home | \<=300 ms to responsive catalog | Preview may finalize asynchronously. |
| Resume progress | p95 \<= 1.5 s | Checkpoint plus 30-command replay. |
| APK size | \<100 MB for 100 drawings | Signed universal APK. |
| Reliability | 0 ANR / crash / OOM in 30-minute stress | KFTUWI repeated three times. |

### Degradation policy

1.  On low-memory callback, clear thumbnail and definition caches, cancel nonessential preview work, and retain active session state.

2.  If an export bitmap cannot allocate, retry once at 1600 x 1200 and explain the reduced resolution to the parent.

3.  If sparkle preview misses the frame budget, reduce preview stamps; preserve committed/export density.

4.  If a definition exceeds runtime limits despite validation, refuse to open it and keep the catalog usable.

## Testing and verification

### Test layers

| **Layer** | **Coverage** |
|----|----|
| Pure unit | Viewport matrices, hit order, path bounds, reducer, undo/redo, completion, style seeds. |
| Serialization | Golden journal bytes, backward read, CRC failure, truncated record, unknown optional field. |
| Room/DataStore | DAO behavior, migrations, transactional repair, preference defaults. |
| Renderer golden | Solid/gradient/sparkle/erase at 1x and 2x; image diff with tolerance. |
| Content validator | Valid fixtures and every rejection rule, including malicious ZIP cases. |
| Compose UI | Catalog states, selection state, parent gate, large font scale, content descriptions. |
| Instrumentation | Lifecycle, system back/home, rotation/adaptive layout, SAF export/import. |
| Physical Fire tablet | Latency, memory, touch, immersive UI, long session, install/update. |
| Exploratory toddler/parent | Discoverability, accidental activation, fatigue, confusing feedback. |

### Critical acceptance scenarios

| **ID** | **Scenario** | **Procedure** | **Expected** |
|----|----|----|----|
| AT-01 | Offline first run | Enable airplane mode, clear app data, launch. | Catalog appears; drawing opens; no network error. |
| AT-02 | Strict brush | Start in one region and drag across three outlines. | Pixels remain in first region; outline intact. |
| AT-03 | Free brush | Disable strict mode and repeat AT-02. | Stroke crosses boundaries continuously. |
| AT-04 | Fill/effects replay | Apply gradient and sparkle, force-stop, reopen. | Same colors and sparkle placement. |
| AT-05 | Undo tail | Make 35 mixed actions; undo 30; redo 30. | State equals command replay; controls disable correctly. |
| AT-06 | Checkpoint | Create 131 actions and reopen. | Checkpoint loads; latest 30 remain undoable. |
| AT-07 | Crash tail | Truncate final journal record. | Valid prefix loads; app marks/repairs state; no crash. |
| AT-08 | Lifecycle stress | Color, Home, lock/unlock, rotate, return, force-stop. | Last completed action and tool settings survive. |
| AT-09 | Catalog capacity | Install 250-item test catalog and scroll all categories. | No OOM; performance service level met. |
| AT-10 | Bad art | Open definitions with open path, duplicate ID, oversize commands. | Build/import rejects; runtime fallback works. |
| AT-11 | Backup round trip | Export, clear app data, restore backup. | Compatible progress/previews return. |
| AT-12 | Signed update | Install v1, color, install v2 with adb install -r. | Progress retained; DB migration passes. |
| AT-13 | Permission/privacy | Inspect merged manifest and network trace. | Only approved permissions; zero network traffic. |
| AT-14 | Long session | 30 minutes of rapid strokes/effects across 10 drawings. | No crash, ANR, OOM, or unrecovered work. |
| AT-15 | Parent protection | Toddler-style random taps/holds, then adult gate. | No destructive action before gate; adult completes tasks. |

### Release evidence

- Signed APK SHA-256, versionName/versionCode, git commit, dependency lock/version catalog, and build command.

- KFTUWI device model, Fire OS build, test date, and acceptance result.

- Android Lint, unit, instrumentation, migration, content validator, and release-manifest reports.

- Memory/frame traces for the worst complex drawing and 30-minute session.

- Restore-tested keystore backup and a sample .acbbackup round trip.

## Build, signing, and Fire tablet installation

### Project configuration baseline

Configuration intent; use the exact current patch versions selected at project initialization.

```kotlin
android {
    namespace = "com.avery.coloringbook"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.avery.coloringbook"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// Baseline: AGP 9.2.x, Gradle 9.4.1, JDK 17.
// Pin exact stable AndroidX versions in gradle/libs.versions.toml.
```

### Release signing

- Create one release keystore outside the repository; store two encrypted backups and the passwords separately.

- Load signing values from a local uncommitted properties file or environment variables, never source control.

- Use the same package name and signing key for every update. Android rejects a differently signed in-place update.

- Keep minification/resource shrinking enabled only after renderer/content reflection rules are tested. The first internal release may disable minify for diagnosis.

- Archive the signed APK, mapping file if minified, checksums, source commit, and content-pack checksums.

### Prepare the Fire tablet

1.  On the tablet, open Settings \> Device Options \> About Fire Tablet and tap Serial Number seven times to reveal Developer Options. \[S3\]

2.  Open Developer Options and enable USB debugging. Connect the tablet by USB-C and approve the computer's debugging key. \[S3\]

3.  On the development computer, install Android Studio or Android SDK Platform Tools and run adb devices. Confirm a device is listed. \[S3\]\[S4\]

### Build and install

Amazon documents adb install for Fire tablet sideloading. \[S4\]

```bash
# Run verification and build the signed release APK.
./gradlew clean lint test assembleRelease

# Confirm the target tablet is visible.
adb devices

# First private install.
adb install app/build/outputs/apk/release/app-release.apk

# Later update; same package and signing key preserve progress.
adb install -r app/build/outputs/apk/release/app-release.apk
```

> **Data warning:** Do not uninstall to resolve a signing mismatch unless a parent backup exists. Uninstalling removes Room and app-specific progress files. \[S6\]

### Optional distribution later

If the app is later submitted to the Amazon Appstore, re-run device filtering, target API, privacy, content, and child-directed-app reviews. Do not add Amazon services unless a new product requirement needs them. The private sideloaded release requires none.

## Delivery plan, risks, and definition of done

### Implementation sequence

| **Milestone** | **Outcome** | **Exit gate** |
|----|----|----|
| M0 - Device spike | Custom View renders/ clips 5 complex definitions. | Strict-mode pixels, memory, and frame trace pass on KFTUWI. |
| M1 - Catalog shell | Compose catalog, categories, lazy thumbnails, navigation. | 250 synthetic entries scroll within budget. |
| M2 - Core engine | Brush, fill, eraser, colors, widths, undo/redo. | AT-02, AT-03, AT-05 and renderer goldens pass. |
| M3 - Persistence | Journal, checkpoints, previews, completion, recovery. | AT-04, AT-06, AT-07, AT-08 pass. |
| M4 - Effects/parent | Gradients, sparkles, settings, parent gate, export. | Deterministic replay and parent tests pass. |
| M5 - Content pipeline | Converter/validator plus 24 usability drawings. | All packs validate; toddler usability round completed. |
| M6 - Family content | Grow to 100 authorized drawings and 10 categories. | Catalog/content QA and size budget pass. |
| M7 - Release hardening | Signing, backup, migrations, full device evidence. | All P0/P1 acceptance tests and DoD pass. |

### Risk register

| **Risk** | **Likelihood / impact** | **Mitigation / trigger** |
|----|----|----|
| Complex clip paths miss frame budget | Medium / High | M0 spike; simplify paths; precompute; dirty invalidation; cap commands. |
| Bitmap memory causes OOM | Medium / High | One viewport bitmap; 8 MB thumbnail cache; no per-region masks; export eviction. |
| Line art has gaps/non-fillable areas | High / Medium | Strict authoring rules, debug region render, automated validator. |
| Content creation dominates schedule | High / Medium | Stage counts 8/24/100; reusable pipeline; prioritize broad toddler-friendly art. |
| Progress breaks after content update | Medium / High | Stable IDs, contentVersion, explicit migration map, backup tests. |
| Fire OS behavior differs from emulator | Medium / High | KFTUWI is mandatory gate from M0 onward. |
| Sparkle/gradient output differs after replay | Low / Medium | Persist all parameters and seed; golden image tests. |
| Release key lost or changed | Low / High | Two encrypted backups; documented custodian; restore drill. |
| Toddler exits or opens parent controls | Medium / Medium | Immersive UI, one-step Home save, three-second gate; acknowledge no kiosk guarantee. |
| Imported content attacks parser/storage | Low / High | Parent-only SAF, staging, checksums, bounded schema/ZIP validation. |

### Definition of done

- All P0 requirements and agreed P1 family-release requirements have passing automated or documented manual evidence.

- A signed release APK installs and updates on model KFTUWI using adb install -r without losing progress.

- At least 24 validated drawings are present for usability release; 100 validated drawings are present for family release.

- All critical acceptance scenarios pass on the physical tablet; no crash, ANR, or OOM occurs in repeated 30-minute stress runs.

- Merged manifest contains no INTERNET permission and no unapproved exported component or sensitive permission.

- Cold start, load, drawing latency, memory, catalog scrolling, and save durability meet the budgets in this SDD.

- Journal/database migrations and backup/restore are tested from every released schema/version.

- Release keystore backup, build instructions, artifact checksum, source commit, and content licenses are archived.

- A parent can install, back up, restore, update, and recover a corrupt drawing using the documented flows.

- Known deviations from this SDD are recorded, risk-assessed, and approved before release.

## Appendices

### Recommended project structure

```text
app/
├── src/main/
│   ├── java/com/avery/coloringbook/
│   │   ├── app/
│   │   ├── ui/catalog/
│   │   ├── ui/drawing/
│   │   ├── ui/settings/
│   │   ├── engine/
│   │   ├── domain/
│   │   ├── data/catalog/
│   │   ├── data/progress/
│   │   ├── data/settings/
│   │   └── export/
│   ├── assets/catalog/
│   │   ├── catalog.json
│   │   ├── drawings/
│   │   └── thumbnails/
│   └── res/
├── src/test/
└── src/androidTest/
tools/
├── content-validator/
└── fixtures/
IMPLEMENTATION_PLAN.md
docs/
└── architecture-decisions/
```

### Key invariants checklist

- Canonical coordinates are the only persisted geometry coordinates.

- drawingId and regionId are stable identities, never array positions.

- Line art is never mutated by brush, fill, effect, or eraser commands.

- Strict strokes use the pointer-down region for the full command.

- Every procedural effect stores its seed and complete parameters.

- A completed action is journaled; an in-progress gesture may be discarded after a crash.

- Room references only stable files; previews are derived and repairable.

- No full-screen bitmap is copied per undo action.

- No critical state depends on removable storage or cache.

- The release works in airplane mode and has no INTERNET permission.

### Source and implementation references

**\[S1\]** [Amazon Fire Tablet Specifications - Fire HD 10 (2023, 13th Gen)](https://developer.amazon.com/docs/device-specs/ft-device-specifications-firehd-models.html?v=firehd10_2023)

**\[S2\]** [Amazon Fire OS 8 for Fire Tablets](https://developer.amazon.com/docs/fire-tablets/fire-os-8.html)

**\[S3\]** [Amazon Connect to Fire Tablet through ADB](https://developer.amazon.com/docs/fire-tablets/connecting-adb-to-device.html)

**\[S4\]** [Amazon Run Your App on a Fire Tablet](https://developer.amazon.com/docs/fire-tablets/ft-test-app-on-emulator-or-tablet.html)

**\[S5\]** [Android Developers - Save data in a local database using Room](https://developer.android.com/training/data-storage/room)

**\[S6\]** [Android Developers - Access app-specific files](https://developer.android.com/training/data-storage/app-specific)

**\[S7\]** [Android Developers - Graphics in Compose](https://developer.android.com/develop/ui/compose/graphics/draw/overview)

**\[S8\]** [AndroidX DataStore releases](https://developer.android.com/jetpack/androidx/releases/datastore)

**\[S9\]** [Android Gradle Plugin 9.2 release notes](https://developer.android.com/build/releases/agp-9-2-0-release-notes)

**\[S10\]** [AndroidX Compose releases](https://developer.android.com/jetpack/androidx/releases/compose)

**\[S11\]** [AndroidX Room releases](https://developer.android.com/jetpack/androidx/releases/room)

**\[S12\]** [Android Developers - Storage Access Framework documents and files](https://developer.android.com/training/data-storage/shared/documents-files)

### Glossary

| **Term** | **Meaning** |
|----|----|
| Canonical coordinates | Drawing-space units independent of screen pixels; default viewBox 2048 x 1536. |
| Checkpoint | Flattened stroke raster plus current state that bounds journal replay and memory. |
| Command | Immutable, versioned user action that can be serialized and replayed. |
| Definition | Validated runtime JSON describing one drawing's regions, outline, metadata, and version. |
| Dirty rectangle | Smallest screen area that needs redraw after a command. |
| Hit order | Explicit ordering used when more than one region contains a touch point. |
| Region | Closed fillable path with a stable regionId. |
| SAF | Android Storage Access Framework; parent-mediated file picker for import/export. |
| Strict mode | Stay-within-lines behavior that clips a stroke to its pointer-down region. |
| Stroke checkpoint | Lossless raster of compacted older stroke/erase commands. |

> **Next action:** Begin release hardening with automated lifecycle and
> persistence edge-case coverage, then review and refine the 24-picture
> usability set. Defer `connectedDebugAndroidTest`, Fire HD 10 installation,
> 250-item scroll profiling, and memory/frame evidence until the dedicated
> device-validation phase.
