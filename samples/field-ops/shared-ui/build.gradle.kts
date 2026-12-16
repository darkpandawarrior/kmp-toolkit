import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The Store Tasks screens in Compose Multiplatform, on top of :core. iOS gets them as SharedUi.framework
// (static, linked by iosApp/iosApp.xcodeproj); desktop gets them through :desktop. Same Kotlin 2.5.0
// and Compose Multiplatform 1.13.0 as kmp-app-template.
kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    iosSimulatorArm64 {
        binaries.framework {
            baseName = "SharedUi"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            // Last published version (1.7.3). The Android app uses the same androidx.compose.material.icons package.
            implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
        }
    }
}
