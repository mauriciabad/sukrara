// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A follower's alert kinds for the wearer's pump alarms (contracts/alerts/SPEC.md §8; the Mac's PumpAlertKind the same):
 * [alarms] are the pump's alarms ([AlarmKind]) it rings for, [onByDefault] the three that stop insulin (docs/50 E7).
 */
enum class PumpAlertKind(
    val wire: String,
    val alarms: Set<AlarmKind>,
    val onByDefault: Boolean,
) {
    STOPPED(
        "pump_stopped",
        setOf(AlarmKind.DeliveryStopped, AlarmKind.BatteryEmpty, AlarmKind.PodExpired, AlarmKind.SiteDetached),
        true,
    ),
    BLOCKED("pump_blocked", setOf(AlarmKind.Occlusion), true),
    EMPTY("pump_empty", setOf(AlarmKind.InsulinEmpty), true),
    INSULIN_LOW("pump_insulin_low", setOf(AlarmKind.InsulinLow), false),
    BATTERY_LOW("pump_battery_low", setOf(AlarmKind.BatteryLow), false),
    AUTOMATION("pump_automation", setOf(AlarmKind.AutomationExit), false),
    BG("pump_bg", setOf(AlarmKind.BgRequired), false),
    ;

    companion object {
        /** The kinds on by default (schema `alerts.pump`). */
        val DEFAULTS: Set<PumpAlertKind> = entries.filter { it.onByDefault }.toSet()

        fun fromWire(wire: String): PumpAlertKind? = entries.firstOrNull { it.wire == wire }

        /** The kind that rings for the pump's [alarm], or null: not followed (a lost link, the sensor's signal, other). */
        fun of(alarm: AlarmKind): PumpAlertKind? = entries.firstOrNull { alarm in it.alarms }

        /** As stored (`alerts.pump`): the kinds' ids comma-separated, in this order. */
        fun encode(kinds: Set<PumpAlertKind>): String = entries.filter { it in kinds }.joinToString(",") { it.wire }

        /** A stored list back; an id this app doesn't know is left out. */
        fun decode(text: String): Set<PumpAlertKind> =
            text
                .split(',')
                .mapNotNull { fromWire(it.trim()) }
                .toSet()
    }
}

/** What the follower's pump alerts do (SPEC §8): ring, show again without sound, or take the notification away. */
sealed interface PumpAlertEffect {
    val kind: PumpAlertKind

    /** Rings once with [cause]'s words (its start is when the alarm began). */
    data class Ring(
        override val kind: PumpAlertKind,
        val cause: PumpAlarm,
    ) : PumpAlertEffect

    /** On screen again without sound: another cause of the kind while it is up, or a restart's resume. */
    data class Show(
        override val kind: PumpAlertKind,
        val cause: PumpAlarm,
    ) : PumpAlertEffect

    data class Clear(
        override val kind: PumpAlertKind,
    ) : PumpAlertEffect
}

/** One kind up, as saved: the alarms open with it (`<alarm id>@<t>`), the one its words name, whether it rang, swiped. */
@Serializable
data class SavedPumpAlert(
    val k: String,
    val open: List<String>,
    val cause: String,
    val code: String? = null,
    val rang: Boolean,
    val seen: Boolean = false,
)

@Serializable
data class PumpAlertsState(
    val up: List<SavedPumpAlert> = emptyList(),
)

/**
 * THE follower's pump alert rules (SPEC §8; the Mac's PumpAlerts the same), pure: [feed] the wearer's newest pump event
 * ([PumpAlarmsNow]; null = nothing heard yet in this run, which changes nothing), then [evaluate] with this device's
 * kinds and its Mute all. Runs only on a device that follows someone; the wearer's phone never does.
 */
