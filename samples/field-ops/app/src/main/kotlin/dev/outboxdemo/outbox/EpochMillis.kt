package dev.outboxdemo.outbox

// kmp-toolkit has expect/actual epochMillis(); the Android actual is exactly this
// (offline-outbox/src/androidMain/.../EpochMillis.kt). Inlined because this demo is Android only.
internal fun epochMillis(): Long = System.currentTimeMillis()
