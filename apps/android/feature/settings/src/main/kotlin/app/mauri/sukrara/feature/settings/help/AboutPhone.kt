// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.Context
import android.os.Build
import app.mauri.sukrara.core.data.support.SupportFacts
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.support.Redact
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.rows.nameRes
import app.mauri.sukrara.designsystem.source.shortRes
import app.mauri.sukrara.designsystem.version.AppBuildInfo
import app.mauri.sukrara.feature.settings.Distribution
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.versionSummary
import java.util.Locale

/** One line of *About this phone*: its page shows it as a row, the message as "title: value". */
data class AboutLine(
    val title: String,
    val value: String,
)

/**
 * *About this phone*: only what decides which code runs (the version, the phone, the source, the pump, the alerts and
 * what they miss), never a name, a serial number or an amount. [app] and [phone] come from the phone, the rest from
 * what Sukrara last wrote down ([SupportFacts]), so it is known also when Sukrara can't open.
 */
class AboutPhone(
    private val context: Context,
    private val facts: SupportFacts,
    private val distribution: Distribution,
    /** The watch's model is said only when the problem is on the watch. */
    private val place: ReportPlace,
) {
    /** "Sukrara 0.24.0" (a development build says which). */
    val app: String = "Sukrara " + AppBuildInfo.report(context)

    private val maker = Build.MANUFACTURER.replaceFirstChar { it.titlecase(Locale.ROOT) }
    private val android = "Android ${Build.VERSION.RELEASE}"
    private val watches =
        facts.watches
            .takeIf { place == ReportPlace.Watch }
            .orEmpty()
            .distinct()

    /** The sensor this phone itself reads; whom a follower follows has one, but it isn't this phone's to tell. */
    private val sensor = facts.sensor.takeUnless { facts.follower }

    private val source: String?
        get() =
            SourceKind
                .of(facts.source)
                ?.let { context.getString(it.shortRes()).replaceFirstChar(Char::titlecase) }

    /** The row's one line: "Sukrara 0.24.0, Pixel 9, Android 17, Libre 3". */
    val summary: String
        get() =
            listOfNotNull(
                app,
                Build.MODEL,
                android,
                if (facts.follower) context.getString(R.string.st_rep_follower) else sensor ?: source,
                facts.pump,
            ).plus(watches).joinToString()

    val lines: List<AboutLine>
        get() =
            listOfNotNull(
                AboutLine(
                    "Sukrara",
                    versionSummary(context, AppBuildInfo.version(context), distribution, AppBuildInfo.build(context)),
                ),
                AboutLine(context.getString(R.string.st_rep_about_phone), "$maker ${Build.MODEL} · $android"),
                AboutLine(
                    context.getString(R.string.st_rep_about_source),
                    listOfNotNull(source, sensor, context.getString(R.string.st_rep_follower).takeIf { facts.follower })
                        .joinToString(" · ")
                        .ifEmpty { context.getString(R.string.st_rep_about_none) },
                ),
                facts.pump?.let { AboutLine(context.getString(R.string.st_rep_about_pump), it) },
                watches.takeIf { it.isNotEmpty() }?.let { AboutLine(context.getString(R.string.st_rep_about_watch), it.joinToString()) },
                AboutLine(context.getString(R.string.st_rep_about_alerts), alerts()),
            )

    /** The lines as the message says them. */
    fun text(): List<String> = lines.map { "${it.title}: ${it.value}" }

    /** "On · Alert sound: missing", with the steps that failed in the words the code gives them. */
    private fun alerts(): String {
        val on = context.getString(if (facts.alertsOn) R.string.st_rep_alerts_on else R.string.st_rep_alerts_off)
        val missing =
            AlertRequirement.entries
                .filter { it.name in facts.missing }
                .map { context.getString(R.string.st_rep_alerts_missing, context.getString(it.nameRes())) }
        return (listOf(on) + missing + facts.failedSteps.map(Redact::scrub)).joinToString(" · ")
    }
}
