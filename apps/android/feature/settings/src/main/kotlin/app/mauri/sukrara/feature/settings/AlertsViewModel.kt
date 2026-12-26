// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.QuietRule
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.pump.PumpRings
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.alerts.QuietExit
import app.mauri.sukrara.feature.settings.follower.readOnly
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Which escalation rows Settings › Alerts shows ([AlertsUi.escalation]). */
enum class Escalation { TellFollowers, TakeTheirs, None }

/**
 * The alert pages' state: the alert settings in use and what is muted / quiet now. [mirrored] = a follower not in
 * Custom (*Settings from*): each alert's on / threshold / remind (but no data's) and the quiet rules are the wearer's or
 * the defaults, shown read-only; everything else is this phone's own and editable.
 */
data class AlertsUi(
    val settings: AlertSettings,
    val alerts: AlertUiState,
    val mirrored: Boolean = false,
    /** The night was set on this phone (`NightProfile.isSet` of its own settings): [settings]' night is the wearer's else. */
    val nightSetHere: Boolean = true,
    /** This phone follows someone (its *Settings from* exists): it takes escalations instead of sending them (#39). */
    val follower: Boolean = false,
    /** *Separate alert notifications* (docs/36): every alert also a notification of its own, which a watch gets. */
    val separate: Boolean = false,
    /** This phone reads your glucose first-hand (`SourceSpec.owner`): it has followers to tell. */
    val owner: Boolean = true,
    /** This build has the pump's settings: Settings › Alerts has a pump user's two rows, greyed where they can't be used. */
    val pumpRows: Boolean = false,
    /**
     * Settings › Alerts › *Alert sources* can be used (SPEC §2): this phone's own alerts (not a follower's), in a build with
     * the pump's settings, while she uses a pump, one is linked or she answered (an answer always has its row).
     */
    val sources: Boolean = false,
    /** No pump gets this glucose: this phone reads the sensor itself (`PumpRings.hears`), so none rings for it. */
    val sensorHere: Boolean = false,
    /** The unexplained-high checklist's switch can be used (SPEC §9): this phone's own alerts, while she uses a pump. */
    val highCheck: Boolean = false,
) {
    /**
     * The escalation rows only where they act (docs/44 Appendix G finding 9): the wearer's *tell followers* where this
     * phone owns your glucose; a follower's *also when muted here* only while it follows with *Their settings* (the
     * wearer's escalations reach it then); none on any other source.
     */
    val escalation: Escalation
        get() =
            when {
                owner -> Escalation.TellFollowers
                follower && mirrored -> Escalation.TakeTheirs
                else -> Escalation.None
            }

    /**
     * The settings as this phone's alerts ring with them (the kinds' summaries): her *Alert sources* only on her own
     * glucose (SPEC §2), so a follower's rows never say "without sound" for an answer left stored from before.
     */
    val ringing: AlertSettings get() = if (follower || !owner) settings.copy(rings = emptySet()) else settings

    /** [kind]'s on / threshold / remind come from *Settings from* (read-only here). */
    fun mirrors(kind: AlertKind): Boolean = mirrored && kind != AlertKind.NO_DATA

    /** The quiet state of [kind]'s side (a mute, a treatment window, Remind less), or null. */
    fun quietOf(kind: AlertKind): AlertQuietSide? =
        alerts.quiet.firstOrNull { q -> AlertKind.entries.firstOrNull { it.wire == q.kind }?.side == kind.side }
}

/**
 * The quiet rules (SPEC §2) as the pages name them, in the page's order: the two after a treatment, then the pair that
 * follow the readings back into range ([byTrend]: their minutes are "Back in range within").
 */
enum class QuietKind(val byTrend: Boolean) {
    AfterInsulin(false),
    AfterCarbs(false),
    FallingHigh(true),
    RisingLow(true),
}

/** Edits of the alert settings, pure (tested without Android). */
object AlertEdits {
    fun kindOn(
        kind: AlertKind,
        on: Boolean,
    ): (AlertSettings) -> AlertSettings = { s -> s.withRule(kind, s.rule(kind).copy(on = on)) }

    fun threshold(
        kind: AlertKind,
        value: Double,
    ): (
        AlertSettings,
    ) -> AlertSettings = { s -> s.withRule(kind, s.rule(kind).copy(threshold = SchemaPrefs.thresholdSpec(kind).coerce(value))) }

    /** The level thresholds, lowest first: each must stay between its neighbours. */
    val LevelOrder = listOf(AlertKind.VERY_LOW, AlertKind.LOW, AlertKind.HIGH, AlertKind.VERY_HIGH, AlertKind.EXTREMELY_HIGH)

    /** The open interval [kind]'s threshold must stay in when [value] would cross a neighbour, or null when it fits. */
    fun thresholdConflict(
        s: AlertSettings,
        kind: AlertKind,
        value: Double,
    ): Pair<Double?, Double?>? {
        val i = LevelOrder.indexOf(kind)
        return if (i < 0) null else BandOrder.conflict(LevelOrder.map { s.rule(it).threshold }, i, value)
    }

    /** A follower's pump alarm [kind] on or off (SPEC §8). */
    fun pumpAlarm(
        kind: PumpAlertKind,
        on: Boolean,
    ): (AlertSettings) -> AlertSettings = { s -> s.copy(pump = if (on) s.pump + kind else s.pump - kind) }

    fun repeat(
        kind: AlertKind,
        minutes: Double,
    ): (
        AlertSettings,
    ) -> AlertSettings = { s -> s.withRule(kind, s.rule(kind).copy(repeatMin = SchemaPrefs.RepeatSpec.coerce(minutes).roundToInt())) }

    fun alarm(
        kind: AlertKind,
        alarm: Boolean,
    ): (AlertSettings) -> AlertSettings = { s -> s.withRule(kind, s.rule(kind).copy(alarm = alarm)) }

