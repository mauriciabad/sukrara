// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Undated
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomBursts
import app.mauri.sukrara.core.model.dexcomapp.DexcomDiagnostic
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomPost
import app.mauri.sukrara.core.model.dexcomapp.DexcomRead
import app.mauri.sukrara.core.model.dexcomapp.DexcomReading
import app.mauri.sukrara.core.model.dexcomapp.DexcomReadings
import app.mauri.sukrara.core.model.dexcomapp.DexcomReason
import app.mauri.sukrara.core.model.dexcomapp.DexcomRepeats
import app.mauri.sukrara.core.model.dexcomapp.DexcomShowing
import app.mauri.sukrara.core.model.dexcomapp.DexcomState
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.model.notifications.DiagnosticLines
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.integrations.nightscout.site.NsSensorLife
import app.mauri.sukrara.integrations.notifications.AppCheckRecord
import app.mauri.sukrara.integrations.notifications.AppChecking
import app.mauri.sukrara.integrations.notifications.AppNotifications
import app.mauri.sukrara.integrations.notifications.ListenerKeeper
import app.mauri.sukrara.integrations.notifications.SelfChecks
import app.mauri.sukrara.integrations.notifications.keeping
import app.mauri.sukrara.integrations.notifications.recordOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Instant

/** A number of unknown age as stored: the time of the post that showed it first, mg/dL. */
@Serializable
data class DexcomHeld(
    val t: Long,
    val mgdl: Int,
)

/**
 * What the source remembers (typed state file `dexcom-app`): the checks of the Dexcom apps' versions, the app it reads
 * ([app], the person's choice when there are several; "" = none yet) and which other ones were here then ([others]), what
 * [DexcomReadings] keeps, the newest post Sukrara could read (its state, arrow and reason) and the numbers of unknown age of the
 * last minutes. A lost file checks the app again and holds the first number: nothing is read wrong meanwhile.
 */
@Serializable
data class DexcomAppState(
    val checks: List<AppCheckRecord> = emptyList(),
    val app: String = "",
    val others: List<String> = emptyList(),
    val shown: Int? = null,
    val shownUnit: String? = null,
    val lastT: Long? = null,
    val lastMgdl: Int? = null,
    val lastRate: Double? = null,
    val postT: Long? = null,
    /**
     * The newest post of the glucose Sukrara could read: a `DexcomState`, its arrow and `DexcomReason`, and since when that
     * reason stands. One it refused changes none of it, only [refusedInARow].
     */
    val last: String? = null,
    val arrow: Int? = null,
    val reason: String? = null,
    val reasonSinceS: Long = 0,
    val refusedInARow: Int = 0,
    /** Oldest first, none older than [DexcomAppSource.HELD_S] or the last reading. */
    val held: List<DexcomHeld> = emptyList(),
    /** When the number shown was held (its post). */
    val heldS: Long = 0,
    /** Since when nobody reads it (another source, no page open), 0 = it is read. */
    val leftS: Long = 0,
) {
    /** What the reader goes on with. */
    val readings: DexcomReadings.State
        get() =
            DexcomReadings.State(
                shown = shown,
                shownUnit = GlucoseUnit.entries.firstOrNull { it.key == shownUnit },
                lastT = lastT,
                lastMgdl = lastMgdl,
                lastRate = lastRate,
                postT = postT,
            )

    fun with(s: DexcomReadings.State) =
        copy(
            shown = s.shown,
            shownUnit = s.shownUnit?.key,
            lastT = s.lastT,
            lastMgdl = s.lastMgdl,
            lastRate = s.lastRate,
            postT = s.postT,
        )

    /** Nothing read yet from [app]: the checks stay, and which apps were here when it was chosen. */
    fun fresh(app: String) = DexcomAppState(checks = checks, app = app, others = others)
}

/** A Dexcom app on this phone that Sukrara reads: its package, name (*Dexcom G7*) and version. */
data class DexcomOnPhone(
    val pkg: String,
    val name: String,
    val version: String,
)

