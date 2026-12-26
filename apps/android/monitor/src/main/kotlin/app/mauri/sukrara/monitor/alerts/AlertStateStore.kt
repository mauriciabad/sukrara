// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.AlertState
import app.mauri.sukrara.alerts.HighCheckState
import app.mauri.sukrara.alerts.PumpAlertsState
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.SavedSensorEnded
import app.mauri.sukrara.alerts.SensorEndNow
import app.mauri.sukrara.alerts.SensorEndedNotice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * What the alert runtime keeps across a process death (typed DataStore `alert_state`, the [StateStore]):
 * the machine's state (episodes, this device's mutes / Remind less, Mute all, the last reading) and whether monitoring
 * has started, so the alarm receiver can check no data with the service dead and never before monitoring began.
 */
@Serializable
data class AlertRecord(
    val machine: AlertState? = null,
    /** Monitoring has started (the hub's `monitoringStartedAt` is set): only then can no data alert. */
    val monitoring: Boolean = false,
    /** The followed person's name for a follower's notifications. */
    val who: String? = null,
    /** The settings of theirs that a follower's rules last ran with ([AlertSettingsCodec]); null = this phone's own (#390). */
    val theirs: String? = null,
    /** The sensor's life (no `no_data` while it is warming up or has ended), also for the receiver. */
    val sensor: SavedSensor? = null,
    /** The alerts' recent history, oldest first ([AlertNotes.MAX] lines). */
    val notes: List<SavedNote> = emptyList(),
    /** When Mute all ends as [notes] last saw it (0 = off): its end by itself is noted once, also after a restart. */
    val muteAllUntil: Long = 0,
    /** #195: the groups whose alert the person swiped or tapped away: they stay away until a ring, also after a restart. */
    val dismissed: Set<AlertGroup> = emptySet(),
    /** #248: the groups on the wrist (their last ring found the phone locked, no unlock since), also after a restart. */
    val wrist: Set<AlertGroup> = emptySet(),
    /**
     * What rang and nobody heard (#372), and when it first did (epoch s): the wire names of the alerts' groups, a pump alarm's kind,
     * `sensor_ended`. The rest of this
     * record says that they rang; they ring again until one is heard, answered or over, or no longer news.
     */
    val unheardSince: Map<String, Long> = emptyMap(),
    /** How often a ring of an alert that is up has only vibrated (#372), by its firing's id. */
    val vibrated: Map<String, Int> = emptyMap(),
    /** A follower's pump alarms up (SPEC §8): the same alarm never rings twice, a swiped one stays away. */
    val pump: PumpAlertsState? = null,
    /** The unexplained-high checklist (SPEC §9): asked in this high, up, swiped, and its recent readings. */
    val highCheck: HighCheckState? = null,
    /** *Sensor ended* on a phone that doesn't read your own glucose (SPEC §10): up, or the last one; null = none yet. */
    val sensorEnded: SavedSensorEnded? = null,
    /** Since when its source's readings get their 15 min to come after a start (epoch s); null = none waited for. */
    val sensorWaits: Long? = null,
    /** Until when [sensor] holds after a start without a word of its source (epoch s); null = it has said something. */
    val sensorKept: Long? = null,
    /** The last reading that came here while it was new, and of which sensor; null = none yet. */
    val sensorRead: SavedSensorRead? = null,
    /** The end of the last sensor known, for a source that later says *ended* without its date; null = none. */
    val sensorEnd: SavedSensorEnd? = null,
)

/** A sensor's [end] (epoch s) and its source's [id] of it (null = none), as saved. */
@Serializable
data class SavedSensorEnd(
    val end: Long,
    val id: String? = null,
) {
    val now: SensorEndNow get() = SensorEndNow(end, id = id)
}

/**
 * A reading that came to this phone while it was new, taken at [t] (epoch s), and the sensor it was of: its [end] (0 = not
 * known) and [id] (null = none). Who joins later only gets the old ones, so the end of their sensor is no news (SPEC §10).
 */
@Serializable
data class SavedSensorRead(
    val t: Long,
    val end: Long = 0,
    val id: String? = null,
) {
    /** It was of [sensor], whose newest reading is at [latest]: by its id, by its end, or because nothing newer was read. */
    fun isOf(
        sensor: SensorEndNow,
        latest: Long?,
    ): Boolean =
        when {
            sensor.id != null && id != null -> sensor.id == id
            end > 0 && end != Rules.NEVER && sensor.end > 0 && abs(sensor.end - end) <= SensorEndedNotice.RECENT_S -> true
            else -> latest == null || latest <= t
        }
}

/** [SensorWindow] as saved. */
@Serializable
data class SavedSensor(
    val start: Long,
    val end: Long,
    val warmupEnd: Long,
    val disproved: Boolean = false,
    val saidAt: Long? = null,
) {
    constructor(w: SensorWindow) : this(w.startEpoch, w.endEpoch, w.warmupEndEpoch, w.disproved, w.saidAt)

    val window: SensorWindow get() = SensorWindow(start, end, warmupEnd, disproved, saidAt)
}

/**
 * The alert settings (THE schema: store `alerts`, key `alerts`, the SPEC §3 JSON) and the runtime's [AlertRecord].
 * Unset or unreadable settings read as the defaults (an alert is never switched off by a bad value).
 */
class AlertStateStore(
    private val settingsRepo: SettingsRepository,
    private val record: StateStore<AlertRecord>,
    /** The pump in use now (a `source.pump` id, "" = none): what an answer to *Where should your alerts ring?* is about. */
    private val ringsPump: suspend () -> String = { "" },
) {
    val settings: Flow<AlertSettings> = settingsRepo.flow(SETTINGS).map { AlertSettingsCodec.decode(it) ?: AlertSettings() }

    suspend fun setSettings(settings: AlertSettings) = updateSettings { settings }

    /**
     * Changes the stored settings in one atomic edit (two screens editing at once never lose a change). An edit of where her
     * alarms ring is stored with the pump it is about, whichever screen made it (SPEC §2 "Alert sources").
     */
    suspend fun updateSettings(transform: (AlertSettings) -> AlertSettings) {
        val before = settings.first()
        val pump = if (transform(before).rings != before.rings) ringsPump() else ""
        settingsRepo.update(SETTINGS) { stored ->
            val was = AlertSettingsCodec.decode(stored) ?: AlertSettings()
            val next = transform(was)
            AlertSettingsCodec.encode(
                when {
                    next.rings.isEmpty() -> next.copy(ringsPump = "")
                    next.rings != was.rings -> next.copy(ringsPump = pump)
                    else -> next
                },
            )
        }
    }

    suspend fun load(): AlertRecord = record.data.first()

    suspend fun save(transform: (AlertRecord) -> AlertRecord) = record.update(transform)

    companion object {
        /**
         * contracts/settings/settings.json `alerts.*` → Android store `alerts`, key `alerts`: every `alerts.*` entry is a
         * path inside that one JSON value, so any of them resolves the key (the repository only accepts schema settings).
         */
        val SETTINGS: SettingSpec<String> = SchemaSettings.text("alerts.on", default = "")
    }
}
