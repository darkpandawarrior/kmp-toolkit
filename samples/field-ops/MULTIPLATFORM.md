# Store Tasks on Android, iOS and desktop, one Kotlin core (Kotlin 2.5.0, Compose Multiplatform 1.13.0)

## What runs where
- `:core` (jvm, iosSimulatorArm64): sync engine, fake server, scenario player. Every Android and iOS screen reads it.
- `:app`: Android, Compose, Room, WorkManager, ML Kit. Unchanged by this branch.
- `:shared-ui` (iosSimulatorArm64, jvm): Compose Multiplatform screens on `:core`, built as `SharedUi.framework`.
- `iosApp/`: the Xcode project, app name "Store Tasks", iPhone 17 simulator, iOS 27.2.
- `:desktop`: the same screens in a window (`:desktop:run`, screenshot `shots/desktop-01-today.png`).

## Shared verbatim between Android and iOS (byte-identical, checked with cmp)
- `ui/ScenarioScreen.kt` (480 lines, the whole two-people screen), `ui/theme/DesignTokens.kt`, `ui/components/Touch.kt`.
- Copied with a stated edit: `Theme.kt` (Android status-bar block removed), `Pill` (cut out of Chips.kt),
  `rememberReducedMotion` (always false off Android).
- Written once for iOS and desktop, not yet used by Android: `TodayScreen.kt`, `AppModel.kt`, `StoreTasksApp.kt`.

## Tests, from the result XMLs
- `:core` jvmTest 49, iosSimulatorArm64Test 49 (on the simulator), 0 failures. `:app` testDebugUnitTest 33, 0 failures.

## Not done
- No Room or SQLDelight on iOS: it uses InMemoryLocalStore, so state resets on launch.
- No network on iOS: it talks to the in-process FakeStoreServer.
- No camera, scanning, WorkManager or background sync on iOS. No iosArm64 link or physical device run.
- Android does not yet use `:shared-ui`; its Today screen is still its own code.

## Build and run
- `./gradlew :core:jvmTest :core:iosSimulatorArm64Test :shared-ui:linkDebugFrameworkIosSimulatorArm64`
- `xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'id=<simulator udid>' -derivedDataPath build/xcode build`
- Install and launch `build/xcode/Build/Products/Debug-iphonesimulator/iosApp.app` (bundle id `dev.outboxdemo.storetasks.ios`);
  launch argument `-autodemo` plays the offline, sync and two-people story with no taps.
  Needs the 4 GB heap in gradle.properties: the icons library's native cache ran out of memory at 1 GB.
