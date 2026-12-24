// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalSerializationApi::class)

package app.mauri.sukrara.desktop

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// The messages between the windows' process and this one (docs/67, contracts/windows/logic.json): one JSON object a line, `m` = which.
// Times in whole seconds since 1970, glucose in mg/dL. Every field is always there (null = none), but those marked NEVER.

const val VERSION = 1

val Wire =
    Json {
        classDiscriminator = "m"
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

// region from the windows

@Serializable
sealed interface ToLogic

/** One that is answered with `ok` or `failed`, once. */
@Serializable
sealed interface Question : ToLogic {
    val q: Int
}

@Serializable @SerialName("start")
class Start(val v: Int, val data: String, val language: String, val zone: String, val settings: JsonObject, val online: Boolean) : ToLogic

@Serializable @SerialName("quit")
data class Quit(override val q: Int) : Question

@Serializable @SerialName("ends")
data class Ends(override val q: Int) : Question

/** How the ring [q] came out. */
@Serializable @SerialName("rang")
data class RangSo(val q: Int, val id: String, val heard: Heard, @EncodeDefault(NEVER) val why: String? = null) : ToLogic

@Serializable
enum class Heard {
    @SerialName("sukrara") SUKRARA,

    @SerialName("windows") WINDOWS,

    @SerialName("nobody") NOBODY,
}

@Serializable @SerialName("mute")
data class Mute(override val q: Int, val side: String, val minutes: Int) : Question

@Serializable @SerialName("unmute")
data class Unmute(override val q: Int, val side: String) : Question

@Serializable @SerialName("remindLess")
data class RemindLess(override val q: Int, val side: String) : Question

@Serializable @SerialName("remindAsUsual")
data class RemindAsUsual(override val q: Int, val side: String) : Question

/** [until] null = until it is turned off. */
@Serializable @SerialName("muteAll")
data class MuteAll(override val q: Int, val until: Long?) : Question

@Serializable @SerialName("unmuteAll")
data class UnmuteAll(override val q: Int) : Question

@Serializable @SerialName("seen")
data class Seen(override val q: Int, val slot: String, val id: String) : Question

/** The person opened the panel or the window: what is up is in front of them. */
@Serializable @SerialName("opened")
data class Opened(override val q: Int) : Question

@Serializable @SerialName("choose")
data class Choose(override val q: Int, val person: String, val kind: String, val same: Boolean) : Question

/** No data class: its text would hold the password. */
@Serializable @SerialName("signIn")
class SignIn(override val q: Int, val kind: String, val account: String, val password: String, @EncodeDefault(NEVER) val region: String? = null) : Question

@Serializable @SerialName("signOut")
data class SignOut(override val q: Int, val kind: String) : Question

@Serializable @SerialName("retry")
data class Retry(override val q: Int, val kind: String) : Question

@Serializable @SerialName("patient")
data class Patient(override val q: Int, val kind: String, val id: String) : Question

@Serializable @SerialName("set")
class SetSettings(override val q: Int, val settings: JsonObject) : Question

@Serializable @SerialName("sleeps")
data class Sleeps(override val q: Int) : Question

/** [slept] (s) only with `--test`: else this process measures it by itself. */
@Serializable @SerialName("awake")
data class Awake(override val q: Int, val online: Boolean, @EncodeDefault(NEVER) val slept: Long? = null) : Question

@Serializable @SerialName("clock")
data class ClockChanged(override val q: Int) : Question

@Serializable @SerialName("zone")
data class Zone(override val q: Int, val id: String) : Question

@Serializable @SerialName("network")
data class Network(override val q: Int, val online: Boolean, val again: Boolean) : Question

/**
 * `--test`: it is [t] now; [elapsed] (s): the clock that never jumps, when this one was set. The rules look, as at their timer; not with
 * [look] false, when something else happens at this very moment and comes next, nor between `sleeps` and `awake`.
 */
@Serializable @SerialName("time")
data class Time(override val q: Int, val t: Long, @EncodeDefault(NEVER) val elapsed: Long? = null, @EncodeDefault(NEVER) val look: Boolean? = null) : Question

/** `--test`: the process ended and started again over what it had saved. */
@Serializable @SerialName("again")
data class Again(override val q: Int) : Question

/** `--test`: what the world gives the rules, one at a time. */
@Serializable @SerialName("given")
data class Given(
    override val q: Int,
    /** First: what this device is, `computer`, `mirror` or `phone` (the wearer's own: only in the timelines). */
    @EncodeDefault(NEVER) val device: String? = null,
    @EncodeDefault(NEVER) val reading: GivenReading? = null,
    @EncodeDefault(NEVER) val doses: GivenDoses? = null,
    @EncodeDefault(NEVER) val sensor: GivenSensor? = null,
    @EncodeDefault(NEVER) val source: Long? = null,
    /** The wearer's `alert` event. */
    @EncodeDefault(NEVER) val event: JsonObject? = null,
) : Question

@Serializable
data class GivenReading(val t: Long, val mgdl: Int, val rate: Double?, val held: Double?)

@Serializable
data class GivenDoses(val carbs: List<Long>, val rapid: List<Long>)

/** [said]: null = its end holds; else when the source last said so (0 = not yet). */
@Serializable
data class GivenSensor(val start: Long, val end: Long, val warmupEnd: Long, val said: Long?)

// endregion
// region to the windows

@Serializable
sealed interface ToWindow

@Serializable @SerialName("hello")
data class Hello(val v: Int, val build: String) : ToWindow

/** Before `ready`: the step of the start it comes from. After: when the rules last ran, from the loop that runs them. */
@Serializable @SerialName("beat")
data class Beat(@EncodeDefault(NEVER) val starting: String? = null, @EncodeDefault(NEVER) val ran: Long? = null) : ToWindow

@Serializable @SerialName("ready")
data object Ready : ToWindow

@Serializable @SerialName("ok")
data class Ok(val q: Int, @EncodeDefault(NEVER) val result: JsonObject? = null) : ToWindow

@Serializable @SerialName("failed")
data class Failed(val q: Int, val why: String) : ToWindow

@Serializable @SerialName("damaged")
data class Damaged(val what: String) : ToWindow

@Serializable @SerialName("glucose")
data class Glucose(
    val reading: Value?,
    /** `yours` | `theirs`, null = nothing chosen; [name] as the source gives it. */
    val whose: String?,
    val name: String?,
    /** The age (s) at which the reading is old. */
    val stale: Long?,
    /** Since when No data counts for this source. */
    val start: Long?,
    /** When the source last answered in this run. */
    val answered: Long?,
    /** A source is read and has given no reading yet. */
    val awaits: Boolean,
    val ownLog: Boolean,
    val someoneElse: Boolean,
    val pumpArrows: Boolean,
) : ToWindow

/** [flag]: `lo` | `hi`, null = a number. [from]: the reading's source. */
@Serializable
data class Value(val t: Long, val mgdl: Int, val flag: String?, val rate: Double?, val band: Int?, val from: String?)

/** What a reason for no glucose is made of (ids of contracts/sources health.json and status.json). */
@Serializable @SerialName("why")
data class Why(
    val state: String,
    val problem: String?,
    val since: Long?,
    val until: Long?,
    /** By how many min the clock is behind the readings. */
    val clockBehind: Long?,
    /** Which app is the one to update: `this` | `wearer`. */
    val update: String?,
    val wearer: Wearer?,
) : ToWindow

@Serializable
data class Wearer(
    val st: String?,
    val src: String?,
    val sensor: String?,
    val until: Long?,
    val every: Long?,
    val at: Long?,
    val heardAt: Long?,
    val connected: Boolean,
)

/** Rows of (t, mg/dL, rate, band), added to those of the same [history]; one of the same time takes its place. */
@Serializable @SerialName("readings")
data class Readings(val history: Int, val list: List<JsonArray>) : ToWindow

@Serializable @SerialName("alerts")
data class Alerts(
    /** By slot. */
    val active: Map<String, Active>,
    val quiets: List<Quiet>,
    /** 0 = off, null = until it is turned off. */
    val muteAllUntil: Long?,
    /** By treatment (`rapid`, `carbs`): the person asked to be alerted all the same, for the doses until then. */
    val lifted: Map<String, Long>,
    val nightUntil: Long?,
    val mirroring: Boolean,
    /** The rules in use (SPEC §3) when they aren't the settings' own. */
    val rules: JsonElement?,
) : ToWindow

@Serializable
data class Active(val kind: String, val firedAt: Long, val n: Int)

@Serializable
data class Quiet(
    /** Exactly what is quiet: a very low beside a low quieted by carbs isn't in it. */
    val kind: String,
    val on: Boolean,
    /** Null = only *Remind less*. */
    val reason: QuietSo?,
    val relax: Int,
    val canRelax: Boolean,
)

/** `treatment` ([what], logged [at], [until]), `muted` ([until]), `falling_back` | `rising_back` ([minutes], null = not known). */
@Serializable
data class QuietSo(
    val why: String,
    @EncodeDefault(NEVER) val what: String? = null,
    @EncodeDefault(NEVER) val at: Long? = null,
    @EncodeDefault(NEVER) val until: Long? = null,
    @EncodeDefault(NEVER) val minutes: Int? = null,
)

@Serializable @SerialName("link")
data class Link(
    val state: String,
    val code: String?,
    val pairing: String?,
    val problem: String?,
    val name: String?,
    val me: String?,
    val canWrite: Boolean,
    val path: String?,
    val held: Int,
    val heldSince: Long?,
    val keysUnreadable: Boolean,
) : ToWindow

/** When No data rings if nothing new comes, for the notice Windows keeps when both processes are gone. */
@Serializable @SerialName("plan")
data class Plan(val noData: Long?) : ToWindow

@Serializable @SerialName("ring")
data class Ring(
    /** With a sound only: answered with `rang`. */
    @EncodeDefault(NEVER) val q: Int? = null,
    val id: String,
    val slot: String,
    val kind: String,
    val side: String?,
    val sound: Boolean,
    val alarm: Boolean,
    val escalated: Boolean,
    val treated: Int,
    val n: Int,
    val at: Long,
    val threshold: Double?,
    val reading: Value?,
    val who: String?,
    /** Minutes between its repeats after *Remind less*, 0 = as usual. */
    val relaxed: Int,
    val canRelax: Boolean,
    val because: Because?,
    /** *Sensor ended* only: it has ended, or just no readings come any more. */
    @EncodeDefault(NEVER) val sure: Boolean? = null,
) : ToWindow

/** Why no data comes: `maintenance` ([until]), `update` ([who]), `wearer` ([side], contracts/sources/status.json). */
@Serializable
data class Because(
    val what: String,
    @EncodeDefault(NEVER) val until: Long? = null,
    @EncodeDefault(NEVER) val who: String? = null,
    @EncodeDefault(NEVER) val side: String? = null,
)

@Serializable @SerialName("clear")
data class Clear(val slot: String) : ToWindow

/** In place of its alert: the person muted this side [until] then; null = the note goes. */
@Serializable @SerialName("muted")
data class Muted(val side: String, val until: Long?) : ToWindow

/** `--test`, before the `ok` of each question: what doesn't ring or show. */
@Serializable @SerialName("did")
data class Did(
    /** Sides whose Mute or Remind less ended by itself. */
    val back: List<String>,
    /** The wearer's events (`device: phone`). */
    val events: List<JsonElement>,
    /** When the rules look next. */
    val next: Long?,
) : ToWindow

// endregion
