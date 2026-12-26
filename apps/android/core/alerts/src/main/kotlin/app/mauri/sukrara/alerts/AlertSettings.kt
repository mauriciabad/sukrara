// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One kind's rule. [threshold]: mg/dL for levels, mg/dL/min (positive) for rates, minutes for no data.
 * [repeatMin] 0 = once per episode. [alarm]: ring like an alarm (alarm volume / Time Sensitive), local to the device.
 */
data class KindRule(val on: Boolean, val threshold: Double, val repeatMin: Int, val alarm: Boolean = false)

/** A treatment quiet rule, or a falling-high / rising-low one (SPEC §2): on, and its window in minutes. */
data class QuietRule(val on: Boolean, val min: Int)

/** SPEC §3 `sounds`: the pack every kind uses, per-kind overrides, a random variant each time. */
data class SoundSettings(
    val pack: String = "quest",
    val perKind: Map<AlertKind, String> = emptyMap(),
    val shuffle: Boolean = true,
) {
    fun soundOf(kind: AlertKind): String = perKind[kind] ?: pack
}

/**
 * SPEC §3 `notificationActions` (per device): the first length *Mute…* offers, the interval *Remind less* sets, and
 * the margin ([backMgdl] inside the threshold for [backMin] minutes) that ends Mute and Remind less.
 */
data class NotificationActions(
    val muteMin: Int = 30,
    val relaxMin: Int = 30,
    val backMgdl: Int = 10,
    val backMin: Int = 10,
)

/**
 * SPEC §1 "Waiting before the first alert" and "Back by the margin" (#37): a low side's / high side's first alert of an
 * episode waits until the side has been out of range for [lowMin] / [highMin] minutes in a row; a level episode is back
 * in range only once [marginMgdl] inside the threshold. All 0 = today's behaviour.
 */
data class Persistence(val lowMin: Int = 0, val highMin: Int = 0, val marginMgdl: Int = 0) {
    /**
     * Minutes [kind]'s first alert waits for [r]: very low, extremely high, a LO, a HI and the non-level kinds never
     * wait (the safety net is never delayed).
     */
    fun waitMin(kind: AlertKind, r: AlertReading?): Int =
        when {
            r == null || r.isLo || r.isHi -> 0
            kind == AlertKind.VERY_LOW || kind == AlertKind.EXTREMELY_HIGH -> 0
            kind.side == Side.LOW -> lowMin
            kind.side == Side.HIGH -> highMin
            else -> 0
        }
}

/**
 * SPEC §1 "Night alerts" (#38): a second set of every kind's rule in force each day from [fromMin] to [toMin] (minutes
 * after local midnight; the window may cross midnight; equal = never). Very low is always on at night.
 */
