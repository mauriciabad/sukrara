// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.libreview

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.UploadHold
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.upload.SentRanges
import app.mauri.sukrara.integrations.upload.Span
import app.mauri.sukrara.integrations.upload.UploadBackoff
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** The version of an entry LibreView has ([v] = its `modifiedAt` ms) and when the entry happened ([t], epoch s). */
@Serializable
data class LvSent(
    val v: Long,
    val t: Long,
    /** The kind LibreView has it as (its record number and list depend on it). */
    val k: String = "",
    /**
     * The app identity it went up under ([LvIdentity.id]): an entry lives under one LibreView device for good, so its
     * edits and deletes go there too, never a second copy under the other identity.
     */
    val via: String = "libre3",
    /** The note record LibreView has for an insulin or carbs entry's note ([LibreViewPayload.noteRecordNumber], 0 = none). */
    val nr: Long = 0L,
)

/**
 * A LibreView sign-in Sukrara made while the official app uploads, watched (docs/45): [atS] when (epoch s),
 * [lastBeforeS] the newest reading LibreLinkUp had then (null = none).
 */
@Serializable
data class LvWatch(
    val atS: Long,
    val lastBeforeS: Long?,
)

/** What one sensor already sent: life counts of its 5-minute history, the last current reading, the one-off records. */
@Serializable
data class LvSensorState(
    val serial: String,
    val sent: List<Span> = emptyList(),
    val lastCurrent: Int = -1,
    val registered: Boolean = false,
    val startSent: Boolean = false,
    /**
     * Registrations LibreView didn't accept in a row: its glucose waits and the registration is tried again at
     * [registerAfterMs] (backoff), never given up on (a refusal kept until the next sign-in held a sensor's glucose back
     * for good while treatments still went up).
     */
    val registerFailures: Int = 0,
    val registerAfterMs: Long = 0,
    /** This phone's first scan of it (epoch s; 0 = not known): a later one of the same phone changes nothing ([LvOwn]). */
    val scannedS: Long = 0,
    /**
     * Uploads of what it left when the next sensor began that LibreView refused in a row: that alone waits until [restAfterMs],
     * ever longer ([LibreViewQueue.restRefused]), and never holds up the sensor in use.
     */
    val refusals: Int = 0,
    val restAfterMs: Long = 0,
)

/**
 * The LibreView upload's own state (typed store `libreview-upload`; no secret: the token is in the SecureStore).
 * [ledger] = what LibreView has of each entry (a year back), so an edit or a delete retracts the version it got.
 */
