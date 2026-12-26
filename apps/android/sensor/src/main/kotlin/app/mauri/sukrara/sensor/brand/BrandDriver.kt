// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.brand

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.SensorStart
import app.mauri.sukrara.sensor.ble.BleLink
import app.mauri.sukrara.sensor.ble.FailReason
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.NoValueReason
import app.mauri.sukrara.sensor.ble.SensorDriver
import app.mauri.sukrara.sensor.ble.SensorEvents
import app.mauri.sukrara.sensor.pairing.Pairing
import java.time.Instant
import java.util.UUID

/** What a scan saw of a device. [bonded]: this phone already has a Bluetooth bond with it. */
internal data class Advert(
    val address: String,
    val name: String? = null,
    val serviceUuids: List<UUID> = emptyList(),
    val bonded: Boolean = false,
)

/** One scan filter: a service the device advertises and/or its exact name (Android's `ScanFilter`). */
internal data class ScanSpec(val service: UUID? = null, val name: String? = null)

/**
 * What the scanned families (Dexcom G7 / G6, Accu-Chek SmartGuide, Aidex X) share on top of [SensorDriver]: how they
 * are found ([scan], [matches]), the session start, the reading rules and the ways a session stops. None of them was
 * ever tested on a real sensor: the decoding is pinned by open-source recorded frames.
 *
 * Reading rules (the person acts on these values):
 * - a value is only ever the sensor's own number, in its [validMgdl] range; below it the reading is the flagged LO,
 *   above it HI ([Reading.lo] / [Reading.hi]: the card says "LO" / "HI", the alerts treat it as beyond every
 *   threshold), never a made-up number; 0 (no number at all) is no value;
 * - its time comes from the sensor's own count and its start on the phone's clock ([SensorStart]: right again after that
 *   clock is changed); one in the future is dropped, one older than [LIVE_S] is history (never the current value the
 *   alerts read).
 */
