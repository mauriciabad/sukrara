// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.TrendSame
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutomaticDose
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.pump.PumpFresh
import app.mauri.sukrara.core.testing.Contracts
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.floor

/**
 * The wearer under test in a scenario: the bare [AlertMachine] ([MachineDevice], `:core:alerts`) or the Android alert
 * runtime around it (`:monitor`). [handle] returns the effects the device applied at its clock's [t] (epoch s) and the
 * monotonic [elapsed] (s: the scenario's own time, so a `clock back` is measurable); [restart] is a process restart:
 * the device resumes from what it saved.
 */
interface ScenarioDevice {
    fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect>

    fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect>

    /**
     * What the device's watches say (SPEC §1 "On the wrist"): the kinds, from the device's own state; null = the driver
     * works it out from the effects and the lock (the bare machine has no notifications).
     */
    fun wrist(): Set<String>? = null

    /** Import history stored a reading of [mgdl] taken at [at] (epoch s), the newest there is: nothing for the bare machine. */
    fun imported(
        mgdl: Int,
        at: Long,
        t: Long,
        elapsed: Long,
    ) {}

    /** The phone was locked or unlocked (SPEC §1 "On the wrist"; it starts locked). */
    fun lock(locked: Boolean) {}

    /** The phone is in [zone] now (it starts in UTC); a tick follows, as the system's notice does. */
    fun zone(zone: ZoneOffset)

    /** The person swiped the alert of [kind] away on the phone (#195): it stays away until the next ring. */
    fun swiped(kind: AlertKind) {}

    /**
     * Whether the ring of the firing [id] was posted like an alarm (#385); null = the driver works it out from the settings (the
     * bare machine posts nothing).
     */
    fun alarm(id: String): Boolean? = null
}

/**
 * What the driver's own follower gets and says, for another follower beside it: a whole phone (`:monitor`). Times are the scenario's
 * (epoch s), which are the follower's clock too.
 */
interface FollowerWitness {
    /** Before the driver's follower handles it ([AlertInput.Tick]: its own timer, which is no news of the world). */
    fun gets(input: AlertInput, t: Long)

    /** The wearer's pump event arrived. */
    fun pump(feed: PumpAlarmsNow, t: Long)

    /** What its source says of the sensor from now on; null = nothing. */
    fun sensor(end: SensorEndNow?, t: Long)

    fun restarts(t: Long)

    /** The person swipes a notification away: an alert's kind, a pump alarm's or `sensor_ended`. */
    fun swipes(what: String, t: Long)

    fun lock(locked: Boolean, t: Long)

    /** `follower asleep`, `follower awake`: nothing wakes it in between, its own timer neither. */
    fun asleep(on: Boolean, t: Long)

    /** Its clock is the scenario's time plus [offset] (s) from now on. */
    fun clock(offset: Long, t: Long)

    /** The driver's follower did it: an expectation's text without `follower `. */
    fun says(what: String, t: Long)

    /** The timeline is over: [t] is its last second. */
    fun ends(t: Long)
}

/** The machine alone; a restart goes through the saved state's JSON like the runtime's store. */
class MachineDevice(
    settings: AlertSettings,
    t0: Long,
    /** A computer: it asks its source, and is never the wearer's own phone ([AlertScenarios.Scenario.asks]). */
    private val asks: Boolean = false,
) : ScenarioDevice {
    private val role = if (asks) AlertRole.FOLLOWER_OWN else AlertRole.WEARER
    private var zone = ZoneOffset.UTC
    private var machine = AlertMachine(role, settings, zone = { zone }, asks = asks).also { it.start(null, null, null, t0, t0) }

    override fun handle(input: AlertInput, t: Long, elapsed: Long) = machine.handle(input, t, elapsed)

    override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> {
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(machine.snapshot()))
        val last = machine.engine.last
        machine = AlertMachine(role, settings, doses, zone = { zone }, asks = asks)
        return machine.start(saved, last, sensor, t, elapsed)
    }

    override fun zone(zone: ZoneOffset) {
        this.zone = zone
    }
}

/**
 * The shared alert timelines (contracts/alerts/scenarios/\*.txt; format and driver in contracts/alerts/SPEC.md §7) run
 * through a wearer [ScenarioDevice], and for `mirror` scenarios a follower machine mirroring it fed with the wearer's
 * [AlertEffect.Mirror] events. Strict: an unknown line, event or setting fails the scenario.
 */
object AlertScenarios {
    /** How old an imported reading newer than the source's own last one is when followers get it all the same (SPEC §1). */
    private const val IMPORTED_HOLD_S = 5 * 3600L

    data class Line(val minute: Int, val at: Int, val events: List<String>, val expect: List<String>)

    data class Scenario(
        val file: String,
        val title: String,
        val settings: List<String>,
        val lines: List<Line>,
        val end: Int,
        val mirror: Boolean,
        /**
         * `shows`: also compare the silent shows (`show <headline>`, SPEC §1 "Showing an alert") and the clears of what
         * they showed; without it the timeline is the ringing alerts and their clears only.
         */
        val shows: Boolean = false,
        /** `at HH:MM`: the wearer's local time (UTC) at minute 0, in minutes after midnight; null = [T0]. */
        val at: Int? = null,
        /** `wrist`: also compare what each phone's watches say (`wrist <kinds>` / `wrist none`, SPEC §1 "On the wrist"). */
        val wrist: Boolean = false,
        /**
         * `sound`: also compare how each of the wearer's rings sounds (SPEC §2 "Alert sources"): `<headline> (alarm)`
         * like an alarm, `<headline> (silent)` shown without sound, the bare headline at notification volume.
         */
        val sound: Boolean = false,
        /** `mirror own`: that follower runs its own rules (the wearer's settings), its no data too (SPEC §7). */
        val own: Boolean = false,
        /** `ended`: also a follower's phone's, or any Mac's, own *Sensor ended* (SPEC §10), with or without `mirror`. */
        val ended: Boolean = false,
        /** `asks`: the device is a computer, whose source has to be asked (SPEC §1): `sleep` and `answers` are for it. */
        val asks: Boolean = false,
    )

    /** The scenarios' pump source sends every minute (SPEC §7): its data is old 5 min after its `t`. */
    private const val PUMP_EVERY_S = 60L

    /** A whole minute. */
    private const val T0 = 1_760_000_040L

    /** Midnight (UTC) of [T0]'s day: `at HH:MM` counts from it. */
    private const val DAY0 = T0 - T0 % 86_400

