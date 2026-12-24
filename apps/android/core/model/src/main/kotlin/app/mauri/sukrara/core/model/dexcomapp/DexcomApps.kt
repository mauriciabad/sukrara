// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

/** Why a Dexcom app shows no glucose, in its own words (apps.json `reasons`). */
enum class DexcomReason(
    val id: String,
) {
    SignalLoss("signalLoss"),
    SensorIssue("sensorIssue"),
    SensorEnded("sensorEnded"),
    SensorFailed("sensorFailed"),
    WarmingUp("warmingUp"),
    NoReadings("noReadings"),
}

/** The names of the app's strings with the words the reader compares with; each text is read from the installed app. */
data class DexcomStrings(
    val high: List<String>,
    val low: List<String>,
    /** What stands in the glucose's place without one (`---`). */
    val empty: List<String>,
    val mgdl: List<String>,
    val mmol: List<String>,
    val reasons: Map<DexcomReason, List<String>>,
    /** The app's own name for the notification with the glucose (*Quick Glance*). */
    val settingName: String,
    /** The title of its other always-on notification (*Dexcom app is running*). */
    val appRunning: String,
) {
    /** Every name the reader looks up. */
    val all: List<String> get() = high + low + empty + mgdl + mmol + reasons.values.flatten()
}

/**
 * How one kind of Dexcom app builds its notification with the glucose, all of it by the app's resource names: its
 * [layouts], the one view the glucose is read from ([value]), the one its [unit] is read from, the views that say why
 * there is none ([status]) and per arrow view its pictures → the trend's band (−3…3, contracts/trend/bands.json).
 */
data class DexcomLayout(
    val id: String,
    val layouts: List<String>,
    val value: String,
    val unit: String,
    val status: List<String>,
    val arrows: Map<String, Map<String, Int>>,
    val strings: DexcomStrings,
) {
    /** Every view the reader looks at. */
    val views: List<String> get() = listOf(value, unit) + status + arrows.keys

    companion object {
        /** The picture of the last hours' graph (G7, ONE+), looked at only to tell whether it changed ([DexcomBursts]). */
        const val GRAPH = "graph_container"
    }
}

/** One Dexcom app Sukrara reads: its package, name, the SHA-256 of its signing certificates and its notification's layout. */
data class DexcomPackage(
    val id: String,
    val name: String,
    val certificates: List<String>,
    val layout: DexcomLayout,
)

/**
 * The Dexcom apps whose always-on notification (Quick Glance) has the glucose (contracts/sources/dexcom-app/apps.json,
 * docs/56): THE table, the same as the contract's (DexcomAppsTest). Dexcom ONE and Stelo post no glucose, Dexcom Follow says
 * neither the unit nor for certain whose glucose it is: never read.
 */
object DexcomApps {
    /** The G7 and ONE+ apps' layout. */
    val QuickGlance =
        DexcomLayout(
            id = "quickGlance",
            layouts = listOf("notification_quick_glance"),
            value = "glucose_value_text",
            unit = "glucose_unit_of_measure_text",
            status = listOf("warning_info_label_text"),
            arrows =
                mapOf(
                    "arrow_icon" to
                        mapOf(
                            "ic_trend_arrow_flat" to 0,
                            "ic_trend_arrow_rising_slowly" to 1,
                            "ic_trend_arrow_rising" to 2,
                            "ic_trend_arrow_falling_slowly" to -1,
                            "ic_trend_arrow_falling" to -2,
                        ),
                    "arrow_icon_double" to mapOf("ic_trend_arrow_rising_rapidly" to 3, "ic_trend_arrow_falling_rapidly" to -3),
                ),
            strings =
                DexcomStrings(
                    high = listOf("callout_high_egv", "high_no_trend"),
                    low = listOf("callout_low_egv", "low_no_trend"),
                    empty = listOf("quick_glance_glucose_empty"),
                    mgdl = listOf("mgdl_unit_of_measurement"),
                    mmol = listOf("mmol_unit_of_measurement"),
                    reasons =
                        mapOf(
                            DexcomReason.SignalLoss to listOf("signal_loss"),
                            DexcomReason.SensorIssue to listOf("brief_sensor_issue"),
                            DexcomReason.SensorEnded to listOf("sensor_expired"),
                            DexcomReason.SensorFailed to listOf("sensor_failed"),
                            DexcomReason.WarmingUp to listOf("sensor_warmup"),
                            DexcomReason.NoReadings to listOf("quick_glance_no_readings", "no_readings"),
                        ),
                    settingName = "quick_glance",
                    appRunning = "dexcom_app_is_running",
                ),
        )

    /** The G6 app's: one layout expanded, another collapsed. */
    val Persistent =
        DexcomLayout(
            id = "persistent",
            layouts = listOf("persistent_notification", "persistent_notification_collapsed"),
            value = "glucose_value",
            unit = "glucose_units",
            status = emptyList(),
            arrows =
                mapOf(
                    "trend_arrow" to
                        mapOf(
                            "arrow_flat_notif" to 0,
                            "arrow_up_forty_five_notif" to 1,
                            "arrow_up_one_notif" to 2,
                            "arrow_up_two_notif" to 3,
                            "arrow_down_forty_five_notif" to -1,
                            "arrow_down_one_notif" to -2,
                            "arrow_down_two_notif" to -3,
                        ),
                ),
            strings =
                DexcomStrings(
                    high = listOf("high"),
                    low = listOf("low"),
                    empty = listOf("dex_common_triple_dashes"),
                    mgdl = listOf("mgdl_unit_of_measurement"),
                    mmol = listOf("mmol_unit_of_measurement"),
                    reasons = emptyMap(),
                    settingName = "dex_settings_persistent_notifications_title",
                    appRunning = "app_is_running",
                ),
        )

    val LAYOUTS: List<DexcomLayout> = listOf(QuickGlance, Persistent)

    val ALL: List<DexcomPackage> =
        listOf(
            DexcomPackage(
                "com.dexcom.g7",
                "Dexcom G7",
                listOf("795f017f66c00a98c62356354df45edad92cdae2db9ac8739208ffe6c04dfc61"),
                QuickGlance,
            ),
            DexcomPackage(
                "com.dexcom.d1plus",
                "Dexcom ONE+",
                listOf("8a99ddc484b886788f377034f6eef58b6365134ac801ea13f6c2924c44f6c8a3"),
                QuickGlance,
            ),
            DexcomPackage(
                "com.dexcom.g6",
                "Dexcom G6",
                listOf("2c5aa799006136a39e7ca2d6d3460856e51470e52ea21c0535ab0c127f2a4da6"),
                Persistent,
            ),
        )

    /** A band as mg/dL/min, its middle (apps.json `rates`; as Dexcom Share's and MiniMed's). */
    val RATES: Map<Int, Double> = mapOf(-3 to -3.5, -2 to -2.5, -1 to -1.5, 0 to 0.0, 1 to 1.5, 2 to 2.5, 3 to 3.5)
}