@Serializable
data class LvState(
    /** This install's LibreView device id (a random UUID, made once). */
    val deviceId: String = "",
    /** The account the token and the ledger belong to (its email; the token itself is only in the SecureStore). */
    val email: String = "",
    /** The signed-in account's LibreView AccountId: decides "the same account" at the next sign-in. */
    val accountId: String = "",
    /** Sensor glucose goes up from this moment (epoch s; 0 = glucose isn't uploading). */
    val glucoseFrom: Long = 0,
    /** New entries go up when changed after this moment (epoch s; 0 = entries aren't uploading). */
    val entriesFrom: Long = 0,
    /** LibreView refused the last upload ([lastError]): nothing goes up until an entry or a setting changes. */
    val refused: Boolean = false,
    val ledger: Map<String, LvSent> = emptyMap(),
    val sensors: List<LvSensorState> = emptyList(),
    /** Another device uploads for the account: nothing goes up until the person chooses *Take over*. */
    val otherDevice: Boolean = false,
    val failures: Int = 0,
    val nextAttemptMs: Long = 0,
    /** The last upload LibreView accepted (treatments, glucose or both). */
    val lastOkMs: Long = 0,
    val lastCount: Int = 0,
    val lastError: Trouble? = null,
    /** The newest 5-minute glucose LibreView accepted (epoch s; what its reports are built from; 0 = none yet). */
    val glucoseUpToS: Long = 0,
    /** Why glucose isn't going up now (a sensor registration LibreView didn't accept); only glucose going up clears it. */
    val glucoseError: Trouble? = null,
    /**
     * The upload paused while the Libre app uploaded (LibreLinkUp was the source): the next cycle signs in afresh, so
     * the Libre app as the account's uploading device shows as *Take over* instead of uploads LibreView would ignore.
     */
    val pausedForLibreApp: Boolean = false,
    /** This install's device id under the LibreLink identity (a random UUID, made the first time it is needed). */
    val linkDeviceId: String = "",
    /** Another device uploads under the LibreLink identity: what goes up there waits for *Take over*. */
    val linkOtherDevice: Boolean = false,
    /** A sign-in Sukrara made while the official app uploads, being watched ([LvWatchdog]); null = none. */
    val watch: LvWatch? = null,
    /**
     * LibreLinkUp stopped getting the official app's readings right after Sukrara's sign-in at this moment (epoch s;
     * 0 = it didn't): nothing goes up until the person, having signed the Libre app out and in, taps *Send again*.
     */
    val libreAppStopped: Long = 0,
    /**
     * The sensor was just taken from the Libre app (#271): at the first reading Sukrara reads from it, the upload turns
     * on and takes over the Libre 3 identity by itself ([LibreViewUploader.handOver]).
     */
    val handOver: Boolean = false,
    /**
     * Sukrara gave the sensor back to the Libre app (*Move to the Libre app*, #272): glucose stopped at the let-go and
     * Sukrara never signs in on the Libre 3 identity again until it reads a sensor again; entries go as LibreLink.
     */
    val handedBack: Boolean = false,
    /**
     * Since when Sukrara has held the Libre 3 identity's upload (epoch s; 0 = it hasn't since the last hand-back): the
     * Libre app's own LibreView sign-in stopped working then, so going back it signs in again once.
     */
    val libre3Since: Long = 0,
    /**
     * Nobody else can have sent what a sensor told after this moment (epoch s; 0 = no other device ever uploaded): since then
     * this phone is the account's uploading device, or was the only one on the sensor until it became that ([LvOwn]).
     */
    val aloneFrom: Long = 0,
    /** The times the person asked for with *Send earlier glucose* (epoch s): those go up, whoever read them. */
    val asked: List<Span> = emptyList(),
) {
    /** This install's device id under [identity] ("" = not made yet). */
    fun deviceOf(identity: LvIdentity): String = if (identity == LvIdentity.Libre3) deviceId else linkDeviceId

    /** Another device uploads under [identity]: only the person's *Take over* gets past it. */
    fun otherOn(identity: LvIdentity): Boolean = if (identity == LvIdentity.Libre3) otherDevice else linkOtherDevice

    fun withOther(
        identity: LvIdentity,
        other: Boolean,
    ): LvState = if (identity == LvIdentity.Libre3) copy(otherDevice = other) else copy(linkOtherDevice = other)
}

/**
 * The history LibreView hasn't got from this phone (typed store `libreview-unsent`), so a restart or a process death
 * doesn't lose it: at most [LibreViewQueue.HISTORY_MIN] of one sensor, what goes up by itself and what waits for the person's
 * word ([LvOwn], [LibreViewQueue.unsent]).
 */
@Serializable
data class LvUnsent(
    val serial: String = "",
    val history: List<LvGlucose> = emptyList(),
    /** The sensor's start (epoch s; 0 = not known) and the wear length it reports: its last values may go up after it is gone. */
    val start: Long = 0,
    val wearMin: Int = 0,
    /**
     * What was still to go of the sensor before this one, with what was of the one before that: changes of sensors far from
     * the internet leave no hole.
     */
    val before: LvUnsent? = null,
) {
    /** What the sensors before this one left ([before]), the newest first. */
    val rests: List<LvUnsent> get() = generateSequence(before) { it.before }.toList()
}

