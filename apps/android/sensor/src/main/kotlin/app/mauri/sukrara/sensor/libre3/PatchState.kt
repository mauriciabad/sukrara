// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.libre3

/**
 * The Libre 3 patch state (BLE patch status byte 7, NFC patch info byte 14) and when to give up on a sensor.
 * Values as in DiaBLE / Juggluco (`appcurve.cpp`: state > 4 = "stopped working"): 1 storage (never started),
 * 2 insertion detection, 3 insertion failed, 4 paired / running, 5 expired, 6 terminated, 7 error, 8 error terminated.
 *
 * Seen 2026-10-18 on the owner's Libre 3 Plus at its end: `state=5 currentLifeCount=21635`, then no glucose — without
 * this rule the link reconnects every 2 minutes for ever.
 */
internal object PatchState {
    const val NEVER_STARTED = 1
    const val EXPIRED = 5

    /** A sensor this far past its wear length that never said it expired and sends nothing isn't waited for (min). */
    const val GIVE_UP_MIN = 12 * 60

    /**
     * The sensor says it has ended: an expired, terminated or error state. Its life count past the wear length doesn't: a
     * Libre 3 Plus goes on sending for minutes in state 4 (#343: 12 and 35 min on the owner's).
     */
    fun ended(state: Int): Boolean = state >= EXPIRED

    /**
     * Stop connecting at once: terminated or error states never send glucose again. An expired sensor (5) gets one glucose
     * wait first.
     */
    fun stopNow(state: Int): Boolean = state > EXPIRED

    /** No glucose came after authorizing, and none is worth reconnecting for: [GIVE_UP_MIN] past the wear length. */
    fun giveUp(lifeCount: Int, wearMin: Int): Boolean = wearMin > 0 && lifeCount >= wearMin + GIVE_UP_MIN
}
