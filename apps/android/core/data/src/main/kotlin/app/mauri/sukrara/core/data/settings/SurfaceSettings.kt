// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.LockAppearance
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The status bar's, the lock-screen widget's and the sensor end's settings, declared once: the monitor (glucose
 * notification, System UI state, sensor-end notifier), the widgets and the settings pages read the same objects, so a
 * page and a surface can't disagree on a default.
 */
object SurfaceSettings {
    /**
     * Settings › Status bar & notification: where the glucose shows in the status bar, and so what the glucose
     * notification is ([app.mauri.sukrara.core.model.NotificationStyle], read through [NotificationStyleSettings]).
     */
    val StatusShow =
        SchemaSettings.text(
            "statusbar.show",
            NotificationStyle.DEFAULT.key,
            NotificationStyle.entries.map { it.key }.toSet(),
        )

    /** The card in the range colour (colourised); off = the system's notification colour, the value in its range colour. */
    val Colorize = SchemaSettings.bool("statusbar.colorize", default = false)

    /**
     * Settings › Alerts › *Separate alert notifications*: every alert is also a notification of its own (a watch or
     * another connected device gets only those: Wear OS never bridges the ongoing glucose notification), and the
     * glucose notification shows no alert. Off: the glucose notification IS the alert while one is up (docs/36).
     */
    val SeparateAlerts = SchemaSettings.bool("alerts.separate", default = false)

    /** The glucose notification's icon in the status bar ([NotificationIcon]); the chip's is always its arrow. */
    val NotifIcon =
        SchemaSettings.text("statusbar.notifIcon", NotificationIcon.DEFAULT.key, NotificationIcon.entries.map { it.key }.toSet())

    /**
     * The glucose notification shows its value on the lock screen (#94; public). Off: private, the lock screen says only
     * "Sukrara · Monitoring" until the phone is unlocked.
     */
    val LockScreen = SchemaSettings.bool("statusbar.lockScreen", default = true)

    /** Where the root value goes ([HookPosition]). */
    val RootPosition = SchemaSettings.text("statusbar.hookPosition", HookPosition.DEFAULT, HookPosition.ALL.toSet())

    /** The root value in its range colour (module). */
    val RootColor = SchemaSettings.bool("statusbar.hookColor", default = true)

    /**
     * The lock-screen widget around the fingerprint icon (#66), hosted by the System UI module. On by default as in the
     * PoC: it shows nothing until the person has the module running in System UI.
     */
    val LockWidget = SchemaSettings.bool("lock.widget", default = true)

    /**
     * The glucose notification steps aside on the lock screen while the widget shows there (the module hides the posts
     * the app marks: nothing the widget doesn't say). On by default (the owner, 2026-11-22: "I see the same data twice").
     */
    val LockHideNotification = SchemaSettings.bool("lock.hideNotification", default = true)

    /** The widget is on and the notification steps aside under it ([LockWidget], [LockHideNotification]). */
    fun lockHide(settings: SettingsRepository): Flow<Boolean> =
        combine(settings.flow(LockWidget), settings.flow(LockHideNotification)) { widget, hide -> widget && hide }.distinctUntilChanged()

    /** What is behind the lock-screen widget ([LockBackground]). */
    val LockWidgetBackground =
        SchemaSettings.text("lock.background", LockBackground.DEFAULT.key, LockBackground.entries.map { it.key }.toSet())

    /** The lock-screen widget's light or dark palette ([LockAppearance]). */
    val LockWidgetAppearance =
        SchemaSettings.text("lock.appearance", LockAppearance.DEFAULT.key, LockAppearance.entries.map { it.key }.toSet())

    /** The lock-screen widget's look, as the widget and the module draw it. */
    fun lockLook(settings: SettingsRepository): Flow<LockLook> =
        combine(settings.flow(LockWidgetBackground), settings.flow(LockWidgetAppearance)) { b, a ->
            LockLook(LockBackground.of(b), LockAppearance.of(a))
        }.distinctUntilChanged()

    /** Settings › Sensor end as JSON ([SensorEndConfig]); empty = the defaults. */
    val SensorReminders = SchemaSettings.text("sensor.reminders", default = "")

    /** The end countdown's hours (also the card's countdown ring). */
    val CountdownHours = SchemaSettings.number("sensor.countdownHours")

    fun sensorEnd(settings: SettingsRepository): Flow<SensorEndConfig> =
        settings.flow(SensorReminders).map(::decodeSensorEnd).distinctUntilChanged()

