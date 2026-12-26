// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.time.Duration
import java.time.Instant

/**
 * What the followed person's phone last said about its source (PROTOCOL-v2 "Source status", contracts/sources/
 * status.json): [src] where its glucose comes from (a sources.json id), [st] how that is going, [sensor] the sensor
 * family when the phone reads it itself, [until] LibreView's maintenance end, [every] the most seconds to its next sign
 * of life, [at] when it said it. Values a newer wearer may send are kept as sent and read as unknown.
 */
data class WearerSource(
    val src: String,
    val st: String,
    val sensor: String? = null,
    val until: Instant? = null,
    val every: Long = 300,
    val at: Instant,
) {
    /** The source brings readings (status.json `fine`), or the state is one this app doesn't know. */
    val fine: Boolean get() = st in FINE || st !in STATES

    /** The source the follower can name (status.json `sources`), null = one this app doesn't know. */
    val kind: SourceKind? get() = SourceKind.of(src)?.takeIf { it in SHARED }

    /** The phone is connected at [now]: [heardAt] (its newest reading or status) within `2 × every + 120` s. */
    fun connected(
        heardAt: Instant?,
        now: Instant,
    ): Boolean = Companion.connected(heardAt, every, now)

    /**
     * Until when what this status says of the sensor stands, as a moment a computer's No data can count from (alerts SPEC §1 "A source
     * that must be asked"): for as long as the phone counts as connected, less [quietS], the silence No data itself allows.
     */
    fun saidAt(quietS: Long): Instant = at.plusSeconds(maxOf(0, 2 * every.coerceIn(60L, 3600L) + 120 - quietS))

    companion object {
        /** The sources a wearer shares from (status.json `sources`). */
        val SHARED = SourceKind.entries.filter { it.firstHand }.toSet()

        val FINE = setOf("live", "late", "connecting", "warmingUp")

        /** Every `st` of status.json `states` (`StatusContractTest`). */
        val STATES =
            FINE +
                setOf(
                    "noReadings",
                    "bluetoothOff",
                    "twoApps",
                    "scanNeeded",
                    "pairAgain",
                    "needsThem",
                    "ended",
                    "noSensor",
                    "monitoringStopped",
                    "clockBehind",
                    "appMissing",
                    "appUnreachable",
                    "appRefused",
                    "noNewReadings",
                    "offline",
                    "unreachable",
                    "signedOut",
                    "rateLimited",
                    "actionNeeded",
                    "notShared",
                    "stopped",
                    "maintenance",
                    "notificationAccess",
                    "pumpOutOfRange",
                    "pumpAppQuiet",
                    "pumpAppChanged",
                    "dexcomAccess",
                    "dexcomMissing",
                    "dexcomQuiet",
                    "dexcomChanged",
                )

        /** The sensor families a follower names (status.json `sensors`: brand names, the same in every language). */
        val SENSORS =
            mapOf(
                "libre3" to "FreeStyle Libre 3",
                "dexcom-g7" to "Dexcom G7",
                "dexcom-g6" to "Dexcom G6",
                "accu-chek-smartguide" to "Accu-Chek SmartGuide",
                "aidex-x" to "AiDEX X",
            )

        private const val GRACE = 120L

        /** status.json `connected`: heard within `2 × every + 120` s, [every] clamped to 60..3600 (missing = 300). */
        fun connected(
            heardAt: Instant?,
            every: Long?,
            now: Instant,
        ): Boolean {
            if (heardAt == null) return false
            val e = (every ?: 300L).coerceIn(60L, 3600L)
            return Duration.between(heardAt, now).seconds <= 2 * e + GRACE
        }
    }
}
