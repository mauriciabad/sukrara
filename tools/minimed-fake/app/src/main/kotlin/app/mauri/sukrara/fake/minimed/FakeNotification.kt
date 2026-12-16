// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.minimed

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.view.View
import android.widget.RemoteViews
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Builds the status notification the way docs/49 saw MiniMed Mobile's: id 7777 on a `STATUS_CHANNEL_ID…` channel,
 * ongoing foreground service, the custom big view `system_status_notification` filled by view id, the title
 * "<arrows> <value> <unit>" (" <value> <unit>" when steady), the text "<active insulin label> <amount>" and the
 * shield as the large icon. Every word comes from the fake's own strings, in the language the command asks for.
 */
object FakeNotification {
    const val ID = 7777
    const val CHANNEL = "STATUS_CHANNEL_ID_FAKE"
    const val CONTROL_ID = 1
    const val CONTROL_CHANNEL = "FAKE_CONTROL"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.fake_channel_status), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
        )
        nm.createNotificationChannel(
            NotificationChannel(CONTROL_CHANNEL, ctx.getString(R.string.fake_channel_control), NotificationManager.IMPORTANCE_MIN),
        )
    }

    /** Only for Android's rule that a service started in the foreground shows something before it stops. */
    fun control(ctx: Context): Notification = Notification.Builder(ctx, CONTROL_CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_fake)
        .setContentTitle(ctx.getString(R.string.fake_channel_control))
        .build()

    fun build(ctx: Context, s: FakeStatus): Notification {
        val res = localized(ctx, s.lang).resources
        val locale = res.configuration.locales[0]
        fun str(id: Int, vararg args: Any) = res.getString(id, *args)
        val unit = str(if (s.mmol) R.string.BC_UNITS_MMOL_PER_L else R.string.BC_UNITS_MG_PER_DL)
        val number = if (s.mmol) String.format(locale, "%.1f", s.mgdl / MGDL_PER_MMOL) else s.mgdl.toString()
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val iob = str(
            R.string.BC_VALUE_IN_UNITS,
            if (s.state == FakeStatus.State.RECONNECTING) "---" else s.iob.replace('.', separator),
        )
        val label = str(R.string.BC_LABEL_ACTIVE_INSULIN)

        val rv = RemoteViews(
            ctx.packageName,
            if (s.renamed) R.layout.system_status_notification_renamed else R.layout.system_status_notification,
        )
        fun show(id: Int, on: Boolean) = rv.setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
        val valueView = if (s.renamed) R.id.sg_reading else valueId(ctx)

        val title: String
        var showsValue = false
        when (s.state) {
            FakeStatus.State.VALUE -> {
                val text = str(R.string.BC_LABEL_SG_VALUE_AND_UNITS, number, unit)
                rv.setTextViewText(valueView, text)
                if (s.arrows != 0) rv.setImageViewResource(R.id.sg_trend, arrow(ctx, s.arrows))
                show(R.id.sg_trend, s.arrows != 0)
                title = (if (s.arrows > 0) "↑".repeat(s.arrows) else "↓".repeat(-s.arrows)) + " " + text
                showsValue = true
            }
            FakeStatus.State.HIGH, FakeStatus.State.LOW -> {
                val phrase = phrase(s)
                rv.setTextViewText(
                    valueView,
                    when (s.form) {
                        FakeStatus.Form.PLAIN -> str(phrase[0])
                        FakeStatus.Form.NO_UNIT -> str(phrase[1])
                        FakeStatus.Form.NO_LINE_BREAK -> str(phrase[2], unit)
                    },
                )
                show(R.id.sg_trend, false)
                title = str(phrase[2], unit)
                showsValue = true
            }
            FakeStatus.State.NO_VALUE -> {
                val text = str(R.string.BC_LABEL_SG_EMPTY_VALUE_WITH_UNITS, unit)
                rv.setTextViewText(valueView, text)
                show(R.id.sg_trend, false)
                title = " $text"
                showsValue = true
            }
            FakeStatus.State.UPDATING -> {
                title = str(R.string.BC_STATUS_UPDATING)
                rv.setTextViewText(R.id.home_updating_status_label, title)
            }
            FakeStatus.State.RECONNECTING -> {
                title = str(R.string.BC_STATUS_RECONNECTING_TO_PUMP)
                rv.setTextViewText(R.id.reconnecting_to_pump_status_label, title)
            }
            FakeStatus.State.MESSAGE, FakeStatus.State.WARM_UP -> {
                title = if (s.state == FakeStatus.State.WARM_UP) {
                    str(R.string.BC_STATUS_WARM_UP)
                } else {
                    s.message ?: str(R.string.BC_STATUS_NO_SENSOR_SIGNAL)
                }
                rv.setTextViewText(R.id.message, title)
            }
        }
        show(R.id.sg, showsValue)
        show(R.id.updating, s.state == FakeStatus.State.UPDATING)
        show(R.id.reconnecting_to_pump, s.state == FakeStatus.State.RECONNECTING)
        val message = s.state == FakeStatus.State.MESSAGE || s.state == FakeStatus.State.WARM_UP
        show(R.id.message, message)
        show(R.id.message_icon, message)
        show(R.id.auto_mode_shield, s.shield)
        if (s.shield && s.mark != FakeStatus.Mark.NONE) rv.setImageViewBitmap(R.id.auto_mode_shield, shield(ctx, s.mark))
        show(R.id.plgm_state, false)
        rv.setTextViewText(R.id.message_active_insulin, label)
        rv.setTextViewText(R.id.message_active_insulin_value, iob)

        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_fake)
            .setContentTitle(title)
            .setContentText("$label $iob")
            .setCustomBigContentView(rv)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(System.currentTimeMillis())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (s.shield) b.setLargeIcon(Icon.createWithBitmap(shield(ctx, s.mark)))
        return b.build()
    }

    private const val MGDL_PER_MMOL = 18.0182

    private fun localized(ctx: Context, lang: String?): Context {
        if (lang == null) return ctx
        val conf = Configuration(ctx.resources.configuration)
        conf.setLocale(Locale.forLanguageTag(lang))
        return ctx.createConfigurationContext(conf)
    }

    /** sg_value by name: the "renamed" build type has no such id at all, so R.id.sg_value wouldn't compile there. */
    @SuppressLint("DiscouragedApi")
    private fun valueId(ctx: Context): Int =
        ctx.resources.getIdentifier("sg_value", "id", ctx.packageName).takeIf { it != 0 } ?: R.id.sg_reading

    /** The plain, _NU and _NO_LINE_BREAK forms of the high or low phrase for the post's unit (and low limit). */
    private fun phrase(s: FakeStatus): IntArray = when {
        s.state == FakeStatus.State.HIGH && !s.mmol -> intArrayOf(
            R.string.BC_STATUS_ABOVE_400_MG_DL,
            R.string.BC_STATUS_ABOVE_400_MG_DL_NU,
            R.string.BC_STATUS_ABOVE_400_MG_DL_NO_LINE_BREAK,
        )
        s.state == FakeStatus.State.HIGH -> intArrayOf(
            R.string.BC_STATUS_ABOVE_22_2_MMOL_L,
            R.string.BC_STATUS_ABOVE_22_2_MMOL_L_NU,
            R.string.BC_STATUS_ABOVE_22_2_MMOL_L_NO_LINE_BREAK,
        )
        s.mgdl == 50 && !s.mmol -> intArrayOf(
            R.string.BC_STATUS_BELOW_50_MG_DL,
            R.string.BC_STATUS_BELOW_50_MG_DL_NU,
            R.string.BC_STATUS_BELOW_50_MG_DL_NO_LINE_BREAK,
        )
        s.mgdl == 50 -> intArrayOf(
            R.string.BC_STATUS_BELOW_2_8_MMOL_L,
            R.string.BC_STATUS_BELOW_2_8_MMOL_L_NU,
            R.string.BC_STATUS_BELOW_2_8_MMOL_L_NO_LINE_BREAK,
        )
        !s.mmol -> intArrayOf(
            R.string.BC_STATUS_BELOW_40_MG_DL,
            R.string.BC_STATUS_BELOW_40_MG_DL_NU,
            R.string.BC_STATUS_BELOW_40_MG_DL_NO_LINE_BREAK,
        )
        else -> intArrayOf(
            R.string.BC_STATUS_BELOW_2_2_MMOL_L,
            R.string.BC_STATUS_BELOW_2_2_MMOL_L_NU,
            R.string.BC_STATUS_BELOW_2_2_MMOL_L_NO_LINE_BREAK,
        )
    }

    /** sg_rate_{1_arrow,2_arrows,3_arrows}_{up,down}_{black,white}: white on a dark shade, black on a light one. */
    private fun arrow(ctx: Context, n: Int): Int {
        val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return when (n) {
            1 -> if (night) R.drawable.sg_rate_1_arrow_up_white else R.drawable.sg_rate_1_arrow_up_black
            2 -> if (night) R.drawable.sg_rate_2_arrows_up_white else R.drawable.sg_rate_2_arrows_up_black
            3 -> if (night) R.drawable.sg_rate_3_arrows_up_white else R.drawable.sg_rate_3_arrows_up_black
            -1 -> if (night) R.drawable.sg_rate_1_arrow_down_white else R.drawable.sg_rate_1_arrow_down_black
            -2 -> if (night) R.drawable.sg_rate_2_arrows_down_white else R.drawable.sg_rate_2_arrows_down_black
            else -> if (night) R.drawable.sg_rate_3_arrows_down_white else R.drawable.sg_rate_3_arrows_down_black
        }
    }

    /** The shield as a 117 × 126 bitmap, the size MiniMed's large icon had, with [mark] over its lower half. */
    private fun shield(ctx: Context, mark: FakeStatus.Mark): Bitmap {
        val d = ctx.getDrawable(R.drawable.pump_auto_mode_shield)!!
        val bmp = Bitmap.createBitmap(117, 126, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 117, 126)
        val cv = Canvas(bmp)
        d.draw(cv)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.colour }
        when (mark) {
            FakeStatus.Mark.NONE -> Unit
            FakeStatus.Mark.SQUARE -> cv.drawRect(60f, 66f, 112f, 118f, paint)
            FakeStatus.Mark.DOT -> cv.drawCircle(86f, 92f, 26f, paint)
        }
        return bmp
    }
}
