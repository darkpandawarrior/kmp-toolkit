pluginManagement {
    // Shared convention plugins (shared.kmp.library / shared.kmp.compose / shared.android.library /
    // shared.test / …), the same repo the consumer apps (PaymentsLab-KMP/Doori/Candidai) vendor at
    // external/kmp-build-logic. Sibling checkout on disk here — apps that vendor kmp-toolkit as
    // external/kmp-toolkit also vendor kmp-build-logic as its sibling external/kmp-build-logic, so
    // this relative path resolves the same way in both the standalone repo and the vendored copy.
    includeBuild("../kmp-build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Build scans. Free for everyone at scans.gradle.com, and this repo is Apache-2.0, so the OSS terms
    // apply without qualification.
    //
    // PUBLISHED FROM CI ONLY, deliberately. A build scan carries the environment it ran in -
    // usernames, absolute paths, env vars, machine name. On a GitHub runner that is a throwaway
    // container; from a laptop it is somebody's home directory, published to a URL anyone holding
    // the link can read. Local `--scan` still works on demand for whoever wants it.
    id("com.gradle.develocity") version "4.6.1"
}

develocity {
    buildScan {
        termsOfUseUrl = "https://gradle.com/help/legal-terms-of-use"
        termsOfUseAgree = "yes"
        publishing.onlyIf { System.getenv("CI") != null }
        // Tag by what actually explains a slow build later: which workflow it ran in, on which
        // branch. Without these a scan tells you a build was slow, not why.
        tag(if (System.getenv("CI") != null) "CI" else "local")
        System.getenv("GITHUB_WORKFLOW")?.let { value("workflow", it) }
        System.getenv("GITHUB_REF_NAME")?.let { value("branch", it) }
    }
}

dependencyResolutionManagement {
    // PREFER_SETTINGS: the Kotlin/Wasm toolchain plugins add Node/Yarn/Binaryen distribution repos at
    // project level for the wasmJs() targets (result/common/mvi-core/feedback/designsystem);
    // FAIL_ON_PROJECT_REPOS would reject those.
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        // Cashfree nextgen SDK (com.cashfree.pg:api / :ui) is published only to Cashfree's own repo.
        maven {
            url = uri("https://maven.cashfree.com/release")
            content { includeGroup("com.cashfree.pg") }
        }
        // Square In-App Payments SDK (com.squareup.sdk.in-app-payments:*) is published only here, not
        // Maven Central. com.squareup.android:truststore/socket-factory are transitive deps also
        // hosted only here (card-entry's own .pom omits them).
        maven {
            url = uri("https://sdk.squareup.com/public/android")
            content {
                includeGroup("com.squareup.sdk.in-app-payments")
                includeGroup("com.squareup.android")
            }
        }
        // Node.js / Yarn / Binaryen distributions for the Kotlin/Wasm toolchain (wasmJs browser()).
        ivy {
            name = "Node.js Distributions"
            url = uri("https://nodejs.org/dist")
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy {
            name = "Yarn Distributions"
            url = uri("https://github.com/yarnpkg/yarn/releases/download")
            patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
        ivy {
            name = "Binaryen Distributions"
            url = uri("https://github.com/WebAssembly/binaryen/releases/download")
            patternLayout { artifact("version_[revision]/[artifact]-version_[revision]-[classifier].[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.github.webassembly", "binaryen") }
        }
    }
}

rootProject.name = "kmp-toolkit"

// One monorepo, natural module paths — no ":lib" collision workaround needed (that only existed
// because the modules used to be separate included builds). Each module publishes com.siddharth.kmp:<name>.
include(":result")
include(":common")
include(":mvi-core")
include(":network")
include(":network-testing")
// :security stays Android-only on purpose — it is the VAPT surface (hook/SSL-bypass/root detection,
// FLAG_SECURE, certificate pinning) and none of that has an iOS counterpart worth faking. The two
// pieces of it that DO belong on both platforms were split out rather than stubbed:
include(":security")
include(":biometric")
include(":secure-store")
include(":device-integrity")
include(":settings")
include(":settings-testing")
include(":auth")
include(":netlog")
include(":designsystem")
include(":designsystem-ai")
include(":designsystem-payments")
include(":ai")
include(":ai-mlkit")
include(":designsystem-wallet-gms")
include(":ai-testing")
include(":llm-chat")
include(":feedback")
include(":location")
include(":app-shell")
// Opt-in fused-location impl (Google Play Services), split out of app-shell's own androidMain so
// a consumer that never depends on this module carries zero play-services-location on its
// classpath. See app-shell-location-gms/build.gradle.kts.
include(":app-shell-location-gms")
include(":payments-api")
include(":offline-outbox")
include(":offline-outbox-testing")
include(":offline-sync")
include(":store")
include(":bots-policy")
// :charts is deliberately NOT part of :designsystem - that module is consumed by Doori's Wear
// target and a chart library has no business in a watch build. :charts depends on :designsystem
// for tokens; never the reverse.
include(":charts")
include(":provider:stripe")
include(":provider:upi-intent")
include(":provider:cashfree")
// iOS-only, on purpose — there is no Apple Pay on Android, so the module declares no android
// target rather than shipping a stub actual that compiles everywhere and pays nobody.
include(":provider:applepay")
include(":provider:googlepay")
include(":provider:omise")
include(":provider:razorpay")
include(":provider:square")
include(":provider:hosted-webview")
include(":provider:flutterwave")
include(":provider:paystack")
include(":provider:paytm")
include(":provider:stripe-connect")
include(":provider:cash")
include(":provider:nmi")
include(":provider:peach")
include(":provider:mobile-money")
include(":provider:mpesa")
include(":provider:wallet")
include(":provider:xendit")
