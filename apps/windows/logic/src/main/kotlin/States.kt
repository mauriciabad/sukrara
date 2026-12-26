// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.data.settings.MirroredGraph
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkPath
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.core.model.NotMonitoringReason
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.integrations.librelinkup.LluAccount
import app.mauri.sukrara.integrations.librelinkup.LluSourceView
import app.mauri.sukrara.integrations.minimed.CareLinkState
import app.mauri.sukrara.monitor.alerts.AlertsUp
import app.mauri.sukrara.monitor.alerts.NoDataWhy
import app.mauri.sukrara.protocol.event.SettingsPayload
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.sensor.juggluco.lan.LanView
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow as Changes
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.time.Duration
import java.time.Instant

/** What the sources beside LibreLinkUp say of themselves, each made where it is read. */
data class SetUps(
    val miniMed: SourceSetUp,
    val easyView: SourceSetUp,
    val lan: LanView,
    /** Nightscout and Dexcom Share. */
    val sites: List<SourceSetUp>,
)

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
    private val untold: Changes<String?> = (logic.follower.leaves?.outbox?.map { o -> o.leaves.lastOrNull { !it.told }?.wearer } ?: flowOf(null))

    private val setUps: Changes<SetUps> = combine(logic.miniMed.setUp, logic.easyView.setUp, logic.juggluco.view, logic.setUps, ::SetUps)

    /** In the order in which a change of whose glucose is told. */
    private val all =
        listOf(
            // first: another person's glucose and readings never go out beside a pump that has just left
            logic.pump,
            combine(logic.spec, logic.libreLinkUp.view, logic.libreLinkUp.account.saved, logic.people.data, setUps, ::sourcesOf),
            combine(logic.hub.state, logic.answeredAt, logic.pumpArrowsNow, logic.miniMed.someoneElse, ::glucoseOf),
            combine(logic.hub.state, logic.miniMed.clockBehind, minutes) { s, behind, _ ->
                val now = logic.moment.clock.now()
                val put = Duration.between(logic.moment.clock.here(now), now).seconds
                whyOf(s, now, behind, put.takeIf { it > 0 })
            },
            combine(logic.alerts.up, logic.hub.state, logic.settings.alertsInUse, logic.alertSettings, ::alertsOf),
            combine(logic.hub.state, logic.sensorDates, ::sensorOf),
            logic.logbook.state,
            combine(logic.hub.state, logic.source.data, logic.accountPump, logic.miniMed.health, ::wayOf),
            logic.follower.engine.wearerSettings.map(::sharedOf),
            logic.pairing.offers.map(::Offers),
            logic.unsaved.map { t -> Saves(t?.let { if (it == StorageTrouble.Full) "full" else "failing" }) },
            combine(
                combine(logic.following.state, logic.follower.engine.nearbyStatus, ::Pair), logic.hub.state, logic.me.data, logic.people.data, untold,
            ) { (link, nearby), s, me, all, who -> linkOf(link, s, me, all, who, nearby is NearbyStatus.Connected) },
        ).map { it.distinctUntilChanged() }

    /** What was sent last of each. */
    private val sent = arrayOfNulls<ToWindow>(all.size)

    suspend fun once() = all.forEachIndexed { i, f -> send(f.first().also { sent[i] = it }) }

    private val turn = Mutex()

    /** Each as it is now, not as it was when it was heard to change: [now] may have been there meanwhile. */
    private suspend fun send(i: Int) =
        turn.withLock {
            val now = all[i].first()
            if (now != sent[i]) send(now)
            sent[i] = now
        }

    /** What changed goes out now; [sources]: only that one, and the pump before it. */
    suspend fun now(sources: Boolean = false) = (if (sources) listOf(0, 1) else all.indices).forEach { send(it) }

    /** Not by itself while whose glucose it is changes: who changes it says when. */
    fun follow(scope: CoroutineScope) =
        all.forEachIndexed { i, f ->
            scope.launch { combine(f, logic.changing) { _, n -> n }.collect { if (it == 0) send(i) } }
        }

    companion object {
        private fun String.id() = replaceFirstChar(Char::lowercase)

        fun glucoseOf(
            s: GlucoseState,
            answered: Long?,
            pumpArrows: Boolean,
            /** The account that is read follows them. */
            follows: Boolean = false,
        ): ToWindow =
            Glucose(
                reading = s.latest?.let { Value(it.t.epochSecond, it.mgdl, WindowPresenter.flagOf(it.mgdl), it.rate, it.trend?.band, it.trend?.from?.name?.id()) },
                whose = s.spec?.person?.id,
                name = s.name,
                stale = s.latest?.toPoint()?.staleS?.toDouble(),
                start = s.monitoringStartedAt?.epochSecond,
                answered = answered,
                // with readings or none yet: as long as no data counts, a stop of Sukrara may cost an alert
                awaits = s.spec != null && s.monitoringStartedAt != null,
                // a followed phone's log is its owner's; any other source leaves the log to this PC
                ownLog = s.spec?.stream != true,
                someoneElse = s.spec?.person == Person.Theirs || follows,
                pumpArrows = pumpArrows,
            )

        fun whyOf(
            s: GlucoseState,
            now: Instant,
            /** By how many minutes the source knows the clock to be behind. */
            behind: Long? = null,
            /** By how many seconds the clock is put right ([Why.clockPut]). */
            put: Long? = null,
        ): ToWindow {
            val link = s.link
            val broken = s.source as? SourceStatus.Interrupted
            val quiet = link?.let { NoDataWhy.of(it, now) }
            val theirs = link?.source?.takeIf { quiet != null && quiet != NoDataWhy.WearerPhone }
            return Why(
                state =
                    when {
                        theirs != null -> theirs.st

                        // their phone isn't heard, or its readings don't come here
                        quiet != null -> "noNewReadings"

                        else ->
                            when (s.source) {
                                SourceStatus.NotStarted, SourceStatus.Connecting -> "connecting"
                                is SourceStatus.Live -> "live"
                                is SourceStatus.Interrupted -> "noNewReadings"
                            }
                    },
                problem = broken?.problem?.name?.id().takeIf { quiet == null },
                // the last reading there is: a source that has read none since its start gives the time of its last try
                since = (if (broken != null) s.latest?.t else link?.lastHeardAt.takeIf { quiet != null })?.epochSecond,
                until = (theirs?.until ?: broken?.until)?.epochSecond,
                clockBehind = s.clockBehind?.ahead?.toMinutes() ?: behind,
                clockPut = put,
                update = link?.update?.let { if (it == LinkUpdate.ThisApp) "this" else "wearer" },
                wearer = if (theirs != null) theirs.src else "phone".takeIf { quiet != null },
            )
        }

        fun alertsOf(
            up: AlertsUp,
            s: GlucoseState,
            inUse: AlertSettings?,
            own: AlertSettings,
        ): ToWindow {
            val a = s.alerts
            return Alerts(
                active = up.alerts.associate { it.firing.kind.group.wire to Active(it.firing.kind.wire, it.firing.at, it.firing.n) },
                quiets = a.quiet.map { Quiet(it.kind, it.matching, quietSo(it, a.treatmentQuiet), it.relaxMin, it.canRemindLess) },
                muteAllUntil = if (a.mutedUntilTurnedOff) null else a.mutedUntil?.epochSecond ?: 0,
                lifted = mapOf(Side.HIGH.wire to a.treatmentQuiet.rapidLiftedAt, Side.LOW.wire to a.treatmentQuiet.carbsLiftedAt).filterValues { it > 0 },
                nightUntil = a.nightUntil?.epochSecond,
                mirroring = inUse != null,
                rules = AlertSettingsCodec.toJson(inUse ?: own),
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
            ) = QuietSo("treatment", kind = what, at = window?.let { until?.minus(it) }, until = until)
            return when (q.reason) {
                null -> null
                AlertQuietReason.Muted -> QuietSo("muted", until = until)
                AlertQuietReason.AfterCarbs -> treatment("carbs", by.carbsS)
                AlertQuietReason.AfterInsulin -> treatment("rapid", by.rapidS)
                AlertQuietReason.FallingBack -> QuietSo("falling_back")
                AlertQuietReason.RisingBack -> QuietSo("rising_back")
            }
        }

        /** The hub's word of the sensor with the [dates] its source says; nothing of the sensor of the source before. */
        fun sensorOf(
            s: GlucoseState,
            dates: SensorDates?,
        ): ToWindow {
            if (s.spec == null || s.sensorOf != s.spec) return Sensor()
            val now =
                when (val it = s.sensor) {
                    is SensorState.Active -> Sensor(id = it.id, end = it.endsAt?.epochSecond)
                    is SensorState.PastEnd -> Sensor(id = it.id, end = it.endedAt.epochSecond)
                    is SensorState.WarmingUp -> Sensor(id = it.id, start = it.from?.epochSecond, warmUntil = it.readyAt?.epochSecond)
                    else -> Sensor()
                }
            // the two come a moment apart: never one sensor's dates with another's name
            val d = dates?.takeIf { now.id == null || it.id == null || now.id == it.id }
            val theirs = s.link?.source
            val end = d?.end ?: now.end
            return Sensor(
                kind = theirs?.sensor ?: d?.kind,
                id = now.id ?: d?.id,
                start = d?.start ?: now.start,
                end = end,
                warmUntil = d?.warmUntil ?: now.warmUntil,
                // a computer reads no sensor itself
                says = end?.let { "asked" },
                // before its end only the dates count: one that failed early has a new end
                ended = theirs?.takeIf { it.st == "ended" && end != null && it.at.epochSecond >= end }?.at?.epochSecond,
                manual = d?.manual == true,
            )
        }

        /** How the glucose comes, by Android's own rule ([SourceNow]); the pump's ways the window draws from `pump`. */
        fun wayOf(
            s: GlucoseState,
            source: SourceRecord,
            account: JsonObject?,
            careLink: OnlineHealth? = null,
        ): ToWindow {
            val now = SourceNow(
                spec = s.spec,
                name = s.name,
                latest = s.lastOfSource?.t,
                status = s.source,
                other = s.link?.source,
                // nobody signed in: that is where it stops
                careLink = (careLink ?: OnlineHealth.SignedOut).takeIf { s.spec?.kind == SourceKind.MiniMed },
                signedOut = s.spec?.online == true && s.notMonitoring == NotMonitoringReason.NoSensorYet,
            ).flow(0)
            return Flow(
                name = now.name.takeIf { s.spec != null },
                site = source.nightscoutUrl.takeIf { s.spec?.kind == SourceKind.Nightscout }?.substringAfter("://")?.substringBefore('/')?.ifEmpty { null },
                links = now.links.entries.associate { (link, how) -> link.id to how.id },
                otherSource = now.otherSource?.id,
                account = account,
            )
        }

        /** By schema id, as `start` brings this PC's own. */
        fun sharedOf(p: SettingsPayload?): ToWindow =
            WearerShares(
                p?.let {
                    val graph = MirroredGraph.ids.mapNotNull { id -> it.graph[MirroredGraph.wireKey(id)]?.let { v -> id to v } }
                    JsonObject(graph.toMap() + ("alerts" to it.alerts))
                },
            )

        fun sourcesOf(
            spec: SourceSpec?,
            llu: LluSourceView,
            saved: LluAccount.Saved,
            histories: HistoryIndex,
            others: SetUps,
        ): ToWindow {
            // one that an account still stands for isn't kept beside it: it comes back when that is chosen
            val stand =
                listOfNotNull(
                    llu.patient.ifEmpty { null }?.let { Whom(SourceKind.LibreLinkUp, it).key },
                    others.lan.held.ifEmpty { null }?.takeIf { others.lan.address.isNotEmpty() }?.let { Whom(SourceKind.PhoneApp, it).key },
                    others.miniMed.reads?.let { Whom(SourceKind.MiniMed, CareLinkState.whose(others.miniMed.account.orEmpty(), it)).key },
                ) + others.sites.mapNotNull { s -> s.reads?.let { "${s.kind}:$it" } }
            return Sources(
                chosen = spec?.let { Chosen(it.person.id, OnThisNetwork.idOf(it.kind)) },
                list =
                    listOf(
                        SourceSetUp(
                            kind = SourceKind.LibreLinkUp.id,
                            account = llu.email.ifEmpty { null },
                            state = if (llu.signedIn) llu.health.name.id() else "signedOut".takeIf { saved is LluAccount.Saved.Readable },
                            people = llu.people.map { Someone(it.id, it.name) },
                            last = llu.newest?.epochSecond,
                            reads = llu.patient.ifEmpty { null },
                            waits = llu.pending?.let { Waits(it.id, it.name, glucose = true, other = llu.held.isNotEmpty() && llu.held != it.id) },
                            held = llu.held.ifEmpty { null },
                            trouble = "lost".takeIf { saved == LluAccount.Saved.Unreadable },
                            until = llu.until?.epochSecond,
                            ahead = llu.ahead?.let { Ahead(it.start.epochSecond, it.end.epochSecond) },
                        ),
                        others.miniMed,
                        OnThisNetwork.shown(others.lan),
                        SourceSetUp(kind = SourceKind.Sukrara.id),
                    ) + others.sites,
                pumps = listOf(others.easyView),
                kept =
                    histories.others.filter { h -> stand.none { it in h.people } }.sortedByDescending { it.at }
                        .map { KeptHistory(it.id, SourceKind.of(it.kind)?.let(OnThisNetwork::idOf).orEmpty(), it.name, it.at) },
                keepsApart = true,
            )
        }

        fun linkOf(
            f: FollowState,
            s: GlucoseState,
            me: Me,
            histories: HistoryIndex,
            untold: String?,
            /** Over Bluetooth, and it proved that it is theirs. */
            nearby: Boolean,
        ): ToWindow {
            val following = f as? FollowState.Following
            return Link(
                state =
                    when (f) {
                        FollowState.Loading, FollowState.NotFollowing -> "notFollowing"

                        is FollowState.Unreadable, FollowState.Damaged -> "broken"

                        is FollowState.Following ->
                            when (f.status) {
                                FollowStatus.New -> "joining"
                                FollowStatus.Requested -> "requested"
                                FollowStatus.Active -> "following"
                                FollowStatus.Declined -> "declined"
                                FollowStatus.InviteUsed -> "inviteUsed"
                                FollowStatus.Revoked -> "revoked"
                                FollowStatus.Expired -> "inviteExpired"
                            }
                    },
                code = following?.code?.takeIf { following.status == FollowStatus.Requested },
                pairing = following?.pairing?.let { Pairing(it.code, it.confirmed) },
                problem =
                    when (f) {
                        is FollowState.Unreadable -> "keyUnreadable"
                        FollowState.Damaged -> "stateDamaged"
                        else -> null
                    },
                name = following?.wearer?.name ?: s.link?.wearerName,
                canWrite = following?.canWrite == true,
                keysUnreadable = f is FollowState.Unreadable,
                me = following?.me?.let { Me(it.name, it.avatar?.json) } ?: me.takeIf { it.name.isNotEmpty() },
                path =
                    following?.takeIf { it.status == FollowStatus.Active }
                        ?.let { link -> LinkPath.of(nearby, link.relays.values.count { it.connected })?.name?.id() },
                held = histories.current.people.any { it.startsWith("${SourceKind.Sukrara.id}:") },
                avatar = following?.wearer?.avatar?.json,
                status = following?.source?.let { TheirSource(it.src, it.st, it.at.epochSecond, it.sensor, it.until?.epochSecond, it.every) },
                untold = untold,
            )
        }
    }
}
