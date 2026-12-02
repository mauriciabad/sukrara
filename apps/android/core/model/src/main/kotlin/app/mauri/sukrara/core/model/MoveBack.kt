// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/** The app on this phone that has the sensor too, as the screens name it (only when one known reader is installed). */
enum class OtherReader { LibreApp, Juggluco, Unknown }

/**
 * *Your sensor is in two apps* (docs/44 "The way back"): another app on this phone connects to the sensor Sukrara reads
 * ([refused] = it took the sensor over and the sensor refuses Sukrara; else both connect and Sukrara stepped back), so
 * nobody gets readings until the person chooses the app that keeps it. [appPackage]: the other app's package when known
 * (its App info: Force stop).
 */
data class SensorConflict(
    val other: OtherReader,
    val refused: Boolean,
    val appPackage: String? = null,
)

/** The Libre app on this phone, for the way back. */
enum class LibreAppHere {
    /** The FreeStyle Libre 3 app: it takes a running sensor back (tested 2026-12-02). */
    Libre3,

    /** Only the new *Libre* app: Abbott says it takes no sensor the Libre 3 app started (untested). */
    LibreNew,

    /** No Libre app: install the Libre 3 app first. */
    None,
}

/**
 * The way back to the Libre app (#272), kept across restarts (the app's `move-back` store): [at] = the let-go (epoch s; 0 = no
 * move), the sensor's Bluetooth [address] (its link is watched for the Libre app's), whether LibreLinkUp became the
 * source ([viaLlu]), whether the Libre app must sign in again ([signIn]: Sukrara uploaded to LibreView as it, which
 * killed its token), the account's [email], whether it is a new sensor's start ([newSensor]: the sensor had ended), the
 * ticks ([scannedAt], [lluAt], epoch s) and [done] (*Done*: the page's rows end, the gave-back state stays).
 */
data class MoveProgress(
    val at: Long = 0,
    val serial: String = "",
    val address: String = "",
    val viaLlu: Boolean = false,
    val signIn: Boolean = false,
    val email: String = "",
    val newSensor: Boolean = false,
    val scannedAt: Long = 0,
    val lluAt: Long = 0,
    val done: Boolean = false,
) {
    /** Sukrara let go of the sensor (the move happened). */
    val moved: Boolean get() = at > 0

    /** Left midway: home and Settings › Sensor offer *Continue moving* / *Take it back*. */
    val midway: Boolean get() = moved && !done
}

/** The rows of *Move to the Libre app* after the tap, in order. */
enum class MoveRow { LetGo, Scan, SignIn, LibreLinkUp }

/**
 * The way back's rules (pure, `MoveBackRulesTest`): which rows show and when each ticks by itself.
 * - *Scan with the Libre app* ticks when Android shows the sensor's link held for [HELD_MS] while Sukrara is off it
 *   (before the Libre app's scan it drops every few seconds), or when LibreLinkUp has a reading newer than the let-go
 *   (the Libre app on another phone).
 * - *Sign the Libre app in again* only when Sukrara uploaded as its identity; it and *LibreLinkUp gets your glucose*
 *   tick at a LibreLinkUp reading newer than the scan's tick (without LibreLinkUp the sign-in is an instruction only).
 */
object MoveBackRules {
    const val HELD_MS = 2 * 60_000L

    fun rows(p: MoveProgress): List<MoveRow> =
        listOfNotNull(
            MoveRow.LetGo,
            MoveRow.Scan,
            MoveRow.SignIn.takeIf { p.signIn && !p.newSensor },
            MoveRow.LibreLinkUp.takeIf { p.viaLlu },
        )

    fun ticked(
        p: MoveProgress,
        row: MoveRow,
    ): Boolean =
        when (row) {
            MoveRow.LetGo -> p.moved
            MoveRow.Scan -> p.scannedAt > 0
            MoveRow.SignIn, MoveRow.LibreLinkUp -> p.lluAt > 0
        }

    /**
     * [p] with the ticks the facts give now: the link held since [heldSinceMs] (null = not held now), LibreLinkUp's newest
     * reading [lluNewestS] (null = none / not the source), at [nowMs].
     */
    fun advance(
        p: MoveProgress,
        heldSinceMs: Long?,
        lluNewestS: Long?,
        nowMs: Long,
    ): MoveProgress {
        if (!p.moved) return p
        var next = p
        val nowS = nowMs / 1000
        if (next.scannedAt == 0L) {
            val held = heldSinceMs != null && nowMs - heldSinceMs >= HELD_MS
            val llu = lluNewestS != null && lluNewestS > p.at
            if (held || llu) next = next.copy(scannedAt = nowS)
        }
        if (next.scannedAt > 0 && next.lluAt == 0L && next.viaLlu && lluNewestS != null && lluNewestS > next.scannedAt) {
            next = next.copy(lluAt = nowS)
        }
        return next
    }

    /** Every row that can tick has ticked. */
    fun complete(p: MoveProgress): Boolean = rows(p).all { ticked(p, it) || (it == MoveRow.SignIn && !p.viaLlu) }

    /** A low or an alert ringing: moving takes minutes without readings, so wait until back in range. */
    fun waitFirst(
        latestMgdl: Int?,
        lowMgdl: Int,
        alertRinging: Boolean,
    ): Boolean = alertRinging || (latestMgdl != null && latestMgdl < lowMgdl)
}
