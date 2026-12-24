// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.dexcom

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import java.util.Locale

/** One post of a Dexcom app, as contracts/sources/dexcom-app describes it. What a command leaves out takes these defaults. */
data class FakePost(
    val kind: Kind = Kind.GLUCOSE,
    val g6: Boolean = false,
    val state: String = "value",
    val mgdl: Int = 137,
    val unit: String = "mgdl",
    /** The number exactly as given, whatever it says (for refusals). */
    val text: String? = null,
    /** -3..3, or [NO_TREND]. */
    val trend: Int = 0,
    val status: String? = null,
    /** The urgent low soon banner, with a limit in it that must never be read. */
    val urgent: Boolean = false,
    val conflicts: Int = 0,
    val silenced: Boolean = false,
    val ongoing: Boolean = true,
    val lang: String? = null,
) {
    enum class Kind(val arg: String, val id: Int) { GLUCOSE("glucose", 1), RUNNING("running", 2), ALERT("alert", 3) }

    fun build(ctx: Context): Notification {
        val words = lang?.let {
            ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply { setLocale(Locale.forLanguageTag(it)) })
        } ?: ctx
        // the glucose and the alerts share a channel (seen in the field), so a reader can't tell them apart by it
        val b = Notification.Builder(ctx, if (kind == Kind.RUNNING) RUNNING_CHANNEL else ALERTS_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_fake)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(ongoing && kind != Kind.ALERT)
        when (kind) {
            Kind.RUNNING -> b.setContentTitle(words.getString(R.string.dexcom_app_is_running))
            Kind.ALERT -> b.setContentTitle(words.getString(R.string.fake_alert_title)).setContentText(words.getString(R.string.fake_alert_text))
            Kind.GLUCOSE -> if (g6) {
                b.setCustomContentView(persistent(ctx, words, R.layout.persistent_notification_collapsed))
                b.setCustomBigContentView(persistent(ctx, words, R.layout.persistent_notification))
            } else {
                b.setCustomContentView(glance(ctx, words))
                b.setCustomBigContentView(glance(ctx, words))
            }
        }
        return b.build()
    }

    private fun value(words: Context): String {
        val locale = words.resources.configuration.locales[0]
        return text ?: when (state) {
            "high" -> words.getString(if (g6) R.string.high else R.string.callout_high_egv)
            "low" -> words.getString(if (g6) R.string.low else R.string.callout_low_egv)
            "empty" -> words.getString(if (g6) R.string.dex_common_triple_dashes else R.string.quick_glance_glucose_empty)
            else -> if (unit == "mmol") String.format(locale, "%.1f", mgdl / MGDL_PER_MMOL) else mgdl.toString()
        }
    }

    private fun unit(words: Context) = when (unit) {
        "mgdl" -> words.getString(R.string.mgdl_unit_of_measurement)
        "mmol" -> words.getString(R.string.mmol_unit_of_measurement)
        else -> ""
    }

    private val arrow get() = trend.takeIf { state == "value" && it != NO_TREND }

    private fun glance(ctx: Context, words: Context): RemoteViews {
        val rv = RemoteViews(ctx.packageName, R.layout.notification_quick_glance)
        fun show(id: Int, on: Boolean) = rv.setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
        val value = byName(ctx, "glucose_value_text", R.id.glucose_unit_of_measure_text)
        rv.setTextViewText(value, value(words))
        rv.setTextViewText(R.id.glucose_unit_of_measure_text, unit(words))
        arrow?.let {
            val double = it == 3 || it == -3
            rv.setImageViewResource(if (double) R.id.arrow_icon_double else R.id.arrow_icon, GLANCE_ARROWS.getValue(it))
            show(if (double) R.id.arrow_icon_double else R.id.arrow_icon, true)
        }
        show(R.id.warning_info_layout, status != null)
        status?.let { rv.setTextViewText(R.id.warning_info_label_text, STATUS[it]?.let(words::getString) ?: it) }
        show(R.id.urgent_layout, urgent)
        if (urgent) rv.setTextViewText(R.id.urgent_label_text, words.getString(R.string.fake_soon, "55", unit(words)))
        show(R.id.settings_conflict_layout, conflicts > 0)
        rv.setTextViewText(R.id.settings_conflict_count, conflicts.toString())
        show(R.id.silence_icon, silenced)
        return rv
    }

    private fun persistent(ctx: Context, words: Context, layout: Int): RemoteViews {
        val rv = RemoteViews(ctx.packageName, layout)
        rv.setTextViewText(R.id.glucose_value, value(words))
        // like the G6 app's layout, the unit's view says mg/dL until told otherwise: `--es unit left` leaves it
        if (unit != "left") rv.setTextViewText(R.id.glucose_units, unit(words))
        arrow?.let { rv.setImageViewResource(R.id.trend_arrow, G6_ARROWS.getValue(it)) }
        if (layout == R.layout.persistent_notification && urgent) {
            rv.setViewVisibility(R.id.notification_uls_banner, View.VISIBLE)
            rv.setTextViewText(R.id.notification_uls_banner, words.getString(R.string.fake_soon, "55", unit(words)))
        }
        return rv
    }

    companion object {
        const val NO_TREND = 9
        private const val ALERTS_CHANNEL = "channel_alerts"
        private const val RUNNING_CHANNEL = "fake_foreground"
        private const val MGDL_PER_MMOL = 18.0182
        private val GLANCE_ARROWS = mapOf(
            0 to R.drawable.ic_trend_arrow_flat, 1 to R.drawable.ic_trend_arrow_rising_slowly, 2 to R.drawable.ic_trend_arrow_rising,
            3 to R.drawable.ic_trend_arrow_rising_rapidly, -1 to R.drawable.ic_trend_arrow_falling_slowly,
            -2 to R.drawable.ic_trend_arrow_falling, -3 to R.drawable.ic_trend_arrow_falling_rapidly,
        )
        private val G6_ARROWS = mapOf(
            0 to R.drawable.arrow_flat_notif, 1 to R.drawable.arrow_up_forty_five_notif, 2 to R.drawable.arrow_up_one_notif,
            3 to R.drawable.arrow_up_two_notif, -1 to R.drawable.arrow_down_forty_five_notif, -2 to R.drawable.arrow_down_one_notif,
            -3 to R.drawable.arrow_down_two_notif,
        )
        private val STATUS = mapOf(
            "signalLoss" to R.string.signal_loss, "sensorIssue" to R.string.brief_sensor_issue, "sensorEnded" to R.string.sensor_expired,
            "sensorFailed" to R.string.sensor_failed, "warmingUp" to R.string.sensor_warmup, "noReadings" to R.string.quick_glance_no_readings,
        )

        fun channels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(ALERTS_CHANNEL, "Fake glucose and alerts", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(RUNNING_CHANNEL, "Fake app running", NotificationManager.IMPORTANCE_MIN))
        }

        /** A command's extras. Throws IllegalArgumentException on a bad one. */
        fun from(extras: Bundle?): FakePost {
            val b = extras ?: Bundle.EMPTY
            fun one(key: String, vararg of: String): String {
                val v = b.getString(key) ?: of[0]
                require(v in of) { "--es $key $v: one of ${of.joinToString("|")}" }
                return v
            }
            val trend = b.getInt("trend", 0)
            require(trend in -3..3 || trend == NO_TREND) { "--ei trend $trend: -3..3, or $NO_TREND for none" }
            val kind = one("post", "glucose", "running", "alert")
            return FakePost(
                kind = Kind.entries.first { it.arg == kind },
                g6 = one("app", "g7", "g6") == "g6",
                state = one("state", "value", "high", "low", "empty"),
                mgdl = b.getInt("mgdl", 137),
                unit = one("unit", "mgdl", "mmol", "none", "left"),
                text = b.getString("text"),
                trend = trend,
                status = b.getString("status"),
                urgent = b.getBoolean("urgent", false),
                conflicts = b.getInt("conflicts", 0),
                silenced = b.getBoolean("silenced", false),
                ongoing = b.getBoolean("ongoing", true),
                lang = b.getString("lang"),
            )
        }

        /** By name: the "renamed" build has no such id, so R.id wouldn't compile there. */
        @SuppressLint("DiscouragedApi")
        private fun byName(ctx: Context, name: String, or: Int): Int =
            ctx.resources.getIdentifier(name, "id", ctx.packageName).takeIf { it != 0 } ?: or
    }
}
