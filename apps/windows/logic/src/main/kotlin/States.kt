// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.monitor.alerts.AlertsUp
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.time.Instant

/** The states: each whole, once before `ready` ([once]) and then whenever it changes ([follow]). */
class States(
    private val logic: Logic,
    private val send: (ToWindow) -> Unit,
) {
    /** A phone counts as connected by the age of its last word: looked at again as time goes by. */
    private val minutes =
        flow {
            while (true) {
                emit(logic.moment.clock.now())
                delay(60_000)
            }
        }
    private val all =
        listOf(
            combine(logic.hub.state, logic.answeredAt, logic.pumpArrowsNow, ::glucoseOf),
            combine(logic.hub.state, minutes) { s, _ -> whyOf(s, logic.moment.clock.now()) },
            combine(logic.alerts.up, logic.hub.state, logic.settings.alertsInUse, ::alertsOf),
            combine(logic.follower.engine.state, logic.hub.state, ::linkOf),
        ).map { it.distinctUntilChanged() }

    /** What was sent last of each. */
    private val sent = arrayOfNulls<ToWindow>(all.size)

    suspend fun once() = all.forEachIndexed { i, f -> send(f.first().also { sent[i] = it }) }

    fun follow(scope: CoroutineScope) =
        all.forEachIndexed { i, f ->
            scope.launch {
                f.collect {
                    if (it != sent[i]) send(it)
                    sent[i] = it
                }
            }
        }

    companion object {
        private fun String.id() = replaceFirstChar(Char::lowercase)

        fun glucoseOf(
            s: GlucoseState,
            answered: Long?,
            pumpArrows: Boolean,
        ): ToWindow =
            Glucose(
                reading = s.latest?.let { Value(it.t.epochSecond, it.mgdl, WindowPresenter.flagOf(it.mgdl), it.rate, it.trend?.band, it.source.id) },
                whose = s.spec?.person?.id,
                name = s.name,
                stale = s.latest?.toPoint()?.staleS,
                start = s.monitoringStartedAt?.epochSecond,
                answered = answered,
                awaits = s.spec != null && s.lastOfSource == null,
                // a followed phone's log is its owner's; any other source leaves the log to this PC
                ownLog = s.spec?.stream != true,
                someoneElse = s.spec?.person == Person.Theirs,
                pumpArrows = pumpArrows,
            )

        fun whyOf(
            s: GlucoseState,
            now: Instant,
        ): ToWindow {
            val broken = s.source as? SourceStatus.Interrupted
            return Why(
                state =
                    when (s.source) {
                        SourceStatus.NotStarted -> "notStarted"
                        SourceStatus.Connecting -> "connecting"
                        is SourceStatus.Live -> "live"
                        is SourceStatus.Interrupted -> "interrupted"
                    },
                problem = broken?.problem?.name?.id(),
                since = broken?.since?.epochSecond,
                until = broken?.until?.epochSecond,
                clockBehind = s.clockBehind?.ahead?.toMinutes(),
                update = s.link?.update?.let { if (it == LinkUpdate.ThisApp) "this" else "wearer" },
                wearer =
                    s.link?.let { l ->
                        val w = l.source
                        Wearer(
                            st = w?.st,
                            src = w?.src,
                            sensor = w?.sensor,
                            until = w?.until?.epochSecond,
                            every = w?.every,
                            at = w?.at?.epochSecond,
                            heardAt = l.lastHeardAt?.epochSecond,
                            connected = l.connected(now),
                        )
                    },
            )
        }

        fun alertsOf(
            up: AlertsUp,
            s: GlucoseState,
            inUse: AlertSettings?,
        ): ToWindow {
            val a = s.alerts
            return Alerts(
                active = up.alerts.associate { it.firing.kind.group.wire to Active(it.firing.kind.wire, it.firing.at, it.firing.n) },
                quiets = a.quiet.map { Quiet(it.kind, it.matching, quietSo(it, a.treatmentQuiet), it.relaxMin, it.canRemindLess) },
                muteAllUntil = if (a.mutedUntilTurnedOff) null else a.mutedUntil?.epochSecond ?: 0,
                lifted = mapOf("rapid" to a.treatmentQuiet.rapidLiftedAt, "carbs" to a.treatmentQuiet.carbsLiftedAt).filterValues { it > 0 },
                nightUntil = a.nightUntil?.epochSecond,
                mirroring = inUse != null,
                rules = inUse?.let(AlertSettingsCodec::toJson),
            )
        }

        fun quietSo(
            q: AlertQuietSide,
            by: TreatmentQuiet,
        ): QuietSo? {
            val until = q.until?.epochSecond

            fun treatment(
                what: String,
                window: Long?,
            ) = QuietSo("treatment", what, at = window?.let { until?.minus(it) }, until = until)
            return when (q.reason) {
                null -> null
                AlertQuietReason.Muted -> QuietSo("muted", until = until)
                AlertQuietReason.AfterCarbs -> treatment("carbs", by.carbsS)
                AlertQuietReason.AfterInsulin -> treatment("rapid", by.rapidS)
                AlertQuietReason.FallingBack -> QuietSo("falling_back")
                AlertQuietReason.RisingBack -> QuietSo("rising_back")
            }
        }

        fun linkOf(
            f: FollowState,
            s: GlucoseState,
        ): ToWindow {
            val following = f as? FollowState.Following
            return Link(
                state =
                    when (f) {
                        FollowState.Loading -> "loading"
                        FollowState.NotFollowing -> "none"
                        is FollowState.Unreadable -> "unreadable"
                        FollowState.Damaged -> "damaged"
                        is FollowState.Following -> f.status.name.id()
                    },
                code = following?.code,
                pairing = following?.pairing?.code,
                problem = null,
                name = following?.wearer?.name ?: s.link?.wearerName,
                me = null,
                canWrite = following?.canWrite == true,
                path = null,
                held = 0,
                heldSince = null,
                keysUnreadable = f is FollowState.Unreadable,
            )
        }
    }
}
