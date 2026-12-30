// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CarPort
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The application waits for its own storage and settings. The Android Auto adapter has no sensor access. */
interface CarDisplayHost {
    suspend fun carDisplay(): Flow<CarScene>

    suspend fun toggleCarReadingSize()
}

/** What this phone remembers of cars (state file `car`): no setting, never exported. */
@Serializable
data class CarRecord(
    /** A car was connected at least once: home's tip is for whoever has one. */
    val seen: Boolean = false,
)

/** What the car draws from, as `AppGraph` has it: the same flows as the widgets'. */
class CarInflow(
    val choices: Flow<CarChoices>,
    val glucose: Flow<GlucoseState>,
    val treatments: Flow<List<Treatment>>,
    val config: Flow<GraphConfig>,
    val stored: Flow<List<Reading>>,
    val older: Flow<List<GlucosePoint>>,
    val pump: Flow<PumpState>,
    /** The monitor's freshness steps, and changes of the clock, the language and how a time is written. */
    val ticks: Flow<Unit>,
    /** [CarFacts]'s defaults, except in a debug build's bench. */
    val facts: Flow<CarFacts> = flowOf(CarFacts()),
)

/**
 * The glucose on the cover of whatever music plays, on the car's screen only (#366, docs/58). Built by `AppGraph`, started once
 * storage is open ([start]).
 *
 * **While no car is connected or the switch is off, nothing runs** but a receiver that hears a car connect. Then everything lives in
 * one coroutine on a thread of its own ([drive]), and whatever ends it (the car, the switch, a failure) takes the card away. It holds
 * no wake lock and starts no service: with the monitoring service gone nothing would bring a reading, so the card goes too.
 */
