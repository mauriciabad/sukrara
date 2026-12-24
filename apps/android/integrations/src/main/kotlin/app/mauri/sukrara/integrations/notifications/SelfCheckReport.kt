// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import android.content.Intent
import app.mauri.sukrara.integrations.R

/**
 * *Send report* when Sukrara can't read a version of an app (docs/51 "Check failed", "Not recognised"): the share sheet with
 * Sukrara's and the app's versions and the names of the checks that failed. Never a reading, a message the app showed or
 * anything about the person: what a fix needs, nothing else.
 */
object SelfCheckReport {
    /** [pkg] of [app] at [versionName], the record of its check (null = none ran) and the [state] of reading it (an id). */
    fun intent(
        context: Context,
        app: ReadApp,
        pkg: String?,
        versionName: String?,
        record: AppCheckRecord?,
        state: String,
        sukraraVersion: String,
    ): Intent {
        val name = app.name(pkg)
        val version = versionName.orEmpty()
        val body =
            buildString {
                appendLine("Sukrara $sukraraVersion")
                appendLine("$name $version (${record?.versionCode ?: "?"}, ${pkg.orEmpty()})")
                appendLine("Check: ${record?.check ?: "none"} ${record?.passed ?: 0}/${record?.total ?: 0}")
                appendLine("Channel: $state")
                record?.failed?.forEach { appendLine("Failed: $it") }
            }
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.in_app_report_subject, name, version))
                .putExtra(Intent.EXTRA_TEXT, body)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