    suspend fun setSensorEnd(
        settings: SettingsRepository,
        config: SensorEndConfig,
    ) = settings.set(SensorReminders, encodeSensorEnd(config))

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Invalid reminders are dropped; a missing field keeps its default. The night isn't stored here: it is THE night
     * (`alerts.night.from` / `to`), which the reader puts in ([SensorEndConfig.withNight]).
     */
    fun decodeSensorEnd(text: String): SensorEndConfig {
        if (text.isBlank()) return SensorEndConfig()
        val w = runCatching { json.decodeFromString(Wire.serializer(), text) }.getOrNull() ?: return SensorEndConfig()
        val d = SensorEndConfig()
        val reminders =
            w.reminders?.mapNotNull { r -> runCatching { SensorReminder(r.days, r.minute, r.hours ?: 0) }.getOrNull() } ?: d.reminders
        return d
            .copy(
                reminders = reminders,
                countdown = w.countdown ?: d.countdown,
                warmup = w.warmup ?: d.warmup,
                unlock = w.unlock ?: d.unlock,
                evening = w.evening ?: d.evening,
                endedRepeatHours =
                    w.endedRepeatHours?.let { SettingsSpec.ENDED_REPEAT_HOURS.coerce(it.toDouble()).toInt() } ?: d.endedRepeatHours,
            ).normalized()
    }

    fun encodeSensorEnd(c: SensorEndConfig): String =
        json.encodeToString(
            Wire.serializer(),
            Wire(
                c.reminders.map { WireReminder(it.daysBefore, it.minuteOfDay, it.hoursBefore.takeIf { h -> h > 0 }) },
                c.countdown,
                c.warmup,
                c.unlock,
                c.evening,
                c.endedRepeatHours,
            ),
        )

    @Serializable
    private data class WireReminder(
        val days: Int,
        val minute: Int,
        /** Hours before the end (a relative reminder; days and minute 0). */
        val hours: Int? = null,
    )

    @Serializable
    private data class Wire(
        val reminders: List<WireReminder>? = null,
        val countdown: Boolean? = null,
        val warmup: Boolean? = null,
        val unlock: Boolean? = null,
        val evening: Boolean? = null,
        val endedRepeatHours: Int? = null,
    )
}

/**
 * Where the root status-bar value goes (`statusbar.hookPosition`). `slot:` placements are system icons set through
 * the root slot daemon: they show with root alone (first among the system icons), and the System UI module moves them
 * next to the named icon (`slot:wifi` right after Wi-Fi, `slot:<mobile` right before the mobile signal). The clock and
 * `icons:` placements are a text the module draws, so they show nothing without it.
 */
object HookPosition {
    const val AFTER_CLOCK = "after_clock"
    const val BEFORE_CLOCK = "before_clock"
    const val ICONS_PREFIX = "icons:"
    const val LEFT_OF_ICONS = "${ICONS_PREFIX}0"
    const val SLOT_PREFIX = "slot:"

    /** Marks a `slot:` target as "right before" instead of "right after". */
    const val BEFORE = "<"

    /** System icons right before the mobile signal: left of the more permanent icons. */
    const val DEFAULT = "$SLOT_PREFIX${BEFORE}mobile"

    /** The choices, in the order the placement dialog lists them. */
    val ALL =
        listOf(
            AFTER_CLOCK,
            BEFORE_CLOCK,
            LEFT_OF_ICONS,
            SLOT_PREFIX,
            "${SLOT_PREFIX}vpn",
            "${SLOT_PREFIX}bluetooth",
            DEFAULT,
            "${SLOT_PREFIX}mobile",
            "${SLOT_PREFIX}wifi",
        )

    /** Shown as system icons (the root slot daemon runs). */
    fun isSystemIcons(pos: String) = pos.startsWith(SLOT_PREFIX)

    /** Shows exactly as chosen only with the System UI module ("With the system icons" needs root alone). */
    fun needsModule(pos: String) = pos != SLOT_PREFIX

    /** The slot icon a `slot:` placement sits next to, and whether before it; null = no target. */
    fun target(pos: String): Pair<String, Boolean>? =
        pos
            .takeIf { isSystemIcons(it) }
            ?.removePrefix(SLOT_PREFIX)
            ?.takeIf { it.isNotEmpty() }
            ?.let { if (it.startsWith(BEFORE)) it.removePrefix(BEFORE) to true else it to false }
}
