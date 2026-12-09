plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.ksp)
    `maven-publish`
}

// The sync engine, written once. Ported from outbox-demo `:core` (SyncEngine, backoff with jitter,
// conflict policy, sync contract) and made generic over the entity type; the store-ops domain stays in
// that demo. Targets match :offline-outbox, which this module builds on, so an app that can hold the
// outbox can also run the engine.
kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }
    watchosArm64()
    watchosSimulatorArm64()
    watchosDeviceArm64()
    applyDefaultHierarchyTemplate()

    android {
        namespace = "com.siddharth.kmp.offlinesync"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":offline-outbox"))
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        // Real SQLite for OutboxLogTest: an app-style @Database that lists :offline-outbox's entity and DAO.
        jvmTest.dependencies {
            implementation(libs.room3.runtime)
            implementation(libs.sqlite.bundled)
        }
    }
}

dependencies {
    add("kspJvmTest", libs.room3.compiler)
}
