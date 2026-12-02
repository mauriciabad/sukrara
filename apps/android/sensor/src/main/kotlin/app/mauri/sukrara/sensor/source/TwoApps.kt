// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.source

import app.mauri.sukrara.sensor.SensorProfile
import kotlinx.coroutines.flow.Flow

/**
 * Two apps on one sensor (docs/44 "The way back"): another app on this phone keeps a Bluetooth connection to the
 * sensor Sukrara reads (the Libre app never force-stopped after a takeover, Juggluco). With the same account both
 * apps' keys work, so the sensor accepts both and drops both every minute: nobody gets readings (the owner's Pixel,
 * 2026-12-02). Sukrara notices it, steps back and asks the person which app keeps the sensor; it never fights again.
 *
 * The rules, pure and clock-driven (`TwoAppsWatchTest`):
 * 1. **Trigger**: [FAILED_SESSIONS] sessions in a row that end without a reading ([ended]): a connection that drops
 *    before any glucose. Warm-up, a message without a value and an ended sensor explain a quiet session ([explained]).
 *    Or monitoring starting while a reader app is installed and not force-stopped (the source's start probe).
 * 2. **Probe**: Sukrara closes its own connection for up to [PROBE_MS] (the Libre 3 opens its link once a minute) and
 *    asks Android every [POLL_MS] whether the sensor's link is up ([LinkProbe]); any link up without Sukrara = another
 *    app on this phone holds it. Nothing seen ([probedQuiet]): Sukrara reconnects as before, and probes again only
 *    after [PROBE_GAP_MS] (radio trouble must not pause it every few minutes).
 * 3. **Yield**: Sukrara stays off the link while another app holds it ([yielding]); it reconnects once the link stays
 *    down [FREE_AFTER_MS] (that app stopped or was removed), or at once after *Keep it in Sukrara* or a new pairing.
 *    The no-data alert keeps ringing meanwhile, with the reason: never a silent stop.
 */
internal class TwoAppsWatch {
    companion object {
        const val FAILED_SESSIONS = 2
        const val PROBE_MS = 80_000L
        const val POLL_MS = 10_000L
        const val FREE_AFTER_MS = 3 * 60_000L
        const val PROBE_GAP_MS = 10 * 60_000L
    }

    private var open = false
    private var read = false
    private var explainedNow = false
    private var failed = 0
    private var lastQuietProbe: Long? = null

    /** Sukrara stays off the link: another app on this phone holds it. */
    var yielding = false
        private set

    /** Sessions in a row that ended without a reading (for the log). */
    val failedInRow: Int get() = failed

    /** A connection to the sensor is up (its services are being discovered). */
    fun connected() {
        open = true
        read = false
        explainedNow = false
    }

    fun reading() {
        read = true
        failed = 0
    }

    /** The sensor said why it sends nothing (warming up, no value, ended, waiting for the vendor's app). */
    fun explained() {
        explainedNow = true
    }

    /** The open session ended; true = probe the link now. */
    fun ended(nowMs: Long): Boolean {
        if (!open) return false
        open = false
        if (read || explainedNow) {
            failed = 0
            return false
        }
        failed++
        if (failed < FAILED_SESSIONS) return false
        val last = lastQuietProbe
        return last == null || nowMs - last >= PROBE_GAP_MS
    }

    /** The probe saw no link without Sukrara: reconnect, no new probe for [PROBE_GAP_MS]. */
    fun probedQuiet(nowMs: Long) {
        lastQuietProbe = nowMs
        failed = 0
    }

    /** The probe saw another app's link: step back. */
    fun probedHeld() {
        failed = 0
        yielding = true
    }

    /** The link stayed down long enough, *Keep it in Sukrara*: connect again. */
    fun free() {
        yielding = false
        failed = 0
    }
}

/** What a probe saw of the sensor's link while Sukrara is off it (times in ms). */
internal class LinkSeen(private val sinceMs: Long) {
    var lastUpMs: Long? = null
        private set

    fun up(nowMs: Long) {
        lastUpMs = nowMs
    }

    /** Some link was up since the probe started: another app holds the sensor. */
    val any: Boolean get() = lastUpMs != null

    /** No link for [TwoAppsWatch.FREE_AFTER_MS]: the other app let go. */
    fun free(nowMs: Long): Boolean = nowMs - (lastUpMs ?: sinceMs) >= TwoAppsWatch.FREE_AFTER_MS
}

/**
 * What Android says about the sensor's Bluetooth link, whatever app holds it (`BluetoothManager.getConnectionState` and
 * `ACTION_ACL_CONNECTED`: "the connection state of the local Bluetooth adapter", not of one app). Read only while
 * Sukrara's own connection is closed, so any link up is another app's. Unverified on a real phone with two apps: every
 * answer is logged (`Sukrara.sensor`, "two apps: …").
 */
internal interface LinkProbe {
    /** Whether the link to [address] is up now; null = Android doesn't say (no permission, no adapter). */
    fun connected(address: String): Boolean?

    /** One item per new link to [address] while collected. */
    fun linkUps(address: String): Flow<Unit>

    object None : LinkProbe {
        override fun connected(address: String): Boolean? = null

        override fun linkUps(address: String): Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()
    }
}

/** The families whose sensor Sukrara holds a session with (two apps fight over it); never the G7, read along. */
internal val SensorProfile.holdsSession: Boolean
    get() = this != SensorProfile.DexcomG7 && this != SensorProfile.DexcomG7Long && this != SensorProfile.Juggluco

/**
 * The apps on a phone that read a sensor over Bluetooth by themselves (each needs a `<queries>` entry: the official
 * ones in `:feature:sensor`, Juggluco's and xDrip+'s in `:core:designsystem`; package lists checked on Google Play,
 * 2026-12-02).
 */
object ReaderApps {
    /** The FreeStyle Libre 3 app (regional builds). */
    val LIBRE_3 =
        listOf("", ".us", ".ca", ".de", ".gb", ".fr", ".it", ".es", ".nl", ".be", ".lu", ".at", ".ch", ".dk", ".se", ".no", ".fi", ".au")
            .map { "com.freestylelibre3.app$it" }

    /** *Libre by Abbott*, the new Libre app (2025): one build per country. */
    val LIBRE =
        listOf("us", "de", "fr", "it", "es", "nl", "be", "lu", "at", "dk", "se", "no", "fi", "au", "nz")
            .map { "com.abbott.adc.freestyle.libre.$it" }

    /** FreeStyle LibreLink (Libre 1 / 2 / 2 Plus / 3 in some countries). */
    val LIBRELINK =
        listOf("", ".us", ".de", ".gb", ".fr", ".it", ".es", ".nl", ".be", ".lu", ".at", ".ch", ".dk", ".se", ".no", ".fi", ".au", ".nz")
            .map { "com.freestylelibre.app$it" } + "com.librelink.app"

    /** Abbott's apps that read a Libre sensor. */
    val OFFICIAL = LIBRE_3 + LIBRE + LIBRELINK

    const val JUGGLUCO = "tk.glucodata"
    const val XDRIP = "com.eveningoutpost.dexdrip"

    /** Every app that may hold the sensor's link. */
    val ALL = OFFICIAL + JUGGLUCO + XDRIP
}
