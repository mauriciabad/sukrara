// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The messages between the windows' process and this one (docs/67, contracts/windows/logic.json): one JSON object a line, `m` = which.
// Times in whole seconds since 1970, glucose in mg/dL. Every field is always written (null = none), and a missing one read as null.

const val VERSION = 1

val Wire =
    Json {
        classDiscriminator = "m"
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

/** [message] as its line: what an `ok` brings ([Ok.result]) are fields of its own. */
fun lineOf(message: ToWindow): String {
    val brings = (message as? Ok)?.result ?: return Wire.encodeToString(ToWindow.serializer(), message)
    return JsonObject(mapOf("m" to JsonPrimitive("ok"), "q" to JsonPrimitive(message.q)) + brings).toString()
}

/** The other way round. */
fun messageOf(line: String): ToWindow {
    val o = Wire.parseToJsonElement(line) as JsonObject
    val message = Wire.decodeFromJsonElement(ToWindow.serializer(), o)
    return if (message is Ok) Ok(message.q, JsonObject(o - setOf("m", "q")).takeIf { it.isNotEmpty() }) else message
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
data class RangSo(val q: Int, val id: String, val heard: Heard, val why: String? = null) : ToLogic

/** The PC sounds again: nothing in its settings keeps a ring silent any more. */
@Serializable @SerialName("audible")
data object Audible : ToLogic

@Serializable
enum class Heard {
    @SerialName("sukrara") SUKRARA,

    @SerialName("windows") WINDOWS,

    @SerialName("nobody") NOBODY,
}

/** The window couldn't do or read what this side sent. */
@Serializable @SerialName("failed")
data class NotDone(val q: Int? = null, val why: String) : ToLogic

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
data class MuteAll(override val q: Int, val until: Long? = null) : Question

@Serializable @SerialName("unmuteAll")
data class UnmuteAll(override val q: Int) : Question

@Serializable @SerialName("seen")
data class Seen(override val q: Int, val slot: String, val id: String) : Question

/** The person opened the panel or the window: what is up is in front of them. */
@Serializable @SerialName("opened")
data class Opened(override val q: Int) : Question

/**
 * [same], here and below: the person said that it is (true) or isn't (false) the same person as before; null = nobody was asked. [history]: that of the last
 * [Readings] the window had when the person answered; another one is here by now: `changed`, and nothing is done.
 */
@Serializable @SerialName("choose")
data class Choose(override val q: Int, val person: String, val kind: String, val same: Boolean? = null, val history: Int? = null) : Question

/** With an account and its password, or with where the source's own page ended ([redirectedTo], after [SignInPage]). No data class: its text would hold the password. */
@Serializable @SerialName("signIn")
class SignIn(
    override val q: Int,
    val kind: String,
    val account: String? = null,
    val password: String? = null,
    val region: String? = null,
    val redirectedTo: String? = null,
) : Question

/** Ends the `signIn` of [kind] that is on its way: nothing of it stays, the account is as before, also when it had just succeeded. */
@Serializable @SerialName("cancelSignIn")
data class CancelSignIn(override val q: Int, val kind: String) : Question

/** The page a source signs in on: [PageToSignIn]. */
@Serializable @SerialName("signInPage")
data class SignInPage(override val q: Int, val kind: String, val region: String? = null) : Question

@Serializable @SerialName("signOut")
data class SignOut(override val q: Int, val kind: String) : Question

@Serializable @SerialName("retry")
data class Retry(override val q: Int, val kind: String) : Question

/** [id] null: the one that waits is forgotten. */
@Serializable @SerialName("patient")
data class Patient(override val q: Int, val kind: String, val id: String? = null, val same: Boolean? = null, val history: Int? = null) : Question

/** *Bring back your history*, and its *Stop*. */
@Serializable @SerialName("bringBack")
data class BringBack(override val q: Int, val kind: String, val on: Boolean) : Question

@Serializable @SerialName("deleteKept")
data class DeleteKept(override val q: Int, val id: String) : Question

/** A Nightscout site, or a Juggluco on this network; [token] null = the one it has stays, empty = none. No data class: its text would hold the token. */
@Serializable @SerialName("site")
class Site(
    override val q: Int,
    val kind: String,
    val url: String,
    val token: String? = null,
    val treatments: Boolean,
    val same: Boolean? = null,
    val history: Int? = null,
) : Question

/** Looks for what can be read on this network: [SourceSetUp.found]. */
@Serializable @SerialName("look")
data class LookFor(override val q: Int, val kind: String) : Question

/** What an invite's [link] says: [InviteSays]. No data class: the link is a secret. */
@Serializable @SerialName("invite")
class Invite(override val q: Int, val link: String) : Question

@Serializable @SerialName("join")
data class Join(override val q: Int, val name: String, val avatar: JsonObject? = null, val same: Boolean? = null, val history: Int? = null) : Question

@Serializable @SerialName("cancelJoin")
data class CancelJoin(override val q: Int) : Question

@Serializable @SerialName("searchNearby")
data class SearchNearby(override val q: Int, val on: Boolean) : Question

/** [id]: of an [Offer]. */
@Serializable @SerialName("joinNearby")
data class JoinNearby(override val q: Int, val id: String, val name: String, val avatar: JsonObject? = null, val same: Boolean? = null, val history: Int? = null) : Question

/** Whether both phones show [code]. */
@Serializable @SerialName("sameCode")
data class SameCode(override val q: Int, val code: String, val same: Boolean) : Question

/** [keep]: the readings that came through the link stay here. */
@Serializable @SerialName("leave")
data class LeaveThem(override val q: Int, val keep: Boolean) : Question

@Serializable @SerialName("profile")
data class ProfileIs(override val q: Int, val name: String, val avatar: JsonObject? = null) : Question

/** A treatment as contracts/treatments writes it: new, changed or deleted. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable @SerialName("log")
class LogTreatment(
    override val q: Int,
    val entry: JsonObject,
    /** As in [Choose], not in logic.json yet: whose log it was typed for; null = not said. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val history: Int? = null,
) : Question

/** The answer to *Is this X's pump?*. */
@Serializable @SerialName("pumpIs")
class PumpIs(override val q: Int, val asked: JsonObject, val same: Boolean) : Question

/** The stored readings [since] then, a piece of them: [StoredReadings]; [history] as in [Choose]. */
@Serializable @SerialName("stored")
data class Stored(override val q: Int, val since: Long, val history: Int? = null) : Question

/** The radio, or a connection to [phone] when it is `open` or `closed`. */
@Serializable @SerialName("nearby")
data class Nearby(val state: String, val phone: String? = null, val mtu: Int? = null) : ToLogic

/** [frame] in base64. */
@Serializable @SerialName("frame")
data class Frame(val phone: String, val frame: String) : ToLogic

@Serializable @SerialName("wrote")
data class Wrote(val phone: String, val ok: Boolean) : ToLogic

@Serializable @SerialName("set")
class SetSettings(override val q: Int, val settings: JsonObject) : Question

@Serializable @SerialName("sleeps")
data class Sleeps(override val q: Int) : Question

/** [slept] (s) only with `--test`: else this process measures it by itself. */
@Serializable @SerialName("awake")
data class Awake(override val q: Int, val online: Boolean, val slept: Long? = null) : Question

@Serializable @SerialName("clock")
data class ClockChanged(override val q: Int) : Question

@Serializable @SerialName("zone")
data class Zone(override val q: Int, val id: String) : Question

@Serializable @SerialName("network")
data class Network(override val q: Int, val online: Boolean, val again: Boolean) : Question

/**
 * `--test`: it is [t] now. Nothing is looked at for it: that is `clock`'s, so that what comes at the same moment comes first.
 * [elapsed] (s): the clock that never jumps, the time asleep in it; null = what [t] went on by.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable @SerialName("time")
data class Time(override val q: Int, val t: Long, @EncodeDefault(EncodeDefault.Mode.NEVER) val elapsed: Long? = null) : Question

/** `--test`: the rules start anew over what is saved, as after the end of the process. */
@Serializable @SerialName("again")
data class Again(override val q: Int) : Question

/** `--test`: what the world gives the rules, one at a time. */
@Serializable @SerialName("given")
data class Given(
    override val q: Int,
    /** Begins a timeline with nothing saved, on a `computer`, a `mirror` or a `phone` (the wearer's own: only in the timelines). */
    val device: String? = null,
    val reading: GivenReading? = null,
    val doses: List<GivenDose>? = null,
    val sensor: GivenSensor? = null,
    val source: Long? = null,
    /** The wearer's alert. */
    val event: GivenEvent? = null,
    val end: GivenEnd? = null,
    val pump: GivenPump? = null,
    val pumpSet: GivenSet? = null,
) : Question

/** [held]: the rate the fast alerts judge (contracts/trend). */
@Serializable
data class GivenReading(val t: Long, val mgdl: Int, val rate: Double? = null, val band: Int? = null, val held: Double? = null)

/** [kind]: `carbs` | `rapid`. */
@Serializable
data class GivenDose(val kind: String, val at: Long)

/** [said] (not in logic.json yet: the sleep timelines need it): null = its end holds; else when the source last said so (0 = not yet). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class GivenSensor(val start: Long, val end: Long, val warmUntil: Long, @EncodeDefault(EncodeDefault.Mode.NEVER) val said: Long? = null)

/** [state]: `fire`, `show`, `clear`, `answered` (contracts/protocol "Alerts"). */
@Serializable
data class GivenEvent(
    val state: String,
    val id: String,
    val kind: String,
    val at: Long,
    val reading: GivenReading? = null,
    val threshold: Double? = null,
    val n: Int = 0,
    val treated: Int = 0,
    val esc: Int? = null,
)

/** What the source says of its sensor's end (SPEC §10, `SensorEndNow`). */
@Serializable
data class GivenEnd(
    val end: Long? = null,
    val endedAt: Long? = null,
    val sourceStart: Long? = null,
    val start: Long = 0,
    val id: String? = null,
    val saidAt: Long? = null,
    val dated: Boolean = true,
)

/** The alarms the wearer's pump has now. */
@Serializable
data class GivenPump(val t: Long, val staleS: Long, val open: List<GivenAlarm> = emptyList(), val pump: Boolean = true)

@Serializable
data class GivenAlarm(val kind: String, val t: Long, val code: String? = null, val cleared: Long? = null)

@Serializable
data class GivenSet(val since: Long? = null)

// endregion
// region to the windows

@Serializable
sealed interface ToWindow

@Serializable @SerialName("hello")
data class Hello(val v: Int, val build: String) : ToWindow

/** Before `ready`: the step of the start it comes from. After: when the rules last ran, from the loop that runs them. */
@Serializable @SerialName("beat")
data class Beat(val starting: String? = null, val ran: Long? = null) : ToWindow

@Serializable @SerialName("ready")
data object Ready : ToWindow

@Serializable @SerialName("ok")
data class Ok(
    val q: Int,
    /** What was asked for, fields of the line's own ([lineOf]). */
    @Transient val result: JsonObject? = null,
) : ToWindow

/** What an [Ok] brings, by its question. Of the readings the oldest first; [StoredReadings.next]: since when to ask for the rest, null = that is all. */
@Serializable
data class StoredReadings(val list: List<JsonArray>, val next: Long? = null)

/** Who invites, to see or to add treatments too ([scope]: `read` | `write`), until when, and the sharing format they speak. */
@Serializable
data class InviteSays(val by: String? = null, val scope: String, val expires: Long? = null, val version: Int, val avatar: JsonObject? = null)

/** The page to open, and the beginning of the address it ends at. */
@Serializable
data class PageToSignIn(val url: String, val redirect: String)

@Serializable @SerialName("failed")
data class Failed(val q: Int, val why: String) : ToWindow

@Serializable @SerialName("damaged")
data class Damaged(
    val what: String,
    /** Not damaged but another version's, and kept: `anew` = this version begins a new one, `back` = the one it had left is here again. */
    val by: String? = null,
) : ToWindow

@Serializable @SerialName("glucose")
data class Glucose(
    val reading: Value? = null,
    /** `yours` | `theirs`, null = nothing chosen; [name] as the source gives it. */
    val whose: String? = null,
    val name: String? = null,
    /** The age (s) at which the reading is old. */
    val stale: Double? = null,
    /** Since when No data counts for this source. */
    val start: Long? = null,
    /** When the source last answered in this run. */
    val answered: Long? = null,
    /** A source is read and has given no reading yet. */
    val awaits: Boolean,
    val ownLog: Boolean,
    val someoneElse: Boolean,
    val pumpArrows: Boolean,
) : ToWindow

/** [flag]: `lo` | `hi`, null = a number. [from]: where its trend comes from, `readings`, `sensor` or `pump`. */
@Serializable
data class Value(
    val t: Long,
    val mgdl: Int,
    val flag: String? = null,
    val rate: Double? = null,
    val band: Int? = null,
    val from: String? = null,
)

/**
 * What a reason for no glucose is made of, in the words of contracts/sources: [state] of the source (health.json) or the link
 * ([Link.state]), `live` = nothing to say; [problem] goes before it. Following: theirs (status.json), and [wearer] = which side of
 * theirs is quiet, `phone` or their source.
 */
@Serializable @SerialName("why")
data class Why(
    val state: String,
    val problem: String? = null,
    /** The last reading. */
    val since: Long? = null,
    val until: Long? = null,
    /** By how many min the clock is behind the readings. */
    val clockBehind: Long? = null,
    /** By how many s the clock is put right with the readings' time (#396): the card's now is the PC's plus these. */
    val clockPut: Long? = null,
    /** Which app is the one to update: `this` | `wearer`. */
    val update: String? = null,
    val wearer: String? = null,
) : ToWindow

/** Rows of (t, mg/dL, rate, band), added to those of the same [history]; one of the same time takes its place. */
@Serializable @SerialName("readings")
data class Readings(val history: Int, val list: List<JsonArray>) : ToWindow

@Serializable @SerialName("sensor")
data class Sensor(
    val kind: String? = null,
    val id: String? = null,
    val start: Long? = null,
    val end: Long? = null,
    val warmUntil: Long? = null,
    /** Its end is said by who reads it (`holds`), or the source must be `asked`. */
    val says: String? = null,
    val ended: Long? = null,
    /** The person typed its start. */
    val manual: Boolean = false,
) : ToWindow

/** The pump as contracts/pump has it (model.json): each field in the form it has there. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable @SerialName("pump")
data class Pump(
    val source: JsonObject? = null,
    val status: JsonObject? = null,
    val iob: List<JsonObject> = emptyList(),
    val doses: List<JsonObject> = emptyList(),
    val slots: List<JsonObject> = emptyList(),
    val intervals: List<JsonObject> = emptyList(),
    val modes: List<JsonObject> = emptyList(),
    val parts: List<JsonObject> = emptyList(),
    val alarms: List<JsonObject> = emptyList(),
    val maxBasal: Double? = null,
    val attached: List<String> = emptyList(),
    val boluses: List<JsonObject> = emptyList(),
    /**
     * A pump is used by whose glucose shows, or may be, and nothing is heard of it: it may correct highs by itself, so nothing says
     * *Take insulin* (contracts/alerts/SPEC.md §2). Not in logic.json yet: written only when it is so.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val unheard: Boolean = false,
) : ToWindow

/** [entries] as contracts/treatments writes them; [deliveries]: how each one's sending goes, by its id. */
@Serializable @SerialName("treatments")
data class Treatments(
    val entries: List<JsonObject> = emptyList(),
    val deliveries: Map<String, String> = emptyMap(),
    val canWrite: Boolean,
    val pulled: List<String> = emptyList(),
    val fromPump: List<String> = emptyList(),
    val tokenOnlyReads: Boolean = false,
) : ToWindow

@Serializable @SerialName("alerts")
data class Alerts(
    /** By slot. */
    val active: Map<String, Active>,
    val quiets: List<Quiet>,
    /** 0 = off, null = until it is turned off. */
    val muteAllUntil: Long? = null,
    /** By side: when the person asked to be alerted all the same, for the doses until then. */
    val lifted: Map<String, Long>,
    val nightUntil: Long? = null,
    val mirroring: Boolean,
    /** The settings in force (SPEC §3): the followed person's, or this PC's own. */
    val rules: JsonObject,
) : ToWindow

@Serializable
data class Active(val kind: String, val firedAt: Long? = null, val n: Int)

@Serializable
data class Quiet(
    /** Exactly what is quiet: a very low beside a low quieted by carbs isn't in it. */
    val kind: String,
    val on: Boolean,
    /** Null = only *Remind less*. */
    val reason: QuietSo? = null,
    val relax: Int,
    val canRelax: Boolean,
)

/** [what]: `treatment` ([kind], logged [at], [until]), `muted` ([until]), `falling_back` | `rising_back` ([minutes], null = not known). */
@Serializable
data class QuietSo(
    val what: String,
    val kind: String? = null,
    val at: Long? = null,
    val until: Long? = null,
    val minutes: Int? = null,
)

/**
 * [state]: `notFollowing`, `joining`, `requested` ([code], [pairing]), `following`, `declined`, `inviteUsed`, `inviteExpired`,
 * `revoked`, `broken` ([problem]: `keyUnreadable`, `stateDamaged`, `keyNotRemoved`).
 */
@Serializable @SerialName("link")
data class Link(
    val state: String,
    val code: String? = null,
    val pairing: Pairing? = null,
    val problem: String? = null,
    val name: String? = null,
    val me: Me? = null,
    val canWrite: Boolean,
    /** `nearby` | `internet` | `offline`; [site] = the online source it is about, null = the followed phone. */
    val path: String? = null,
    val site: String? = null,
    /** This PC holds readings or treatments that came through the link; null = not known. */
    val held: Boolean? = null,
    val heldSince: Long? = null,
    val keysUnreadable: Boolean,
    /** Theirs. */
    val avatar: JsonObject? = null,
    val status: TheirSource? = null,
    /** Who hasn't been told yet that this PC stopped following them (empty = no name known); null = nobody. */
    val untold: String? = null,
) : ToWindow

/** What the followed phone last said of its source (contracts/sources/status.json). */
@Serializable
data class TheirSource(
    val src: String,
    val st: String,
    val at: Long,
    val sensor: String? = null,
    val until: Long? = null,
    val every: Long? = null,
)

/** Why nothing it keeps reaches the disk ([trouble]: `full` | `failing`), once it has lasted ([Logic.unsaved]); null = all is saved. */
@Serializable @SerialName("saves")
data class Saves(val trouble: String? = null) : ToWindow

/** The phones nearby that offer to be followed: the whole list. */
@Serializable @SerialName("offers")
data class Offers(val list: List<Offer>) : ToWindow

/** [update]: whose Sukrara must update first, `this` | `wearer`. */
@Serializable
data class Offer(val id: String, val name: String? = null, val avatar: JsonObject? = null, val update: String? = null)

@Serializable
data class Pairing(val code: String? = null, val confirmed: Boolean)

/** contracts/protocol/identity/profile-v1.json. */
@Serializable
data class Me(val name: String, val avatar: JsonObject? = null)

/** The settings the followed phone shares, by schema id; null = none have come. */
@Serializable @SerialName("wearer")
data class WearerShares(val settings: JsonObject? = null) : ToWindow

/** Where the glucose comes from ([chosen], null = not answered), every source it can read, and the pumps' own accounts. */
@Serializable @SerialName("sources")
data class Sources(
    val chosen: Chosen? = null,
    val list: List<SourceSetUp>,
    val pumps: List<SourceSetUp> = emptyList(),
    val kept: List<KeptHistory> = emptyList(),
    /** Another person's history stays, apart; false = it is deleted. */
    val keepsApart: Boolean = false,
) : ToWindow

@Serializable
data class Chosen(val person: String, val kind: String)

/** docs/67 "The sources" has what each says. */
@Serializable
data class SourceSetUp(
    val kind: String,
    /** As shown to the person; null = not set up. */
    val account: String? = null,
    /** contracts/sources/health.json's. */
    val state: String? = null,
    val people: List<Someone> = emptyList(),
    /** Its newest reading. */
    val last: Long? = null,
    /** Whom it reads; null = nobody yet. */
    val reads: String? = null,
    /** Found and not read until `patient` says so. */
    val waits: Waits? = null,
    /** Whose readings or treatments there are from it. */
    val held: String? = null,
    /** `unreadable` | `lost`: what this PC keeps of it. */
    val trouble: String? = null,
    val until: Long? = null,
    val ahead: Ahead? = null,
    val region: String? = null,
    /** The account follows someone. */
    val follows: Boolean = false,
    val locked: Locked? = null,
    val token: Boolean = false,
    val treatments: Boolean? = null,
    val readOnly: Boolean = false,
    val fill: Fill? = null,
    /** What a look on this network found; null = none was made. */
    val found: List<Found>? = null,
)

@Serializable
data class Waits(
    val id: String,
    val name: String? = null,
    /** It has some. */
    val glucose: Boolean,
    /** There are readings or treatments here, and this may be another person. */
    val other: Boolean,
    /** The person said no to it. */
    val declined: Boolean = false,
)

/** [secret]: it asks for one. */
@Serializable
data class Found(val address: String, val secret: Boolean)

@Serializable
data class Ahead(val start: Long, val end: Long)

@Serializable
data class Locked(val account: String, val region: String? = null, val until: Long)

/** [state]: `running` back [to], `fills`, `stopped`, `retrying`. */
@Serializable
data class Fill(val state: String, val to: Long? = null)

/** Someone's history that stays here, read last [at]. */
@Serializable
data class KeptHistory(val id: String, val kind: String, val name: String? = null, val at: Long? = null)

@Serializable
data class Someone(val id: String, val name: String)

/** What the map of the glucose's way needs beside the other states (contracts/sources/flow.json). */
@Serializable @SerialName("flow")
data class Flow(
    val name: String? = null,
    val site: String? = null,
    val links: Map<String, String> = emptyMap(),
    val otherSource: String? = null,
    val account: JsonObject? = null,
) : ToWindow

/** When No data rings if nothing new comes, for the notice Windows keeps when both processes are gone. */
@Serializable @SerialName("plan")
data class Plan(val noData: Long? = null) : ToWindow

@Serializable @SerialName("ring")
data class Ring(
    /** With a sound only: answered with `rang`. */
    val q: Int? = null,
    val id: String,
    val slot: String,
    /** The alert; in a pump's slot which of the pump's own alarms it is. */
    val kind: String,
    val side: String? = null,
    val sound: Boolean,
    val alarm: Boolean,
    val escalated: Boolean,
    val treated: Int,
    val n: Int,
    val at: Long,
    val threshold: Double? = null,
    val reading: Value? = null,
    val who: String? = null,
    /** Minutes between its repeats after *Remind less*, 0 = as usual. */
    val relaxed: Int,
    val canRelax: Boolean,
    val because: Because? = null,
    /** *Sensor ended* only: it has ended, or just no readings come any more. */
    val sure: Boolean? = null,
) : ToWindow

/** Why no data comes: `maintenance` ([until]), `update` ([who]), `wearer` ([side], contracts/sources/status.json). */
@Serializable
data class Because(
    val what: String,
    val until: Long? = null,
    val who: String? = null,
    val side: String? = null,
)

@Serializable @SerialName("clear")
data class Clear(val slot: String) : ToWindow

/** In place of its alert: the person muted this side [until] then; null = the note goes. */
@Serializable @SerialName("muted")
data class Muted(val side: String, val until: Long? = null) : ToWindow

/** Whether a phone is to be looked for over Bluetooth. */
@Serializable @SerialName("radio")
data class Radio(val on: Boolean) : ToWindow

/** [frame] in base64 for [phone], answered with [Wrote]. */
@Serializable @SerialName("send")
data class SendFrame(val phone: String, val frame: String) : ToWindow

/** [phone] is another person's: it is left alone for so many seconds. */
@Serializable @SerialName("leave")
data class LeavePhone(val phone: String, @SerialName("for") val seconds: Int) : ToWindow

/** `--test`, before the `ok` of each question: what doesn't ring or show. */
@Serializable @SerialName("did")
data class Did(
    /** Sides whose Mute or Remind less ended by itself. */
    val back: List<String>,
    /** The wearer's events (`device: phone`). */
    val events: List<GivenEvent>,
    /** When the rules look next. */
    val next: Long? = null,
) : ToWindow

// endregion
