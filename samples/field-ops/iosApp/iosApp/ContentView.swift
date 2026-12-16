import UIKit
import SwiftUI
// SharedUi is the framework :shared-ui links (baseName in shared-ui/build.gradle.kts). The Xcode project does not
// run Gradle: build it first with ./gradlew :shared-ui:linkDebugFrameworkIosSimulatorArm64.
import SharedUi

struct ComposeView: UIViewControllerRepresentable {
    // MainViewControllerKt is Kotlin's class for shared-ui/src/iosMain/.../MainViewController.kt.
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(autoDemo: ProcessInfo.processInfo.arguments.contains("-autodemo"))
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(edges: .all)
    }
}
