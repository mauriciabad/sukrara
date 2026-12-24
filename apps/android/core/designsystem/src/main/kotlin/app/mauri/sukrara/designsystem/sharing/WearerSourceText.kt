// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.sharing

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.WearerSource

/**
 * The followed person's source status in words (#265, contracts/sources/status.json `words`, en + es): the no-data
 * reason while their phone is heard (home), the rows of Settings › Source's following page. The Mac writes the same.
 */
object WearerSourceText {
    /** A no-data reason's title and sentence. */
    data class Reason(
        val title: String,
        val body: String,
    )

    /**
     * The reason while the phone is connected: the source's problem (*No readings from LibreLinkUp* · *It answers, but
     * has nothing new. Their phone is connected: last heard 10:12.*) or, with the source fine, *Readings aren't
     * arriving*. [heard] = when it was last heard as the app writes it; [until] = LibreView's maintenance end as a clock
     * time, null = none known.
     */
    fun reason(
        res: Resources,
        source: WearerSource,
        heard: String,
        until: String?,
    ): Reason {
        val from = res.getString(from(source.kind))
        val connected = res.getString(R.string.ds_wearer_connected, heard)
        if (source.fine) {
            return Reason(
                res.getString(R.string.ds_wearer_title_not_arriving),
                res.getString(R.string.ds_wearer_not_arriving, from) + " " + connected,
            )
        }
        return Reason(res.getString(R.string.ds_wearer_title_source, from), why(res, source, until) + " " + connected)
    }

    /** How the source is doing for the Settings row: *Working*, or the state's sentence. */
    fun state(
        res: Resources,
        source: WearerSource,
        until: String?,
    ): String = if (source.fine) res.getString(R.string.ds_wearer_row_fine) else why(res, source, until)

    /** The source's name for the Settings row (*LibreLinkUp*, *Sensor, read by Sukrara*), null for one this app doesn't know. */
    @StringRes
    fun name(kind: SourceKind?): Int? =
        when (kind) {
            SourceKind.Sensor -> R.string.ds_wearer_name_sensor
            SourceKind.PhoneApp -> R.string.ds_wearer_name_phone_app
            SourceKind.Nightscout -> R.string.ds_wearer_name_nightscout
            SourceKind.LibreLinkUp -> R.string.ds_wearer_name_libre_link_up
            SourceKind.DexcomApp -> R.string.ds_wearer_name_dexcom_app
            SourceKind.DexcomShare -> R.string.ds_wearer_name_dexcom_share
            SourceKind.MiniMed -> R.string.ds_wearer_name_mini_med
            else -> null
        }

    /** The sensor family's name (brand names, the same in every language), null when not said or unknown. */
    fun sensor(source: WearerSource): String? = source.sensor?.let(WearerSource.SENSORS::get)

    /** What *No readings from* and *nothing from* name: the source, or their phone when it isn't known. */
    @StringRes
    fun from(kind: SourceKind?): Int =
        when (kind) {
            SourceKind.Sensor -> R.string.ds_wearer_from_sensor
            SourceKind.PhoneApp -> R.string.ds_wearer_from_phone_app
            SourceKind.Nightscout -> R.string.ds_wearer_from_nightscout
            SourceKind.LibreLinkUp -> R.string.ds_wearer_from_libre_link_up
            SourceKind.DexcomApp -> R.string.ds_wearer_from_dexcom_app
            SourceKind.DexcomShare -> R.string.ds_wearer_from_dexcom_share
            SourceKind.MiniMed -> R.string.ds_wearer_from_mini_med
            else -> R.string.ds_wearer_from_phone
        }

    private fun why(
        res: Resources,
        source: WearerSource,
        until: String?,
    ): String {
        if (source.st == "maintenance" && until != null) return res.getString(R.string.ds_wearer_maintenance_until, until)
        return STATES[source.st]?.let(res::getString).orEmpty()
    }

    /** Every problem state's sentence (status.json `states` without `fine`; `WearerSourceTextTest`). */
    val STATES: Map<String, Int> =
        mapOf(
            "noReadings" to R.string.ds_wearer_st_no_readings,
            "bluetoothOff" to R.string.ds_wearer_st_bluetooth_off,
            "twoApps" to R.string.ds_wearer_st_two_apps,
            "scanNeeded" to R.string.ds_wearer_st_scan_needed,
            "pairAgain" to R.string.ds_wearer_st_pair_again,
            "needsThem" to R.string.ds_wearer_st_needs_them,
            "ended" to R.string.ds_wearer_st_ended,
            "noSensor" to R.string.ds_wearer_st_no_sensor,
            "monitoringStopped" to R.string.ds_wearer_st_monitoring_stopped,
            "clockBehind" to R.string.ds_wearer_st_clock_behind,
            "appMissing" to R.string.ds_wearer_st_app_missing,
            "appUnreachable" to R.string.ds_wearer_st_app_unreachable,
            "appRefused" to R.string.ds_wearer_st_app_refused,
            "noNewReadings" to R.string.ds_wearer_st_no_new_readings,
            "offline" to R.string.ds_wearer_st_offline,
            "unreachable" to R.string.ds_wearer_st_unreachable,
            "signedOut" to R.string.ds_wearer_st_signed_out,
            "rateLimited" to R.string.ds_wearer_st_rate_limited,
            "actionNeeded" to R.string.ds_wearer_st_action_needed,
            "notShared" to R.string.ds_wearer_st_not_shared,
            "stopped" to R.string.ds_wearer_st_stopped,
            "maintenance" to R.string.ds_wearer_st_maintenance,
            "notificationAccess" to R.string.ds_wearer_st_notification_access,
            "pumpOutOfRange" to R.string.ds_wearer_st_pump_out_of_range,
            "pumpAppQuiet" to R.string.ds_wearer_st_pump_app_quiet,
            "pumpAppChanged" to R.string.ds_wearer_st_pump_app_changed,
            "dexcomAccess" to R.string.ds_wearer_st_dexcom_access,
            "dexcomMissing" to R.string.ds_wearer_st_dexcom_missing,
            "dexcomQuiet" to R.string.ds_wearer_st_dexcom_quiet,
            "dexcomChanged" to R.string.ds_wearer_st_dexcom_changed,
            "dexcomSame" to R.string.ds_wearer_st_dexcom_same,
            "dexcomOld" to R.string.ds_wearer_st_dexcom_old,
            "dexcomUnsure" to R.string.ds_wearer_st_dexcom_unsure,
        )
}

/** [WearerSourceText.reason] in the app's language. */
@Composable
fun wearerSourceReason(
    source: WearerSource,
    heard: String,
    until: String?,
): WearerSourceText.Reason {
    val res = LocalContext.current.resources
    return remember(source, heard, until, res) { WearerSourceText.reason(res, source, heard, until) }
}

/** [WearerSourceText.state] in the app's language. */
@Composable
fun wearerSourceState(
    source: WearerSource,
    until: String?,
): String {
    val res = LocalContext.current.resources
    return remember(source, until, res) { WearerSourceText.state(res, source, until) }
}
