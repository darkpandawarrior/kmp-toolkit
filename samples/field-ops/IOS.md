# :core on iOS (evidence, not an app)
`:core` is a Kotlin Multiplatform module (jvm, iosSimulatorArm64; iosArm64 declared only). The former
`src/main` and `src/test` are `commonMain` and `commonTest`, moved with `git mv`.
Kotlin 2.5.0-Beta2, coroutines 1.11.0, `--max-workers=2`, 2026-12-07. All runs BUILD SUCCESSFUL:
- `:core:jvmTest :core:compileKotlinIosSimulatorArm64 :core:linkDebugTestIosSimulatorArm64`
- `:core:iosSimulatorArm64Test` (Kotlin/Native test binary on the iPhone 17 simulator, iOS 27.2)
- `:remote :server :desk compileKotlin` and `:app:compileDebugKotlin` (jvm variant still resolves)
## Tests, from the result XMLs (master has the same 49 @Test)
- jvmTest: 49 tests, 0 failures, 0 errors. iosSimulatorArm64Test: 49 tests, 0 failures, 0 errors.
- Nothing moved to jvmTest; every test runs on iOS.
## Code unchanged: `git diff --stat -M master -- core/src/` = 20 files, 23 insertions, 23 deletions
- Production: 14 of 15 files are byte-identical renames. One edit, ScenarioPlayer.kt:431:
  `Math.floorMod(x, 1440)` became `x.mod(1440)` (java.lang.Math is not common API).
- Tests: `org.junit` Test/Assert became `kotlin.test`; 3 message-first asserts moved to message-last.
## What an iOS app would still need
- Store adapter: Room KMP or SQLDelight behind LocalStore (core has only the in-memory fake).
- API: Ktor client (Darwin engine); :remote is JVM-only today.
- Background sync: BGTaskScheduler, not WorkManager. iOS grants background time opportunistically (the OS
  picks when, from battery and usage), so no guaranteed interval; also sync on foreground.
- Scanning: Vision/VisionKit instead of ML Kit. UI: Compose Multiplatform or SwiftUI.
## Not done
- No iOS app, Xcode project, UI, iosArm64 link, device run or Swift framework export.