/**
 * Which glucose of one sensor this phone sends by itself, so that no value is twice in the doctor's history when a sensor
 * goes from phone to phone (LibreView keeps one row per device: two phones make two): what was measured from [from] on and
 * told by the sensor after [alone]. The rest is held and offered: it goes for the times the person [asked] for.
 * [lagS]: how long after measuring it the sensor tells a value.
 */
class LvOwn(
    private val from: Long,
    private val alone: Long,
    private val asked: List<Span> = emptyList(),
    private val lagS: Long = TOLD_S,
) {
    operator fun contains(v: LvGlucose): Boolean =
        (v.epochSec >= from && v.epochSec + lagS > alone) || asked.any { v.epochSec in it.first..it.last }

    companion object {
        /**
         * A Libre 3 tells a 5-minute value this long after it measured it, not sooner (`Libre3Driver.onPatchStatus`): what is
         * younger when a phone scans the sensor no phone has had yet.
         */
        const val TOLD_S = 16 * 60L

        /** A phone that reads the sensor hears it every minute: after a silence longer than this another one may have. */
        const val SILENCE_S = 5 * 60L

        /**
         * Of [state]'s sensor [serial]: what it told before this phone's scan of it another phone had. The first scan counts, not
         * the last one ([scanned], for a sensor not noted yet): between two scans of one phone nobody else had it, unless
         * LibreView says that another device uploaded.
         */
        fun of(
            state: LvState,
            serial: String,
            scanned: Long = 0,
        ): LvOwn {
            val first = state.sensors.firstOrNull { it.serial == serial }?.scannedS ?: scanned
            // a Libre 1 / 2 through another app: that app tells its readings at once
            return LvOwn(state.glucoseFrom, maxOf(state.aloneFrom, first), state.asked, if (LibreSerial.libre12(serial)) 0 else TOLD_S)
        }
    }
}

/** Where an entry stands with LibreView ([LibreViewQueue.mark]). */
enum class LvMark { Uploaded, Updating, Pending }

/** Pure planning of one LibreView upload: `stores − state`. */
object LibreViewQueue {
    /** Entries further back than this are never sent for the first time. */
    const val WINDOW_S = 30 * 24 * 3600L

    /** What LibreView got is remembered this long (by when the entry happened), so a late edit still retracts it. */
    private const val LEDGER_S = 365 * 24 * 3600L

    /** An entry another device made waits this long after the phone got it (that device may still change it). */
    const val GRACE_S = 120L

    const val MAX_ENTRIES = 100
    const val MAX_HISTORY = 288

    /**
     * A sensor's whole life (15 days) of history is kept (memory) and remembered as sent (state): what goes up later
     * (*Send earlier glucose*, a long stall) is still there, and nothing goes up twice.
     */
    const val HISTORY_MIN = 15 * 24 * 60

    /** So many sensors are remembered: the one in use and what is left of the ones before it. */
    const val SENSORS = 4

    /** A current reading older than this isn't sent as current (it arrives as history). */
    const val CURRENT_MAX_AGE_S = 5 * 60L

    /** The history LibreView keeps for a Libre 3, and what a sensor read every minute is reduced to (minutes). */
    const val SLOT_MIN = 5

    /**
     * Readings of a sensor read every minute ([LvGlucose.lifeCount] = the sensor's minute) as LibreView's 5-minute
     * history: one value per 5 minutes of the sensor's life, the first reading in it, under the slot's first minute.
     * Life count 0 is the sensor-start record's number. The same readings in any order give the same values.
     */
    fun slots(readings: Collection<LvGlucose>): List<LvGlucose> =
        readings
            .asSequence()
            .map { it.copy(lifeCount = it.lifeCount / SLOT_MIN * SLOT_MIN) }
            .filter { it.lifeCount > 0 }
            .groupBy { it.lifeCount }
            .map { (_, vs) -> vs.minWith(compareBy({ it.epochSec }, { it.mgdl })) }
            .sortedBy { it.lifeCount }

