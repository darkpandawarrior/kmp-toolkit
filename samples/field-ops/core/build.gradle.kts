import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

// Pure Kotlin on purpose: coroutines only, no Android, no Room. commonMain is the former src/main,
// moved without edits (one JVM-only call replaced, see IOS.md). :app, :remote, :server and :desk
// still resolve the jvm variant.
kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    iosSimulatorArm64()
    iosArm64() // declared only, never linked or tested here

    sourceSets {
        commonMain.dependencies {
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
        }
    }
}
