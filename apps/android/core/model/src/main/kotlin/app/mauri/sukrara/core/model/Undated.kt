// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.time.Instant

/** A glucose a source shows since [at] (its post's time) without saying when it was measured: never a reading. */
data class UndatedNumber(
    val at: Instant,
    val mgdl: Int,
) {
    /** What to do is said with it wherever it shows, whatever the alerts' own limits are. */
    val low: Boolean get() = mgdl < LOW_BELOW

    /** It shows for as long as a reading may count (alerts SPEC §1 "A low that lasts"): from then on since when is what is known. */
    fun lasts(now: Instant): Boolean = !now.isBefore(at.plusSeconds(LASTS_S))

    private companion object {
        const val LOW_BELOW = 70
        const val LASTS_S = 900L
    }
}

/**
 * What a source that shows a glucose without saying when it was measured knows besides its readings (contracts/alerts
 * SPEC §1 "The same number" and "A number of unknown age"; the Dexcom app's notification, docs/56): whether what it shows
 * is still the reading of [readingAt] (its newest one) and can be a steady glucose ([sameUntil]: believed until then), whether
 * the number it shows, that one or [shows], is still there at all ([stillUntil], the same end: a low goes on ringing), the
 * numbers of unknown age of the last minutes ([held], oldest first; the one it shows now however old) for the alerts, and the one
 * it shows now ([shows]). [heard]: the app itself has said it since this process reads it, also by the notification that was up;
 * false = it is only what was saved.
 */
data class Undated(
    val readingAt: Instant? = null,
    val sameUntil: Instant? = null,
    val stillUntil: Instant? = sameUntil,
    val held: List<UndatedNumber> = emptyList(),
    val shows: UndatedNumber? = null,
    val heard: Boolean = false,
)

/** Whether a source still shows a number that brings no reading, and which ([GlucoseState.sameNumber]). */
sealed interface SameNumber {
    /** The newest reading's, and it can be a steady glucose: believed until [at]. */
    data class Until(
        val at: Instant,
    ) : SameNumber

    /** The newest reading's, and it can't be steady (LOW, HIGH, a slanted arrow): believed until [at]. */
    data class Old(
        val at: Instant,
    ) : SameNumber

    /** One of unknown age, the newest of them: believed until [at]. */
    data class Held(
        val at: Instant,
    ) : SameNumber

    /** None of them, or the source dates its glucose. */
    data object No : SameNumber

    /** It has a new number and the reading isn't here yet: believed one minute more ([DUE_S]), never longer than before. */
    data object ReadingDue : SameNumber

    /** Not known now (the source is starting): what was known before stays until its own end. */
    data object Unknown : SameNumber

    companion object {
        /** How long the reading of [ReadingDue] is waited for, in s (contracts/alerts SPEC §1). */
        const val DUE_S = 60L
    }
}

/**
 * Whether the source still shows a number without a new reading: your own source's word ([GlucoseState.undated]), or a followed
 * phone's status `dexcomSame`, `dexcomOld` or `dexcomUnsure` for [WearerSource.SAME_FOR_S] after it (PROTOCOL-v2 "Source
 * status"). A newer reading ends it. Meanwhile the alert of a low goes on, and with [SameNumber.Until] *No data* waits and the
 * card says *Same number since*.
 */
fun GlucoseState.sameNumber(): SameNumber {
    val newest = lastHeard?.t
    val kind = spec?.kind
    if (kind == SourceKind.Sukrara) {
        val said = link?.source ?: return SameNumber.Unknown
        return when {
            said.st in WearerSource.STILL_SHOWN -> {
                val until = said.at.plusSeconds(WearerSource.SAME_FOR_S)
                when {
                    newest != null && newest.isAfter(said.at) -> SameNumber.No
                    said.st == WearerSource.SAME_NUMBER -> SameNumber.Until(until)
                    said.st == WearerSource.OLD_NUMBER -> SameNumber.Old(until)
                    else -> SameNumber.Held(until)
                }
            }

            // the number changed: its reading may still be on its way here
            said.st == WearerSource.LIVE -> {
                if (newest != null && newest.isAfter(said.at)) SameNumber.No else SameNumber.ReadingDue
            }

            else -> {
                SameNumber.No
            }
        }
    }
    if (kind != SourceKind.DexcomApp) return SameNumber.No
    val said = undated ?: return SameNumber.Unknown
    val about = said.readingAt
    return when {
        // the hub hasn't stored its newest reading yet: that one ends it
        about != null && (newest == null || newest.isBefore(about)) -> {
            SameNumber.ReadingDue
        }

        said.stillUntil == null -> {
            SameNumber.No
        }

        // another number than the newest reading's, and newer than it. (One of its own though it knows of none is from before the
        // clock was set back: no news.)
        said.shows != null -> {
            val before = about == null && lastHeard?.source == SourceId.DexcomApp
            if (newest?.isAfter(said.shows.at) == true && !before) SameNumber.No else SameNumber.Held(said.stillUntil)
        }

        about == null || newest == null || newest.isAfter(about) -> {
            SameNumber.No
        }

        said.sameUntil != null -> {
            SameNumber.Until(said.sameUntil)
        }

        else -> {
            SameNumber.Old(said.stillUntil)
        }
    }
}

/**
 * The app read on this phone has shown the last reading's number since this process reads it ([Undated.heard]): its readings aren't on
 * their way back, so the start of the source gives them no more time (contracts/alerts/SPEC.md §10).
 */
fun GlucoseState.repeatsHere(): Boolean = undated?.heard == true && sameNumber().let { it is SameNumber.Until || it is SameNumber.Old }

/** [sameNumber] holds at [now], about the reading that shows (not under an imported one): the words of every surface. */
fun GlucoseState.showsSameNumber(now: Instant): Boolean =
    latest?.imported != true && sameNumber().let { it is SameNumber.Until && it.at.isAfter(now) }
