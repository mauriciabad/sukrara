// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.alerts

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.alerts.AlertRinger
import app.mauri.sukrara.alerts.RingPreset
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.MoveRules
import app.mauri.sukrara.designsystem.icons.PackageIcon
import app.mauri.sukrara.designsystem.rows.CheckboxRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The pump's official app installed on this phone (contracts/alerts/SPEC.md §2 "Alert sources"): its package and name. */
data class PumpApp(
    val pkg: String,
    val label: String,
)

/** The pump and loop apps that ring on this phone (their packages: `MoveRules.LOOP_APPS`), the official ones first. */
object PumpApps {
    /** The first installed, null = none (the queries are in `:integrations`' manifest). */
    fun installed(ctx: Context): PumpApp? {
        val pm = ctx.packageManager
        return MoveRules.LOOP_APPS.sortedBy { it == AAPS }.firstNotNullOfOrNull { pkg ->
            runCatching {
                val app = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                PumpApp(pkg, pm.getApplicationLabel(app).toString())
            }.getOrNull()
        }
    }

    /** Its notification settings, where Android lets her lower or turn off what it rings. */
    fun notificationSettings(pkg: String): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private const val AAPS = "info.nightscout.androidaps"
}

/** The pump's official app on this phone, looked up off the main thread (null until found, or none). */
@Composable
fun rememberPumpApp(): PumpApp? {
    val ctx = LocalContext.current
    val app by produceState<PumpApp?>(null, ctx) { value = withContext(Dispatchers.IO) { PumpApps.installed(ctx) } }
    return app
}

/** [rings] in the row's words, in their order ("Your pump, Sukrara"); null = not answered. */
@Composable
fun ringsSummary(
    rings: Set<AlertRinger>,
    app: PumpApp?,
): String? {
    if (rings.isEmpty()) return null
    val names =
        AlertRinger.entries.filter { it in rings }.map {
            when (it) {
                AlertRinger.PUMP -> stringResource(R.string.ds_rings_pump)
                AlertRinger.APP -> app?.label ?: stringResource(R.string.ds_rings_app)
                AlertRinger.SUKRARA -> stringResource(R.string.ds_rings_sukrara)
            }
        }
    return names.joinToString(", ")
}

/** What Sukrara does for [rings] (SPEC §2 "Alert sources"): the line under the choice. */
@Composable
fun ringsEffect(rings: Set<AlertRinger>): String =
    stringResource(
        when {
            rings.isEmpty() -> {
                R.string.ds_rings_effect_unanswered
            }

            else -> {
                when (RingPreset.of(rings)) {
                    RingPreset.AS_SET -> R.string.ds_rings_effect_as_set
                    RingPreset.BESIDE -> R.string.ds_rings_effect_beside
                    RingPreset.QUIET -> R.string.ds_rings_effect_quiet
                }
            }
        },
    )

/**
 * *Where alerts ring* (SPEC §2 "Alert sources", docs/50 "Alerts and prompts"): the pump, its app and
 * Sukrara as check boxes, any mix; none = not answered (Sukrara as set). Beside a source she unticked, how to quiet it
 * (Sukrara can't): the pump's own menu, and the app's notification settings ([app] installed). Under it, what Sukrara
 * does. Each tick is saved at once ([onToggle]: applied to the stored answer, never to a stale copy); the same choice in setup's pump step and Settings › Alerts › Where
 * alerts ring (the one-time home tip opens the page).
 */
@Composable
fun AlertSourcesChoice(
    rings: Set<AlertRinger>,
    onToggle: (AlertRinger, Boolean) -> Unit,
    app: PumpApp?,
    modifier: Modifier = Modifier,
    onOpenApp: (PumpApp) -> Unit = {},
    /** The group's title; null where the page's own title already says it. */
    title: String? = null,
    greyed: Greyed? = null,
) {
    val answered = rings.isNotEmpty()

    fun toggle(r: AlertRinger) = { on: Boolean -> onToggle(r, on) }
    Column(modifier.animateContentSize().testTag(ALERT_SOURCES_TAG)) {
        SettingsGroup(title = title, greyed = greyed) {
            CheckboxRow(
                stringResource(R.string.ds_rings_pump),
                AlertRinger.PUMP in rings,
                toggle(AlertRinger.PUMP),
                summary =
                    stringResource(if (answered && AlertRinger.PUMP !in rings) R.string.ds_rings_pump_off else R.string.ds_rings_pump_what),
                icon = R.drawable.ds_ic_dia_pump,
            )
            CheckboxRow(
                app?.label ?: stringResource(R.string.ds_rings_app),
                AlertRinger.APP in rings,
                toggle(AlertRinger.APP),
                summary =
                    stringResource(
                        if (answered &&
                            AlertRinger.APP !in rings
                        ) {
                            R.string.ds_rings_app_off
                        } else {
                            R.string.ds_rings_app_what
                        },
                    ),
                icon = R.drawable.ds_ic_smartphone,
                // the app named in the row by its own icon
                leading = app?.let { { PackageIcon(it.pkg) } },
            )
            if (answered && AlertRinger.APP !in rings && app != null) {
                OpenRow(
                    stringResource(R.string.ds_rings_app_open, app.label),
                    { onOpenApp(app) },
                    icon = R.drawable.ds_ic_notifications_off,
                )
            }
            CheckboxRow(
                stringResource(R.string.ds_rings_sukrara),
                AlertRinger.SUKRARA in rings,
                toggle(AlertRinger.SUKRARA),
                summary = stringResource(R.string.ds_rings_sukrara_what),
                icon = R.drawable.ds_ic_notifications_active,
            )
        }
        FooterText(ringsEffect(rings))
    }
}

/** [AlertSourcesChoice]'s test tag. */
const val ALERT_SOURCES_TAG = "alert-sources"
