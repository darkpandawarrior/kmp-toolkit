@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    `maven-publish`
}

// AiSettingsSection and AiSettingsState: the on-device model manager and cloud provider/key rows. They lived in
// :designsystem and dragged :ai, :llm-chat and :result into every app that only wanted a button or a banner, so
// they are their own module now. The package is unchanged (com.siddharth.kmp.designsystem.ai): a consumer adds
// this dependency and no import moves. Targets match :designsystem, :ai and :llm-chat.
kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()
    wasmJs {
        browser()
        // As in :designsystem: without a declared executable the Compose plugin's Skiko-runtime check fails
        // wasmJsBrowserTest outright (CMP-4906).
        binaries.executable()
    }

    android {
        namespace = "com.siddharth.kmp.designsystem.ai"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24
        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.kotlinx.coroutines.core)
            // AiSettingsState's constructor takes an HttpClientEngine for the key-test call; without this the
            // compiler warns it cannot access the class when a default value is used.
            implementation(libs.ktor.client.core)
            // SectionCard, TagChipRow and DesignTokens.
            implementation(project(":designsystem"))
            // `api`: AiSettingsSection and AiSettingsState take ModelManager/OnDeviceLlm (:ai), ProviderId and
            // SecureKeyStore (:llm-chat) and report AiResult/AiFailure (:result) in their own signatures, so a
            // caller needs all three to construct them.
            api(project(":ai"))
            api(project(":llm-chat"))
            api(project(":result"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
