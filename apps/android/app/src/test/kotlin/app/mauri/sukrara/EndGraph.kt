// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Ends a test's graph and waits for its work to end: every test of the module runs in one process, where Robolectric
 * shares the posted notifications, the started services and the lock state, and a failure nobody catches reaches whichever
 * test runs then. Work caught inside an Android call while Robolectric resets between two tests can also stay in that call
 * for good: a full core, and a JVM that neither a kill nor `jstack` gets to stop (`jhsdb jstack --pid` still shows it).
 */
fun AppGraph.end() {
    monitor.notification.close()
    runBlocking { withTimeoutOrNull(5_000) { scope.coroutineContext.job.cancelAndJoin() } }
}