class PumpAlerts(
    saved: PumpAlertsState? = null,
) {
    private data class Key(
        val alarm: AlarmKind,
        val t: Long,
    ) {
        override fun toString() = "${alarm.id}@$t"
    }

    private class Up(
        var open: Set<Key>,
        var cause: PumpAlarm,
        var rang: Boolean,
        var seen: Boolean,
    )

    private val up = LinkedHashMap<PumpAlertKind, Up>()
    private var feed: PumpAlarmsNow? = null

    init {
        saved?.up?.forEach { s ->
            val kind = PumpAlertKind.fromWire(s.k) ?: return@forEach
            val open = s.open.mapNotNull(::keyOf).toSet()
            val cause = keyOf(s.cause) ?: return@forEach
            up[kind] = Up(open, PumpAlarm(cause.alarm, s.code, cause.t), s.rang, s.seen)
        }
    }

    /** The kinds whose notification is up now (rang, not ended). */
    val showing: Set<PumpAlertKind> get() = up.filterValues { it.rang && !it.seen }.keys

    /** The wearer's newest pump event (null = not heard yet in this run: nothing changes). */
    fun feed(now: PumpAlarmsNow?) {
        feed = now
    }

    /**
     * The rules at [now] with this device's [kinds] (none while its alerts are off) and its Mute all ([muteAllUntil], 0 =
     * off): what to ring, show and take away.
     */
    fun evaluate(
        kinds: Set<PumpAlertKind>,
        muteAllUntil: Long,
        now: Long,
    ): List<PumpAlertEffect> {
        val out = mutableListOf<PumpAlertEffect>()
        val muted = muteAllUntil > now
        val f = feed
        for (kind in PumpAlertKind.entries) {
            val st = up[kind]
            if (kind !in kinds || f?.pump == false) {
                end(kind, out)
                continue
            }
            // old pump data (or none heard yet) never rings and never clears (SPEC §8)
            if (f == null || !f.fresh(now)) continue
            val open = f.open.filter { it.cleared == null && it.kind in kind.alarms && it.t <= maxOf(f.t, now) }
            if (open.isEmpty()) {
                end(kind, out)
                continue
            }
            val keys = open.map { Key(it.kind, it.t) }.toSet()
            val cause = open.maxWith(compareBy<PumpAlarm>({ it.t }, { it.kind.id }))
            if (st == null || st.open.none { it in keys }) {
                // a new alarm: none of those it rang for is still open
                if (st?.rang == true && muted) out += PumpAlertEffect.Clear(kind)
                up[kind] = Up(keys, cause, rang = !muted, seen = false)
                if (!muted) out += PumpAlertEffect.Ring(kind, cause)
            } else {
                st.open = keys
                if (!st.rang && !muted) {
                    st.rang = true
                    st.seen = false
                    st.cause = cause
                    out += PumpAlertEffect.Ring(kind, cause)
                } else if (cause != st.cause) {
                    st.cause = cause
                    if (st.rang && !st.seen) out += PumpAlertEffect.Show(kind, cause)
                }
            }
        }
        return out
    }

    /** The person swiped or clicked [kind] away: it stays away until its next ring. */
    fun seen(kind: PumpAlertKind) {
        up[kind]?.seen = true
    }

    /** After a restart: what is still up, shown again without sound (unless swiped away). */
    fun resume(): List<PumpAlertEffect> =
        up.filterValues { it.rang && !it.seen }.map { (k, u) -> PumpAlertEffect.Show(k, u.cause) }

    /** This device no longer follows that person: every notification goes, nothing is kept. */
    fun clearAll(): List<PumpAlertEffect> {
        val out = up.filterValues { it.rang }.keys.map { PumpAlertEffect.Clear(it) }
        up.clear()
        feed = null
        return out
    }

    /** When to evaluate again: the end of Mute all while an alarm waits for it to ring; null = only on new input. */
    fun nextCheckAt(
        muteAllUntil: Long,
        now: Long,
    ): Long? = muteAllUntil.takeIf { it > now && it != Rules.NEVER && up.values.any { u -> !u.rang } }

    fun snapshot(): PumpAlertsState =
        PumpAlertsState(
            up.map { (k, u) ->
                SavedPumpAlert(
                    k.wire,
                    u.open.map(Key::toString).sorted(),
                    Key(u.cause.kind, u.cause.t).toString(),
                    u.cause.code,
                    u.rang,
                    u.seen,
                )
            },
        )

    private fun end(
        kind: PumpAlertKind,
        out: MutableList<PumpAlertEffect>,
    ) {
        val st = up.remove(kind) ?: return
        if (st.rang) out += PumpAlertEffect.Clear(kind)
    }

    private fun keyOf(text: String): Key? {
        val at = text.lastIndexOf('@')
        if (at <= 0) return null
        val alarm = AlarmKind.of(text.substring(0, at)) ?: return null
        val t = text.substring(at + 1).toLongOrNull() ?: return null
        return Key(alarm, t)
    }

    companion object {
        private val json =
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            }

        fun encode(s: PumpAlertsState): String = json.encodeToString(PumpAlertsState.serializer(), s)

        fun decode(text: String): PumpAlertsState? = runCatching { json.decodeFromString(PumpAlertsState.serializer(), text) }.getOrNull()
    }
}
