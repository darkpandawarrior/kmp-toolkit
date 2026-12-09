package com.siddharth.kmp.offlineoutbox

import kotlin.time.Clock

actual fun epochMillis(): Long = Clock.System.now().toEpochMilliseconds()