    /**
     * The entries that LibreView lacks, oldest first, at most [MAX_ENTRIES]: new ones changed since the upload was
     * switched on ([from], epoch s) and from the last 30 days, plus every change to one LibreView already has. An
     * entry [hold] keeps back (a pen session still open) waits.
     */
    fun entries(
        records: List<TreatmentRecord>,
        ledger: Map<String, LvSent>,
        from: Long,
        nowS: Long,
        hold: UploadHold = UploadHold.NONE,
    ): List<LvEntry> =
        records
            .asSequence()
            .filter { (hold.until(it) ?: 0L) <= nowS }
            .map { it to it.treatment }
            // LibreView has no record for a set change (contracts/treatments SPEC §1 "Set changed entries")
            .filter { (_, t) -> t.kind != TreatmentKind.SiteChange }
            .filter { (_, t) ->
                // what LibreView has is always corrected (edited, moved or deleted), whenever it happened
                // (a retracted one, v = 0, has nothing live there: it goes up again only as a new entry would)
                (ledger[t.id]?.v ?: 0L) != 0L ||
                    (t.at.epochSecond >= nowS - WINDOW_S && t.modifiedAt.epochSecond >= from)
            }.filter { (r, t) ->
                // another device's entry: give it a moment to settle
                t.origin == TreatmentOrigin.Phone ||
                    nowS - (r.receivedAt ?: t.modifiedAt).epochSecond >= GRACE_S
            }.map { (_, t) -> LvEntry.of(t, ledger[t.id]?.v ?: 0L, ledger[t.id]?.nr ?: 0L) }
            // deleted before it ever went up: nothing to send
            .filter { it.lv != it.u && !(it.del && it.lv == 0L) }
            .sortedWith(compareBy({ it.t }, { it.id }))
            .take(MAX_ENTRIES)
            .flatMap { e ->
                val had = ledger[e.id]
                if (had != null && had.v != 0L && had.k.isNotEmpty() && had.k != e.k) {
                    // the kind changed: retract it under the kind LibreView has, then send it as new (unless deleted);
                    // its note record doesn't depend on the kind: it stays unless the note changed or the entry went
                    listOfNotNull(e.copy(k = had.k, del = true, nr = if (e.del) e.nr else 0L), e.copy(lv = 0L).takeIf { !e.del })
                } else {
                    listOf(e)
                }
            }.toList()

    /**
     * Where entry [t] stands with LibreView, by the rules of [entries]: the version it has, an older version (being
     * corrected), or a new entry it will get ([from] = entries go up when changed after it, epoch s; 0 = entries are
     * off). Null = LibreView has nothing of it and never will (changed before [from], or older than [WINDOW_S]).
     */
    fun mark(
        t: Treatment,
        ledger: Map<String, LvSent>,
        from: Long,
        nowS: Long,
    ): LvMark? {
        if (t.deleted) return null
        val has = ledger[t.id]?.v?.takeIf { it != 0L }
        return when {
            has == t.modifiedAt.toEpochMilli() -> LvMark.Uploaded
            has != null -> LvMark.Updating
            from > 0 && t.at.epochSecond >= nowS - WINDOW_S && t.modifiedAt.epochSecond >= from -> LvMark.Pending
            else -> null
        }
    }

    /**
     * The identity entry [id] lives under: the one LibreView has its live version under, else [send] (where new entries
     * go up now). An entry never gets a second copy under the other identity.
     */
    fun home(
        ledger: Map<String, LvSent>,
        id: String,
        send: LvIdentity,
    ): LvIdentity = ledger[id]?.takeIf { it.v != 0L }?.let { LvIdentity.of(it.via) } ?: send