    /** Minute 0 of [sc] (epoch s). */
    fun startOf(sc: Scenario): Long = sc.at?.let { DAY0 + it * 60L } ?: T0

    /** "22:05" → minutes after midnight. */
    fun clockMinutes(text: String): Int =
        requireNotNull(Regex("(\\d{1,2}):(\\d{2})").matchEntire(text.trim())) { "not a time: $text" }
            .groupValues
            .let { it[1].toInt() * 60 + it[2].toInt() }

    fun dir(): File = Contracts.root.resolve("alerts/scenarios")

    fun load(): List<Scenario> {
        val files = dir().listFiles { f -> f.name.endsWith(".txt") }.orEmpty().sortedBy { it.name }
        check(files.isNotEmpty()) { "no scenario files in ${dir()}" }
        return files.flatMap { f -> parse(f.name, f.readText()).also { check(it.isNotEmpty()) { "${f.name}: no scenarios" } } }
    }

    fun parse(file: String, text: String): List<Scenario> {
        val out = mutableListOf<Scenario>()
        var title: String? = null
        var settings = emptyList<String>()
        var lines = mutableListOf<Line>()
        var end: Int? = null
        var mirror = false
        var own = false
        var ended = false
        var shows = false
        var at: Int? = null
        var wrist = false
        var sound = false
        var asks = false

        fun flush() {
            val t = title ?: return
            out += Scenario(file, t, settings, lines, end ?: lines.maxOf { it.minute }, mirror, shows, at, wrist, sound, own, ended, asks)
            title = null
            settings = emptyList()
            lines = mutableListOf()
            end = null
            mirror = false
            own = false
            ended = false
            shows = false
            at = null
            wrist = false
            sound = false
            asks = false
        }
        for (raw in text.lines()) {
            val l = raw.substringBefore('#').trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("scenario ") -> {
                    flush()
                    title = l.removePrefix("scenario ").trim()
                }

                l.startsWith("settings ") -> {
                    settings = l.removePrefix("settings ").trim().split(Regex("\\s+"))
                }

                l.startsWith("end ") -> {
                    end = l.removePrefix("end ").trim().toInt()
                }

                l == "mirror" -> {
                    mirror = true
                }

                l == "mirror own" -> {
                    mirror = true
                    own = true
                }

                l == "ended" -> {
                    ended = true
                }

                l == "shows" -> {
                    shows = true
                }

                l == "wrist" -> {
                    wrist = true
                }

                l == "asks" -> {
                    asks = true
                }

                l == "sound" -> {
                    sound = true
                }

                l.startsWith("at ") -> {
                    at = clockMinutes(l.removePrefix("at "))
                }

                else -> {
                    requireNotNull(title) { "$file: a line before any scenario: $raw" }
                    val (left, right) = if ("=>" in l) l.substringBefore("=>") to l.substringAfter("=>") else l to ""
                    val time = left.trim().substringBefore(' ')
                    require(time.matches(Regex("""\d+(:\d{2})?"""))) { "$file: not a time: $raw" }
                    val at = time.split(':').let { it[0].toInt() * 60 + (it.getOrNull(1)?.toInt() ?: 0) }
                    val events =
                        left
                            .trim()
                            .removePrefix(time)
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                    val expect = right.split(';').map { it.trim() }.filter { it.isNotEmpty() && it != "nothing" }
                    require(lines.none { it.minute == at / 60 }) { "$file: two lines for minute ${at / 60}" }
                    lines += Line(at / 60, at, events, expect)
                }
            }
        }
        flush()
        return out
    }

    /** One `key=value` of a `settings` line or `set` event on top of [s]. */
    fun set(s: AlertSettings, kv: String): AlertSettings {
        val (k, v) = kv.split('=', limit = 2).also { require(it.size == 2) { "not key=value: $kv" } }.let { it[0] to it[1] }

        fun quiet(q: QuietRule) = if (v == "off") q.copy(on = false) else QuietRule(on = true, min = v.toInt())
        return when (k) {
            "alerts" -> {
                s.copy(on = v == "on")
            }

            "carbs.mute" -> {
                s.copy(afterCarbs = quiet(s.afterCarbs))
            }

            "insulin.mute" -> {
                s.copy(afterInsulin = quiet(s.afterInsulin))
            }

            "falling.mute" -> {
                s.copy(fallingHigh = quiet(s.fallingHigh))
            }

            "rising.mute" -> {
                s.copy(risingLow = quiet(s.risingLow))
            }

            "mute.min" -> {
                s.copy(actions = s.actions.copy(muteMin = v.toInt()))
            }

            "relax.min" -> {
                s.copy(actions = s.actions.copy(relaxMin = v.toInt()))
            }

            "back.mgdl" -> {
                s.copy(actions = s.actions.copy(backMgdl = v.toInt()))
            }

            "back.min" -> {
                s.copy(actions = s.actions.copy(backMin = v.toInt()))
            }

            "persist.low" -> {
                s.copy(persistence = s.persistence.copy(lowMin = v.toInt()))
            }

            "persist.high" -> {
                s.copy(persistence = s.persistence.copy(highMin = v.toInt()))
            }

            "persist.margin" -> {
                s.copy(persistence = s.persistence.copy(marginMgdl = v.toInt()))
            }

            "night" -> {
                s.copy(night = s.night.copy(on = v == "on"))
            }

            "escalate" -> {
                s.copy(escalation = if (v == "off") s.escalation.copy(on = false) else s.escalation.copy(on = true, min = v.toInt()))
            }

            "follower.escalate" -> {
                s.copy(escalation = s.escalation.copy(follow = v == "on"))
            }

            "night.from" -> {
                s.copy(night = s.night.copy(fromMin = clockMinutes(v)))
            }

            "night.to" -> {
                s.copy(night = s.night.copy(toMin = clockMinutes(v)))
            }

            // SPEC §9: the unexplained-high checklist (Settings, or the notification's Turn off)
            "highcheck" -> {
                s.copy(highCheck = v == "on")
            }

            // SPEC §10: *Sensor ended* on a follower's phone and on every Mac
            "sensor.ended" -> {
                s.copy(sensorEnded = v == "on")
            }

            // SPEC §2 "Alert sources": where her alarms ring, joined by `+` (`none` = not answered)
            "rings" -> {
                val rings = if (v == "none") emptySet() else AlertRinger.parse(v.replace('+', ','))
                require(v == "none" || rings.size == v.split('+').size) { "unknown rings $v" }
                s.copy(rings = rings)
            }

            else -> {
                // a follower's pump alarm kind (SPEC §8): `pump_blocked=off`
                PumpAlertKind.fromWire(k)?.let { pk ->
                    return s.copy(
                        pump =
                            when (v) {
                                "on" -> s.pump + pk
                                "off" -> s.pump - pk
                                else -> error("unknown setting $kv")
                            },
                    )
                }
                val night = k.startsWith("night.")
                val key = k.removePrefix("night.")
                val kind = requireNotNull(AlertKind.fromWire(key.substringBefore('.'))) { "unknown setting $kv" }
                val r = if (night) s.night.rule(kind) else s.rule(kind)
                val rule =
                    when (key.substringAfter('.', "")) {
                        "" -> {
                            when (v) {
                                "on" -> r.copy(on = true)
                                "off" -> r.copy(on = false)
                                else -> r.copy(threshold = v.toDouble())
                            }
                        }

                        "repeat" -> {
                            r.copy(repeatMin = v.toInt())
                        }

                        "alarm" -> {
                            r.copy(alarm = v == "on")
                        }

                        else -> {
                            error("unknown setting $kv")
                        }
                    }
                if (night) s.copy(night = s.night.withRule(kind, rule)) else s.withRule(kind, rule)
            }
        }
    }

    /** A scenario's length ("30", "2h", "1 h 30", "1:30") in minutes. */
    fun minutes(text: String): Int {
        val t = text.trim().lowercase()
        Regex("""(\d+):(\d{2})""").matchEntire(t)?.let { return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        val m = requireNotNull(Regex("""(?:(\d+)\s*h)?\s*(?:(\d+)\s*(?:min|m)?)?""").matchEntire(t)) { "not a duration: $text" }
        require(t.isNotEmpty()) { "empty duration" }
        return (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
    }

    /** How long a computer sleeps, in s: [minutes], and seconds after them ("14 min 53 s"). */
    private fun seconds(text: String): Long {
        val s = Regex("""(\d+)\s*s$""").find(text)
        val before = if (s == null) text else text.removeRange(s.range).trim()
        return (if (before.isEmpty()) 0 else minutes(before)) * 60L + (s?.groupValues?.get(1)?.toLong() ?: 0)
    }

    /**
     * Runs [sc] (driver: SPEC §7) on the wearer [device] made from the scenario's settings and start time; one line per
     * minute that differs, empty when it all matches. With a witness ([witnessed]: made as [device] is) the follower also checks its
     * own no data when it mirrors the wearer, as an app does (SPEC §7 leaves it out of the timelines).
     */
    fun run(
        sc: Scenario,
        witnessed: ((AlertSettings, Long) -> FollowerWitness)? = null,
        device: (AlertSettings, Long) -> ScenarioDevice = { s, t -> MachineDevice(s, t, sc.asks) },
    ): List<String> {
        // the trend setting and the source aren't alert settings: they decide how the readings are annotated (SPEC §7)
        fun trendOf(kv: String) = TrendSetting.entries.first { it.id == kv.substringAfter('=') }

        fun pumpOf(kv: String) =
            when (kv.substringAfter('=')) {
                "pump" -> true
                "sensor" -> false
                else -> error("unknown source: $kv")
            }

        fun annotates(kv: String) = kv.startsWith("trend=") || kv.startsWith("source=")
        var trend = sc.settings.lastOrNull { it.startsWith("trend=") }?.let(::trendOf)
        var pump = sc.settings.lastOrNull { it.startsWith("source=") }?.let(::pumpOf) ?: false
        var s = sc.settings.filterNot(::annotates).fold(AlertSettings()) { acc, kv -> set(acc, kv) }
        val got = HashMap<Int, MutableList<String>>()
        val t0 = startOf(sc)
        // the scenario's time (the monotonic clock); the wearer's own clock is `wall()`, moved by `clock back|forward`
        var t = t0
        var offset = 0L

        fun wall() = t + offset

        // where the wearer's phone is (`zone`)
        var zone = ZoneOffset.UTC

        val witness = witnessed?.invoke(s, t0)

        fun note(what: String) {
            got.getOrPut(((t - t0) / 60).toInt()) { mutableListOf() } += what
            if (what.startsWith("follower ")) witness?.says(what.removePrefix("follower "), t)
        }

        // the firings shown without sound (per device): without `shows` neither they nor their clears are compared
        val silent = HashSet<String>()

        fun shown(f: Firing, prefix: String) {
            silent += prefix + f.id
            if (sc.shows) note(prefix + "show " + Headlines.english(f.kind, f.treated, f.escalated))
        }

        fun cleared(kind: AlertKind, id: String, prefix: String) {
            if (sc.shows || prefix + id !in silent) note(prefix + "clear " + kind.wire)
        }

        val wearer = device(s, t0)

        // SPEC §1 "On the wrist", per device: the alerts up on its phone (by group), the ones swiped away until their next
        // ring, the ones whose last ring found the phone locked with no unlock since, whether the phone is locked (it
        // starts so: in a pocket) and what its watches were last told. A restart changes none of it (a resume is no ring).
        class Wrist {
            val up = LinkedHashMap<AlertGroup, AlertKind>()
            val swiped = HashSet<AlertGroup>()
            val onWrist = HashSet<AlertGroup>()
            var locked = true
            var said = emptySet<String>()

            fun rang(f: Firing) {
                swiped -= f.kind.group
                up[f.kind.group] = f.kind
                if (locked) onWrist += f.kind.group else onWrist -= f.kind.group
            }

            fun shown(f: Firing) {
                if (f.kind.group !in swiped) up[f.kind.group] = f.kind
            }

            fun gone(kind: AlertKind) {
                up.remove(kind.group)
                onWrist -= kind.group
            }

            fun swipe(kind: AlertKind) {
                swiped += kind.group
                up.remove(kind.group)
                onWrist -= kind.group
            }

            fun lock(on: Boolean) {
                locked = on
                if (!on) onWrist.clear() // unlocked: the person saw it
            }

            fun now(): Set<String> =
                up
                    .filterKeys { it in onWrist }
                    .values
                    .map { it.wire }
                    .toSet()
        }
        val wristOf = mapOf("" to Wrist(), "follower " to Wrist())

        fun tellWrist() {
            if (!sc.wrist) return
            for ((prefix, w) in wristOf) {
                if (prefix.isNotEmpty() && !sc.mirror) continue
                val now = (if (prefix.isEmpty()) wearer.wrist() else null) ?: w.now()
                if (now == w.said) continue
                w.said = now
                val kinds = AlertKind.entries.filter { it.wire in now }.joinToString("+") { it.wire }
                note(prefix + "wrist " + kinds.ifEmpty { "none" })
            }
        }

        // SPEC §8: the wearer's pump (its alarms, whether its events flow and how late) and the follower's pump alerts,
        // run in every scenario that has an `alarm` or `pump` line (its own Mute all: `follower mute all`)
        val pumpAlarms = mutableListOf<PumpAlarm>()
        var pumpFlow = false
        var pumpSaid = false
        var pumpGone = false
        var pumpLate = 0L
        var nextPumpEvent: Long? = null
        var pumpMuteAll = 0L
        var pumpAlerts = PumpAlerts()

        fun pumpSaw(effects: List<PumpAlertEffect>) =
            effects.forEach { e ->
                when (e) {
                    is PumpAlertEffect.Ring -> note("follower ${Headlines.pump(e.kind)}")
                    is PumpAlertEffect.Show -> if (sc.shows) note("follower show ${Headlines.pump(e.kind)}")
                    is PumpAlertEffect.Clear -> note("follower clear ${e.kind.wire}")
                }
            }

        fun pumpKinds() = if (s.on) s.pump else emptySet()

        fun pumpEvaluate() = pumpSaw(pumpAlerts.evaluate(pumpKinds(), pumpMuteAll, t))

        // the wearer's pump event reaching the follower now: the alarms the pump had at its `t`
        fun pumpSend() {
            val at = t - pumpLate * 60
            val feed =
                if (pumpGone) {
                    PumpAlarmsNow.NoPump
                } else {
                    PumpAlarmsNow(
                        at,
                        PumpFresh.staleAfterS(PUMP_EVERY_S, 0),
                        pumpAlarms.filter { it.t <= at && (it.cleared ?: Long.MAX_VALUE) > at }.map { it.copy(cleared = null) },
                    )
                }
            witness?.pump(feed, t)
            pumpAlerts.feed(feed)
            pumpEvaluate()
            nextPumpEvent = if (pumpFlow && !pumpGone) t + PUMP_EVERY_S else null
        }

        // SPEC §10 (`ended`): the follower's *Sensor ended*, what its source says of the sensor's end and its newest reading
        var sensorEnded = SensorEndedNotice()
        var sensorNow: SensorEndNow? = null
        var newestRead: Long? = null

        fun endedSaw(e: SensorEndedEffect?) {
            when (e) {
                SensorEndedEffect.RING -> note("follower Sensor ended")
                SensorEndedEffect.SHOW -> note("follower resume sensor_ended")
                SensorEndedEffect.CLEAR -> note("follower clear sensor_ended")
                null -> Unit
            }
        }

        // `follower alerts off|on`: its own switch, beside the wearer's
        var followerOn = true

        // `follower offline|online`: nothing of the wearer's comes; `follower asleep|awake`: nor does it wake for anything
        var offline = false
        var asleep = false

        // a mirroring follower's own no_data isn't run (SPEC §7)
        // a follower that checks something itself needs what the wearer's phone shares; a mirroring one's own no_data isn't run (SPEC §7)
        val told = sc.own || witness != null

        fun followerSettings() =
            (if (told) s else s.withRule(AlertKind.NO_DATA, s.rule(AlertKind.NO_DATA).copy(on = false))).copy(on = s.on && followerOn)

        // the wearer's log as this device has it, which a new process reads first
        var followerLog = Doses()

        fun followerMachine() =
            AlertMachine(
                if (sc.own) AlertRole.FOLLOWER_OWN else AlertRole.FOLLOWER_MIRROR,
                followerSettings(),
                followerLog,
                zone = { ZoneOffset.UTC },
            )
        var follower = followerMachine().also { it.start(null, null, null, t0, t0) }
        val doses = mutableListOf<Pair<TreatmentKind, Long>>()
        val deleted = mutableSetOf<Int>()

        // when each dose was taken, on the scenario's time: the checklist counts it as old as it is (SPEC §9)
        val taken = mutableListOf<Long>()
        var sensor: SensorWindow? = null

        // when each device asked to be woken, on the scenario's time
        var timer: Long? = null
        var followerTimer: Long? = null

        // the follower is another device: its clock is the scenario's, moved by `follower clock back|forward`
        var followerOffset = 0L

        fun followerSaw(effects: List<AlertEffect>) =
            effects.forEach { e ->
                when (e) {
                    is AlertEffect.Fire -> {
                        if (e.silent) {
                            wristOf.getValue("follower ").shown(e.firing)
                            if (sc.shows || "follower ${e.firing.id}" !in silent) note("follower resume ${e.firing.kind.wire}")
                        } else {
                            wristOf.getValue("follower ").rang(e.firing)
                            note("follower ${Headlines.english(e.firing.kind, e.firing.treated, e.firing.escalated)}")
                        }
                    }

                    is AlertEffect.Show -> {
                        wristOf.getValue("follower ").shown(e.firing)
                        shown(e.firing, "follower ")
                    }

                    is AlertEffect.Answered -> {
                        wristOf.getValue("follower ").shown(e.firing)
                        note("follower answered ${e.firing.kind.wire}")
                    }

                    is AlertEffect.Escalated -> {
                        error("a follower never escalates")
                    }

                    is AlertEffect.Clear -> {
                        wristOf.getValue("follower ").gone(e.kind)
                        cleared(e.kind, e.id, "follower ")
                    }

                    is AlertEffect.Back -> {
                        note("follower back ${e.side.wire}")
                    }

                    is AlertEffect.Mirror -> {
                        error("a follower never publishes")
                    }

                    is AlertEffect.Schedule -> {
                        followerTimer = e.at?.let { it - followerOffset }
                    }
                }
            }

        fun follow(input: AlertInput) {
            if (!sc.mirror || asleep || (offline && ScenarioWays.isHers(input))) return
            witness?.gets(input, t)
            if (input is AlertInput.Treatments) followerLog = input.doses
            followerSaw(follower.handle(input, t + followerOffset, t))
        }
        // an app's no data counts from the follow's start, before any reading
        if (witness != null) follow(AlertInput.Source(t0))

        // SPEC §1 "A disproved end": the follower's own rules hear of it from its *Sensor ended*, as the apps' do
        var disproved = false

        fun endedEvaluate() {
            if (!sc.ended) return
            endedSaw(
                sensorEnded.evaluate(
                    sensorNow,
                    newestRead,
                    s.on && s.sensorEnded,
                    pumpMuteAll,
                    t,
                    quietUntil = s.noDataOffUntil(t, ZoneOffset.UTC),
                ),
            )
            val now = sensorEnded.disproves(sensorNow, newestRead)
            if (told && now != disproved) follow(AlertInput.Sensor(sensor?.copy(disproved = now)))
            disproved = now
        }

        fun wearer(input: AlertInput) = wearer.handle(input, wall(), t)

        // `sound`: how the wearer's own phone rings it (SPEC §2 "Alert sources")
        fun ringWord(e: AlertEffect.Fire): String =
            when {
                !sc.sound -> ""
                e.quiet -> " (silent)"
                wearer.alarm(e.firing.id) ?: (s.at(wall(), zone).ring(e.firing.kind) == AlertRing.ALARM) -> " (alarm)"
                else -> ""
            }

        fun wearerDid(effects: List<AlertEffect>) =
            effects.forEach { e ->
                when (e) {
                    is AlertEffect.Fire -> {
                        if (e.silent || e.quiet) wristOf.getValue("").shown(e.firing) else wristOf.getValue("").rang(e.firing)
                        when {
                            !e.silent -> note(Headlines.english(e.firing.kind, e.firing.treated) + ringWord(e))
                            sc.shows || e.firing.id !in silent -> note("resume ${e.firing.kind.wire}")
                        }
                    }

                    is AlertEffect.Show -> {
                        wristOf.getValue("").shown(e.firing)
                        shown(e.firing, "")
                    }

                    is AlertEffect.Clear -> {
                        wristOf.getValue("").gone(e.kind)
                        cleared(e.kind, e.id, "")
                    }

                    is AlertEffect.Back -> {
                        note("back ${e.side.wire}")
                    }

                    is AlertEffect.Mirror -> {
                        follow(AlertInput.Remote(e.event))
                    }

                    is AlertEffect.Answered -> {
                        error("a wearer never shows an answered escalation")
                    }

                    // the wearer's history line only: what the followers show is compared on their side
                    is AlertEffect.Escalated -> {
                        Unit
                    }

                    is AlertEffect.Schedule -> {
                        timer = e.at?.let { it - offset }
                    }
                }
            }

        /** What the wearer's phone shares as it is (the sensor, the treatments): a follower's own rules get it too. */
        fun shared(input: AlertInput) {
            wearerDid(wearer(input))
            if (told) follow(input)
        }

        // SPEC §1 "Imported readings": what Import history brought back that the wearer's phone hasn't sent yet, and the time of
        // the source's own newest reading (`:share` PublishReadings), on the scenario's time
        val imports = mutableListOf<AlertReading>()
        var ownNewest = 0L

        fun sendImports() {
            val due = imports.filter { it.t <= ownNewest || t - it.t >= IMPORTED_HOLD_S }
            imports -= due
            due.sortedBy { it.t }.forEach { follow(AlertInput.Reading(it)) }
        }

        fun doses() =
            Doses(
                carbs = doses.filterIndexed { i, d -> i !in deleted && d.first == TreatmentKind.CARBS }.map { it.second },
                rapid = doses.filterIndexed { i, d -> i !in deleted && d.first == TreatmentKind.RAPID }.map { it.second },
            )

        // SPEC §9: the unexplained-high checklist on the wearer's phone, her pump's set (`set day N`, `set changed`) and
        // her Mute all
        var highCheck = HighCheck()
        var pumpSet: PumpSetNow? = null
        var muteAll = 0L

        fun highSaw(effects: List<HighCheckEffect>) =
            effects.forEach { e ->
                when (e) {
                    is HighCheckEffect.Ask -> note("Set check" + if (sc.sound && e.quiet) " (silent)" else "")
                    HighCheckEffect.Resume -> note("resume set_check")
                    HighCheckEffect.Clear -> note("clear set_check")
                }
            }

        fun boluses() = doses.indices.filter { it !in deleted && doses[it].first == TreatmentKind.RAPID }.map { taken[it] + offset }

        fun highEvaluate() = highSaw(highCheck.evaluate(s, pumpSet, boluses(), muteAll, wall(), zone))

        var glucose = 0
        var rate: Double? = null
        var moving = 0.0
        var movingFrom = 0L
        var age = 0

        // every reading delivered (scenario time), annotated like the app's one place does (contracts/trend)
        val delivered = mutableListOf<Reading>()
        var sensorOn = true
        var every = 1
        var nextReading: Long? = null
        val byTime = sc.lines.associateBy { t0 + it.at }

        // `asks`: until when the computer sleeps, since when, whether its source answers, and what that knows and it doesn't yet
        var wakesAt: Long? = null
        var sleptAt = 0L
        var answers = true
        var unheard: AlertReading? = null
        var unheardSensor = false
        var knownEnd: SensorWindow? = null

        /** The source answers: what it has of the sensor, then its newest reading. */
        fun hear() {
            if (!sc.asks || wakesAt != null || !answers) return
            if (unheardSensor) wearerDid(wearer(AlertInput.Sensor(sensor)))
            unheardSensor = false
            unheard?.let { wearerDid(wearer(AlertInput.Reading(it))) }
            unheard = null
        }

        /** The sensor's life changed: a phone hears it at once, a computer with the next answer; its end was known before. */
        fun sensorIs(
            window: SensorWindow,
            known: Boolean = false,
        ) {
            sensor = window
            if (!sc.asks) return shared(AlertInput.Sensor(window))
            unheardSensor = true
            if (known && wakesAt != null) knownEnd = window
            if (known && wakesAt == null) wearerDid(wearer(AlertInput.Sensor(window)))
            hear()
        }
        val stop = t0 + (sc.end + 1) * 60L

        fun allEnd(w: List<String>, from: Int, now: Long = wall()): Long =
            if (w.getOrNull(from) == "never") Rules.NEVER else now + minutes(w.drop(from).joinToString(" ")) * 60L

        fun kind(word: String) = requireNotNull(AlertKind.fromWire(word)) { "unknown kind $word" }

        fun length(w: List<String>, from: Int) =
            w
                .drop(from)
                .joinToString(" ")
                .takeIf { it.isNotBlank() }
                ?.let(::minutes) ?: s.actions.muteMin

        while (t < stop) {
            if (wakesAt == t) {
                wakesAt = null
                wearerDid(wearer(AlertInput.Slept(t - sleptAt)))
                // the end of the sensor it knew has come meanwhile, whoever answers
                knownEnd?.let { wearerDid(wearer(AlertInput.Sensor(it))) }
                knownEnd = null
                hear()
            }
            byTime[t]?.events?.forEach { ev ->
                val w = ev.split(Regex("\\s+"))
                when (w[0]) {
                    "glucose" -> {
                        glucose = w[1].toInt()
                        rate = w.indexOf("rate").takeIf { it > 0 }?.let { w[it + 1].toDouble() }
                        moving = w.indexOf("moving").takeIf { it > 0 }?.let { w[it + 1].toDouble() } ?: 0.0
                        movingFrom = t
                        age = w.indexOf("age").takeIf { it > 0 }?.let { w[it + 1].toInt() } ?: 0
                        if (nextReading == null) nextReading = t
                    }

                    "readings" -> {
                        every = w[2].toInt()
                    }

                    "sensor" -> {
                        when (w[1]) {
                            "ended" -> {
                                sensorOn = false
                                sensorNow = SensorEndNow(t, start = t - 15 * 86_400L)
                                witness?.sensor(sensorNow, t)
                                val start = wall() - 15 * 86_400L
                                sensorIs(SensorWindow(start, wall(), start + 3600, saidAt = if (sc.asks) 0 else null), known = true)
                            }

                            "started" -> {
                                sensorOn = false
                                sensorNow = SensorEndNow(t + 15 * 86_400L, start = t)
                                witness?.sensor(sensorNow, t)
                                sensorIs(SensorWindow.started(wall(), 15 * 1440).copy(saidAt = if (sc.asks) 0 else null))
                            }

                            // SPEC §10: the wearer's phone (or the source) says now that the sensor has ended
                            "said" -> {
                                sensorNow = sensorNow?.copy(endedAt = t)
                                witness?.sensor(sensorNow, t)
                                if (sc.asks) sensor?.let { sensorIs(it.copy(saidAt = wall())) }
                            }

                            "warming" -> {
                                sensorOn = false
                                sensorNow = null
                                witness?.sensor(null, t)
                                sensor = SensorWindow.said(wall())
                                shared(AlertInput.Sensor(sensor))
                            }

                            "on", "off" -> {
                                sensorOn = w[1] == "on"
                                if (sensorOn) nextReading = t
                            }

                            else -> {
                                error("unknown event: $ev")
                            }
                        }
                    }

                    "sleep" -> {
                        require(sc.asks) { "only a computer sleeps: $ev" }
                        sleptAt = t
                        wakesAt = t + seconds(w.drop(1).joinToString(" "))
                    }

                    "answers" -> {
                        require(sc.asks && w.getOrNull(1) in setOf("on", "off")) { "unknown event: $ev" }
                        answers = w[1] == "on"
                        hear()
                    }

                    "source" -> {
                        require(w.getOrNull(1) == "started") { "unknown event: $ev" }
                        wearerDid(wearer(AlertInput.Source(wall())))
                    }

                    "import" -> {
                        require(w.size == 4 && w[2] == "age") { "unknown event: $ev" }
                        wearer.imported(w[1].toInt(), wall() - w[3].toInt() * 60L, wall(), t)
                        imports += AlertReading(t - w[3].toInt() * 60L, w[1].toInt(), null, null)
                    }

                    "clock" -> {
                        require(w.getOrNull(1) in setOf("back", "forward")) { "unknown event: $ev" }
                        val by = minutes(w.drop(2).joinToString(" ")) * 60L
                        offset += if (w[1] == "back") -by else by
                        if (w[1] == "back") highCheck.shiftBack(by)
                        wearerDid(wearer(AlertInput.Tick)) // the system's clock-change notice (TIME_SET)
                    }

                    "zone" -> {
                        zone = ZoneOffset.of(w[1])
                        wearer.zone(zone)
                        wearerDid(wearer(AlertInput.Tick)) // the system's notice (TIMEZONE_CHANGED)
                    }

                    "carbs", "insulin" -> {
                        doses += (if (w[0] == "carbs") TreatmentKind.CARBS else TreatmentKind.RAPID) to wall()
                        taken += t
                        shared(AlertInput.Treatments(doses()))
                    }

                    "pump" -> {
                        if (w[1] in setOf("on", "stops", "late", "none")) {
                            pumpSaid = true
                            when (w[1]) {
                                "on" -> {
                                    pumpFlow = true
                                    pumpLate = 0
                                }

                                "late" -> {
                                    pumpFlow = true
                                    pumpLate = w[2].toLong()
                                }

                                "stops" -> {
                                    pumpFlow = false
                                    nextPumpEvent = null
                                }

                                "none" -> {
                                    pumpFlow = false
                                    pumpGone = true
                                }
                            }
                            if (pumpFlow || pumpGone) pumpSend()
                            return@forEach
                        }
                        // `pump <u> <source> [<field>=<value>…]`: an insulin record from a pump or a loop through the
                        // automatic-dose guard: a bolus she gave is logged as rapid insulin, an automatic dose never
                        // reaches the treatment log (SPEC §2 "Automatic doses")
                        val fields = w.drop(3).associate { it.substringBefore('=') to it.substringAfter('=', "").replace('_', ' ') }
                        if (!AutomaticDose.of(w[2], fields)) {
                            doses += TreatmentKind.RAPID to wall()
                            taken += t
                            shared(AlertInput.Treatments(doses()))
                        }
                    }

                    // the wearer's pump raises or clears an alarm (SPEC §8): sent at once while its events flow
                    "alarm" -> {
                        val kind = requireNotNull(AlarmKind.of(w[1])) { "unknown pump alarm: $ev" }
                        if (w.getOrNull(2) == "cleared") {
                            val i = pumpAlarms.indexOfLast { it.kind == kind && it.cleared == null }
                            require(i >= 0) { "no open alarm to clear: $ev" }
                            pumpAlarms[i] = pumpAlarms[i].copy(cleared = t)
                        } else {
                            val ago = if (w.getOrNull(2) == "started") w[3].toLong() else 0L
                            pumpAlarms += PumpAlarm(kind, kind.id, t - ago * 60)
                        }
                        if (!pumpSaid) {
                            pumpSaid = true
                            pumpFlow = true
                        }
                        if (pumpFlow) pumpSend()
                    }

                    "delete" -> {
                        val k = if (w[1] == "carbs") TreatmentKind.CARBS else TreatmentKind.RAPID
                        deleted += doses.indices.last { it !in deleted && doses[it].first == k }
                        shared(AlertInput.Treatments(doses()))
                    }

                    "mute" -> {
                        if (w[1] == "all") muteAll = allEnd(w, 2)
                        wearerDid(
                            wearer(
                                if (w[1] ==
                                    "all"
                                ) {
                                    AlertInput.MuteAll(allEnd(w, 2))
                                } else {
                                    AlertInput.Mute(kind(w[1]), length(w, 2))
                                },
                            ),
                        )
                    }

                    "relax" -> {
                        wearerDid(wearer(AlertInput.RemindLess(kind(w[1]))))
                    }

                    "unmute" -> {
                        if (w[1] == "all") muteAll = 0
                        wearerDid(wearer(if (w[1] == "all") AlertInput.UnmuteAll else AlertInput.Unmute(kind(w[1]))))
                    }

                    "unrelax" -> {
                        wearerDid(wearer(AlertInput.RemindAsUsual(kind(w[1]))))
                    }

                    // the wearer's phone locks or unlocks; the person swipes its alert away (SPEC §1 "On the wrist")
                    "lock", "unlock" -> {
                        wristOf.getValue("").lock(w[0] == "lock")
                        wearer.lock(w[0] == "lock")
                    }

                    "swipe" -> {
                        if (w[1] == "check") {
                            highCheck.seen()
                            return@forEach
                        }
                        wristOf.getValue("").swipe(kind(w[1]))
                        wearer.swiped(kind(w[1]))
                    }

                    // the wearer taps, swipes or opens the alert: an answer on the wearer's phone (#39)
                    "ack" -> {
                        wearerDid(wearer(AlertInput.Acknowledge(kind(w[1]))))
                    }

                    "follower" -> {
                        // the follower's pump alerts (SPEC §8), also without `mirror`
                        when {
                            w[1] == "restart" -> {
                                val saved = PumpAlerts.decode(PumpAlerts.encode(pumpAlerts.snapshot()))
                                pumpAlerts = PumpAlerts(saved)
                                pumpAlerts.resume().forEach { note("follower resume ${it.kind.wire}") }
                                sensorEnded = SensorEndedNotice(sensorEnded.state)
                                sensorNow = sensorNow?.copy(sourceStart = t)
                                witness?.restarts(t)
                                if (sc.ended) endedSaw(sensorEnded.resume())
                                // the wearer's alerts here too, from what was saved (SPEC §4)
                                if (sc.mirror && !sc.own) {
                                    val memory = AlertStateCodec.decode(AlertStateCodec.encode(follower.snapshot()))
                                    val last = follower.engine.last
                                    follower = followerMachine()
                                    followerSaw(
                                        follower.start(
                                            memory,
                                            last,
                                            if (told) sensor?.copy(disproved = disproved) else null,
                                            t + followerOffset,
                                            t,
                                        ),
                                    )
                                }
                                return@forEach
                            }

                            w[1] == "swipe" && w[2] == "sensor_ended" -> {
                                witness?.swipes(w[2], t)
                                sensorEnded.seen()
                                return@forEach
                            }

                            w[1] == "swipe" && PumpAlertKind.fromWire(w[2]) != null -> {
                                witness?.swipes(w[2], t)
                                pumpAlerts.seen(PumpAlertKind.fromWire(w[2])!!)
                                return@forEach
                            }

                            w[1] == "mute" && w[2] == "all" -> {
                                pumpMuteAll = allEnd(w, 3, t)
                                pumpEvaluate()
                            }

                            w[1] == "unmute" && w[2] == "all" -> {
                                pumpMuteAll = 0
                                pumpEvaluate()
                            }
                        }
                        if (!sc.mirror && w[1] in setOf("mute", "unmute") && w[2] == "all") return@forEach
                        require(sc.mirror) { "follower event without mirror: $ev" }
                        when (w[1]) {
                            "offline", "online" -> {
                                offline = w[1] == "offline"
                                if (!offline) follow(AlertInput.Treatments(doses())) // the log comes whole
                                return@forEach
                            }

                            "asleep", "awake" -> {
                                asleep = w[1] == "asleep"
                                witness?.asleep(asleep, t)
                                follow(AlertInput.Tick)
                                follow(AlertInput.Treatments(doses()))
                                return@forEach
                            }

                            "alerts" -> {
                                require(w.getOrNull(2) in setOf("on", "off")) { "unknown event: $ev" }
                                followerOn = w[2] == "on"
                                follow(AlertInput.Settings(followerSettings()))
                                return@forEach
                            }

                            "lock", "unlock" -> {
                                wristOf.getValue("follower ").lock(w[1] == "lock")
                                witness?.lock(w[1] == "lock", t)
                                return@forEach
                            }

                            "swipe" -> {
                                wristOf.getValue("follower ").swipe(kind(w[2]))
                                witness?.swipes(w[2], t)
                                return@forEach
                            }

                            "clock" -> {
                                require(w.getOrNull(2) in setOf("back", "forward")) { "unknown event: $ev" }
                                val by = minutes(w.drop(3).joinToString(" ")) * 60L
                                followerOffset += if (w[2] == "back") -by else by
                                witness?.clock(followerOffset, t)
                                follow(AlertInput.Tick)
                                return@forEach
                            }
                        }
                        follow(
                            when (w[1]) {
                                "mute" -> {
                                    if (w[2] ==
                                        "all"
                                    ) {
                                        AlertInput.MuteAll(allEnd(w, 3, t + followerOffset))
                                    } else {
                                        AlertInput.Mute(kind(w[2]), length(w, 3))
                                    }
                                }

                                "relax" -> {
                                    AlertInput.RemindLess(kind(w[2]))
                                }

                                "unmute" -> {
                                    if (w[2] == "all") AlertInput.UnmuteAll else AlertInput.Unmute(kind(w[2]))
                                }

                                "unrelax" -> {
                                    AlertInput.RemindAsUsual(kind(w[2]))
                                }

                                else -> {
                                    error("unknown event: $ev")
                                }
                            },
                        )
                    }

                    "set" -> {
                        // SPEC §9: her pump's set went in N days ago at this time (`set day N`), now (`set changed`), or
                        // a pump user whose set isn't known (`set unknown`)
                        when (w.getOrNull(1)) {
                            "day" -> {
                                pumpSet = PumpSetNow(wall() - w[2].toLong() * 86_400L)
                                return@forEach
                            }

                            "changed" -> {
                                pumpSet = PumpSetNow(wall())
                                return@forEach
                            }

                            "unknown" -> {
                                pumpSet = PumpSetNow(null)
                                return@forEach
                            }
                        }
                        w.drop(1).filter { it.startsWith("trend=") }.forEach { trend = trendOf(it) }
                        w.drop(1).filter { it.startsWith("source=") }.forEach { pump = pumpOf(it) }
                        s = w.drop(1).filterNot(::annotates).fold(s) { acc, kv -> set(acc, kv) }
                        follow(AlertInput.Settings(followerSettings()))
                        wearerDid(wearer(AlertInput.Settings(s)))
                        pumpEvaluate()
                    }

                    // the process restarts: the device resumes from its saved state and last reading
                    "restart" -> {
                        wearerDid(wearer.restart(s, doses(), sensor, wall(), t))
                        highCheck = HighCheck(HighCheck.decode(HighCheck.encode(highCheck.snapshot())))
                        highSaw(highCheck.resume())
                    }

                    else -> {
                        error("unknown event: $ev")
                    }
                }
            }
            if (nextPumpEvent.let { it != null && it <= t }) {
                pumpSend()
            } else if (pumpAlerts.nextCheckAt(pumpMuteAll, t - 1).let { it != null && it <= t }) {
                pumpEvaluate()
            }
            val due = nextReading
            if (sensorOn && due != null && due <= t) {
                // stamped by the wearer's clock; the follower gets it with the wearer's own time
                val mgdl = floor(glucose + moving * (t - movingFrom) / 60.0 + 0.5).toInt()
                delivered += Reading(Instant.ofEpochSecond(t - age * 60L), mgdl, rate, SourceId.Libre3)
                // a choice of the person's own is *Same as…* off with it; `trend=pump` and nothing chosen: the pump's arrow
                val same =
                    when (trend) {
                        null -> TrendSame.Auto
                        TrendSetting.Pump -> TrendSame.On
                        else -> TrendSame.Off
                    }
                val use = same.use(trend?.takeIf { it != TrendSetting.Pump } ?: TrendSetting.DEFAULT, pump)
                val tr = TrendRate.annotate(delivered, use).last { it.t.epochSecond == t - age * 60L }.trend
                val r = AlertReading(wall() - age * 60L, mgdl, tr?.rate, tr?.held)
                if (sc.asks) unheard = r else wearerDid(wearer(AlertInput.Reading(r)))
                hear()
                highCheck.reading(r)
                follow(AlertInput.Reading(r.copy(t = t - age * 60L)))
                ownNewest = maxOf(ownNewest, t - age * 60L)
                newestRead = ownNewest
                nextReading = t + every * 60L
            } else if (wakesAt == null && timer.let { it != null && it <= t }) {
                wearerDid(wearer(AlertInput.Tick))
                follow(AlertInput.Tick)
            }
            // a reading the computer didn't hear is no input of its rules: what was due then still is
            if (sc.asks && wakesAt == null && timer.let { it != null && it <= t }) wearerDid(wearer(AlertInput.Tick))
            // nor is one that a follower without a connection didn't
            if (sc.mirror && followerTimer.let { it != null && it <= t }) follow(AlertInput.Tick)
            sendImports()
            if (muteAll in 1..wall()) muteAll = 0
            highEvaluate()
            endedEvaluate()
            tellWrist()
            t =
                listOfNotNull(
                    byTime.keys.filter { it > t }.minOrNull(),
                    nextReading?.takeIf { sensorOn },
                    timer.takeIf { wakesAt == null },
                    wakesAt,
                    followerTimer?.takeIf { sc.mirror },
                    imports.minOfOrNull { it.t + IMPORTED_HOLD_S },
                    nextPumpEvent,
                    pumpAlerts.nextCheckAt(pumpMuteAll, t),
                    sensorEnded.nextCheckAt(sensorNow, newestRead, pumpMuteAll, t, s.noDataOffUntil(t, ZoneOffset.UTC)).takeIf { sc.ended },
                ).filter { it > t }.minOrNull()
                    ?: break
        }

        witness?.ends(stop - 1)

        // the wearer's and the follower's actions are compared apart (their order within a minute is free)
        fun split(l: List<String>) = l.partition { !it.startsWith("follower ") }.let { (w, f) -> w + f }
        val expected = sc.lines.associate { it.minute to it.expect }
        return (0..sc.end).mapNotNull { m ->
            val want = split(expected[m].orEmpty())
            val have = split(got[m].orEmpty())
            if (want ==
                have
            ) {
                null
            } else {
                "minute $m: expected ${want.ifEmpty { listOf("nothing") }}, got ${have.ifEmpty { listOf("nothing") }}"
            }
        }
    }
}

/** SPEC §1's English headlines (the apps word them from their own strings; the scenarios use these). */
object Headlines {
    private fun label(k: AlertKind) =
        when (k) {
            AlertKind.VERY_LOW -> "Very low"
            AlertKind.LOW -> "Low"
            AlertKind.HIGH -> "High"
            AlertKind.VERY_HIGH -> "Very high"
            AlertKind.EXTREMELY_HIGH -> "Extremely high"
            AlertKind.FALLING_FAST -> "Falling fast"
            AlertKind.RISING_FAST -> "Rising fast"
            AlertKind.NO_DATA -> "No data"
        }

    /** SPEC §8's English headlines of the follower's pump alarms. */
    fun pump(k: PumpAlertKind): String =
        when (k) {
            PumpAlertKind.STOPPED -> "Insulin stopped"
            PumpAlertKind.BLOCKED -> "Insulin flow blocked"
            PumpAlertKind.EMPTY -> "No insulin left"
            PumpAlertKind.INSULIN_LOW -> "Insulin low"
            PumpAlertKind.BATTERY_LOW -> "Pump battery low"
            PumpAlertKind.AUTOMATION -> "Automation off"
            PumpAlertKind.BG -> "Fingerstick needed"
        }

    fun english(k: AlertKind, treated: Int, escalated: Boolean = false): String {
        val base =
            when {
                k.isLevel -> "${label(k)} glucose"
                k == AlertKind.NO_DATA -> "No glucose data"
                else -> label(k)
            }
        val more =
            when {
                treated <= 0 || !k.isLevel -> null
                k.side == Side.LOW -> if (treated == 1) "eat more" else "eat more again"
                else -> if (treated == 1) "still high after insulin" else "still high after more insulin"
            }
        // #39: a follower's very low that nobody answered on the wearer's phone
        if (escalated) return "$base · no response"
        return if (more == null) base else "$base · $more"
    }
}
