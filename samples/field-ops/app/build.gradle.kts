plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "dev.outboxdemo"
    // Compose 1.13.1 (BOM 2026.12.00) requires compileSdk 37.1 or later; the toolkit builds on 37.2.
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "dev.outboxdemo"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        // ./gradlew :app:assembleDebug -PshareApk=true builds a phone-only APK (arm64 and 32-bit ARM). The emulator
        // on an x86 laptop needs the default build.
        // The minified release for a phone is arm64 only, to stay under 30 MB. ponytail: keyed on the task name, since
        // abiFilters cannot differ per build type here.
        val releaseBuild = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
        if (providers.gradleProperty("shareApk").isPresent) {
            ndk { abiFilters += if (releaseBuild) listOf("arm64-v8a") else listOf("arm64-v8a", "armeabi-v7a") }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Demo only: signed with the debug key so it installs. Not a store build.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric needs the merged resources and manifest for the screenshot tests.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":remote"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.14.0-alpha03")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    // Version from Doori/gradle/libs.versions.toml (workmanager).
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Versions taken from Doori/gradle/libs.versions.toml. Bundled models: no Play services needed.
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Bundled labeler (about 2.5 MB). The two GenAI artifacts (about 0.6 MB each) call Gemini Nano through AICore.
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:genai-image-description:1.0.0-beta2")
    implementation("com.google.mlkit:genai-summarization:1.0.0-beta1")
    val camerax = "1.7.0"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")

    // Screenshot baselines: Roborazzi on Robolectric, rendered on the JVM, no device. Versions match
    // kmp-toolkit. Bump Roborazzi and Robolectric together, never apart.
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core-ktx:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// The goldens live in the repo, not in build/: the default output directory is wiped by `clean`, and a
// gate that compares against images that do not survive a checkout passes on a fresh clone no matter
// what changed. Record on purpose:   ./gradlew :app:recordRoborazziDebug
// The gate:                          ./gradlew :app:verifyRoborazziDebug
roborazzi {
    outputDir.set(file("screenshots"))
}
