package com.siddharth.kmp.settings.testing

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.ObservableSettings

/**
 * The toolkit's in-memory `Settings` for tests: no Keystore, no Keychain, no files, the same on every target. It
 * is multiplatform-settings' [MapSettings], which is an [ObservableSettings], so code that takes a plain
 * `Settings` (`TokenStore`, `SettingsSecureStore`, an app's own preferences class) and code that listens for
 * changes both work unchanged.
 *
 * It stands in for `SecureSettingsFactory.create()`. That factory is an `expect class` and cannot be swapped,
 * so production code should depend on `Settings` and let the caller pass either one.
 */
typealias InMemorySettings = MapSettings

/** An [InMemorySettings] pre-loaded with [initial] values, e.g. `inMemorySettings("token" to "abc", "count" to 3)`. */
fun inMemorySettings(vararg initial: Pair<String, Any>): InMemorySettings = MapSettings(*initial)
