plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    `maven-publish`
}

// WalletPayButton: Apple's PKPaymentButton on iOS, Google's PayButton (through :designsystem-wallet-gms) on
// Android. It lived in :designsystem, which put :payments-api on the classpath of every app. Android and iOS
// only, on purpose: a device wallet does not exist on desktop or in a browser, so those targets get no
// declaration at all rather than an empty actual that compiles and draws nothing (the reason it was an
// android+ios intermediate source set before). The package is unchanged (com.siddharth.kmp.designsystem), so no
// import moves.
kotlin {
    iosArm64()
    iosSimulatorArm64()

    android {
        namespace = "com.siddharth.kmp.designsystem.payments"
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
            // WalletAvailability is on WalletPayButton's public signature, so `api`: a consumer that cannot name
            // the enum cannot call the button.
            api(project(":payments-api"))
        }
        androidMain.dependencies {
            // GooglePayButtonRenderer is looked up through Koin's GlobalContext; :designsystem-wallet-gms
            // registers Google's official asset there.
            implementation(libs.koin.core)
        }
    }
}
