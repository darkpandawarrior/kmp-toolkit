plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    `maven-publish`
}

// The in-memory Settings for tests, under the toolkit's `<module>-testing` shape (:ai-testing,
// :offline-outbox-testing). Targets match :settings: android, ios and jvm, no wasmJs.
kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()

    android {
        namespace = "com.siddharth.kmp.settings.testing"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            // `api`: InMemorySettings IS multiplatform-settings' MapSettings, and a test that holds one also holds the
            // Settings and ObservableSettings types it implements. The version is the one the whole toolkit uses.
            api(libs.multiplatform.settings.test)
            // The test artifact does not expose the core one transitively, and MapSettings' supertypes live there.
            api(libs.multiplatform.settings)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