data class NightProfile(
    val on: Boolean = false,
    val fromMin: Int = DEFAULT_FROM,
    val toMin: Int = DEFAULT_TO,
    val rules: Map<AlertKind, KindRule> = AlertSettings.DEFAULT_RULES,
    /**
     * SPEC §3 `night.set`: this night was made here, by turning it on or by a change to one of its alerts. Null: stored by a
     * version that didn't say ([AlertSettings.settleNight]). Read [isSet], never this.
     */
    val set: Boolean? = false,
) {
    /** This night has rules of its own, which come back as they were left. Else it is as the day ([AlertSettings.nightOrDay]). */
    val isSet: Boolean get() = set == true || on || rules != AlertSettings.DEFAULT_RULES

    /** [kind]'s night rule; very low can't be off at night (the safety net). */
    fun rule(kind: AlertKind): KindRule =
        (rules[kind] ?: AlertSettings.DEFAULT_RULES.getValue(kind)).let { if (kind == AlertKind.VERY_LOW) it.copy(on = true) else it }

    fun withRule(kind: AlertKind, rule: KindRule): NightProfile = copy(rules = rules + (kind to rule), set = true)

    /** The night rules are in force at [epoch] (local time in [zone]). */
    fun active(epoch: Long, zone: ZoneId): Boolean {
        if (!on || fromMin == toMin) return false
        val t = Instant.ofEpochSecond(epoch).atZone(zone).toLocalTime()
        val m = t.hour * 60 + t.minute
        return if (fromMin < toMin) m in fromMin until toMin else m >= fromMin || m < toMin
    }

    /** The next moment after [epoch] the rules switch (night starts or ends), or null when off. */
    fun nextSwitch(epoch: Long, zone: ZoneId): Long? {
        if (!on || fromMin == toMin) return null
        val now = Instant.ofEpochSecond(epoch).atZone(zone)
        return listOf(fromMin, toMin)
            .flatMap { m -> (0L..1L).map { d -> at(now, d, m) } }
            .filter { it > epoch }
            .minOrNull()
    }

    private fun at(now: ZonedDateTime, days: Long, minute: Int): Long =
        ZonedDateTime.of(now.toLocalDate().plusDays(days), LocalTime.of(minute / 60, minute % 60), now.zone).toEpochSecond()

    companion object {
        /** 22:00–07:00 (LoopFollow's night starts at 22:00; Nightscout's day starts at 7). */
        const val DEFAULT_FROM = 22 * 60
        const val DEFAULT_TO = 7 * 60
    }
}

/**
 * SPEC §4 "No answer to a very low" (#39), each device's own: the wearer escalates a very low nobody answered on its
 * phone for [min] minutes to its followers ([on]); a follower shows those escalations ([follow]).
 */
data class Escalation(val on: Boolean = true, val min: Int = 5, val follow: Boolean = true)

/**
 * Where her alarms ring (SPEC §2 "Alert sources", docs/50 "Alerts and prompts"): the pump, its official app (MiniMed
 * Mobile, Omnipod 5, CamAPS FX…), Sukrara. Each device's own answer, never mirrored; none = not answered.
 */
enum class AlertRinger(val wire: String) {
    PUMP("pump"),
    APP("app"),
    SUKRARA("sukrara"),
    ;

    companion object {
        fun fromWire(w: String): AlertRinger? = entries.firstOrNull { it.wire == w.trim() }

        /** The stored comma list (schema `alerts.rings`): unknown words dropped. */
        fun parse(text: String): Set<AlertRinger> = text.split(',').mapNotNullTo(LinkedHashSet(), ::fromWire)

        fun wire(rings: Set<AlertRinger>): String = entries.filter { it in rings }.joinToString(",") { it.wire }
    }
}

/**
 * What Sukrara does for a mix of [AlertRinger]s (SPEC §2 "Alert sources"): [AS_SET] (not answered, or Sukrara alone),
 * [BESIDE] (Sukrara and the pump or its app: never at alarm volume but for the safety net), [QUIET] (the pump or its
 * app without Sukrara: shown without sound but for the safety net).
 */
enum class RingPreset {
    AS_SET,
    BESIDE,
    QUIET,
    ;

    companion object {
        fun of(rings: Set<AlertRinger>): RingPreset =
            when {
                rings.isEmpty() || rings == setOf(AlertRinger.SUKRARA) -> AS_SET
                AlertRinger.SUKRARA in rings -> BESIDE
                else -> QUIET
            }

        /** The kinds no preset softens: very low, extremely high and no data ring as she set them (SPEC §2). */
        val SAFETY_NET: Set<AlertKind> = setOf(AlertKind.VERY_LOW, AlertKind.EXTREMELY_HIGH, AlertKind.NO_DATA)
    }
}

/** How an alert rings on this device (SPEC §2 "Alert sources"). */
enum class AlertRing { ALARM, NOTIFICATION, SILENT }

/** What an alert's page says of its night under *Like an alarm* (SPEC §1 "The first night"). */
enum class AtNight {
    /** *At night too*: the night was never set here, so what is chosen by day goes for it as well. */
    TOO,