    /** The ledger after LibreView accepted [sent] under [via], trimmed to the window. */
    fun sent(
        ledger: Map<String, LvSent>,
        sent: List<LvEntry>,
        nowS: Long,
        via: LvIdentity = LvIdentity.Libre3,
    ): Map<String, LvSent> =
        (
            ledger +
                sent.groupBy { it.id }.mapValues { (_, es) ->
                    // a kind change sends a retraction (old kind) and the new version: remember the new one
                    val e = es.firstOrNull { !it.del } ?: es.first()
                    // a retracted entry has no live record: an Undo goes up as new, never retracting a record that
                    // never existed (v = 0 = nothing live; it stays in the ledger so it is still followed)
                    LvSent(if (e.del) 0L else e.u, e.t, e.k, via.id, e.noteRecord ?: 0L)
                }
        ).filterValues { it.t >= nowS - LEDGER_S }

    /**
     * The sensor part of the next upload, or null. Only [serial]'s own readings (the source tags each batch with its
     * sensor), only its [own], only when the sensor's start is known ([start] for this serial), with the wear length
     * the sensor reports ([wearMin], 0 = none).
     */
    fun sensor(
        serial: String,
        start: Long?,
        current: LvGlucose?,
        history: Collection<LvGlucose>,
        state: LvSensorState?,
        own: LvOwn,
        nowS: Long,
        wearMin: Int = 0,
    ): LvSensor? {
        if (start == null) return null
        val sent = SentRanges.expand(state?.sent.orEmpty())
        val cur =
            current?.takeIf {
                it.lifeCount > (state?.lastCurrent ?: -1) && it in own && nowS - it.epochSec < CURRENT_MAX_AGE_S
            }
        val hist =
            history
                .filter { it in own && it.lifeCount.toLong() !in sent }
                .sortedBy { it.lifeCount }
                .take(MAX_HISTORY)
        if (cur == null && hist.isEmpty()) return null
        return LvSensor(serial, start, cur, hist, sendStart = state?.startSent != true, reportedWearMin = wearMin)
    }

    /** What of [serial]'s [history] LibreView hasn't got from this phone (nothing while glucose is off). */
    fun unsent(
        serial: String?,
        history: Collection<LvGlucose>,
        state: LvState,
    ): LvUnsent {
        if (serial == null || state.glucoseFrom <= 0) return LvUnsent()
        val sent = sentOf(state, serial)
        val keep = history.filter { it.lifeCount.toLong() !in sent }.sortedBy { it.lifeCount }
        return if (keep.isEmpty()) LvUnsent() else LvUnsent(serial, keep.takeLast(HISTORY_MIN))
    }

    private fun sentOf(
        state: LvState,
        serial: String,
    ) = SentRanges.expand(
        state.sensors
            .firstOrNull { it.serial == serial }
            ?.sent
            .orEmpty(),
    )

    /**
     * Since when (epoch s) [kept] has glucose that goes up only if the person asks: from before the switch-on, or another phone
     * may have sent it. First what the sensor told since this phone's first scan of it ([scanned], if not noted yet), and once
     * that went or there is none, what it told before. Null = none.
     */
    fun earlier(
        kept: LvUnsent,
        state: LvState,
        scanned: Long,
    ): Long? {
        val current = waits(kept, state, scanned)
        val first = state.sensors.firstOrNull { it.serial == kept.serial }?.scannedS ?: scanned
        val here = current.filter { it.epochSec + LvOwn.TOLD_S > first } + kept.rests.flatMap { waits(it, state, 0) }
        return here.ifEmpty { current }.minOfOrNull { it.epochSec }
    }

    /**
     * Since when (epoch s) all glucose goes up by itself: the switch-on, or after the newest that waits for the person's word if
     * that is later (another phone had the sensor meanwhile). 0 = glucose is off.
     */
    fun goesUpFrom(
        kept: LvUnsent,
        state: LvState,
        scanned: Long,
    ): Long {
        if (state.glucoseFrom <= 0) return 0
        val waiting = waits(kept, state, scanned) + kept.rests.flatMap { waits(it, state, 0) }
        val newest = waiting.maxOfOrNull { it.epochSec }?.takeIf { it >= state.glucoseFrom } ?: return state.glucoseFrom
        return newest + SLOT_MIN * 60
    }