class CarModule(
    private val context: Context,
    private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
    private val clock: Clock,
    private val from: CarInflow,
    private val record: StateStore<CarRecord>,
    private val access: MusicAccess,
    /** The diagnostic log: what happened, never a song or a value. */
    private val log: (String) -> Unit,
    private val looper: () -> Looper = { HandlerThread("car").apply { start() }.looper },
) {
    private val link = AndroidCarLink(context, dispatchers.io)
    private val shelf = MemoryShelf(context.packageName + CarCoverProvider.AUTHORITY_SUFFIX)

    /** The car thread: made for the first car, then kept (it sleeps). */
    private val handler by lazy { Handler(looper()) }
    private val thread: CoroutineDispatcher by lazy { handler.asCoroutineDispatcher("car") }
    private val life by lazy { CardLife(scope + thread, AndroidCardSession(context, handler), shelf) }
    private val last = LastMusic()

    private val connected = MutableStateFlow(false)
    private val letter = MutableStateFlow<Char?>(null)
    private val onCard = MutableStateFlow(OnCard())
    private val looks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val shown = MutableStateFlow(CarState())
    private val mayTap = MutableStateFlow<Boolean?>(null)

    val port: CarPort =
        object : CarPort {
            override val state: StateFlow<CarState> = shown.asStateFlow()

            override val carMayTap: StateFlow<Boolean?> = mayTap.asStateFlow()

            override fun refresh() {
                scope.launch(dispatchers.io) { readPhone() }
                looks.tryEmit(Unit)
            }

            override fun openAccess() = access.openPage()

            override fun openAppInfo() = access.openAppInfo()

            override fun showLetter(letter: Char?) {
                this@CarModule.letter.value = letter
            }
        }

    fun start() {
        CarCoverProvider.shelf = shelf
        scope.keep("car link") {
            var leaving: Job? = null
            link.connected.collect { answer ->
                // over before anything else is said: it would take a new car's word back
                leaving?.cancelAndJoin()
                if (mayTap.value == true && answer != true) {
                    leaving =
                        launch {
                            cardsGone()
                            mayTap.value = answer
                        }
                } else {
                    mayTap.value = answer
                }
                val now = answer == true
                if (now != connected.value) log(if (now) "Android Auto connected" else "Android Auto gone")
                // the check's last letter goes with the car
                if (!now) letter.value = null
                connected.value = now
                if (now) record.update { it.copy(seen = true) }
            }
        }
        scope.keep("car state") {
            readPhone()
            combine(connected, record.data, onCard, ::Triple).collect { (car, r, on) ->
                val app = on.music?.let(::nameOf)
                shown.update {
                    it.copy(
                        connected = car,
                        everConnected = car || r.seen,
                        onMusicOf = app,
                        ownCard = on.own,
                        ownCardWaits = on.ownWaits,
                        soon = on.soon,
                    )
                }
            }
        }
        scope.keep("car card") {
            // where no glucose may stand, nobody listens to the music and nothing is read
            val on = combine(from.choices, connected, from.facts, letter) { c, car, f, l -> c.on && car && (f.shows || l != null) }
            on.distinctUntilChanged().collectLatest { if (it) drive() }
        }
    }

    /** Until no card of ours can be on the car's screen. By the clock that goes on while the phone sleeps, which [delay]'s doesn't. */
    private suspend fun cardsGone() {
        val since = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - since < TAPS_MS) delay(TAPS_LOOK_MS)
    }

    /** A car is connected and the switch is on, until either ends. */
    private suspend fun drive() =
        withContext(thread) {
            coroutineScope {
                val music = SessionWatch(context, access, handler, last, log)
                val controller =
                    CarController(
                        scope = this,
                        life = life,
                        watch = music,
                        remote = music,
                        painter = GlucosePainter(context, clock, dispatchers.default.limitedParallelism(1)),
                        shelf = shelf,
                        access = access::granted,
                        own = ::ownSong,
                        nowS = { clock.now().epochSecond },
                        log = log,
                    )
                // an Android Auto that ended without a word while the switch was off
                link.look()
                try {
                    launch { scenes().collect(controller::scene) }
                    launch { controller.onCard.collect { onCard.value = it } }
                    launch { merge(from.ticks, looks).collect { controller.look() } }
                    while (true) {
                        delay(LOOK_MS)
                        link.look()
                        controller.look()
                    }
                } finally {
                    controller.end()
                    onCard.value = OnCard()
                    // Android Auto is gone: nobody may open a glucose any more
                    if (!connected.value) shelf.takeGlucose()
                }
            }
        }

    /** Collected only for the lifetime of a visible Android Auto screen. No media session or notification access. */
    fun display(): Flow<CarScene> =
        channelFlow {
            // The initial connection broadcast can precede this process, even without any music.
            launch {
                while (true) {
                    link.look()
                    delay(if (connected.value) LOOK_MS else AndroidCarLink.AGAIN_MS)
                }
            }
            combine(scenes(), from.ticks.onStart { emit(Unit) }) { scene, _ -> scene }.collect { send(it) }
        }.conflate()

    private fun scenes(): Flow<CarScene> {
        val glucose =
            combine(from.glucose, from.treatments, from.pump, from.config) { g, t, p, c ->
                CarScene(CarChoices(), connected = false, CarFacts(), g, t, p, c)
            }
        // the stored days start empty, so a slow read never holds the card
        val days = combine(from.stored.onStart { emit(emptyList()) }, from.older.onStart { emit(emptyList()) }, ::Pair)
        return combine(glucose, days, from.choices, from.facts, combine(connected, letter, ::Pair)) { s, d, c, f, (car, l) ->
            s.copy(choices = c, connected = car, facts = f, stored = d.first, older = d.second, letter = l)
        }
    }

    private fun ownSong() =
        Song(
            title = context.applicationInfo.loadLabel(context.packageManager).toString(),
            artist = context.getString(R.string.car_own_card),
            album = null,
            durationMs = 0,
            cover = null,
        )

    private fun nameOf(app: String): String =
        try {
            context.packageManager.run { getApplicationLabel(getApplicationInfo(app, 0)).toString() }
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            // a music app that Android hides from Sukrara (the manifest's queries)
            app
        }

    private fun readPhone() {
        val auto = runCatching { context.packageManager.getApplicationInfo(AndroidCarLink.ANDROID_AUTO, 0).enabled }.getOrDefault(false)
        val granted = access.granted()
        val restriction = access.restriction()
        shown.update { it.copy(installed = auto, access = granted, restriction = restriction) }
    }

    internal companion object {
        /** How often what never says that it changed is looked at while a car is connected: the access, the connection, ms. */
        private const val LOOK_MS = 60_000L

        /**
         * How long after Android Auto's last word of a car a tap there may still open Sukrara, ms: our card says goodbye for up to
         * [CardLife.GOODBYE_MOST_MS], and Android Auto keeps an ended one for 3 to 7 s more. As much again for a slow phone.
         */
        const val TAPS_MS = 30_000L
        private const val TAPS_LOOK_MS = 1_000L
    }
}
