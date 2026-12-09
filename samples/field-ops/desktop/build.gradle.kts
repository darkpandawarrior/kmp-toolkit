plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Stretch target: the same shared screens in a desktop window. Run with ./gradlew :desktop:run.
kotlin {
    jvm()

    sourceSets {
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(project(":shared-ui"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "dev.outboxdemo.desktop.MainKt"
    }
}
