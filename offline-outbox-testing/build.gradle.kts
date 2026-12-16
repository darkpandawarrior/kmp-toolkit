plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    `maven-publish`
}

// In-memory OpOutboxDao and SubmitDraftDao, published so an app's tests can drive RoomOpOutbox, RoomSubmitOutbox
// or OutboxLog on every target without a database. The fakes are held to the real Room 3 DAOs by a contract
// suite (commonTest), which also runs against a real SQLite database on the JVM. Same `<module>-testing` shape
// as :ai-testing. Targets match :offline-outbox, so a consumer that can hold the outbox can test against it.
kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()
    watchosArm64()
    watchosSimulatorArm64()
    watchosDeviceArm64()
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    android {
        namespace = "com.siddharth.kmp.offlineoutbox.testing"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            // `api`: the fakes implement OpOutboxDao / SubmitDraftDao and a test constructs RoomOpOutbox over them,
            // so a consumer that depends only on this module must still see those types. Flow is on every DAO signature.
            api(project(":offline-outbox"))
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotlinx.serialization.json)
        }
        // The real Room 3 database the contract suite is run against. OutboxDatabase's generated constructor
        // comes from :offline-outbox's own jvm artifact; the test only needs Room's runtime and a driver.
        jvmTest.dependencies {
            implementation(libs.room3.runtime)
            implementation(libs.sqlite.bundled)
        }
    }
}
