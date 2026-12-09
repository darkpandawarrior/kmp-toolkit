package com.siddharth.kmp.offlineoutbox

import androidx.sqlite.SQLiteConnection

// androidx.sqlite spells "run one statement" differently on web (suspend, webMain) and elsewhere (blocking,
// nonWebMain), and neither spelling is visible from commonMain. Migrations are suspend in Room 3, so the
// expect is too; each actual calls the platform's own execSQL.
internal expect suspend fun SQLiteConnection.runSql(sql: String)
