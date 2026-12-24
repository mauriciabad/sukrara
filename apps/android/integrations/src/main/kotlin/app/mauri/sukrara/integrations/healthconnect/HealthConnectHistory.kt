// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportSource
import java.time.Duration
import java.time.Instant
import kotlin.math.floor

/** One glucose record another app (or Sukrara) saved in Health Connect. */
data class HcRecord(
    val t: Instant,
    /** The app that saved it (Health Connect's data origin). */
    val app: String,
    val mmol: Double,
    /** `BloodGlucoseRecord.SpecimenSource`: 0 not said, 1 interstitial fluid, the rest a fingerstick or a lab's. */
    val specimen: Int,
    /** `Metadata.RECORDING_METHOD_*`: 3 = typed by hand. */
    val method: Int,
)

/** What an app's glucose in Health Connect is to Import history. */
enum class HcKind {
    /** Sukrara's own, from this phone or the one before: offered. */
    Own,

    /** A sensor's: offered. */
    Sensor,

    /** Under [HealthConnectHistory.MIN_READINGS] of a sensor's readings: too few to tell yet, greyed. */
    Few,

    /** A sensor's without its lows and highs ([HealthConnectHistory.CLIPPED]): greyed. */
    Clipped,

    /** Fingersticks, typed values, or too far apart: greyed. */
    Other,
    ;

    /** The person may turn it on. Never on by itself: nothing says whose glucose it is. */
    val offered: Boolean get() = this == Own || this == Sensor
}

/** An app that saved glucose in Health Connect: how many of a sensor's readings, the first and the last. */
data class HcApp(
    val app: String,
    val kind: HcKind,
    val readings: Int,
    val first: Instant?,
    val last: Instant?,
)

/** What Health Connect lets Sukrara do now. */
data class HcPermissions(
    val available: Boolean,
    val write: Boolean = false,
    val read: Boolean = false,
    /** *Access past data*: older than 30 days before Sukrara was first allowed. */
    val history: Boolean = false,
)

/** What the import's page shows for them. */
enum class HcAccess {
    Unavailable,
    Ask,
    Refused,

    /** Sukrara may write, so it may read back what it wrote, and only that. */
    Own,

    /** The last 30 days only. */
    Recent,
    All,
}

/**
 * Import history from Health Connect, its rules (docs/57, contracts/history/healthconnect; `HealthConnectImportTest`):
 * whose glucose is a sensor's, a record as a reading, how far an import reaches and what comes in by itself.
 */
object HealthConnectHistory {
    /** Sukrara's own records: on every build the same id, also from the phone before. */
    const val OWN = "app.mauri.sukrara"

    /** Apps that save only the middle of the range: with their lows missing, a night would look better than it was. */
    val CLIPPED = setOf("com.abbott.lingo.wellness")

    /** Lingo's range (mg/dL). */
    const val CLIPPED_LOW = 55
    const val CLIPPED_HIGH = 200

    /** Specimens that may be a sensor's: many apps don't say. */
    val SPECIMENS = setOf(0, 1)
    const val TYPED = 3
    const val MIN_READINGS = 12
    val MAX_STEP: Duration = Duration.ofMinutes(16)

    /** Two looks by itself are at least this far apart. */
    val AGAIN: Duration = Duration.ofMinutes(15)

    /** A look by itself goes back this far: some apps save late. */
    val LOOK_BACK: Duration = Duration.ofDays(7)
    val OVERLAP: Duration = Duration.ofDays(1)

    fun access(
        p: HcPermissions,
        /** Android's sheet was answered with no, or answered no by itself (it shows twice at most). */
        refused: Boolean,
    ): HcAccess =
        when {
            !p.available -> HcAccess.Unavailable
            p.read -> if (p.history) HcAccess.All else HcAccess.Recent
            p.write -> HcAccess.Own
            refused -> HcAccess.Refused
            else -> HcAccess.Ask
        }

    /** [r] may be a sensor's reading: neither a fingerstick nor typed. */
    fun sensors(r: HcRecord): Boolean = r.specimen in SPECIMENS && r.method != TYPED

