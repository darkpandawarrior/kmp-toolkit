# field-ops

A sample of kmp-toolkit's `offline-outbox` and `offline-sync` modules: a store field-tasks app that shows
write-first, durable queue, safe replay and conflict handling behind real screens. It is a standalone Gradle
build (own settings and wrapper), so it never slows the toolkit's own gate. Licence: the toolkit's (Apache-2.0, see
the repository `LICENSE`). Run it from this folder with `./gradlew :app:installDebug`. It carries its own sync
engine in `:core`; porting it onto the toolkit modules is a later step, and the screenshot baselines below are
the parity reference for that move.


An offline-first field-store app, built to show one idea end to end: write to the phone first, drain a
durable queue to the server when the network allows, and make it safe for the server to see the same change
twice. The server is an in-process fake by default, so the whole thing runs with no backend.

The camera, barcode scan and price-label reading are real (CameraX and bundled ML Kit, all on the phone).
Room, the queue, retries, conflicts, sync health and scarce-stock rules are real code with tests.

## Why it exists

The offline outbox in [kmp-toolkit](https://github.com/darkpandawarrior/kmp-toolkit) (`offline-outbox`) and
the sync drain in [Doori](https://github.com/darkpandawarrior/Doori) both work, but a library module does not
show what "safe to replay" feels like. This app puts that pattern behind screens a store
associate would use: save offline, see it pending, go online, watch it sync, then cause a conflict and a
duplicate replay on purpose. The pieces I reused are listed below, each file names its source.

## Platforms

| Target | Module | State |
|---|---|---|
| Android | `:app` | Full app: Room, WorkManager, camera scan, notifications, two-people player |
| iOS simulator | `iosApp/`, `:shared-ui` | Compose Multiplatform Today screen and two-people story on `:core`, in-memory store |
| Desktop | `:desktop` | The same shared screens in a window |
| JVM | `:core`, `:remote`, `:server`, `:desk` | Sync engine, wire format, laptop server, Ravi desk CLI |

`:core` is Kotlin Multiplatform (jvm and iosSimulatorArm64) and its 49 tests pass on both. What iOS and
desktop still lack is in [MULTIPLATFORM.md](MULTIPLATFORM.md) and [IOS.md](IOS.md).

## Screenshot baselines

`app/screenshots/` holds a Roborazzi baseline of every Android screen, sheet and offline-story component, light and
dark (56 files, rendered on the JVM through Robolectric, no device). They are the parity reference for moving this
app into kmp-toolkit as `samples/field-ops`: after the move the sample must match them.

```
./gradlew :app:verifyRoborazziDebug    # the gate
./gradlew :app:recordRoborazziDebug    # record on purpose, when a visual change is intended
```

The clock the screens read (`WallClock`) and the time zone are frozen in the test, so a label like "30 min overdue" is the
same on every run. Not covered by a baseline: the live camera preview (needs hardware; the permission state is
covered) and the iOS and desktop shells.

## Screenshots

| Today | Tasks | Task detail |
|---|---|---|
| ![](shots/01-today.png) | ![](shots/02-tasks.png) | ![](shots/03-task-detail-evidence.png) |

| Add evidence | Saved offline | Synced |
|---|---|---|
| ![](shots/03b-add-evidence-sheet.png) | ![](shots/02-offline-saved.png) | ![](shots/04-synced.png) |

| Activity | Conflict | Replay is safe |
|---|---|---|
| ![](shots/05-sync-activity.png) | ![](shots/06-conflict.png) | ![](shots/07-duplicate-replay.png) |

| Dark | Tablet, two panes |
|---|---|
| ![](shots/08-dark.png) | ![](shots/09-tablet-two-pane.png) |

| iOS simulator | Desktop |
|---|---|
| ![](shots/ios-03-synced.png) | ![](shots/desktop-01-today.png) |

Scan and price check, and two people on one shelf:

| Scan a label (sample) | Price check on a task | Camera permission |
|---|---|---|
| ![](shots/09-scan.png) | ![](shots/10-price-check.png) | ![](shots/14-camera-permission.png) |

| Two people, mid-way | Shelf below zero, recount opens | Reserve, server decides |
|---|---|---|
| ![](shots/11-two-people.png) | ![](shots/12-recount.png) | ![](shots/13-reserve.png) |

| Background sync line (Activity) |
|---|
| ![](shots/15-background-sync.png) |

The whole flow (offline work, scan, back online, two people) in 37 seconds: `shots/flow.gif`.

## Run it

```
./gradlew :core:jvmTest :remote:test :server:test :desk:test :app:testDebugUnitTest   # unit tests (89)
./gradlew :app:assembleDebug                  # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug -PshareApk=true  # phone-only APK (arm64 and 32-bit ARM), about 55 MB
./gradlew :app:assembleRelease -PshareApk=true  # minified, arm64 only, about 21 MB, signed with the debug key
```

Needs JDK 17+ and the Android SDK (compileSdk 37). The app needs Android 8.0 (API 26) or newer. A shareable
debug build is at `dist/StoreOps-demo.apk` (not committed, build it with the command above); installing it
needs "install unknown apps" allowed for whatever opened it. Open the three-dot menu, then Demo controls, to go
offline, simulate a manager edit, fail the next send, replay the last batch or play the two-people story. `WALKTHROUGH.md` is a 3 minute script.
`CORE.md` describes the data and sync layer and what each test proves.
`TWODEVICE.md` covers the two-people scenario player, the laptop server and the Ravi desk client.
`app/SCAN.md` covers the scan screen and its limits.

## Layout

- `:core` Kotlin Multiplatform: domain, state machine, sync engine, conflict rules, fake server. No Android imports.
- `:shared-ui`, `:desktop`, `iosApp/` the Compose Multiplatform screens and their iOS and desktop hosts.
- `:remote`, `:server`, `:desk` JVM only: wire format and HTTP client, a laptop server around the fake, and the Ravi CLI.
- `:app` Android: Room store, Compose UI (Today, Tasks, Scan, Activity, task detail, camera scan, two-people
  player), small "smart" helpers.

## Shape language

Rounded squares, never pills: 4, 8, 12, 16 and 24 dp. Cards are flat with a 1 dp outline. Task kinds get
their own scalloped badge, drawn from a polar curve. The Today progress bar is a drifting sine wave and the
sync spinner is a small wobbling ring. These are hand drawn because the resolved material3 (1.4.0) does not
expose the expressive shapes or wavy indicators. With a newer material3 they can be swapped for the
library ones. They stand still when the system turns animations off. The nav bar's selected indicator is
still the library pill, because material3 1.4.0 has no shape parameter for it.

## Reused from my own repos

Each file has a header comment naming its source.

| Piece | From |
|---|---|
| `outbox/*` (op queue, Room entity and DAO, change bus) | kmp-toolkit `offline-outbox` (package line changed, two columns added) |
| `ui/components/StepTimeline.kt` | kmp-toolkit `designsystem` StepTimeline |
| `ui/components/Skeleton.kt`, `Touch.kt` | kmp-toolkit `designsystem` |
| `ui/components/SparklineChart.kt` | Doori `core/ui` SparklineChart |
| `ui/theme/DesignTokens.kt` | Doori `core/ui` DesignTokens (trimmed) |
| Theme structure, status chip, banner idea | Doori `core/ui` (rewritten for this app) |
| Reduced motion idea, ShelfCheck interface shape | kmp-toolkit `designsystem` and `ai`/`ai-mlkit` pattern |
| Sync drain shape (FIFO, stop on transient error, dead letter) | kmp-toolkit `RoomOpOutbox.replay`, Doori `MilesSubmitSyncer.drain` |

## Honest limits

- By default the server is an in-process fake with 400 ms latency. A laptop server exists (`scripts/server.sh`,
  switch in Demo controls) and its HTTP round trip is tested, but the app-to-laptop path has not been run on
  a device. There is no authentication and no schema versioning.
- Barcode scan and price-label reading are real (CameraX, ML Kit, on the phone). On the emulator the camera
  shows a virtual room, so the demo uses "Try a sample label", a barcode and a label drawn in code and read by
  the same ML Kit scanner and text recogniser. Real shelf labels, glare and curved shelves are not tested.
  The catalogue and system prices are 7 seeded items, not synced.
- Photo and upload are still simulated (a hash and a timer).
- The two-people player is driven by the real core, but its server is separate from the app's real fake server.
  Only its recount task is added to the real Today list.
- The debug APK is large (about 54 MB phone-only, 89 MB with all CPU types) because ML Kit ships native
  libraries. A release build with minify and ABI splits would be much smaller. It was not built.
- Sync is scheduled with WorkManager (expedited after a write, a 15 minute backstop; see CORE.md). The engine and
  the fake server live in the ViewModel, so a worker started in a cold process has no engine and retries. A
  force-stopped app runs no work until it is opened.
- No Room transaction unit test. The in-memory store proves engine logic. Room's SQL is checked at compile
  time and the app was run on an emulator.
- The "smart" features are plain rules on local data, standing in for a future model:
  - Suggested next task: a ranking (overdue, then priority, then due soon, then aisle near your last task).
  - Walk order: sort by aisle number.
  - Shelf count prefill: the last known count for that item.
  - Checked on this phone: a fixed result per task, a stand-in for an on-device vision model.
  - Shift summary: a text template filled from the task data.
  Each is behind a small function so a model can replace the body without touching the screens.
- The on-time rate on Today is seeded sample data.
- The Android app does not use `:shared-ui` yet, so its Today screen is separate code from the iOS and desktop one.
- iOS has no persistence, network, camera or background sync, and no device run. See [IOS.md](IOS.md).

## Licence

Private repository, all rights reserved.
