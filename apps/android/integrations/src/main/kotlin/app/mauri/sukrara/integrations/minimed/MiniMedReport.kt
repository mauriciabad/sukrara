// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.Intent
import app.mauri.sukrara.integrations.R

/**
 * *Send report* when Sukrara can't read a MiniMed Mobile version (docs/51 "Check failed", "Not recognised"): the share
 * sheet with Sukrara's and MiniMed's versions and the names of the checks that failed. Never a reading, a message
 * MiniMed showed or anything about the person: what a fix needs, nothing else.
 */
object MiniMedReport {
    fun intent(
        context: Context,
        page: MiniMedPage,
        appVersion: String,
    ): Intent {
        val r = page.result
        val body =
            buildString {
                appendLine("Sukrara $appVersion")
                appendLine("MiniMed Mobile ${page.versionName.orEmpty()} (${r?.versionCode ?: "?"}, ${page.pkg.orEmpty()})")
                appendLine("Check: ${r?.check ?: "none"} ${r?.passed ?: 0}/${r?.total ?: 0}")
                appendLine("Channel: ${page.channel.id}")
                r?.failed?.forEach { appendLine("Failed: $it") }
            }
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.in_minimed_report_subject, page.versionName.orEmpty()))
                .putExtra(Intent.EXTRA_TEXT, body)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