    /** [pack] null = the kind follows the main pack again. */
    fun sound(
        kind: AlertKind,
        pack: String?,
    ): (AlertSettings) -> AlertSettings = { s ->
        s.copy(sounds = s.sounds.copy(perKind = if (pack == null) s.sounds.perKind - kind else s.sounds.perKind + (kind to pack)))
    }

    fun quiet(
        which: QuietKind,
        transform: (QuietRule) -> QuietRule,
    ): (AlertSettings) -> AlertSettings = { s ->
        when (which) {
            QuietKind.AfterInsulin -> s.copy(afterInsulin = transform(s.afterInsulin))
            QuietKind.AfterCarbs -> s.copy(afterCarbs = transform(s.afterCarbs))
            QuietKind.FallingHigh -> s.copy(fallingHigh = transform(s.fallingHigh))
            QuietKind.RisingLow -> s.copy(risingLow = transform(s.risingLow))
        }
    }

    fun quietRule(
        s: AlertSettings,
        which: QuietKind,
    ): QuietRule =
        when (which) {
            QuietKind.AfterInsulin -> s.afterInsulin
            QuietKind.AfterCarbs -> s.afterCarbs
            QuietKind.FallingHigh -> s.fallingHigh
            QuietKind.RisingLow -> s.risingLow
        }

    fun quietSpecId(which: QuietKind): String =
        when (which) {
            QuietKind.AfterInsulin -> "alerts.muteAfterInsulin.min"
            QuietKind.AfterCarbs -> "alerts.muteAfterCarbs.min"
            QuietKind.FallingHigh -> "alerts.muteFallingHigh.min"
            QuietKind.RisingLow -> "alerts.muteRisingLow.min"
        }
}

/** Feeds the Alerts page and every alert's page: one source of truth for the alert settings they edit. */
class AlertsViewModel(
    private val deps: SettingsDeps,
) : ViewModel() {
    /** She uses a pump or one is linked (Settings › Insulin pump's row shows the same). */
    private val pumpShown =
        combine(
            app.mauri.sukrara.graph.GraphSettings
                .usesPump(deps.settings),
            deps.pump,
        ) { user, pump -> user || pump.source != null }

    /** One is in use, and it doesn't get the glucose this phone shows. */
    private val sensorHere =
        combine(
            deps.settings.flow(app.mauri.sukrara.graph.GraphSettings.Pump.System),
            deps.pump,
            deps.source,
        ) { chosen, pump, spec ->
            val system = PumpSystem.inUse(chosen, spec?.kind, pump.source?.id)
            system != null && PumpRings.hears(system, spec?.kind) == null
        }

    /** Edits go to this phone's own settings; the pages show the ones in use (a follower's mirrored rows). */
    val ui: StateFlow<AlertsUi?> =
        combine(
            deps.alertSettings.settings,
            deps.settingsFrom.alertsInUse,
            deps.alertState,
            deps.settingsFrom.state,
            deps.settings.flow(SurfaceSettings.SeparateAlerts),
        ) { own, inUse, st, from, separate -> Triple(own, inUse, st) to (from to separate) }
            .combine(deps.source) { (a, b), spec ->
                val (own, inUse, st) = a
                val (from, separate) = b
                AlertsUi(
                    inUse ?: own,
                    st,
                    mirrored = from.readOnly,
                    nightSetHere = own.night.isSet,
                    follower = from != null,
                    separate = separate,
                    owner =
                        spec?.owner == true,
                )
            }.combine(combine(pumpShown, sensorHere, ::Pair)) { ui, (pump, sensorHere) ->
                ui.copy(
                    pumpRows = deps.pumpOffered,
                    sources =
                        deps.pumpOffered && !ui.follower && ui.owner && !sensorHere && (pump || ui.settings.rings.isNotEmpty()),
                    sensorHere = sensorHere,
                    highCheck = deps.pumpOffered && !ui.follower && ui.owner && pump,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), null)

    fun setSeparate(on: Boolean) {
        viewModelScope.launch { deps.settings.set(SurfaceSettings.SeparateAlerts, on) }
    }

    fun edit(transform: (AlertSettings) -> AlertSettings) {
        viewModelScope.launch { deps.alertSettings.update(transform) }
    }

    /** Mute all for [minutes] (0 = until turned off: the schema's special value). */
    fun muteAll(minutes: Double) {
        viewModelScope.launch { deps.alertControls.muteAll(if (minutes <= 0.0) null else minutes.roundToInt()) }
    }

    fun unmuteAll() {
        viewModelScope.launch { deps.alertControls.unmuteAll() }
    }

    /** Ends [kind]'s side's mute or treatment / falling quiet ("Unmute", "Alert me anyway"). */
    fun unmute(kind: AlertKind) {
        viewModelScope.launch { deps.alertControls.unmute(kind.wire) }
    }

    fun remindAsUsual(kind: AlertKind) {
        viewModelScope.launch { deps.alertControls.remindAsUsual(kind.wire) }
    }

    /** A quiet side's way out under Active now. */
    fun quietExit(
        q: AlertQuietSide,
        exit: QuietExit,
    ) {
        viewModelScope.launch {
            when (exit) {
                QuietExit.Unmute, QuietExit.AlertAnyway -> deps.alertControls.unmute(q.kind)
                QuietExit.RemindAsUsual -> deps.alertControls.remindAsUsual(q.kind)
            }
        }
    }

    /** A muted side's new length (*Change to*), from now. */
    fun muteSide(
        kind: String,
        minutes: Int,
    ) {
        viewModelScope.launch { deps.alertControls.mute(kind, minutes) }
    }

    private companion object {
        const val STOP_MS = 5_000L
    }
}
