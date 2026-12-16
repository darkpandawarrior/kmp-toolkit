package dev.outboxdemo.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.outboxdemo.ui.StoreTasksApp

fun main(args: Array<String>) =
    application {
        Window(onCloseRequest = ::exitApplication, title = "Store Tasks", state = rememberWindowState(width = 430.dp, height = 880.dp)) {
            StoreTasksApp(autoDemo = "--autodemo" in args)
        }
    }
