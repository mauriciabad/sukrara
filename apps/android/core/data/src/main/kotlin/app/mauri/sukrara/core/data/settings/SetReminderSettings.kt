// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.storage.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The set's reminders as stored (`pump.setReminders`, [SetReminderConfig]): the sensor reminders' wire
 * ([SurfaceSettings.SensorReminders]: `{"reminders": [{"days", "minute"}]}`) with the switch `on` and `again`. Read by
 * the set-care notifier and the Pump page. Apart from [SurfaceSettings], whose file System UI's module fingerprints.
 */
object SetReminderSettings {
    /** Empty = the defaults. */
    val Setting = SchemaSettings.text("pump.setReminders", default = "")

    fun flow(settings: SettingsRepository): Flow<SetReminderConfig> = settings.flow(Setting).map(::decode).distinctUntilChanged()

    suspend fun set(
        settings: SettingsRepository,
        config: SetReminderConfig,
    ) = settings.set(Setting, encode(config))

    private val json = Json { ignoreUnknownKeys = true }

    /** Invalid or hour reminders are dropped; a missing field keeps its default. */
    fun decode(text: String): SetReminderConfig {
        val d = SetReminderConfig()
        if (text.isBlank()) return d
        val w = runCatching { json.decodeFromString(Wire.serializer(), text) }.getOrNull() ?: return d
        val reminders =
            w.reminders?.filter { it.hours == null }?.mapNotNull { r -> runCatching { SensorReminder(r.days, r.minute) }.getOrNull() }
                ?: d.reminders
        return SetReminderConfig(w.on ?: d.on, reminders, w.again ?: d.again).normalized()
    }

    fun encode(c: SetReminderConfig): String =
        json.encodeToString(
            Wire.serializer(),
            Wire(c.on, c.reminders.filter { !it.relative }.map { WireReminder(it.daysBefore, it.minuteOfDay) }, c.again),
        )

    @Serializable
    private data class WireReminder(
        val days: Int,
        val minute: Int,
        /** An hour reminder (the sensor's): never one of the set's. */
        val hours: Int? = null,
    )

    @Serializable
    private data class Wire(
        val on: Boolean? = null,
        val reminders: List<WireReminder>? = null,
        val again: Boolean? = null,
    )
}
