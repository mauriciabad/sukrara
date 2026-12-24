// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.notifications.AppCheck

/** What of the Dexcom app is in the notification shade now. */
enum class DexcomShowing(
    val id: String,
) {
    /** A post with the glucose's view. */
    Glucose("glucose"),

    /** Only other posts of it (*Dexcom app is running*). */
    Other("other"),

    None("none"),
}

/**
 * A number that repeats, for the words ([DexcomHealth.Unchanged]): [steady] = it can be a steady glucose; [bound] = the app says
 * LOW or HIGH, the number that stands for it.
 */
data class DexcomRepeats(
    val steady: Boolean = true,
    val bound: UndatedNumber? = null,
)

/** How reading a Dexcom app's notification is going (contracts/sources/dexcom-app/health.json `state`). */
enum class DexcomHealth(
    val id: String,
    /** What followers get when nothing else applies (contracts/sources/status.json `st`). */
    private val st: String,
) {
    /** Sukrara can't read notifications. */
    AccessNeeded("accessNeeded", "dexcomAccess"),

    /** None of the apps it reads is on this phone. */
    AppMissing("appMissing", "dexcomMissing"),

    /** The app updated and Sukrara's check of it failed. */
    AppChanged("appChanged", "dexcomChanged"),

    /** It shows notifications, none with the glucose. */
    QuickGlanceOff("quickGlanceOff", "dexcomQuiet"),

    /** It shows no notification. */
    NotPosting("notPosting", "dexcomQuiet"),

    /** Two posts in a row Sukrara couldn't read. */
    NotRecognised("notRecognised", "dexcomChanged"),

    WarmingUp("warmingUp", "warmingUp"),

    /** The sensor's time is over, or it failed. */
    SensorEnded("sensorEnded", "ended"),

    /** The app has no glucose now. */
    NoReading("noReading", "noNewReadings"),

    /** No reading yet, or the number shown is of unknown age. */
    Waiting("waiting", "connecting"),

    /** The last reading's number for longer than the sensor takes to bring the next: steady, or out of range. */
    Unchanged("unchanged", "late"),

    Live("live", "live"),
    ;

    /**
     * What the phone knows (health.json `facts`): what the app is [showing] and for how long; the state of the newest glucose
     * post Sukrara could read ([last], null = none; one it refused only counts in [refusedInARow]), its number ([mgdl]), [reason]
     * and arrow (null = none); the newest post's age ([postS]) and the newest reading's ([readingS], null = none since the app was
     * chosen); [heldS] = the age of the number shown when it is one of unknown age ([DexcomReadings.holding]), null = it is the
     * last reading's. Ages in seconds.
     */
    data class Facts(
        val access: Boolean,
        val installed: Boolean,
        val check: AppCheck,
        val showing: DexcomShowing,
        val showingForS: Long,
        val refusedInARow: Int,
        val last: DexcomState?,
        val mgdl: Int?,
        val arrow: Int?,
        val reason: DexcomReason?,
        val postS: Long?,
        val readingS: Long?,
        val heldS: Long?,
    )

    /** Which number an app that still posts shows without bringing a reading (health.json `shown`). */
    enum class Shown(
        val id: String,
    ) {
        /** The last reading's, with a flat arrow: it can be a steady glucose. */
        Steady("steady"),

        /** The last reading's, and it can't: LOW, HIGH, or another arrow (1 mg/dL a minute moves any number between two readings). */
        Old("old"),

        /** One of unknown age. */
        Held("held"),
    }

    companion object {
        /** The last reading's number for longer than this: the next one is late. */
        const val STEADY_AFTER_S = 360L

        /** The app gets this long to put its notification up again. */
        const val QUIET_AFTER_S = 60L

        /** The second reading missed: no longer only late. */
        const val LATE_AFTER_S = 600L

        /** How long a post of the glucose counts as a sign that the app works. */
        const val ALIVE_S = DexcomReadings.ALIVE_S

        /** A held number from here up is a low by nobody's rules (settings.json `thresholdLow`'s highest). */
        const val LOW_BELOW = 120

        /** The state, first match. */
        fun of(f: Facts): DexcomHealth =
            when {
                !f.access -> {
                    AccessNeeded
                }

                !f.installed -> {
                    AppMissing
                }

                f.check == AppCheck.Failed -> {
                    AppChanged
                }

                f.showing != DexcomShowing.Glucose && f.showingForS >= QUIET_AFTER_S -> {
                    if (f.showing == DexcomShowing.Other) QuickGlanceOff else NotPosting
                }

                f.refusedInARow >= 2 -> {
                    NotRecognised
                }

                f.last == DexcomState.NoValue -> {
                    when (f.reason) {
                        DexcomReason.WarmingUp -> WarmingUp
                        DexcomReason.SensorEnded, DexcomReason.SensorFailed -> SensorEnded
                        else -> NoReading
                    }
                }

                f.readingS == null || f.heldS != null -> {
                    Waiting
                }

                f.readingS > STEADY_AFTER_S -> {
                    Unchanged
                }

                else -> {
                    Live
                }
            }

        /**
         * The number an app that keeps posting shows without a new reading, null = nothing of it. [Shown.Steady] makes the *No
         * data* alert wait (alerts SPEC §1 "The same number"), and with any of them the alert of a low goes on ("A low that
         * lasts"). The alert engine may believe it until the last post + [ALIVE_S].
         */
        fun shown(f: Facts): Shown? {
            if (f.last?.glucose != true || f.postS == null || f.postS > ALIVE_S) return null
            return when (of(f)) {
                Waiting -> Shown.Held.takeIf { f.heldS != null }
                Unchanged -> if (f.last == DexcomState.Value && f.arrow == 0) Shown.Steady else Shown.Old
                else -> null
            }
        }

        /** What a wearer's phone tells followers (contracts/sources/status.json `st`). */
        fun status(f: Facts): String {
            val state = of(f)
            val shown = shown(f)
            return when {
                // at once: a follower's own No data may be set to 10 min, or less
                shown == Shown.Steady -> "dexcomSame"

                shown == Shown.Old -> "dexcomOld"

                // they have this number from an alert event: before it is 15 min old they hear that it is still shown
                shown == Shown.Held && (f.heldS ?: 0L) > STEADY_AFTER_S && f.mgdl != null && f.mgdl < LOW_BELOW -> "dexcomUnsure"

                (state == Unchanged || state == Waiting) && (f.readingS ?: 0L) > LATE_AFTER_S -> NoReading.st

                else -> state.st
            }
        }
    }
}
