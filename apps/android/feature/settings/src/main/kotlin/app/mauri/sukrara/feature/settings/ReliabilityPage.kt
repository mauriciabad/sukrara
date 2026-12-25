// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.UnlockedSound
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.DndChoice
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.UnlockedSoundAnswer
import app.mauri.sukrara.designsystem.rows.iconRes
import app.mauri.sukrara.designsystem.rows.nameRes
import app.mauri.sukrara.designsystem.rows.onThisAndroid
import app.mauri.sukrara.designsystem.rows.whyRes
import app.mauri.sukrara.designsystem.support.reportProblem
import app.mauri.sukrara.feature.settings.search.Section
import com.android.settingslib.spa.widget.preference.StatusBannerLevel
import com.android.settingslib.spa.widget.preference.StatusBannerPreference
import com.android.settingslib.spa.widget.preference.StatusBannerPreferenceModel
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsTitle
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Alert reliability: the same checklist as home's row and the setup step, every item an SPA row with its own icon and
 * its state (in words; the error colour while missing) and, while missing, the row opens the system screen for it
 * (TalkBack: "double tap to fix"; a failed alert step: copies the report). SPA's status banner says when all is on.
 * Two items carry their own controls: *Do Not Disturb* (never a fault: where Sukrara stands, and one button to change
 * it, #184) and *Sound while the phone is unlocked* (a test alert and what it did, #183; from Android 15 on). The page refreshes
 * when it comes back.
 * *Check it now* sends the real test alert ([TestAlert]; shown once [alerts] are read).
 */
@Composable
internal fun ReliabilityContent(
    readiness: AlertReadiness,
    onFix: (AlertRequirement) -> Unit,
    onAnswerUnlockedSound: (UnlockedSound) -> Unit = {},
    onTestUnlockedSound: () -> Boolean = { false },
    onLetThroughDnd: (Boolean) -> Unit = {},
    /** *Show warning* on a silenced alert channel whose warning the person hid (home's *Hide warning*). */
    onShowQuietWarning: () -> Unit = {},
    alerts: AlertSettings? = null,
    playback: AlertPlayback = AlertPlayback.None,
    /** *See also* Alerts (docs/35 §7: Alerts ↔ Alert reliability). */
    openAlerts: () -> Unit = {},
    onBack: () -> Unit,
) {
    SettingsPage(stringResource(R.string.st_reliability_title), onBack) {
        if (readiness.ready) ReadyBanner()
        val context = LocalContext.current
        SettingsGroup {
            // a failed alert step is a state of the moment, not a setting: listed only while it lasts
            for (requirement in AlertRequirement.entries.filter { (it.inSetup && it.onThisAndroid) || it in readiness.missing }) {
                val missing = requirement in readiness.missing
                val title = stringResource(requirement.nameRes())
                val why = stringResource(requirement.whyRes())
                when {
                    requirement == AlertRequirement.DoNotDisturb -> {
                        // a choice, never a fault: its statement says where it stands, its button changes it
                        ControlRow(title, why) { DndChoice(readiness.dnd, onLetThroughDnd) }
                    }

                    requirement == AlertRequirement.SoundWhenUnlocked -> {
                        // answered or not, the answer stays changeable here (test again, or the other answer)
                        val state = stringResource(if (missing) R.string.st_req_missing else R.string.st_req_ok)
                        ControlRow(title, "$state · $why", warning = missing) {
                            UnlockedSoundAnswer(
                                readiness.unlockedSound,
                                readiness.soundTest,
                                onTestUnlockedSound,
                                { onFix(requirement) },
                                onAnswerUnlockedSound,
                            )
                        }
                    }

                    // silenced on purpose (home's Hide warning): said so, with the way back and Android's page
                    requirement == AlertRequirement.AlertChannel && readiness.quietHidden -> {
                        ControlRow(title, stringResource(R.string.st_req_hidden) + " · " + why) {
                            QuietHiddenButtons(onShow = onShowQuietWarning, onFix = { onFix(requirement) })
                        }
                    }

                    !missing -> {
                        InfoRow(title, summary = stringResource(R.string.st_req_ok) + " · " + why, icon = requirement.iconRes())
                    }

                    // a failed alert step (an alert that couldn't be shown, or another step): its way out is the report
                    requirement == AlertRequirement.AlertShown || requirement == AlertRequirement.AlertDelivery -> {
                        ActionRow(
                            title,
                            { context.reportProblem() },
                            summary = stringResource(R.string.st_req_failed) + " · " + why,
                            icon = requirement.iconRes(),
                            warning = true,
                            onClickLabel = stringResource(DsR.string.ds_report_problem_action),
                        )
                    }

                    else -> {
                        NavigationRow(
                            title,
                            { onFix(requirement) },
                            summary = stringResource(R.string.st_req_missing) + " · " + why,
                            icon = requirement.iconRes(),
                            warning = true,
                            onClickLabel = stringResource(R.string.st_fix),
                        )
                    }
                }
            }
        }
        if (alerts != null) {
            SettingsGroup(title = stringResource(R.string.st_reliability_test_title)) { ReliabilityTestRow(alerts, playback) }
        }
        FooterText(stringResource(R.string.st_reliability_footer))
        SeeAlso(
            listOf(
                SeeAlsoLink(stringResource(R.string.st_alerts_title), stringResource(R.string.st_see_alerts), Section.Alerts, openAlerts),
            ),
        )
    }
}

/** *Show warning* (the way back from home's *Hide warning*) and *Fix* (Android's page for the channel). */
@Composable
private fun QuietHiddenButtons(
    onShow: () -> Unit,
    onFix: () -> Unit,
) {
    val haptics = rememberHaptics()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                haptics.confirm()
                onShow()
            },
            modifier = Modifier.heightIn(min = 48.dp).testTag("quiet-show"),
        ) { Text(stringResource(R.string.st_quiet_show)) }
        TextButton(onClick = onFix, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.st_fix)) }
    }
}

/** The test tag of the banner that says everything alerts need is on. */
internal const val READY_BANNER_TAG = "reliability-ready"

/** SPA's StatusBannerPreference at the top while everything alerts need is on (Safety Center's "all good"). */
@Composable
private fun ReadyBanner() {
    val title = stringResource(R.string.st_reliability_ready)
    val check = ImageVector.vectorResource(DsR.drawable.ds_ic_check_circle)
    Box(Modifier.testTag(READY_BANNER_TAG)) {
        StatusBannerPreference(
            object : StatusBannerPreferenceModel {
                override val title = title
                override val icon: @Composable () -> ImageVector = { check }
                override val iconLevel = StatusBannerLevel.LOW
            },
        )
    }
}

/**
 * An item with its own controls (Do Not Disturb's choice, the unlocked-sound test) as one row of the group: SPA's
 * title and body, then [controls]. [warning]: the body in the error colour (the item is missing).
 */
@Composable
private fun ControlRow(
    title: String,
    summary: String,
    warning: Boolean = false,
    controls: @Composable () -> Unit,
) {
    CardRow(title = title) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            SettingsTitle(title)
            if (warning) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            } else {
                SettingsBody(summary)
            }
        }
        controls()
    }
}
