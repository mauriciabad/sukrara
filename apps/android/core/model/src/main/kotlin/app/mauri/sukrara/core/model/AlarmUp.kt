// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/**
 * An alert that is up on this phone now, in the words of its notification: what an alarm's page over the lock screen shows
 * (#368). One the person swiped away isn't up until it rings again.
 */
data class AlarmUp(
    /** The alert's contract id, or [SENSOR_ENDED]. */
    val kind: String,
    val title: String,
    /** What the card beside it doesn't say (why no readings come); null = the card says it all. */
    val body: String? = null,
    /** The followed person, null on the wearer's phone. */
    val who: String? = null,
    /** It rings *Like an alarm*: only such an alert opens the page and keeps it open. */
    val alarm: Boolean = true,
    /** This phone can log what answers it (*Treatment*). */
    val treatment: Boolean = false,
    /** Its title names the value's range (a level alert), so the card doesn't say it again. */
    val rangeSaid: Boolean = false,
) {
    /** *Sensor ended* has nothing to mute: it rings once for each stop. */
    val mutes: Boolean get() = kind != SENSOR_ENDED

    companion object {
        /** *Sensor ended* on a phone that follows (SPEC §10), which is no alert kind. */
        const val SENSOR_ENDED = "sensor_ended"
    }
}