/**
 * What the pages show of it (setup's step, Settings › Source, home's reason): the notification [access] and whether the
 * listener is bound; the Dexcom apps on this phone ([apps]) and the one it reads ([app]; null = none here, or several and
 * the person hasn't said which); that version's check ([check] null = not run yet); how it is going ([health]); the newest
 * reading; a number of unknown age it shows now ([shows]); what a number that repeats is ([repeats]); and the app's own name
 * for the notification ([settingName], *Quick Glance*).
 */
data class DexcomAppPage(
    val access: Boolean = false,
    val restriction: AccessRestriction = AccessRestriction.None,
    val connected: Boolean = false,
    val apps: List<DexcomOnPhone> = emptyList(),
    val app: DexcomOnPhone? = null,
    val check: AppCheck? = null,
    val checking: AppChecking? = null,
    val result: AppCheckRecord? = null,
    val health: DexcomHealth = DexcomHealth.Waiting,
    val lastReading: Instant? = null,
    val shows: UndatedNumber? = null,
    val repeats: DexcomRepeats = DexcomRepeats(),
    val settingName: String? = null,
) {
    /**
     * The person has to say which one: several Dexcom apps here and none chosen, or the one chosen is gone and one that was beside
     * it is left. Each can be another person's sensor.
     */
    val choose: Boolean get() = app == null && apps.isNotEmpty()
}

/**
 * Glucose from the Dexcom app's own notification on this phone (docs/56, D10–D13): [DexcomFeed] hands each post, decided here.
 * A new version of the app is checked on the phone before anything it posts is trusted ([DexcomSelfCheck]); each post goes
 * through THE reader ([DexcomRead]); a number becomes a reading only when it was seen changing ([DexcomReadings]). What
 * can't be dated goes out as [undated], for the alerts and the words: a number that repeats and a low of unknown age.
 *
 * Offline, your own only, nothing from before it was chosen. One app at a time: another one starts over.
 */
