// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.data.settings.FollowerSettingsRepository
import app.mauri.sukrara.core.data.settings.MirroredGraph
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.data.settings.SettingsFrom
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.feature.settings.follower.SettingsFromPort
import app.mauri.sukrara.feature.settings.follower.SettingsFromState
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.monitor.alerts.AlertMirror
import app.mauri.sukrara.protocol.event.SettingsPayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * A follower's *Settings from* over this phone's settings ([own]), the alert settings ([alerts]: read, and an atomic
 * update) and the wearer's mirrored settings ([wearer], the follower engine's; read only while *Wearer* is chosen,
 * so the wearer's phone never waits for an engine it doesn't run). [settings] is what the cards, the notification and
 * the sensor-end reminders read; [alertMirror] what the alert runtime runs a follower's rules with; the alerts'
 * `source` follows the choice ([keepAlertSource]). On the wearer's phone everything is its own.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowerSettingsBridge(
    private val own: SettingsRepository,
    private val alerts: AlertsAccess,
    role: Flow<SourceSpec?>,
    /**
     * The credential-encrypted storage is open (`AppGraph.unlocked`): the stored choice is in it, so a follower uses its
     * own settings until the first unlock after a restart (#160; nothing of a follower's runs then that the choice
     * changes).
     */
    unlocked: Flow<Boolean>,
    private val wearer: Flow<SettingsPayload?>,
    wearerName: Flow<String?>,
) : SettingsFromPort {
    /** The alert settings store (the alert runtime's). */
    interface AlertsAccess {
        val settings: Flow<AlertSettings>

        suspend fun update(transform: (AlertSettings) -> AlertSettings)
    }

    private val stored: Flow<SettingsFrom> = own.flow(SettingsFrom.Stored).map(SettingsFrom::fromWire).distinctUntilChanged()

    /**
     * The choice in effect: the stored one on a follower, Custom (its own) on the wearer's phone, which never reads it
     * (it is credential-encrypted, and the wearer's phone monitors before the first unlock: #160), and on a follower
     * before that unlock too: reading it then throws, and the hub's readings (their trend setting comes from here)
     * would take the process down with it.
     */
    private val from: Flow<SettingsFrom> =
        combine(role.distinctUntilChanged(), unlocked.distinctUntilChanged()) { r, open -> r?.stream == true && open }
            .distinctUntilChanged()
            .flatMapLatest { readsStored -> if (readsStored) stored else flowOf(SettingsFrom.Custom) }
            .distinctUntilChanged()

    /** The wearer's payload while *Wearer* is in effect, null otherwise. */
    private val wearerInUse: Flow<SettingsPayload?> =
        from.flatMapLatest { f -> if (f == SettingsFrom.Wearer) wearer else flowOf(null) }

    val settings: SettingsRepository = FollowerSettingsRepository(own, from, wearerInUse.map { it?.graph })

    val alertMirror: Flow<AlertSettings?> =
        combine(from, wearerInUse) { f, p -> mirroredAlerts(f, p) }.distinctUntilChanged()

    /** What the alert pages show: the settings the alert runtime runs ([alertMirror] over this phone's own). */
    override val alertsInUse: Flow<AlertSettings?> =
        // cold: reading the alert store here would build the alerts (and the monitor) while they build this
        combine(
            flow {
                emitAll(alerts.settings)
            },
            alertMirror,
        ) { own, mirror -> mirror?.let { AlertMirror.effective(own, it) } }.distinctUntilChanged()

    override val state: Flow<SettingsFromState?> =
        combine(role, stored, wearerOnFollower(role), wearerName) { r, f, p, name ->
            if (r?.stream != true) null else SettingsFromState(f, name, p?.let { Instant.ofEpochSecond(it.u) })
        }.distinctUntilChanged()

    private fun wearerOnFollower(role: Flow<SourceSpec?>): Flow<SettingsPayload?> =
        role.distinctUntilChanged().flatMapLatest { r -> if (r?.stream == true) wearer else flowOf(null) }

    override suspend fun choose(from: SettingsFrom) = own.set(SettingsFrom.Stored, from.wire)

    override suspend fun copyWearer(): Boolean {
        val p = wearer.first() ?: return false
        MirroredGraph.copyInto(own, MIRRORED_GRAPH, SettingsFrom.Wearer, p.graph)
        alerts.update { AlertMirror.effective(it, mirroredAlerts(SettingsFrom.Wearer, p)) }
        return true
    }

    /**
     * Leaving the link (link.json `leave`): whether *Their settings* is in use, and what the wearer's mirrored settings
     * are here ([Link.Theirs]: none received, every row at its default, or different).
     */
    suspend fun leaveSettings(): Pair<Boolean, Link.Theirs> {
        val wearerInUse = stored.first() == SettingsFrom.Wearer
        val p = wearer.first() ?: return wearerInUse to Link.Theirs.None
        val defaults =
            MirroredGraph.atDefaults(MIRRORED_GRAPH, p.graph) &&
                AlertMirror.effective(AlertSettings(), mirroredAlerts(SettingsFrom.Wearer, p)) == AlertSettings()
        return wearerInUse to if (defaults) Link.Theirs.Defaults else Link.Theirs.Differ
    }

    override suspend fun resetToDefault() {
        MirroredGraph.copyInto(own, MIRRORED_GRAPH, SettingsFrom.Wearer, null)
        alerts.update { AlertMirror.effective(it, AlertSettings()) }
    }

    /**
     * Keeps the alerts' `source` (schema `alerts.source`, derived from `follower.settingsFrom`) on the stored choice:
     * *Their settings* mirrors the wearer's `alert` events, *This phone's own* runs the rules here. Runs for the app's life.
     */
    suspend fun keepAlertSource() {
        stored.collect { f ->
            val source = sourceOf(f)
            alerts.update { if (it.source == source) it else it.copy(source = source) }
        }
    }

    /**
     * Whether *Their settings* is in use and the wearer's night alerts are on; null while that isn't known yet: a restart,
     * locked (the choice waits for the first unlock), or none of the wearer's settings here.
     */
    private val inTheirNight: Flow<Boolean?> =
        combine(role.distinctUntilChanged(), unlocked.distinctUntilChanged()) { r, open -> if (r?.stream == true) open else null }
            .distinctUntilChanged()
            .flatMapLatest { open ->
                when (open) {
                    null -> flowOf(false)
                    false -> flowOf(null)
                    true -> combine(from, wearerInUse) { f, theirs -> inNightOf(f, theirs) }
                }
            }.distinctUntilChanged()

    /**
     * Stored settings that don't say whether the night was set are an earlier version's (an update, a settings file): said
     * once, and no follower's night gets quieter by it ([AlertSettings.settleNight]). Runs for the app's life.
     */
    suspend fun settleNight() {
        combine(alerts.settings.map { it.night.set }.distinctUntilChanged(), inTheirNight) { set, theirs -> theirs.takeIf { set == null } }
            .filterNotNull()
            .collect { inTheirs -> alerts.update { it.settleNight(inTheirs) } }
    }

    private fun inNightOf(
        from: SettingsFrom,
        theirs: SettingsPayload?,
    ): Boolean? =
        when {
            from == SettingsFrom.Custom -> false
            theirs == null -> null
            else -> mirroredAlerts(from, theirs)?.night?.on == true
        }

    companion object {
        /** Every mirrored graph setting this phone stores (what *Copy* and *Reset* write). */
        val MIRRORED_GRAPH: List<Setting<*>> =
            GraphSettings.Bands +
                listOf(
                    GraphSettings.Hours,
                    GraphSettings.GridHours,
                    GraphSettings.Side,
                    GraphSettings.ColumnCrown,
                    GraphSettings.RingMarks,
                    GraphSettings.RingRange,
                    GraphSettings.Arrows,
                    GraphSettings.Last,
                    GraphSettings.LastRapidHours,
                    GraphSettings.LastCarbsHours,
                    GraphSettings.Slots,
                    GraphSettings.MetricsCount,
                    GraphSettings.MetricsSide,
                    GraphSettings.TemporaryPlace,
                    GraphSettings.PumpStatus,
                    GraphSettings.RingOrder,
                    GraphSettings.Lines,
                    GraphSettings.Marks,
                    SurfaceSettings.CountdownHours,
                    TrendReadings.Same,
                    TrendReadings.TrendArrow,
                ) + listOf(GraphPart.IOB, GraphPart.LINE).map(GraphSettings.Parts::getValue) +
                GraphSettings.Pump.MIRRORED

        fun sourceOf(from: SettingsFrom): AlertSource = if (from == SettingsFrom.Wearer) AlertSource.WEARER else AlertSource.OWN

        /**
         * The values the mirrored alert rows take ([AlertMirror.effective]): Custom = this phone's own (null);
         * Wearer = the wearer's, a missing key at its default, all defaults until they arrive.
         */
        fun mirroredAlerts(
            from: SettingsFrom,
            wearer: SettingsPayload?,
        ): AlertSettings? =
            when (from) {
                SettingsFrom.Custom -> null
                SettingsFrom.Wearer -> wearer?.let { AlertSettingsCodec.decode(it.alerts.toString()) } ?: AlertSettings()
            }
    }
}
