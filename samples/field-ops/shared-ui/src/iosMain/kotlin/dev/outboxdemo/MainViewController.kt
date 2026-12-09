package dev.outboxdemo

import androidx.compose.ui.window.ComposeUIViewController
import dev.outboxdemo.ui.StoreTasksApp
import platform.UIKit.UIViewController

/** The only Kotlin symbol Swift calls: `MainViewControllerKt.MainViewController(autoDemo:)` in iosApp/iosApp/ContentView.swift. */
@Suppress("ktlint:standard:function-naming")
fun MainViewController(autoDemo: Boolean = false): UIViewController = ComposeUIViewController { StoreTasksApp(autoDemo) }
