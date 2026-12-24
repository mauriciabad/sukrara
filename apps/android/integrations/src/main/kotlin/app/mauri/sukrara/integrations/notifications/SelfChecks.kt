// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.notifications.AppCheck
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** How the check of one version of an app ended: its [check], the cases that [passed] of [total], the names of those that failed. */
data class AppCheckResult(
    val check: AppCheck,
    val passed: Int,
    val total: Int,
    val failed: List<String> = emptyList(),
)

/** The check of one version of an app as stored (the field names are the state files': they stay). */
@Serializable
data class AppCheckRecord(
    val pkg: String,
    val versionCode: Long,
    val versionName: String = "",
    val check: String,
    val passed: Int = 0,
    val total: Int = 0,
    val failed: List<String> = emptyList(),
    val atS: Long = 0,
)

/** A self-check running now: of [versionName], [done] of [total] cases. */
data class AppChecking(
    val pkg: String,
    val versionCode: Long,
    val versionName: String,
    val done: Int,
    val total: Int,
)

/** The record of [pkg] at [versionCode], null = it wasn't checked. */
fun List<AppCheckRecord>.recordOf(
    pkg: String?,
    versionCode: Long?,
): AppCheckRecord? = lastOrNull { it.pkg == pkg && it.versionCode == versionCode }

/** With [rec] in the place of the version's older record: the newest [KEEP_CHECKS] stay. */
fun List<AppCheckRecord>.keeping(rec: AppCheckRecord): List<AppCheckRecord> =
    (filterNot { it.pkg == rec.pkg && it.versionCode == rec.versionCode } + rec).takeLast(KEEP_CHECKS)

/** One thing a self-check tries, by [name]: it [passes] or not (an error is a failure). */
class SelfCheckCase(
    val name: String,
    val passes: () -> Boolean,
)

/** Tries every case, telling [progress] each one done of the total. [reduced]: a pass is only [AppCheck.Reduced]. */
fun runSelfCheck(
    cases: List<SelfCheckCase>,
    reduced: Boolean = false,
    progress: (done: Int, total: Int) -> Unit = { _, _ -> },
): AppCheckResult {
    val failed = ArrayList<String>()
    for ((i, c) in cases.withIndex()) {
        val ok =
            try {
                c.passes()
            } catch (_: Exception) {
                false
            }
        if (!ok) failed += c.name
        progress(i + 1, cases.size)
    }
    val check =
        when {
            failed.isNotEmpty() || cases.isEmpty() -> AppCheck.Failed
            reduced -> AppCheck.Reduced
            else -> AppCheck.Passed
        }
    return AppCheckResult(check, cases.size - failed.size, cases.size, failed)
}

/**
 * A source's self-checks: a new version of its app is checked on the phone before anything it posts is trusted. Runs one
 * ([run]) on the readers' looper with its progress in [running]; the source keeps the record. [reader] names it in the log.
 */
class SelfChecks(
    private val reader: String,
    private val phone: ReaderPhone,
    private val clock: Clock,
    private val log: (String) -> Unit,
) {
    private val runningFlow = MutableStateFlow<AppChecking?>(null)

    /** The check running now, null = none. */
    val running: StateFlow<AppChecking?> = runningFlow.asStateFlow()

    /** Runs [check] of [pkg] at [versionCode] and gives its record. */
    suspend fun run(
        pkg: String,
        versionCode: Long,
        check: (progress: (Int, Int) -> Unit) -> AppCheckResult,
    ): AppCheckRecord {
        val name = phone.versionName(pkg).orEmpty()
        runningFlow.value = AppChecking(pkg, versionCode, name, 0, 0)
        val r =
            try {
                withContext(phone.worker) {
                    check { done, total -> runningFlow.value = AppChecking(pkg, versionCode, name, done, total) }
                }
            } finally {
                runningFlow.value = null
            }
        log("$reader check $pkg version $versionCode: ${r.check.id}, ${r.passed} of ${r.total} checks")
        return AppCheckRecord(pkg, versionCode, name, r.check.id, r.passed, r.total, r.failed.take(MAX_FAILED), clock.now().epochSecond)
    }
}

private const val KEEP_CHECKS = 3
private const val MAX_FAILED = 20