internal abstract class BrandDriver(
    protected val pairing: Pairing,
    protected val events: SensorEvents,
    private val clockMs: () -> Long,
    elapsedMs: () -> Long,
    protected val log: (String) -> Unit,
) : SensorDriver {
    val profile: SensorProfile get() = pairing.profile

    /** What the scanner filters on (never an unfiltered scan). */
    abstract val scan: List<ScanSpec>

    /** Should the source connect to this device? */
    abstract fun matches(advert: Advert): Boolean

    /** [matches], and not a device this pairing skips ([Pairing.skipAddresses]: an old sensor; [Pairing.strangers]). */
    fun accepts(advert: Advert): Boolean =
        advert.address.uppercase().let { it !in pairing.skipAddresses && it !in pairing.strangers } && matches(advert)

    /** How the pairing fails when the one rescan after a stranger's device ([refusedByDevice]) finds no other. */
    open val strangerFailure: FailReason get() = FailReason.WrongId

    /** A scan result that passed [scan], before [matches]: [record] is the raw advertising data (Aidex X carries values). */
    open fun onAdvertisement(
        advert: Advert,
        record: ByteArray,
    ) {}

    /** The range the family's sensor reports numbers in (mg/dL). */
    protected open val validMgdl: IntRange = 39..501

    /**
     * Numbers that are a measurement at all: outside, the field holds a code or garbage, not glucose (no value, never
     * a LO / HI that would sound the very low alarm). Inside but outside [validMgdl]: LO / HI.
     */
    protected open val plausibleMgdl: IntRange = 1..Int.MAX_VALUE

    protected var link: BleLink? = null

    private val start = SensorStart(pairing.startEpoch, clockMs, elapsedMs) { events.onSessionStart(it) }

    /** The session start (epoch s) on the phone's clock as it runs now; null until the sensor said. */
    protected val knownStart: Long? get() = start.epochS

    /** Epoch seconds. */
    protected fun now() = clockMs() / 1000

    /**
     * The sensor's session start (epoch s): it says that its session has run for [ageS] now, [wholeMinutes] = in whole
     * minutes ([SensorStart.says]). Reported when it is new or moved.
     */
    protected fun sessionStart(
        ageS: Long,
        wholeMinutes: Boolean = false,
    ): Long = start.says(ageS, lateS = if (wholeMinutes) 60 else 0)

    /** When the value of the session's minute [minute], maybe a stored one, was measured (epoch s; [SensorStart.measured]). */
    protected fun timeOf(minute: Int): Long = start.measured(minute * 60L) + minute * 60L

    /**
     * The same for a sensor that answers with its last value again when it has no new one ([SensorStart.answered]): that one
     * keeps its time instead of looking current; null = not known yet. [polled]: the answer to this phone's question.
     */
    protected fun timeOfAnswer(
        minute: Int,
        polled: Boolean,
    ): Long? = start.answered(minute * 60L, polled)?.plus(minute * 60L)

    /** A value from the sensor measured at [epochSec]: live when recent, else history; out of range → LO / HI. */
    protected fun reading(
        epochSec: Long,
        mgdl: Int,
        rate: Double?,
    ) {
        val r = toReading(epochSec, mgdl, rate) ?: return events.onStatus(LinkStatus.NoValue(NoValueReason.Missing))
        deliver(r)
    }

    /** The sensor's own "below / above my range" flag at [epochSec] (no number): a LO / HI reading. */
    protected fun outOfRange(
        epochSec: Long,
        high: Boolean,
    ) {
        val t = Instant.ofEpochSecond(epochSec)
        deliver(if (high) Reading.hi(t, profile.source) else Reading.lo(t, profile.source))
    }

    private fun deliver(r: Reading) {
        val now = now()
        val epochSec = r.t.epochSecond
        if (epochSec > now + FUTURE_SLACK_S) return log("dropping a reading ${epochSec - now} s in the future")
        if (now - epochSec <= LIVE_S) {
            events.onStatus(LinkStatus.Live)
            events.onReading(r)
        } else {
            events.onHistory(listOf(r))
        }
    }

    /**
     * Stored values (backfill): history only, numbers in [validMgdl] (a stored record carries no LO / HI flag of its
     * own, so an out-of-range number there is left out rather than guessed into one).
     */
    protected fun history(values: List<Triple<Long, Int, Double?>>) {
        val now = now()
        val ok =
            values
                .filter { (t, mgdl, _) -> shown(mgdl) && t <= now + FUTURE_SLACK_S }
                .map { (t, mgdl, rate) -> Reading(Instant.ofEpochSecond(t), mgdl, rate, profile.source) }
        if (ok.isNotEmpty()) events.onHistory(ok)
    }

    /** A number shown as itself: in the family's range and in the shown range ([GlucoseRange]). */
    private fun shown(mgdl: Int) = mgdl in validMgdl && !GlucoseRange.isLo(mgdl) && !GlucoseRange.isHi(mgdl)

    /**
     * The sensor's number as a reading: below [validMgdl] or the shown range the flagged LO, above them HI (always
     * 39 / 401 without a rate, whatever the family's range); outside [plausibleMgdl] none.
     */
    private fun toReading(
        epochSec: Long,
        mgdl: Int,
        rate: Double?,
    ): Reading? {
        val t = Instant.ofEpochSecond(epochSec)
        return when {
            mgdl !in plausibleMgdl -> null
            mgdl < validMgdl.first || GlucoseRange.isLo(mgdl) -> Reading.lo(t, profile.source)
            mgdl > validMgdl.last || GlucoseRange.isHi(mgdl) -> Reading.hi(t, profile.source)
            else -> Reading(t, mgdl, rate, profile.source)
        }
    }

    /** The sensor said its session is over for good: no more connections until a new sensor is paired. */
    protected fun ended(why: String) {
        log("sensor ended ($why): not reconnecting")
        events.onSensorEnded(pairing.label)
        events.onEndedForGood(pairing.label)
        link?.close()
        events.onStatus(LinkStatus.SensorEnded)
    }

    /** Something the person has to fix (wrong id, refused PIN): give the device up, say why. */
    protected fun fail(
        reason: FailReason,
        why: String,
    ) {
        log("sensor: $why")
        link?.close()
        events.onStatus(LinkStatus.Failed(reason))
    }

    /**
     * The device refused this pairing's id / PIN ([reason]). Before the pairing ever reached its sensor (no session start
     * known) the first such device may be someone else's that the scan found first: it is skipped and the scan runs once
     * more ([SensorEvents.onStranger]); otherwise, or the second time, the pairing fails for good.
     */
    protected fun refusedByDevice(
        reason: FailReason,
        why: String,
    ) {
        if (pairing.startEpoch > 0 || pairing.strangers.isNotEmpty()) return fail(reason, why)
        log("sensor: $why: maybe another person's sensor, skipping it and scanning once more")
        link?.close()
        events.onStranger()
    }

    /** This device isn't the pairing's sensor (an old one the scan found first): close, the source skips it. */
    protected fun wrongDevice(why: String) {
        log("sensor: not this pairing's sensor ($why): skipping it")
        link?.close()
        events.onWrongDevice()
    }

    /** A transient problem: drop the connection, the transport reconnects. */
    protected fun retry(why: String) {
        log("sensor: $why")
        events.onStatus(LinkStatus.Reconnecting(why))
        link?.disconnect()
    }

    override fun onLinkFailed(why: String) = retry(why)

    companion object {
        /** A reading at most this old (s) is the current value; older ones are history. */
        const val LIVE_S = 180L

        /** A reading this far ahead of the phone's clock (s) is still accepted (clock skew); further is dropped. More than [SensorStart.JITTER_S]. */
        const val FUTURE_SLACK_S = 60L
    }
}