    private fun waits(
        kept: LvUnsent,
        state: LvState,
        scanned: Long,
    ) = LvOwn.of(state, kept.serial, scanned).let { own -> kept.history.filter { it !in own } }

    /**
     * The first 5-minute value of a sensor that started at [start], of its [own] and between its minutes [first] and [newest],
     * that LibreView hasn't got and [held] hasn't either: only the sensor still has it. [none]: those it was asked for and
     * hadn't. Null = nothing is missing.
     */
    fun lacking(
        state: LvSensorState?,
        held: Collection<LvGlucose>,
        start: Long,
        own: LvOwn,
        first: Int,
        newest: Int,
        none: Set<Long>,
    ): Int? {
        val here = SentRanges.expand(state?.sent.orEmpty())
        held.forEach { here += it.lifeCount.toLong() }
        return (maxOf(1, (first + SLOT_MIN - 1) / SLOT_MIN) * SLOT_MIN..newest step SLOT_MIN)
            .firstOrNull { it.toLong() !in here && it.toLong() !in none && LvGlucose(it, 0, start + 60L * (it + 1)) in own }
    }

    /**
     * [state] with this phone's scan of the sensor in use ([scanned]) noted at [nowS]: its first scan stays the one that counts
     * ([LvOwn]). Not known (0: scanned with a version that didn't keep it) is noted too: a later scan isn't the first then
     * either. A moment later than now is of a clock that was wrong then: now. Unless LibreView took something more than a day
     * later than now: then it is wrong now (a phone that starts months back), and to move a moment would send what another
     * phone sent.
     */
    fun noted(
        state: LvState,
        serial: String?,
        scanned: Long,
        nowS: Long,
    ): LvState {
        val latest = if (state.lastOkMs - nowS * 1000 > 24 * 3600_000L) Long.MAX_VALUE else nowS
        val known = state.sensors.map { it.copy(scannedS = minOf(it.scannedS, latest)) }
        val isNew = serial != null && known.none { it.serial == serial }
        return state.copy(
            aloneFrom = minOf(state.aloneFrom, latest),
            sensors = if (isNew) (listOf(LvSensorState(serial, scannedS = minOf(scanned, nowS))) + known).take(SENSORS) else known,
        )
    }

    /**
     * What to keep now that [now] is what the sensor in use has unsent and [kept] what was kept so far: of the sensors
     * before it, what LibreView still lacks of its time here stays too, for as long as a new entry would go up ([WINDOW_S]).
     * A start that isn't known (kept by a version that didn't write it, up to 0.28.1) is told by a value's time and minute.
     */
    fun keep(
        kept: LvUnsent,
        serial: String?,
        now: LvUnsent,
        state: LvState,
        nowS: Long,
    ): LvUnsent {
        val rests =
            (listOf(kept) + kept.rests)
                .filter { it.serial.isNotEmpty() && it.serial != serial }
                .mapNotNull { l ->
                    val first = state.sensors.firstOrNull { it.serial == l.serial }?.scannedS ?: 0
                    val here = l.history.filter { it.epochSec + LvOwn.TOLD_S > first && it.epochSec > nowS - WINDOW_S }
                    val start = l.start.takeIf { it > 0 } ?: l.history.lastOrNull()?.let { it.epochSec - 60L * (it.lifeCount + 1) }
                    unsent(l.serial, here, state)
                        .copy(start = start ?: 0, wearMin = l.wearMin)
                        .takeIf { it.history.isNotEmpty() && it.start > 0 }
                }
        return now.copy(before = rests.take(SENSORS - 1).foldRight(null as LvUnsent?) { l, older -> l.copy(before = older) })
    }