class DexcomAppSource(
    private val phone: DexcomPhone,
    private val store: StateStore<DexcomAppState>,
    private val clock: Clock,
    /** The person's side of the sensor's life: the wear length and a manual start (the notification says neither). */
    private val life: Flow<LifeSettings> = flowOf(LifeSettings()),
    private val log: (String) -> Unit = {},
    /** Wakes a sleeping phone when the next number is late: an app that posts nothing meanwhile says nothing of it. */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
) : ReadingSource,
    DexcomFeed.Receiver {
    private sealed interface Event {
        data object Connected : Event

        /** It is read from now on (the source, or a page that shows it), or no longer. */
        class Wanted(
            val on: Boolean,
        ) : Event

        class Posted(
            val pkg: String,
            val versionCode: Long,
            val key: String,
            val post: DexcomPost,
            val app: LoadedDexcom,
        ) : Event

        class Refused(
            val pkg: String,
            val key: String,
        ) : Event

        class Removed(
            val key: String,
        ) : Event

        class Showing(
            val keys: Set<String>,
        ) : Event

        /** Check the installed version (again with [force]: *Check again*). */
        class Check(
            val force: Boolean,
        ) : Event

        class Choose(
            val pkg: String,
        ) : Event

        data object Left : Event

        data object Refresh : Event
    }

    private val events = Channel<Event>(Channel.UNLIMITED)
    private val out = Channel<List<Reading>>(BUFFERED_BATCHES, BufferOverflow.DROP_OLDEST)
    override val readings: Flow<List<Reading>> = out.receiveAsFlow()

    private val statusFlow = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
    override val status: StateFlow<SourceStatus> = statusFlow.asStateFlow()

    private val sensorFlow = MutableStateFlow<SensorState>(SensorState.Active(endsAt = null))
    override val sensor: StateFlow<SensorState> = sensorFlow.asStateFlow()

    private val undatedFlow = MutableStateFlow<Undated?>(null)
    override val undated: StateFlow<Undated?> = undatedFlow.asStateFlow()

    private val pageFlow = MutableStateFlow(DexcomAppPage())

    /** What the pages show. */
    val page: StateFlow<DexcomAppPage> = pageFlow.asStateFlow()

    private val checks = SelfChecks("dexcom", phone, clock, log)
    private val diagnostics = DiagnosticLines(log)
    private val bursts = DexcomBursts()

    /** The sensor's life (sources.json `none`): a manual start with the wear length; the notification says neither. */
    val sensorLife: Flow<NsSensor?> = life.map { lifeOf(it, clock.now()) }.distinctUntilChanged()

    private fun lifeOf(
        lf: LifeSettings,
        now: Instant,
    ): NsSensor? = NsSensorLife.effective(SourceKind.DexcomApp, null as NsSensor?, lf, now)

    private val source = MutableStateFlow(false)
    private val holds = MutableStateFlow(0)
    private val keeper = ListenerKeeper({ phone.accessGranted() }, phone.connected, { phone.rebind() }, { phone.toggle() })

    // the loop's own (one coroutine)
    private var reader = DexcomReadings()

    /** The app's posts showing now, by key: whether each has the glucose's view. */
    private val posts = HashMap<String, Boolean>()
    private var showing = DexcomShowing.None
    private var showingSinceS = 0L
    private var startedS = 0L

    /** Until when a number that repeats is believed, as last said: moved on in steps, not at every post. */
    private var sameUntilS = 0L

    /** The app has said something since it is read in this process ([Undated.heard]). */
    private var heard = false

    /** Another person's glucose from now on: not running until then, so that the start after it counts as one. */
    private var pausedUntilS = 0L
    private var settingName: Pair<String, String?>? = null
    private val rounds = MutableStateFlow(0L)

    /** The next number is late: said also on a phone that sleeps, so that the followers hear why. */
    private val late =
        wakes.slot {
            val before = rounds.value
            events.trySend(Event.Refresh)
            rounds.first { it > before }
        }

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    /** The Dexcom app is the source: the listener stays bound while it is, or while a page [hold]s it. */
    fun setSource(on: Boolean) {
        source.value = on
    }

    /** A page that shows how it is going is open (setup's step, Settings › Source): keeps the listener bound. */
    fun hold(): AutoCloseable {
        holds.update { it + 1 }
        return AutoCloseable { holds.update { it - 1 } }
    }

    /** Look again now (a page resumed: the access, or what is installed, may have changed). */
    fun refresh() {
        keeper.look()
        events.trySend(Event.Refresh)
    }

    /** Check the installed version now, even if it was checked (*Check again*). */
    fun checkAgain() {
        events.trySend(Event.Check(force = true))
    }

    /** Check the installed version when it hasn't been (setup, as soon as access is on). */
    fun ensureChecked() {
        events.trySend(Event.Check(force = false))
    }

    /** Read [pkg] from now on (several Dexcom apps here): it starts over, the readings stay. */
    fun choose(pkg: String) {
        events.trySend(Event.Choose(pkg))
    }

    /** Another person's glucose from now on: nothing read before goes into theirs, and its first number is held again. */
    fun leavePerson() {
        while (out.tryReceive().isSuccess) Unit
        events.trySend(Event.Left)
    }

    // MARK: DexcomFeed.Receiver (the readers' looper: hand off only)

    override fun connected() {
        events.trySend(Event.Connected)
    }

    override fun posted(
        pkg: String,
        versionCode: Long,
        key: String,
        post: DexcomPost,
        app: LoadedDexcom,
    ) {
        events.trySend(Event.Posted(pkg, versionCode, key, post, app))
    }

    override fun refused(
        pkg: String,
        key: String,
    ) {
        events.trySend(Event.Refused(pkg, key))
    }

    override fun removed(key: String) {
        events.trySend(Event.Removed(key))
    }

    override fun showing(keys: Set<String>) {
        events.trySend(Event.Showing(keys))
    }

    override fun updated(pkg: String) {
        events.trySend(Event.Check(force = false))
    }

    /** Runs for the app's life: posts are decided whether or not the hub collects (it gets them when it does). */
    fun start(scope: CoroutineScope) {
        DexcomFeed.receiver = this
        scope.keep("dexcom app", vital = true) {
            val st = store.data.first()
            startedS = nowS()
            reader = DexcomReadings(st.readings)
            // what showed when the process ended is taken to show still, until the listener says what does
            show(if (st.last != null) DexcomShowing.Glucose else DexcomShowing.None)
            while (true) {
                // nobody reads it: no round every 30 s for a phone that may never have had a Dexcom
                val e = if (wanted) withTimeoutOrNull(TICK_MS) { events.receive() } else events.receive()
                try {
                    e?.let { handle(it) }
                    publish()
                } catch (x: CancellationException) {
                    throw x
                } catch (x: Exception) {
                    log("dexcom app: ${x.javaClass.simpleName}")
                }
                rounds.update { it + 1 }
            }
        }
        scope.keep("dexcom app") {
            var was = false
            combine(source, holds) { s, h -> s || h > 0 }.distinctUntilChanged().collect { w ->
                // the start of the process isn't an end: what was known goes on
                if (w || was) events.trySend(Event.Wanted(w))
                was = w
                DexcomFeed.wanted.value = w
                if (w) AppNotifications.reread?.invoke(DexcomFeed)
                events.trySend(Event.Refresh)
            }
        }
        scope.keep("dexcom app") { keeper.keep(DexcomFeed.wanted.map { it == true }) }
        scope.keep("dexcom app") { phone.connected.collect { events.trySend(Event.Refresh) } }
        scope.keep("dexcom app") { life.collect { events.trySend(Event.Refresh) } }
        scope.keep("dexcom app") { checks.running.collect { events.trySend(Event.Refresh) } }
    }

    private fun nowS() = clock.now().epochSecond

    private val wanted: Boolean get() = source.value || holds.value > 0

    private suspend fun handle(e: Event) {
        when (e) {
            Event.Connected -> {
                reader.connect()
            }

            is Event.Wanted -> {
                heard = false
                if (e.on) readAgain() else store.update { it.copy(leftS = nowS()) }
            }

            is Event.Posted -> {
                if (wanted) posted(e)
            }

            is Event.Refused -> {
                if (wanted && e.pkg == inUse()) {
                    // it shows, though nobody can say what: not *no notification*
                    posts[e.key] = true
                    look()
                    store.update { it.copy(refusedInARow = it.refusedInARow + 1) }
                }
            }

            is Event.Removed -> {
                posts.remove(e.key)
                look()
            }

            is Event.Showing -> {
                posts.keys.retainAll(e.keys)
                look()
            }

            is Event.Check -> {
                // an update of an app nobody reads: checked when somebody does
                if (!wanted && !e.force) return
                val pkg = inUse() ?: return
                val code = phone.versionCode(pkg) ?: return
                if (!e.force && store.data
                        .first()
                        .checks
                        .recordOf(pkg, code) != null
                ) {
                    return
                }
                val app = withContext(phone.worker) { phone.load(pkg, code) }
                if (app != null) {
                    check(app)
                } else {
                    save(AppCheckRecord(pkg, code, phone.versionName(pkg).orEmpty(), AppCheck.Failed.id, 0, 1, listOf("resources")))
                }
            }

            is Event.Choose -> {
                if (e.pkg in phone.apps()) switchTo(e.pkg)
            }

            Event.Left -> {
                pausedUntilS = nowS() + PAUSE_S
                startOver(store.data.first().app)
                AppNotifications.reread?.invoke(DexcomFeed)
            }

            Event.Refresh -> {
                Unit
            }
        }
    }

    /**
     * Read from now on. What was known before counts only when it was read all along (setup's last tap: its page lets go, the
     * source starts): the same number after days as another source's would pass for the one of then, and a low not be said.
     * The listener may have been bound for another reader meanwhile: what it handed wasn't looked at.
     */
    private suspend fun readAgain() {
        val st = store.data.first()
        if (st.leftS > 0) {
            if (nowS() - st.leftS in 0..HANDOVER_S) store.update { it.copy(leftS = 0) } else startOver(st.app)
        }
        reader.connect()
    }

    /**
     * The app read now: the one chosen while it is here, else the only one here when it came after that choice (a G6 replaced by a
     * G7: the choice follows, and it starts over). Null: none here, or the person has to say which ([DexcomAppPage.choose]).
     */
    private suspend fun inUse(): String? {
        val here = phone.apps()
        val st = store.data.first()
        if (st.app in here) return st.app
        val only = here.singleOrNull() ?: return null
        // it was here when the person chose another one: it can be somebody else's sensor
        if (only in st.others) return null
        if (wanted) switchTo(only)
        return only
    }

    private suspend fun switchTo(pkg: String) {
        if (store.data.first().app == pkg) return
        val others = phone.apps() - pkg
        store.update { it.copy(others = others) }
        startOver(pkg)
        log("dexcom app: another app is read now")
        // its posts showing now
        AppNotifications.reread?.invoke(DexcomFeed)
    }

    private suspend fun startOver(app: String) {
        store.update { it.fresh(app) }
        reader = DexcomReadings()
        posts.clear()
        sameUntilS = 0
        heard = false
        late.cancel()
        look()
    }

    private suspend fun posted(e: Event.Posted) {
        if (e.pkg != inUse()) return
        val rec =
            store.data
                .first()
                .checks
                .recordOf(e.pkg, e.versionCode) ?: check(e.app)
        val r = DexcomRead.decide(e.post, e.app.layout, e.app.words)
        val t = e.post.postTime
        posts[e.key] = r.state != DexcomState.Ignored
        look()
        // the check failed: nothing it posts is read
        if (rec.check == AppCheck.Failed.id) return
        val version = phone.versionName(e.pkg).orEmpty()
        diagnostics.add(DexcomDiagnostic.post(version, e.post, e.app.layout))
        if (r.state == DexcomState.Ignored) {
            bursts.other(t)
            return
        }
        DexcomDiagnostic.trouble(version, e.post, e.app.layout, r)?.let(diagnostics::add)
        read(t, r, e.post.graph)
    }

    private suspend fun read(
        t: Long,
        r: DexcomReading,
        graph: Int?,
    ) {
        heard = true
        val before = reader.state
        val step = reader.post(t, r)
        // the listener handed it again
        if (step.did == DexcomReadings.Did.Older) return
        val s = reader.state
        if (r.state.glucose) {
            val since = before.lastT?.let { t - it }
            bursts.post(t, changed = s.shown != before.shown, picture = graph, sinceReadingS = since)?.let(log)
        }
        if (r.state == DexcomState.NotRecognised) {
            // one post Sukrara can't read says nothing: what the last one it could read said still stands, until the second
            store.update { it.with(s).copy(refusedInARow = it.refusedInARow + 1) }
            return
        }
        store.update { st ->
            val reason = r.reason?.id
            // (after a clock set back the readings of before are left out below the hub, #355: a new one is the newest there too)
            val held = st.held + listOfNotNull(step.unsure?.let { DexcomHeld(it.t, it.mgdl) })
            st.with(s).copy(
                last = r.state.name,
                arrow = r.arrow.takeIf { r.state == DexcomState.Value },
                reason = reason,
                reasonSinceS = if (reason == st.reason) st.reasonSinceS else t,
                refusedInARow = 0,
                held = held.filter { it.t > (s.lastT ?: 0) && t - it.t in 0..HELD_S }.takeLast(MAX_HELD),
                heldS = step.unsure?.t ?: st.heldS,
            )
        }
        step.reading?.let { g ->
            out.trySend(listOf(Reading(Instant.ofEpochSecond(g.t), g.mgdl, g.rate, SourceId.DexcomApp)))
        }
        // when it is still the same then, the followers hear of it
        (step.reading ?: step.unsure)?.let { g ->
            late.plan((g.t + DexcomHealth.STEADY_AFTER_S + 1 - nowS()).coerceAtLeast(0) * 1000)
        }
    }

    private suspend fun check(app: LoadedDexcom): AppCheckRecord =
        checks.run(app.pkg, app.versionCode) { progress -> phone.check(app, progress) }.also { save(it) }

    private suspend fun save(rec: AppCheckRecord) {
        store.update { it.copy(checks = it.checks.keeping(rec)) }
    }

    /** What of the app is in the shade now. */
    private fun look() =
        show(
            when {
                posts.any { it.value } -> DexcomShowing.Glucose
                posts.isNotEmpty() -> DexcomShowing.Other
                else -> DexcomShowing.None
            },
        )

    private fun show(what: DexcomShowing) {
        if (what == showing && showingSinceS > 0) return
        showing = what
        showingSinceS = nowS()
    }

    private suspend fun publish() {
        val pkg = inUse()
        val now = clock.now()
        val nowS = now.epochSecond
        val st = store.data.first()
        val code = pkg?.let(phone::versionCode)
        val rec = st.checks.recordOf(pkg, code)
        val running = checks.running.value?.takeIf { it.pkg == pkg && it.versionCode == code }
        val check = if (running != null) AppCheck.Checking else rec?.check?.let { id -> AppCheck.entries.firstOrNull { it.id == id } }
        val facts = facts(st, pkg != null, check, nowS)
        val health = DexcomHealth.of(facts)
        val lastReading = st.lastT?.let(Instant::ofEpochSecond)
        val shows =
            st.shown
                ?.takeIf { reader.holding && facts.last?.glucose == true }
                ?.let { UndatedNumber(Instant.ofEpochSecond(st.heldS), it) }
        val still = DexcomHealth.shown(facts)
        val until = still?.let { Instant.ofEpochSecond(believed(st.postT ?: 0, nowS)) }
        val held = st.held.filter { nowS - it.t <= HELD_S }.map { UndatedNumber(Instant.ofEpochSecond(it.t), it.mgdl) }
        // before the status that says the same, so that no surface sees one without the other
        undatedFlow.value =
            Undated(
                readingAt = lastReading,
                sameUntil = until.takeIf { still == DexcomHealth.Shown.Steady },
                stillUntil = until,
                // rules that start while it still shows an old one hear of it too
                held = if (still == DexcomHealth.Shown.Held && shows != null && shows !in held) held + shows else held,
                shows = shows,
                heard = heard,
            )
        sensorFlow.value =
            sensorOf(health, st, pkg) ?: lifeOf(life.first(), now)?.said(lastReading, now) ?: SensorState.Active(endsAt = null)
        statusFlow.value = if (nowS < pausedUntilS) SourceStatus.NotStarted else statusOf(health, facts, lastReading)
        val here = phone.apps().map { DexcomOnPhone(it, phone.name(it), phone.versionName(it).orEmpty()) }
        pageFlow.value =
            DexcomAppPage(
                access = facts.access,
                restriction = phone.restriction(),
                connected = phone.connected.value,
                apps = here,
                app = here.firstOrNull { it.pkg == pkg },
                check = check,
                checking = running,
                result = rec,
                health = health,
                lastReading = lastReading,
                shows = shows,
                repeats =
                    DexcomRepeats(
                        steady = still == DexcomHealth.Shown.Steady,
                        bound =
                            st.lastMgdl
                                ?.takeIf { facts.last == DexcomState.Low || facts.last == DexcomState.High }
                                ?.let { UndatedNumber(lastReading ?: now, it) },
                    ),
                settingName = settingName(pkg, code),
            )
    }

    private fun facts(
        st: DexcomAppState,
        installed: Boolean,
        check: AppCheck?,
        nowS: Long,
    ) = DexcomHealth.Facts(
        access = phone.accessGranted(),
        installed = installed,
        check = check ?: AppCheck.Checking,
        showing = showing,
        showingForS = nowS - showingSinceS,
        refusedInARow = st.refusedInARow,
        last = DexcomState.entries.firstOrNull { it.name == st.last },
        mgdl = st.shown,
        arrow = st.arrow,
        reason = DexcomReason.entries.firstOrNull { it.id == st.reason },
        postS = st.postT?.let { (nowS - it).coerceAtLeast(0) },
        readingS = st.lastT?.let { (nowS - it).coerceAtLeast(0) },
        heldS = if (reader.holding) (nowS - st.heldS).coerceAtLeast(0) else null,
    )

    /** The last post + [DexcomHealth.ALIVE_S], moved on at most every [STEP_S]: each move sets the alerts' timer again. */
    private fun believed(
        postT: Long,
        nowS: Long,
    ): Long {
        val until = postT + DexcomHealth.ALIVE_S
        if (sameUntilS <= nowS || until - sameUntilS >= STEP_S || until < sameUntilS) sameUntilS = until
        return sameUntilS
    }

    private fun statusOf(
        health: DexcomHealth,
        facts: DexcomHealth.Facts,
        lastReading: Instant?,
    ): SourceStatus {
        val since = lastReading ?: Instant.ofEpochSecond(startedS)

        fun quiet(problem: SourceProblem?) = SourceStatus.Interrupted(since, problem)
        if (health == DexcomHealth.SensorEnded) return quiet(SourceProblem.NoNewReadings)
        return when (DexcomHealth.status(facts)) {
            "live" -> lastReading?.let { SourceStatus.Live(it) } ?: SourceStatus.Connecting
            "connecting", "warmingUp" -> SourceStatus.Connecting
            "dexcomSame" -> quiet(SourceProblem.DexcomSame)
            "dexcomOld" -> quiet(SourceProblem.DexcomOld)
            "dexcomUnsure" -> quiet(SourceProblem.DexcomUnsure)
            "late" -> quiet(null)
            "dexcomAccess" -> quiet(SourceProblem.DexcomAccess)
            "dexcomMissing" -> quiet(SourceProblem.DexcomMissing)
            "dexcomQuiet" -> quiet(SourceProblem.DexcomQuiet)
            "dexcomChanged" -> quiet(SourceProblem.DexcomChanged)
            else -> quiet(SourceProblem.NoNewReadings)
        }
    }

    /** What the app itself says of its sensor: warming up since its first post that said so, or over. */
    private fun sensorOf(
        health: DexcomHealth,
        st: DexcomAppState,
        pkg: String?,
    ): SensorState? =
        when (health) {
            DexcomHealth.WarmingUp -> {
                val g6 = DexcomApps.ALL.firstOrNull { it.id == pkg }?.layout == DexcomApps.Persistent
                val since = Instant.ofEpochSecond(st.reasonSinceS)
                // the readings up to then are the last sensor's: they don't end this one's warm-up
                SensorState.WarmingUp(since.plusSeconds(if (g6) WARMUP_G6_S else WARMUP_G7_S), from = since)
            }

            DexcomHealth.SensorEnded -> {
                SensorState.Ended
            }

            else -> {
                null
            }
        }

    /** The app's own name for the notification with the glucose, looked up once per version, and only while it is read. */
    private suspend fun settingName(
        pkg: String?,
        code: Long?,
    ): String? {
        if (pkg == null || code == null) return null
        val key = "$pkg $code"
        settingName?.takeIf { it.first == key }?.let { return it.second }
        if (!wanted) return null
        return withContext(phone.worker) { phone.load(pkg, code)?.settingName }.also { settingName = key to it }
    }

    companion object {
        private const val TICK_MS = 30_000L
        private const val BUFFERED_BATCHES = 64

        /** How long a number of unknown age is one the alerts judge (alerts SPEC §1), in s. */
        const val HELD_S = 900L
        private const val MAX_HELD = 10

        /** The belief in a number that repeats moves on in steps of this (s). */
        const val STEP_S = 240L

        /** Not read for this long at most (s): one page let go and the source took over, nothing was missed. */
        const val HANDOVER_S = 10L

        /** After another person's: longer than a change of whose glucose takes (s). */
        const val PAUSE_S = 10L

        private const val WARMUP_G7_S = 30 * 60L
        private const val WARMUP_G6_S = 2 * 3600L
    }
}
