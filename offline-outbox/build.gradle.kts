plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
    `maven-publish`
}

// Room 3 (androidx.room3), which adds the wasmJs target. Owns its OWN tiny @Database for the standalone case;
// an app that wants an entity write and an outbox row in one transaction lists OpOutboxEntity and OpOutboxDao
// in its own @Database instead (see :offline-sync OutboxLog). See OutboxDatabase.kt.
room3 {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()
    // watchOS targets: consumer Doori's core:data re-exports SubmitOutbox through commonMain and
    // targets watchos*, so this module must match. appleMain (below) shares the ios/watchos actuals.
    watchosArm64()
    watchosSimulatorArm64()
    watchosDeviceArm64()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }
    applyDefaultHierarchyTemplate()

    android {
        namespace = "com.siddharth.kmp.offlineoutbox"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.room3.runtime)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        // appleMain is the applyDefaultHierarchyTemplate() intermediate set shared by ios* + watchos*
        // — the epochMillis()/buildOutboxDatabase() actuals live here so watchos resolves them too
        // (mirrors Doori core:data's appleMain Room+BundledSQLiteDriver setup).
        appleMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        jvmMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        // api, not implementation: buildOutboxDatabase(WebWorkerSQLiteDriver) puts the type in the public API.
        wasmJsMain.dependencies {
            api(libs.sqlite.web)
        }
        // The worker the browser test talks to, as a local npm package (web-worker/). Room 3 ships none.
        wasmJsTest.dependencies {
            implementation(libs.kotlinx.browser)
            npm("sqlite-wasm-worker", layout.projectDirectory.dir("web-worker").asFile)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    // no kspCommonMainMetadata entry — that task makes Room's KSP processor generate a
    // concrete `actual object OutboxDatabaseConstructor` straight into commonMain's own metadata
    // compilation, colliding with the hand-written `expect` above ("expect and actual declared in
    // the same module"). Per-platform targets only, matching Room's official KMP setup guide
    // (developer.android.com/kotlin/multiplatform/room) — each platform's actual is generated in
    // its own androidMain/iosMain/jvmMain/watchosMain compilation, not commonMain's.
    add("kspAndroid", libs.room3.compiler)
    add("kspIosArm64", libs.room3.compiler)
    add("kspIosSimulatorArm64", libs.room3.compiler)
    add("kspWatchosArm64", libs.room3.compiler)
    add("kspWatchosSimulatorArm64", libs.room3.compiler)
    add("kspWatchosDeviceArm64", libs.room3.compiler)
    add("kspJvm", libs.room3.compiler)
    add("kspWasmJs", libs.room3.compiler)
}