    /** [r] as a reading (LO and HI are the import path's to mark), null when it isn't a sensor's. */
    fun reading(r: HcRecord): Reading? =
        if (!sensors(r) || !r.mmol.isFinite()) {
            null
        } else {
            // rounded, never cut: Google's library writes 100 mg/dL with a factor of 18
            Reading(r.t, floor(r.mmol * GlucoseUnit.MGDL_PER_MMOL + 0.5).toInt(), null, ImportSource.HealthConnect.readings)
        }

    /**
     * What *No data* counts from while the source is quiet, null: nothing is read. Its last reading ([live]), or its
     * [start] while it never gave one; a start ahead of the clock (set back since) is no limit to trust: nothing comes in.
     */
    fun quietSince(
        now: Instant,
        live: Instant?,
        start: Instant?,
    ): Instant? = live ?: start?.let { if (it > now) HistoryImportStore.LONG_AGO else it }

    /**
     * The newest reading an import may add: 15 minutes old, and never past [quietSince]: *No data* counts from the newest
     * reading, and a quiet source must still ring. Around the source's last one ([live]) its own copy is here already.
     */
    fun limit(
        now: Instant,
        live: Instant?,
        start: Instant?,
    ): Instant =
        listOfNotNull(
            now - HistoryImport.NEWEST_AGE,
            live?.plus(HistoryImport.SAME_READING) ?: quietSince(now, live, start),
        ).min()

    /** Where an import at [now] had to stop because the source is quiet ([quietSince]), null when it didn't. */
    fun held(
        now: Instant,
        live: Instant?,
        start: Instant?,
    ): Instant? = quietSince(now, live, start)?.takeIf { it < now - HistoryImport.NEWEST_AGE }

    /** The span Sukrara reads by itself when it is opened, null: nothing. */
    fun fill(
        now: Instant,
        /** This phone shows the person's own glucose. */
        own: Boolean,
        /** Health Connect lets Sukrara read other apps' glucose. */
        read: Boolean,
        /** The apps turned on. */
        apps: Set<String>,
        importing: Boolean,
        /** The last look that ended (an import or a fill), null: none did, as when the import was stopped. */
        last: Instant?,
        /** Where it had to stop ([held]). */
        held: Instant?,
        live: Instant?,
    ): Pair<Instant, Instant>? {
        if (!own || !read || importing || live == null) return null
        // what Sukrara wrote it has
        if ((apps - OWN).isEmpty() || (last != null && Duration.between(last, now) < AGAIN)) return null
        val from = listOfNotNull(now - LOOK_BACK, last?.minus(OVERLAP), held).min()
        val until = minOf(now - HistoryImport.NEWEST_AGE, live)
        return if (from < until) from to until else null
    }

    /** The apps behind records read a page at a time, each app's newest first (or oldest first): nothing kept but counts. */
    class Counter {
        private class Seen {
            var readings = 0
            var near = 0
            var first: Instant? = null
            var last: Instant? = null
            var before: Instant? = null
        }

        private val apps = LinkedHashMap<String, Seen>()

        fun add(records: List<HcRecord>) {
            for (r in records) {
                val s = apps.getOrPut(r.app) { Seen() }
                if (!sensors(r)) continue
                s.readings++
                s.before?.let { if (Duration.between(it, r.t).abs() <= MAX_STEP) s.near++ }
                s.before = r.t
                s.first = s.first?.let { minOf(it, r.t) } ?: r.t
                s.last = s.last?.let { maxOf(it, r.t) } ?: r.t
            }
        }

        /** The page's rows, and the order an import reads them in: Sukrara's own, then the fullest. */
        fun apps(): List<HcApp> =
            apps
                .map { (app, s) -> HcApp(app, kind(app, s), s.readings, s.first, s.last) }
                .sortedWith(compareBy({ it.kind }, { -it.readings }, { it.app }))

        private fun kind(
            app: String,
            s: Seen,
        ) = when {
            app == OWN -> HcKind.Own
            app in CLIPPED -> HcKind.Clipped
            s.readings >= MIN_READINGS && s.near * 2 > s.readings - 1 -> HcKind.Sensor
            s.readings in 1 until MIN_READINGS -> HcKind.Few
            else -> HcKind.Other
        }
    }
}