    /** The sensors' state after LibreView accepted [s]: the last [SENSORS], each one's life counts of [HISTORY_MIN]. */
    fun sentSensor(
        sensors: List<LvSensorState>,
        s: LvSensor,
    ): List<LvSensorState> {
        val old = sensors.firstOrNull { it.serial == s.serial } ?: LvSensorState(s.serial)
        val all = SentRanges.expand(old.sent).apply { addAll(s.history.map { it.lifeCount.toLong() }) }
        val newest = maxOf(all.lastOrNull() ?: 0L, s.current?.lifeCount?.toLong() ?: 0L)
        val kept = all.tailSet(newest - HISTORY_MIN)
        val updated =
            old.copy(
                sent = SentRanges.ranges(kept),
                lastCurrent = maxOf(old.lastCurrent, s.current?.lifeCount ?: -1),
                startSent = old.startSent || s.sendStart,
                refusals = 0,
                restAfterMs = 0,
            )
        return (listOf(updated) + sensors.filter { it.serial != s.serial }).take(SENSORS)
    }

    /** [serial]'s registration failed again: tried again at [retryAtMs] of the new count (the caller's backoff). */
    fun registrationFailed(
        sensors: List<LvSensorState>,
        serial: String,
        retryAtMs: (failures: Int) -> Long,
    ): List<LvSensorState> {
        val old = sensors.firstOrNull { it.serial == serial } ?: LvSensorState(serial)
        val n = old.registerFailures + 1
        val failed = old.copy(registerFailures = n, registerAfterMs = retryAtMs(n))
        return (listOf(failed) + sensors.filter { it.serial != serial }).take(SENSORS)
    }

    /**
     * LibreView refused what [serial], a sensor before the one in use, had left: tried again after a quarter of an hour, then
     * ever more seldom, down to once a day (each try registers it, and then the one in use, again).
     */
    fun restRefused(
        sensors: List<LvSensorState>,
        serial: String,
        nowMs: Long,
    ): List<LvSensorState> {
        val old = sensors.firstOrNull { it.serial == serial } ?: LvSensorState(serial)
        val n = old.refusals + 1
        val again = nowMs + UploadBackoff.ms(n, 15 * 60_000L, 24 * 3600_000L, Random)
        return (listOf(old.copy(refusals = n, restAfterMs = again)) + sensors.filter { it.serial != serial }).take(SENSORS)
    }

    /**
     * The phone has glucose this much newer than LibreView's newest: a stall worth telling the person about (the
     * 5-minute history trails the live reading by ~16 min, plus one upload interval, normally).
     */
    const val BEHIND_S = 2 * 3600L

    /**
     * Since when LibreView lacks the glucose the phone has (epoch s: the newest it got [upToS], or the moment glucose
     * was switched on [from]), once the phone's newest reading [latestS] is more than [BEHIND_S] (or two upload
     * intervals, [intervalMin]) past it; else null. Whatever the reason: a sensor LibreView doesn't register, readings
     * that can't go up (Juggluco, another family), an upload that keeps failing. No readings (no sensor, warm-up) are
     * never behind; glucose off ([from] 0) neither.
     */
    fun behind(
        latestS: Long?,
        upToS: Long,
        from: Long,
        intervalMin: Double,
    ): Long? {
        if (from <= 0 || latestS == null) return null
        val since = maxOf(upToS, from)
        val limit = maxOf(BEHIND_S, (2 * intervalMin * 60).toLong())
        return since.takeIf { latestS - it > limit }
    }

    /** LibreView registered [serial]. It has one sensor in use per account, the last one registered: any other has to be again. */
    fun registered(
        sensors: List<LvSensorState>,
        serial: String,
    ): List<LvSensorState> {
        val old = sensors.firstOrNull { it.serial == serial } ?: LvSensorState(serial)
        val others = sensors.filter { it.serial != serial }.map { it.copy(registered = false) }
        return (listOf(old.copy(registered = true, registerFailures = 0, registerAfterMs = 0)) + others).take(SENSORS)
    }
}
