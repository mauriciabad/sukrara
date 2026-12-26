// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import android.content.Intent
import android.os.Bundle
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LockAppearance
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint

/**
 * What the app tells the System UI module (one broadcast, [SystemUi.ACTION_STATE]): the root status-bar settings,
 * the lock-screen widget's settings, the person's ranges and the newest reading with the sensor state. The module recomputes the card's decision from it
 * every 30 s ([HookText.face]), so the value ages there without the app. [mgdl] 0 = no reading.
 */
data class HookState(
    val enabled: Boolean = false,
    val position: String = HookPosition.DEFAULT,
    val color: Boolean = true,
    val hideIcon: Boolean = true,
    val bands: Bands = Bands(),
    val mgdl: Int = 0,
    val atS: Long = 0,
    /** THE trend's rate (mg/dL/min) and text band (-3 … 3) of the newest reading (contracts/trend), null without one. */
    val rate: Double? = null,
    val band: Int? = null,
    val sensorEnded: Boolean = false,
    /** The warm-up's end; 0 = not known, or not [warming] up. */
    val readyAtS: Long = 0,
    /** The slot daemon's icons are on screen now (a `slot:` placement with root and a running daemon). */
    val iconsShown: Boolean = false,
    /** The person's glucose unit: the module writes the value in it. */
    val unit: GlucoseUnit = GlucoseUnit.MGDL,
    /**
     * What TalkBack says for the module's text, in the person's language (System UI can't load the app's translations):
     * the app's sentences by [HookText.spokenKey], for the face now and the ones it reaches before the next state.
     */
    val spoken: Map<String, String> = emptyMap(),
    /** The lock-screen widget is on (Settings › Lock screen): the module hosts it around the fingerprint icon. */
    val lockWidget: Boolean = false,
    /** How it looks: what is behind it and its light or dark palette. */
    val lockLook: LockLook = LockLook(),
    /** The age (s) the newest reading turns old at ([GlucosePoint.staleS]: its source's cadence and delay). */
    val staleS: Long? = null,
    /** How the module and the slot icons draw the trend arrow (`graph.arrowStyle`). */
    val arrows: ArrowStyle = ArrowStyle.TURNING,
    /**
     * *What the text shows* (`pump.iobBeside`, docs/50 "the chip, the status bar"): the glucose alone without a pump that
     * sends active insulin. The pump's [iob] (null = no data), its time [pumpAtS] and the ages it turns old ([pumpStaleS],
     * struck) and lost ([pumpLostS], a dash) at, so the module ages it as it ages the value ([HookText.insulin]).
     */
    val shows: BarText = BarText.GLUCOSE,
    val iob: Double? = null,
    val pumpAtS: Long = 0,
    val pumpStaleS: Long = 0,
    val pumpLostS: Long = 0,
    /** A new sensor warms up, also when its source doesn't say until when. */
    val warming: Boolean = false,
) {
    /** The newest reading for the card's decision, or null. */
    fun latest(): GlucosePoint? = if (mgdl > 0) GlucosePoint(atS, mgdl, rate, band ?: rate?.let(TrendAngle::step), staleS) else null

    /** Shown as system icons (the slot daemon's), which the module orders and colours. */
    val systemIcons: Boolean get() = enabled && HookPosition.isSystemIcons(position)

    /** The module draws the value as text: a text placement, or a `slot:` one whose icons aren't on screen. */
    val text: Boolean get() = enabled && mgdl > 0 && (!HookPosition.isSystemIcons(position) || !iconsShown)

    /** The value is in the status bar (text or icons): only then may Sukrara's notification icon go. */
    val valueShown: Boolean get() = text || (systemIcons && iconsShown)

    fun toBundle(): Bundle =
        Bundle().apply {
            putBoolean(ENABLED, enabled)
            putString(POSITION, position)
            putBoolean(COLOR, color)
            putBoolean(HIDE_ICON, hideIcon)
            putIntArray(BANDS, intArrayOf(bands.veryLow, bands.low, bands.tight, bands.high, bands.veryHigh, bands.extremelyHigh))
            putInt(MGDL, mgdl)
            putLong(AT, atS)
            rate?.let { putDouble(RATE, it) }
            band?.let { putInt(BAND, it) }
            staleS?.let { putLong(STALE, it) }
            putBoolean(ENDED, sensorEnded)
            putLong(READY_AT, readyAtS)
            putBoolean(WARMING, warming)
            putBoolean(ICONS_SHOWN, iconsShown)
            putString(UNIT, unit.key)
            putString(ARROWS, arrows.key)
            putStringArray(SPOKEN_KEYS, spoken.keys.toTypedArray())
            putStringArray(SPOKEN, spoken.values.toTypedArray())
            putBoolean(LOCK_WIDGET, lockWidget)
            putString(LOCK_BACKGROUND, lockLook.background.key)
            putString(LOCK_APPEARANCE, lockLook.appearance.key)
            putString(SHOWS, shows.key)
            iob?.let {
                putDouble(IOB, it)
                putLong(PUMP_AT, pumpAtS)
                putLong(PUMP_STALE, pumpStaleS)
                putLong(PUMP_LOST, pumpLostS)
            }
        }

    companion object {
        private const val ENABLED = "enabled"
        private const val POSITION = "position"
        private const val COLOR = "color"
        private const val HIDE_ICON = "hideIcon"
        private const val BANDS = "bands"
        private const val MGDL = "mgdl"
        private const val AT = "at"
        private const val RATE = "rate"
        private const val BAND = "band"
        private const val STALE = "staleS"
        private const val ENDED = "sensorEnded"
        private const val READY_AT = "readyAt"
        private const val WARMING = "sensorWarming"
        private const val ICONS_SHOWN = "iconsShown"
        private const val UNIT = "unit"
        private const val ARROWS = "arrows"
        private const val SPOKEN_KEYS = "spokenKeys"
        private const val SPOKEN = "spoken"
        private const val LOCK_WIDGET = "lockWidget"
        private const val LOCK_BACKGROUND = "lockBackground"
        private const val LOCK_APPEARANCE = "lockAppearance"
        private const val SHOWS = "shows"
        private const val IOB = "iob"
        private const val PUMP_AT = "pumpAt"
        private const val PUMP_STALE = "pumpStale"
        private const val PUMP_LOST = "pumpLost"

        /** At most this many sentences, each at most [MAX_SPOKEN_CHARS] long, on one line. */
        const val MAX_SPOKEN = 14
        const val MAX_SPOKEN_CHARS = 400

        /**
         * Reads a state the module received. Every value is untrusted and clamped: an unknown placement is the
         * default, a value outside 20–600 mg/dL, a rate outside ±20 or a band outside ±3 is dropped, the old age is kept
         * within 5–20 min (by the renderer), the ranges are made sane, the sentences are at most [MAX_SPOKEN] of [MAX_SPOKEN_CHARS]
         * characters on one line, an unknown lock-screen look is the default one, active insulin outside ±100 u or without
         * its ages is dropped.
         */
        fun from(i: Intent): HookState {
            val b = i.extras ?: return HookState()
            val bands =
                b.getIntArray(BANDS)?.takeIf { it.size == 6 }?.let { Bands(it[0], it[1], it[2], it[3], it[4], it[5]).sane() }
                    ?: Bands()
            val mgdl = b.getInt(MGDL, 0).takeIf { it in 20..600 } ?: 0
            return HookState(
                enabled = b.getBoolean(ENABLED, false),
                position = b.getString(POSITION)?.takeIf { it in HookPosition.ALL } ?: HookPosition.DEFAULT,
                color = b.getBoolean(COLOR, true),
                hideIcon = b.getBoolean(HIDE_ICON, true),
                bands = bands,
                mgdl = mgdl,
                atS = if (mgdl > 0) b.getLong(AT, 0).coerceAtLeast(0) else 0,
                rate = if (b.containsKey(RATE)) b.getDouble(RATE).takeIf { it.isFinite() && it in -20.0..20.0 } else null,
                band = if (b.containsKey(BAND)) b.getInt(BAND).takeIf { it in -3..3 } else null,
                staleS = if (b.containsKey(STALE)) b.getLong(STALE) else null,
                sensorEnded = b.getBoolean(ENDED, false),
                readyAtS = b.getLong(READY_AT, 0).coerceAtLeast(0),
                warming = b.getBoolean(WARMING, false),
                iconsShown = b.getBoolean(ICONS_SHOWN, false),
                unit = GlucoseUnit.of(b.getString(UNIT)),
                arrows = ArrowStyle.of(b.getString(ARROWS)),
                shows = BarText.of(b.getString(SHOWS)),
                spoken = spoken(b.getStringArray(SPOKEN_KEYS), b.getStringArray(SPOKEN)),
                lockWidget = b.getBoolean(LOCK_WIDGET, false),
                lockLook = LockLook(LockBackground.of(b.getString(LOCK_BACKGROUND)), LockAppearance.of(b.getString(LOCK_APPEARANCE))),
            ).let { s ->
                val iob = if (b.containsKey(IOB)) b.getDouble(IOB).takeIf { it.isFinite() && it in -100.0..100.0 } else null
                val stale = b.getLong(PUMP_STALE, 0)
                val lost = b.getLong(PUMP_LOST, 0)
                if (iob == null || stale <= 0 || lost < stale) {
                    s
                } else {
                    s.copy(iob = iob, pumpAtS = b.getLong(PUMP_AT, 0).coerceAtLeast(0), pumpStaleS = stale, pumpLostS = lost)
                }
            }
        }

        /** The sentences by key, clamped ([from]). */
        fun spoken(
            keys: Array<String?>?,
            values: Array<String?>?,
        ): Map<String, String> {
            if (keys == null || values == null || keys.size != values.size) return emptyMap()
            return keys
                .zip(values)
                .take(MAX_SPOKEN)
                .mapNotNull { (k, v) -> if (k == null || v == null) null else k.take(32) to oneLine(v).take(MAX_SPOKEN_CHARS) }
                .toMap()
        }

        private fun oneLine(s: String) = s.replace('\n', ' ').replace('\r', ' ')
    }
}

/** The names both sides of the System UI link use. */
object SystemUi {
    const val PACKAGE = "com.android.systemui"

    /** App → System UI: the [HookState] (sent only to System UI, with [permission]). */
    fun actionState(appPackage: String) = "$appPackage.SYSTEMUI_STATE"

    /** System UI → app: the module (re)started; extras [EXTRA_CODE], [EXTRA_ICON_ORDER]. */
    fun actionHello(appPackage: String) = "$appPackage.SYSTEMUI_HELLO"

    /** The signature permission the app's state broadcast needs (only this app can send it). */
    fun permission(appPackage: String) = "$appPackage.permission.SYSTEMUI_STATE"

    /** In a state broadcast: answer with a hello (the app process just started and wants the module's code). */
    const val EXTRA_ASK = "ask"
    const val EXTRA_CODE = "code"
    const val EXTRA_ICON_ORDER = "iconOrder"

    /**
     * Turns the module off on the next System UI start without LSPosed: `adb shell setprop debug.sukrara.systemui_off 1`
     * (or `settings put global sukrara_systemui_off 1`). Its own names, so it never turns off another module.
     */
    const val KILL_PROP = "debug.sukrara.systemui_off"
    const val KILL_SETTING = "sukrara_systemui_off"
}
