// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

/** Why a side is quiet (SPEC §2 "States and exits"). */
enum class QuietReason { NOTIFICATION, CARBS, INSULIN, FALLING, RISING }

/**
 * A side the user can act on now (quiet or relaxed), for the home sheet, Active now and the muted notification:
 * [kind] = its episode's current kind (the side's main kind without an episode), [matching] = it still matches,
 * [reason] null = not quiet, [until] the quiet's end (0 = no fixed end), [relaxMin] > 0 = relaxed, [canRelax] = a
 * *Remind less* would slow it down. Every state listed here has its exits in the UI (Unmute / Alert me anyway,
 * Change time, Remind as usual).
 */
data class QuietSide(
    val kind: AlertKind,
    val matching: Boolean,
    val reason: QuietReason?,
    val until: Long,
    val relaxMin: Int,
    val canRelax: Boolean,
)

/**
 * What every surface shows about alerts: the quiet sides, Mute all (0 = off, [Rules.NEVER] = until turned off) and
 * [lifted]: side → when *Unmute* / *Alert me anyway* lifted its open episode's quiet (the treatments logged up to then
 * no longer quiet it, [Rules.coveringDose]'s `after`), so the badge and the cards' mute lines drop it at once too.
 * [nightUntil]: the night alerts' end while they are in force (#38).
 */
data class AlertUiState(
    val quiet: List<QuietSide> = emptyList(),
    val muteAllUntil: Long = 0,
    val lifted: Map<Side, Long> = emptyMap(),
    /** The night rules are in force until then (SPEC §1 "Night alerts"; 0 = the day rules). */
    val nightUntil: Long = 0,
) {
    /** Side → muted until (this device's Mute, and Mute all on every side): the badge's [AlertStatus.Paused]. */
    fun paused(): Map<Side, Long> {
        val m = quiet.filter { it.reason == QuietReason.NOTIFICATION }.associate { it.kind.side to it.until }.toMutableMap()
        if (muteAllUntil > 0) Side.entries.forEach { m[it] = maxOf(m[it] ?: 0, muteAllUntil) }
        return m
    }

    companion object {
        /** The UI state of a mirroring follower's own actions ([WearerMirror]; the wearer's rules are not here). */
        fun ofMirror(m: WearerMirror, s: AlertSettings, now: Long): AlertUiState =
            AlertUiState(
                m.snoozes(now).filterKeys { it != Side.NO_DATA }.map { (side, sn) ->
                    QuietSide(
                        side.mainKind,
                        m.showing(side.mainKind.group),
                        if (sn.until > 0) QuietReason.NOTIFICATION else null,
                        sn.until,
                        sn.relaxMin,
                        sn.relaxMin == 0 && s.canRelax(side.mainKind),
                    )
                },
                m.muteAllUntil.takeIf { it > now } ?: 0,
            )

        /** The UI state of [engine] at [now] (the local rules of a wearer or an own-rules follower). */
        fun of(engine: AlertEngine, s: AlertSettings, d: Doses, now: Long): AlertUiState {
            val out = mutableListOf<QuietSide>()
            val snoozes = engine.snoozes(now)
            val allMuted = engine.allMuted(now)
            val seen = HashSet<Side>()
            for (e in engine.episodes().values) {
                seen += e.side
                val dose = Rules.coveringDose(e.kind, s, d, now, e.lifted)
                val by = s.mutedBy(e.kind)
                val muteEnd = snoozes[e.side]?.until?.takeIf { it > 0 }
                val relax = snoozes[e.side]?.relaxMin ?: 0
                val doseEnd = if (dose != null && by != null) dose + s.quietSeconds(by) else null
                val (reason, until) =
                    when {
                        // a Mute and a treatment together: the line names the one it counts down to (#181)
                        doseEnd != null && (muteEnd == null || doseEnd >= muteEnd) -> {
                            (if (by == TreatmentKind.RAPID) QuietReason.INSULIN else QuietReason.CARBS) to doseEnd
                        }

                        muteEnd != null -> {
                            QuietReason.NOTIFICATION to muteEnd
                        }

                        // the trend quiets (no end of their own); quiet only because of Mute all is Mute all's state
                        e.on && e.quiet == EpisodeQuiet.FALLING -> {
                            QuietReason.FALLING to 0L
                        }

                        e.on && e.quiet == EpisodeQuiet.RISING -> {
                            QuietReason.RISING to 0L
                        }

                        else -> {
                            null to 0L
                        }
                    }
                if (reason == null && relax == 0) continue
                out += QuietSide(e.kind, e.on, reason, until, relax, relax == 0 && s.canRelax(e.kind))
            }
            for ((side, sn) in snoozes) {
                if (side in seen) continue
                val k = side.mainKind
                out +=
                    QuietSide(
                        k,
                        false,
                        if (sn.until >
                            0
                        ) {
                            QuietReason.NOTIFICATION
                        } else {
                            null
                        },
                        sn.until,
                        sn.relaxMin,
                        sn.relaxMin == 0 && s.canRelax(k),
                    )
            }
            val lifted =
                engine
                    .episodes()
                    .values
                    .filter { it.lifted > 0 }
                    .associate { it.side to it.lifted }
            return AlertUiState(out, allMuted, lifted)
        }
    }
}

/**
 * What the glucose needs from the user now, for the badge under the value (every surface draws the same answer):
 * [None] in range, [Needed] act, [Taken] a treatment's window covers it, [Paused] muted on this device or a high falling
 * back into range, [Muted] in range while Mute all is on (SPEC §2 "The pill under the value"). Same rules as [AlertEngine]
 * (a quiet lifted by *Alert me anyway* is gone); a low that rises back into range is quiet there and [Needed] here.
 */
sealed interface AlertStatus {
    data object None : AlertStatus

    data class Needed(val kind: AlertKind) : AlertStatus

    data class Taken(val kind: AlertKind, val treatment: TreatmentKind, val at: Long, val until: Long) : AlertStatus

    data class Paused(val kind: AlertKind, val until: Long) : AlertStatus

    data class Muted(val until: Long) : AlertStatus

    companion object {
        /** [recent] = the readings of the last minutes ([AlertEngine.recent]): without them a falling high reads as [Needed]. */
        fun of(
            r: AlertReading?,
            s: AlertSettings,
            d: Doses,
            now: Long,
            ui: AlertUiState = AlertUiState(),
            recent: List<AlertReading> = emptyList(),
        ): AlertStatus {
            val all = ui.muteAllUntil.takeIf { it > now } ?: 0
            val k = Rules.levelOf(r, s, now) ?: return if (all > 0 && s.on) Muted(all) else None
            val by = s.mutedBy(k)
            val dose = Rules.coveringDose(k, s, d, now, ui.lifted[k.side] ?: 0)
            if (by != null && dose != null) return Taken(k, by, dose, dose + s.quietSeconds(by))
            val muted = maxOf(ui.paused()[k.side] ?: 0, all).takeIf { it > now }
            // never *Take insulin* while a high already falls back (#388); not from the episode: a mirroring follower has none
            val falling = if (k.side in ui.lifted) null else Rules.fallingBackUntil(k, recent, s, now)
            return (muted ?: falling)?.let { Paused(k, it) } ?: Needed(k)
        }
    }
}
