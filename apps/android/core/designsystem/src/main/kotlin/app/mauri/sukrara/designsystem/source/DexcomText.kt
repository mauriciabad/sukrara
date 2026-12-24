// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomRepeats
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit

/** A glucose nobody can date, as the words beside the card write it: *52 mg/dL*, or the sensor's bounds (*< 40 mg/dL*). */
@Composable
fun undatedText(n: UndatedNumber): String {
    val unit = LocalGlucoseUnit.current
    val locale = LocalConfiguration.current.locales[0]
    val number =
        when {
            GlucoseRange.isLo(n.mgdl) -> "< " + unit.text(GlucoseRange.FLOOR, locale)
            GlucoseRange.isHi(n.mgdl) -> "> " + unit.text(GlucoseRange.CEILING, locale)
            else -> unit.text(n.mgdl, locale)
        }
    return "$number ${unit.symbol}"
}

/**
 * THE words of the Dexcom app's notification as a source (docs/56, contracts/sources/dexcom-app/health.json), the same on
 * home, Settings › Source and setup: what is happening and what to do, in a sentence. [app] = the Dexcom app's name (*Dexcom
 * G7*), [setting] = its own name for the notification (*Quick Glance*, read from the installed app), [since] = the time of
 * the last reading, [shows] = a number of unknown age it shows now ([low]: the alerts take it for one, so what to do is said),
 * [showsSince] = the time it began, once it [UndatedNumber.lasts]: since when then takes *age unknown*'s place everywhere,
 * [repeats] = what a number that repeats is, [here] = the names of the Dexcom apps here when the person has to say which one.
 * Null while readings come: nothing to say.
 */
@Composable
fun dexcomStateText(
    health: DexcomHealth,
    app: String?,
    setting: String? = null,
    since: String? = null,
    shows: UndatedNumber? = null,
    showsSince: String? = null,
    low: Boolean = shows?.low == true,
    repeats: DexcomRepeats = DexcomRepeats(),
    here: List<String> = emptyList(),
): String? {
    val name = app ?: stringResource(R.string.ds_flow_dexcom_app)
    return when (health) {
        DexcomHealth.AccessNeeded -> {
            stringResource(R.string.ds_dexcom_access, name)
        }

        DexcomHealth.AppMissing -> {
            when (here.size) {
                0 -> stringResource(R.string.ds_dexcom_missing)
                1 -> stringResource(R.string.ds_dexcom_choose_left, here.single())
                else -> stringResource(R.string.ds_dexcom_choose)
            }
        }

        DexcomHealth.AppChanged, DexcomHealth.NotRecognised -> {
            stringResource(R.string.ds_dexcom_changed, name)
        }

        DexcomHealth.QuickGlanceOff -> {
            stringResource(R.string.ds_dexcom_quick_glance_off, name, setting ?: stringResource(R.string.ds_dexcom_quick_glance))
        }

        DexcomHealth.NotPosting -> {
            stringResource(R.string.ds_dexcom_not_posting, name)
        }

        DexcomHealth.WarmingUp -> {
            stringResource(R.string.ds_dexcom_warming)
        }

        DexcomHealth.SensorEnded -> {
            stringResource(R.string.ds_dexcom_ended, name)
        }

        DexcomHealth.NoReading -> {
            stringResource(R.string.ds_dexcom_no_reading, name)
        }

        DexcomHealth.Waiting -> {
            when {
                shows == null -> stringResource(R.string.ds_dexcom_waiting)
                low && showsSince != null -> stringResource(R.string.ds_dexcom_still, name, undatedText(shows), showsSince)
                low -> stringResource(R.string.ds_dexcom_unsure_low, name, undatedText(shows))
                showsSince != null -> stringResource(R.string.ds_dexcom_old, name, showsSince)
                else -> stringResource(R.string.ds_dexcom_unsure, name, undatedText(shows))
            }
        }

        DexcomHealth.Unchanged -> {
            val bound = repeats.bound
            when {
                since == null -> stringResource(R.string.ds_dexcom_waiting)

                // LOW and HIGH are one word for everything beyond: never *steady*
                bound != null -> stringResource(R.string.ds_dexcom_still, name, undatedText(bound), since)

                repeats.steady -> stringResource(R.string.ds_dexcom_same, name, since)

                // under a slanted arrow no number stands still
                else -> stringResource(R.string.ds_dexcom_old, name, since)
            }
        }

        DexcomHealth.Live -> {
            null
        }
    }
}