    /** *At night too: a notification*: the same with the alarm off, for *too* alone could be read as if it rang then. */
    TOO_NOTIFICATION,

    /** *At night: like an alarm*, *a notification* or *off*: the night has its own, whatever is chosen by day. */
    ALARM,
    NOTIFICATION,
    OFF,
}

/** Followers: mirror the wearer's `alert` events, or run these rules on the followed data (SPEC §3 `source`). */
enum class AlertSource(val wire: String) { WEARER("wearer"), OWN("own") }

/** The alert settings of SPEC §3 (the same JSON on Android, Mac and the followers' mirror; [AlertSettingsCodec]). */
data class AlertSettings(
    val on: Boolean = true,
    val rules: Map<AlertKind, KindRule> = DEFAULT_RULES,
    val afterInsulin: QuietRule = QuietRule(on = true, min = 60),
    val fallingHigh: QuietRule = QuietRule(on = true, min = 20),
    /** #193: lows quiet while the readings rise back into range within [QuietRule.min] (SPEC §2 `muteRisingLow`). */
    val risingLow: QuietRule = QuietRule(on = true, min = 20),
    val afterCarbs: QuietRule = QuietRule(on = true, min = 15),
    val sounds: SoundSettings = SoundSettings(),
    val actions: NotificationActions = NotificationActions(),
    val persistence: Persistence = Persistence(),
    val night: NightProfile = NightProfile(),
    val escalation: Escalation = Escalation(),
    /** A follower's: the wearer's pump alarms this device sounds (SPEC §8; each device's own, never mirrored). */
    val pump: Set<PumpAlertKind> = PumpAlertKind.DEFAULTS,
    /** *Sensor ended* on a phone that doesn't read your own glucose (SPEC §10; each device's own, never mirrored). */
    val sensorEnded: Boolean = true,
    val source: AlertSource = AlertSource.WEARER,
    /** Where her alarms ring (SPEC §2 "Alert sources"): each device's own, applied on her own devices only. */
    val rings: Set<AlertRinger> = emptySet(),
    /** The pump [rings] was answered about (schema `alerts.ringsPump`, a `source.pump` id): for another one it doesn't count. */
    val ringsPump: String = "",
    /** The unexplained-high checklist (SPEC §9): each device's own, never mirrored. */
    val highCheck: Boolean = true,
    /**
     * A fact of the device running the rules, never stored: this is the wearer's own phone's run. Only there may carbs
     * (#2) and a rise back into range (#193) quiet very low (SPEC §2); its run for the followers, every follower and the
     * Mac keep alerting on very low.
     */
    val wearersOwn: Boolean = true,
) {
    fun rule(kind: AlertKind): KindRule = rules[kind] ?: DEFAULT_RULES.getValue(kind)

    /** The night rules are in force at [epoch] (SPEC §1 "Night alerts"). */
    fun nightAt(epoch: Long, zone: ZoneId): Boolean = night.active(epoch, zone)

    /** These settings with the rules in force at [epoch]: the night set inside its window, else as they are. */
    fun at(epoch: Long, zone: ZoneId): AlertSettings =
        if (!night.active(epoch, zone)) this else copy(rules = AlertKind.entries.associateWith(night::rule))

    /**
     * No data is off at [epoch] and on again when the night starts or ends: until then *Sensor ended*, which takes its place,
     * waits to ring (SPEC §10). 0 = it is on, or off both by day and at night.
     */
    fun noDataOffUntil(
        epoch: Long,
        zone: ZoneId,
    ): Long {
        fun on(t: Long) = at(t, zone).rule(AlertKind.NO_DATA).on
        if (on(epoch)) return 0
        return night.nextSwitch(epoch, zone)?.takeIf(::on) ?: 0
    }

    fun withRule(kind: AlertKind, rule: KindRule): AlertSettings = copy(rules = rules + (kind to rule))

    /** The day's rules as a night has them: a very low can't be off (the safety net). */
    private val dayAtNight: Map<AlertKind, KindRule>
        get() = AlertKind.entries.associateWith { k -> if (k == AlertKind.VERY_LOW) rule(k).copy(on = true) else rule(k) }

    /**
     * The night as it is, or as it would begin: the day's rules while it was never set here (SPEC §1 "The first night"). On a
     * follower's too, where the wearer's night can be on though this device never had one.
     */
    val nightOrDay: NightProfile get() = if (night.isSet) night else night.copy(rules = dayAtNight)

    /** Every alert is at night as by day: it was never set, or nothing in it was changed yet. */
    val nightIsAsDay: Boolean get() = nightOrDay.let { n -> dayAtNight.all { (kind, day) -> n.rule(kind) == day } }

    /** Night alerts turned on or off: the first time they begin as a copy of the day; from then on they are as they were left. */
    fun turnNight(on: Boolean): AlertSettings =
        copy(night = if (on) nightOrDay.copy(on = true, set = true) else night.copy(on = false, set = night.isSet))

    /** One alert's night rule changed. Of a night never set here the rest is the day's. */
    fun withNightRule(
        kind: AlertKind,
        change: (KindRule) -> KindRule,
    ): AlertSettings = nightOrDay.let { n -> copy(night = n.withRule(kind, change(n.rule(kind)))) }

    /**
     * What [kind]'s page says of its night; null = nothing, no night rules ever come. Asked of the settings in use. [setHere]: this
     * device's own night was set ([NightProfile.isSet]); in the wearer's night the one in use always says it was.
     */
    fun atNight(
        kind: AlertKind,
        setHere: Boolean,
    ): AtNight? {
        if (!on || !night.on || night.fromMin == night.toMin) return null
        val rule = night.rule(kind)
        return when {
            !rule.on -> AtNight.OFF
            !setHere && rule(kind).on -> if (rule.alarm) AtNight.TOO else AtNight.TOO_NOTIFICATION
            rule.alarm -> AtNight.ALARM
            else -> AtNight.NOTIFICATION
        }
    }

    /**
     * Once, after an update from a version that didn't store whether the night was set ([NightProfile.set] null). A night that
     * was set is only marked: it rings as it was left, quieter or not. A follower's that never was rang by the standard, so
     * whoever is in the wearer's night then ([inTheirs]) keeps what is quieter here by day, of what each device sets for itself
     * (*like an alarm*, no data): no night gets quieter by an update. Everybody else's was simply never set.
     */
    fun settleNight(inTheirs: Boolean): AlertSettings {
        if (night.set != null) return this
        if (night.isSet) return copy(night = night.copy(set = true))
        val day = dayAtNight
        val kept = if (inTheirs) day.mapValues { (kind, r) -> louder(kind, r, DEFAULT_RULES.getValue(kind)) } else day
        return copy(night = if (kept == day) night.copy(set = false) else night.copy(rules = kept, set = true))
    }

    /** What Sukrara does for [rings] (SPEC §2 "Alert sources"). */
    val preset: RingPreset get() = RingPreset.of(rings)

    /**
     * How [kind] rings on her own device under [preset] (SPEC §2 "Alert sources"): the safety net as she set it; else
     * beside the pump never like an alarm, quiet = shown without sound.
     */
    fun ring(kind: AlertKind): AlertRing {
        val set = if (rule(kind).alarm) AlertRing.ALARM else AlertRing.NOTIFICATION
        if (kind in RingPreset.SAFETY_NET) return set
        return when (preset) {
            RingPreset.AS_SET -> set
            RingPreset.BESIDE -> AlertRing.NOTIFICATION
            RingPreset.QUIET -> AlertRing.SILENT
        }
    }

    /** These settings as her own device rings them: *like an alarm* only where [ring] says so (the rules untouched). */
    fun ringing(): AlertSettings =
        if (preset == RingPreset.AS_SET) {
            this
        } else {
            copy(rules = AlertKind.entries.associateWith { k -> rule(k).copy(alarm = ring(k) == AlertRing.ALARM) })
        }

    /**
     * The treatment whose window quiets [kind] now, or null: its rule is off, or [kind] is never quieted by a
     * treatment (no data; very low on a follower). Rapid insulin quiets every high, extremely high too (the owner,
     * 2026-11-23: an alarm minutes after the dose is pointless; its window's end still alerts).
     */
    fun mutedBy(kind: AlertKind): TreatmentKind? =
        when {
            kind == AlertKind.VERY_LOW && !wearersOwn -> null
            kind.answeredBy == TreatmentKind.CARBS -> TreatmentKind.CARBS.takeIf { afterCarbs.on }
            kind.answeredBy == TreatmentKind.RAPID -> TreatmentKind.RAPID.takeIf { afterInsulin.on }
            else -> null
        }

    /** How long a [treatment] quiets the alerts it answers, in seconds (its window, whether the rule is on or not). */
    fun quietSeconds(treatment: TreatmentKind): Long =
        (if (treatment == TreatmentKind.RAPID) afterInsulin.min else afterCarbs.min) * 60L

    /** The longest repeat of the enabled level alerts: a *Remind less* interval must be slower (SPEC §3 `relaxMin`). */
    fun relaxFloor(): Int =
        AlertKind.LEVELS_BY_SEVERITY
            .map(::rule)
            .filter { it.on && it.repeatMin > 0 }
            .maxOfOrNull { it.repeatMin } ?: 0

    /** The *Remind less* intervals the settings offer: only ones slower than every enabled level alert's repeat. */
    fun relaxChoices(): List<Int> =
        AlertLimits.ACTION_RELAX.presetMinutes
            .filter { it > relaxFloor() }
            .ifEmpty { listOf(AlertLimits.ACTION_RELAX.max.toInt()) }

    /** The *Mute…* lengths a notification offers: [NotificationActions.muteMin] first, then the presets. */
    fun muteChoices(): List<Int> = (listOf(actions.muteMin) + AlertLimits.ACTION_MUTE.presetMinutes).distinct()

    /** *Remind less* would slow [kind] down (it repeats faster than the relaxed interval). */
    fun canRelax(kind: AlertKind): Boolean = rule(kind).repeatMin in 1 until actions.relaxMin

    companion object {
        /** The owner's own settings (2026-10-18), SPEC §3. */
        val DEFAULT_RULES: Map<AlertKind, KindRule> =
            mapOf(
                AlertKind.VERY_LOW to KindRule(on = true, threshold = 55.0, repeatMin = 5, alarm = true),
                AlertKind.LOW to KindRule(on = true, threshold = 70.0, repeatMin = 5),
                AlertKind.HIGH to KindRule(on = true, threshold = 180.0, repeatMin = 15),
                AlertKind.VERY_HIGH to KindRule(on = true, threshold = 250.0, repeatMin = 10),
                AlertKind.EXTREMELY_HIGH to KindRule(on = true, threshold = 300.0, repeatMin = 5, alarm = true),
                AlertKind.FALLING_FAST to KindRule(on = false, threshold = 2.0, repeatMin = 30),
                AlertKind.RISING_FAST to KindRule(on = false, threshold = 2.0, repeatMin = 30),
                AlertKind.NO_DATA to KindRule(on = true, threshold = 20.0, repeatMin = 60),
            )

        /** [day] with what each device sets for itself as loud as in [standard] ([settleNight]). */
        private fun louder(
            kind: AlertKind,
            day: KindRule,
            standard: KindRule,
        ): KindRule {
            if (kind != AlertKind.NO_DATA) return day.copy(alarm = day.alarm || standard.alarm)
            if (!day.on) return standard
            return KindRule(
                on = true,
                threshold = minOf(day.threshold, standard.threshold),
                // 0 = once
                repeatMin = if (day.repeatMin == 0) standard.repeatMin else minOf(day.repeatMin, standard.repeatMin),
                alarm = day.alarm || standard.alarm,
            )
        }
    }
}
