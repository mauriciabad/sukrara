// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco.lan

import app.mauri.sukrara.core.model.CallOutcome
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorLife
import app.mauri.sukrara.sensor.juggluco.JugglucoHistory
import app.mauri.sukrara.sensor.juggluco.JugglucoHistoryView
import app.mauri.sukrara.sensor.juggluco.JugglucoPair
import app.mauri.sukrara.sensor.juggluco.JugglucoRefusedException
import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import app.mauri.sukrara.sensor.juggluco.JugglucoSink
import app.mauri.sukrara.sensor.juggluco.JugglucoSource
import app.mauri.sukrara.sensor.juggluco.JugglucoStatus
import app.mauri.sukrara.sensor.juggluco.JugglucoTurns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** A phone a look found; [secret]: it wants its API secret, and can't say before that whether it is Juggluco. */
data class LanFound(
    val address: LanAddress,
    val secret: Boolean,
)

/** What Settings › Source shows of Juggluco on this network. */
data class LanView(
    /** Of the phone chosen; "" = none. */
    val address: String = "",
    /** An API secret is kept. */
    val secret: Boolean = false,
    val health: OnlineHealth = OnlineHealth.Connecting,
    val newest: Instant? = null,
    /** The sensor whose readings count, or the phone's address when it names none; "" = no reading yet. */
    val reads: String = "",
    /** Both sensors while Juggluco reads two, else none. */
    val sensors: List<String> = emptyList(),
    /** Another Juggluco that the person has to say of whom it is, and whether they didn't want to. */
    val waits: String? = null,
    val declined: Boolean = false,
    /** Whose readings are here from it; "" = nobody's. */
    val held: String = "",
    val history: JugglucoHistoryView = JugglucoHistoryView(),
    /** What the last look found, null = nobody has looked. */
    val found: List<LanFound>? = null,
)

/** The times [LanJuggluco] keeps (ms); a test's are shorter. */
data class LanPace(
    /** Between two tries of a phone that doesn't answer: the first wait, twice as long each time, and the longest. */
    val first: Long = 5_000,
    val most: Long = 60_000,
    /** Between two looks for a phone that has gone, and for one that answers and has nothing new. */
    val lookGone: Long = 60_000,
    val lookQuiet: Long = 300_000,
    /** How often it is seen whether one has gone quiet. */
    val check: Long = 30_000,
    /** A connection that lasted no longer is followed by a wait. */
    val short: Long = 10_000,
    /** The longest a look takes that the person asked for. */
    val look: Long = 28_000,
)

/**
 * Glucose from Juggluco's web server on another device of the home network (docs/FEATURES.md "Juggluco on this network"). A phone
 * is read by Android's own reader of Juggluco ([JugglucoSource]: history, live stream, two sensors at once; [JugglucoHistory]: everything
 * it has, once), one of them for each connection. This class is what a phone away from the reader needs besides:
 *
 * - **Nothing is asked before the person's yes**: nothing is looked for without [look], nothing read without [site].
 * - **Whose it is** is asked of the phone before each connection ([whose]): the address may be another phone's by now, or the phone
 *   another person's. Then nothing of it is read until the person has answered ([patient]).
 * - A phone that has gone, or has had nothing new for 15 minutes, is looked for in its own network ([lookAround]): its address
 *   changes by itself, its sensors don't.
 *
 * It runs only while the hub collects [readings]. Everything it opens goes through [LanHttp].
 */
class LanJuggluco(
    private val memory: LanMemory,
    private val secret: JugglucoSecret,
    private val home: HomeNetwork,
    /** The readings of whoever's history is here. */
    private val stored: ReadingsRepository,
    /** Of whom of [LanRecord.people] that history is: nobody when another source brought it. */
    private val here: suspend () -> Set<String>,
    /** The secret of a phone that isn't read yet. */
    private val typed: LanTypedSecret,
    private val network: NetworkState,
    private val clock: Clock,
    /** A clock that never jumps and runs on through a sleep (ms). */
    private val elapsed: () -> Long,
    private val io: CoroutineDispatcher,
    /** How long a sensor lasts (min): Juggluco says only when it started. */
    private val wearMin: Flow<Int>,
    private val wakes: Wakes = Wakes.none(elapsed),
    private val pace: LanPace = LanPace(),
    private val log: (String) -> Unit = {},
) : ReadingSource {
    private val http = LanHttp(home, clock::now)

    private val statusFlow = MutableStateFlow<SourceStatus>(SourceStatus.NotStarted)
    override val status: StateFlow<SourceStatus> = statusFlow.asStateFlow()

    private val sensorFlow = MutableStateFlow<SensorState>(SensorState.Active(endsAt = null))
    override val sensor: StateFlow<SensorState> = sensorFlow.asStateFlow()

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    /** Whose history its readings go into; "" = nobody's yet, or no phone is chosen. */
    val who: StateFlow<String> get() = memory.who

    private val answered = MutableStateFlow<Long?>(null)

    /** When the phone last answered in this run (epoch s), with a reading or without; null = not yet. */
    val answeredAt: StateFlow<Long?> = answered.asStateFlow()

    /** What the phone at [of] has said in this run. */
    private data class Live(
        val of: String = "",
        val outcome: CallOutcome? = null,
        val newest: Instant? = null,
        val info: SensorInfo? = null,
        val pair: JugglucoPair? = null,
        /** It is being read, or tried. */
        val running: Boolean = false,
        /** The live stream is open. */
        val open: Boolean = false,
        /** When it was last asked while it isn't read: what it said was so then. */
        val at: Instant? = null,
    )

    private val live = MutableStateFlow(Live())
    private val found = MutableStateFlow<List<LanFound>?>(null)
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    /** Counts the tries that ended, with an answer or without. */
    private val rounds = MutableStateFlow(0)

    @Volatile private var wear = 0

    /** What the person asks for, one after the other. */
    private val commands = Mutex()

    private val histories = ConcurrentHashMap<String, JugglucoHistory>()

    private fun historyOf(key: String) = histories.computeIfAbsent(key) { JugglucoHistory(memory.fillOf(it), clock, log = log) }

    /** Before anything is shown of it. */
    suspend fun load() {
        memory.load()
        takeTyped()
        secret.refresh()
    }

    /** The secret typed for the phone that is read from now on takes the place of the one before; a start does what an end cut off. */
    private suspend fun takeTyped() {
        val r = memory.now.value
        // one that waits is at the address of theirs
        if (!r.picked && r.waits?.address == r.address) return
        secret.save(typed.of(r.address) ?: return)
        typed.forget()
    }

    val view: Flow<LanView> =
        combine(
            combine(memory.now, live, ::Pair),
            secret.isSet,
            memory.now.map { it.read }.distinctUntilChanged().flatMapLatest { if (it.isEmpty()) flowOf(JugglucoHistoryView()) else historyOf(it).view },
            found,
            ticker(),
        ) { (r, l), isSet, history, seen, _ ->
            LanView(
                address = r.address,
                secret = isSet == true,
                health = health(l),
                newest = l.newest,
                // one the person chose and that nobody has said whose it is: nobody's yet
                reads = if (r.address.isEmpty() || r.picked) "" else l.pair?.counts ?: r.person.reads,
                sensors = l.pair?.let { p -> p.other?.let { listOf(p.counts, it) } }.orEmpty(),
                waits = r.waits?.address,
                declined = r.refused,
                held = r.read,
                history = history,
                found = seen,
            )
        }.distinctUntilChanged()

    /** The sensor whose readings count, with the length the person gave it; null = not said yet. */
    val sensorLife: Flow<SensorInfo?> =
        combine(live.map { it.info }.distinctUntilChanged(), wearMin) { info, days ->
            info?.let { SensorLife.fromStart(it.serial, it.startEpoch, days) }
        }.distinctUntilChanged()

    private fun ticker() =
        flow {
            while (true) {
                emit(Unit)
                delay(TICK_MS)
            }
        }

    // region what the person asks

    /** Looks once for the phones on this computer's networks; nothing but whether it is Juggluco is asked of any. Null = everywhere, else why not. */
    suspend fun look(): String? {
        val hosts = home.networks().sortedByDescending { it.prefix }.flatMap { it.others() }.distinct()
        if (hosts.isEmpty()) return "offline"
        val seen = ConcurrentHashMap<LanAddress, Boolean>()
        val whole =
            withTimeoutOrNull(pace.look) {
                http.sweep(hosts) { at, answer -> seen[at] = answer == LanAnswer.Refused }
                true
            }
        found.value = seen.map { (at, refused) -> LanFound(at, refused) }.sortedBy { it.address.ip }
        // the phone may be where nobody has looked
        return if (whole == true) null else "unreachable"
    }

    /**
     * The person's yes to the phone at [url]. [token]: its API secret, null = the one that is kept, empty = none from now on. [same]: the
     * history that is here goes on with it, or it is somebody else's; null = nobody was asked. [holds]: what [same] was said of is still
     * so. [change] runs what it is given, with whether another person's history is to be read from then on. Null = it is read from now
     * on, unless it is another one that waits for an answer: whoever is read stays until then. Else why not, and nothing changed.
     */
    suspend fun site(
        url: String,
        token: String?,
        same: Boolean?,
        holds: () -> Boolean,
        change: suspend (another: Boolean, block: suspend () -> Unit) -> Unit,
    ): String? {
        val at = LanAddress.of(url) ?: return "notHome"
        commands.withLock {
            val its = token?.trim() ?: typed.of(at.toString())
            val asked = http.ask(at, if (its == null) secret.read() else its.ifEmpty { null })
            when (asked.answer) {
                LanAnswer.Nobody -> return if (network.online()) "unreachable" else "offline"
                LanAnswer.Other -> return "notJuggluco"
                LanAnswer.Refused -> return "refused"
                LanAnswer.Juggluco -> Unit
            }
            val page = http.newest(at, asked.secret) ?: return "unreachable"
            val r = memory.now.value
            val whose = r.person.whose(page, r.waits, { http.before(at, asked.secret, it) }, ::isHere) ?: return "unreachable"
            val own = here()
            val sensors: Set<String> =
                when (whose) {
                    LanWhose.Unsaid -> emptySet()

                    is LanWhose.Another -> whose.sensors

                    // said to be theirs once: taken back whole, or its older sensors would still say so
                    is LanWhose.Theirs -> if (same == false) whose.sensors + (knownBy(r, own, at, asked.secret) ?: return "unreachable") else whose.sensors
                }
            // of nobody that is read, and nobody was asked
            val waits = LanStranger(at.toString(), sensors, chosen = true).takeIf { whose is LanWhose.Another && same == null }
            val names = LanStranger(at.toString(), sensors).names
            if (!holds()) return "changed"
            if (waits != null && r.address.isNotEmpty() && !r.picked) {
                // whoever is read goes on being read until the person answers
                typed.keep(at.toString(), its)
                memory.update { it.copy(waits = waits, declined = it.declined - names) }
                return null
            }
            val read = if (waits != null) r.read else r.whom(sensors, whose is LanWhose.Theirs, same, own)
            val next = { was: LanRecord ->
                val chosen = was.copy(address = at.toString(), read = read, waits = waits, picked = true, declined = was.declined - names)
                if (waits != null) {
                    chosen
                } else {
                    (if (same == false) chosen.parted(own, sensors) else chosen)
                        .with(read) { p -> (if (same != null && whose != LanWhose.Unsaid) p.joined(sensors) else p).saw(page, sensors, at) }
                        .let { it.copy(picked = whose == LanWhose.Unsaid || it.person.untold) }
                }
            }
            change(read != r.read) {
                typed.keep(at.toString(), its)
                live.update { Live(at.toString(), CallOutcome.Ok, page.newest.takeIf { waits == null }, running = it.running, at = clock.now()) }
                memory.update(next)
                takeTyped()
            }
        }
        return null
    }

    /** The sensors by which the phone at [at] could be taken for [those]' ([whose]); null = it didn't say. */
    private suspend fun knownBy(
        r: LanRecord,
        those: Set<String>,
        at: LanAddress,
        key: String?,
    ): Set<String>? {
        val all = LinkedHashSet<String>()
        for (s in those.mapNotNull { r.people[it]?.seenS }.toSet() + clock.now().epochSecond) all += (http.before(at, key, s + 1) ?: return null).sensors
        return all
    }

    /**
     * Whom to read: the one that waits, whose the person says it is ([same]; [id] null = they don't: it waits on, and whoever is read
     * stays), or the other of the two sensors Juggluco reads. [holds], [change] as in [site]. Null = done, else why not.
     */
    suspend fun patient(
        id: String?,
        same: Boolean?,
        holds: () -> Boolean,
        change: suspend (another: Boolean, block: suspend () -> Unit) -> Unit,
    ): String? {
        commands.withLock {
            // what was asked for before it may have opened another history
            if (!holds()) return "changed"
            val r = memory.now.value
            val other = r.waits
            if (id == null) {
                if (other != null) memory.update { it.copy(declined = it.declined + other.names) }
                return null
            }
            if (other != null && id == other.address) {
                if (same == null) return "whose"
                val own = here()
                val read = r.whom(other.sensors, theirs = false, same, own)
                change(read != r.read) {
                    live.update { Live(other.address, running = it.running) }
                    memory.update { was ->
                        (if (same) was else was.parted(own, other.sensors))
                            .copy(address = other.address, read = read, waits = null, declined = was.declined - other.names)
                            .with(read) { it.joined(other.sensors) }
                            .let { it.copy(picked = it.person.untold) }
                    }
                    takeTyped()
                }
                return null
            }
            val pair = live.value.pair
            return when {
                id == pair?.counts -> null
                id == pair?.other && same == true -> use(id)
                // it waits no more, or has stopped
                else -> "changed"
            }
        }
    }

    /** Forgets the phone and its secret; the readings, and whose they are, stay. */
    suspend fun signOut(change: suspend (another: Boolean, block: suspend () -> Unit) -> Unit) =
        commands.withLock {
            change(false) {
                secret.save("")
                typed.forget()
                memory.update { it.copy(address = "", waits = null, picked = false) }
                live.update { Live(running = it.running) }
            }
        }

    /** *Try again*: returns once it was tried. */
    suspend fun retry() {
        if (live.value.running) return again()
        commands.withLock {
            val r = memory.now.value
            val at = LanAddress.of(r.address) ?: return
            val asked = http.ask(at, secret.read())
            val page = if (asked.answer == LanAnswer.Juggluco) http.newest(at, asked.secret) else null
            val outcome = if (asked.answer == LanAnswer.Juggluco && page == null) CallOutcome.Network else outcomeOf(asked.answer)
            // only what is known to be theirs is told
            val theirs = page?.sensors.orEmpty().any { it in r.person.sensors }
            live.update { Live(r.address, outcome, if (theirs) page?.newest else it.newest.takeIf { _ -> it.of == r.address }, running = it.running, at = clock.now()) }
        }
    }

    /** *Bring back your history*, and its *Stop*; false = nobody's is read. */
    suspend fun bringBack(on: Boolean): Boolean {
        val key = memory.now.value.read.ifEmpty { return false }
        if (on) historyOf(key).pull() else historyOf(key).stop()
        return true
    }

    /** The histories of [keys] were deleted: who comes with one of their sensors is new. */
    suspend fun forget(keys: Set<String>) = memory.update { it.without(keys) }

    /** *Use the other now*: what it changed is said before this returns. */
    private suspend fun use(serial: String): String? {
        val c = connection ?: return "unreachable"
        try {
            withContext(io) { c.source.use(serial, c.sink) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: JugglucoRefusedException) {
            return "refused"
        } catch (e: Exception) {
            log("juggluco: the other sensor: ${e.javaClass.simpleName}")
            return "unreachable"
        }
        val told = CompletableDeferred<Unit>()
        c.tell { told.complete(Unit) }
        withTimeoutOrNull(TELL_MS) { told.await() }
        return if (live.value.pair?.counts == serial) null else "changed"
    }

    // endregion
    // region the phone that is read

    /** A connection to the phone: its reader, and [tell] for what is done with what it says, in its order. */
    private class Connection(
        val source: JugglucoSource,
        val sink: JugglucoSink,
        private val work: Channel<suspend () -> Unit>,
    ) {
        fun tell(what: suspend () -> Unit) {
            work.trySend(what)
        }
    }

    @Volatile private var connection: Connection? = null

    /** Tries now, also over a connection that looks open: one from before a sleep never says that it is dead. */
    private fun kick() {
        http.forgetConnections()
        kicks.trySend(Unit)
    }

    private suspend fun again() {
        if (memory.now.value.address.isEmpty()) return
        val before = rounds.value
        kick()
        withTimeoutOrNull(ASKED_MS) { rounds.first { it > before } }
    }

    /** Each batch is stored before the next one is taken: nothing is queued on the way to the hub. */
    override val readings: Flow<List<Reading>> =
        channelFlow {
            val r = memory.now.value
            live.update { (if (it.of == r.address) it else Live(r.address)).copy(running = true) }
            launch { network.back.collect { kick() } }
            launch {
                wearMin.distinctUntilChanged().collect {
                    wear = it
                    publish()
                }
            }
            launch {
                while (true) {
                    // the stream says something every 20 s: open, it has answered not long ago
                    if (live.value.open) answeredBy(clock.now().epochSecond - SILENT_S)
                    publish()
                    delay(TICK_MS)
                }
            }
            // the rules wait for it when the computer wakes
            lateinit var slot: Wakes.Slot
            slot =
                wakes.slot {
                    again()
                    slot.plan(0, null)
                }
            slot.plan(0, null)
            try {
                run(channel)
            } finally {
                slot.cancel()
                live.update { it.copy(running = false, open = false, pair = null, at = clock.now()) }
                statusFlow.value = SourceStatus.NotStarted
            }
        }.buffer(Channel.RENDEZVOUS)

    /** How a try of the phone ended. */
    private enum class End {
        /** Nobody answered, or something else than Juggluco. */
        Gone,

        /** It wants another secret. */
        Refused,

        /** It is another person's, or nobody has said whose. */
        Strange,

        /** It has no reading yet. */
        Empty,

        /** It was read, and the connection ended. */
        Lost,

        /** It was found at another address. */
        Moved,

        /** Somebody asked for a new try. */
        Again,
    }

    @Volatile private var looked: Long? = null

    private suspend fun run(out: SendChannel<List<Reading>>) {
        var failures = 0
        var wait = pace.first
        while (true) {
            kicks.tryReceive() // one from before counts for this try
            val r = memory.now.value
            // no phone is chosen: choosing one starts this anew
            val at = LanAddress.of(r.address) ?: awaitCancellation()
            val began = elapsed()
            val end =
                try {
                    once(r, at, out)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("juggluco: ${e.javaClass.simpleName}")
                    ended(at, CallOutcome.Network, End.Gone)
                }
            when (end) {
                End.Again, End.Moved -> {
                    failures = 0
                    wait = pace.first
                    continue
                }

                End.Lost -> {
                    failures = 0
                    if (elapsed() - began > pace.short) {
                        wait = pace.first
                        continue
                    }
                }

                End.Empty -> {
                    failures = 0
                }

                End.Gone, End.Refused, End.Strange -> {
                    failures++
                    val gone = failures >= TRIES || end == End.Strange
                    if (gone && !r.picked && due(pace.lookGone) && looks(answers = false)) {
                        failures = 0
                        wait = pace.first
                        continue
                    }
                }
            }
            val rest =
                when (end) {
                    End.Gone, End.Lost -> wait
                    // when somebody else has its address it is looked for as soon as it may be
                    End.Strange -> if (r.picked) pace.most else (pace.lookGone - (elapsed() - (looked ?: 0))).coerceIn(pace.first, pace.most)
                    else -> pace.most
                }
            wait = (wait * 2).coerceAtMost(pace.most)
            withTimeoutOrNull(rest) { kicks.receive() }
        }
    }

    private fun due(every: Long) = looked.let { it == null || elapsed() - it >= every }

    /** What the phone at [at] says, unless another one was chosen meanwhile. */
    private inline fun says(
        at: LanAddress,
        change: (Live) -> Live,
    ) = live.update { if (it.of == at.toString()) change(it) else it }

    /** This try told how the phone is. */
    private fun ended(
        at: LanAddress,
        outcome: CallOutcome,
        end: End,
    ): End {
        says(at) { it.copy(outcome = outcome, pair = it.pair.takeIf { outcome == CallOutcome.Ok }) }
        publish()
        rounds.update { it + 1 }
        return end
    }

    /** It answered at [s], unless it has since; one that is later than now is from before the clock was set back. */
    private fun answeredBy(s: Long) = answered.update { if (it == null || s > it || it > clock.now().epochSecond) s else it }

    /** What isn't vital: a full disk costs what it would have kept, never the glucose. */
    private suspend fun safely(
        what: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("juggluco: $what: ${e.javaClass.simpleName}")
        }
    }

    /** One try: whose it is, and its readings until the connection ends. */
    private suspend fun once(
        r: LanRecord,
        at: LanAddress,
        out: SendChannel<List<Reading>>,
    ): End {
        val asked = http.ask(at, secret.read())
        when (asked.answer) {
            LanAnswer.Nobody, LanAnswer.Other -> return ended(at, outcomeOf(asked.answer), End.Gone)
            LanAnswer.Refused -> return ended(at, CallOutcome.Refused, End.Refused)
            LanAnswer.Juggluco -> Unit
        }
        val page = http.newest(at, asked.secret) ?: return ended(at, CallOutcome.Network, End.Gone)
        val sensors =
            when (val w = r.person.whose(page, r.waits, { http.before(at, asked.secret, it) }, ::isHere)) {
                null -> {
                    return ended(at, CallOutcome.Network, End.Gone)
                }

                LanWhose.Unsaid -> {
                    says(at) { it.copy(newest = null) }
                    answeredBy(clock.now().epochSecond)
                    return ended(at, CallOutcome.Ok, End.Empty)
                }

                is LanWhose.Another -> {
                    // the one the person chose answers, and waits for them; else theirs has gone, and somebody has its address
                    if (!r.picked) return ended(at, CallOutcome.Network, End.Strange)
                    change(r) { it.copy(waits = LanStranger(r.address, w.sensors, chosen = true)) }
                    says(at) { it.copy(newest = null) }
                    return ended(at, CallOutcome.Ok, End.Strange)
                }

                is LanWhose.Theirs -> {
                    w.sensors
                }
            }
        val read = r.read.ifEmpty { r.other(sensors) ?: LanRecord.newKey() }
        val since = stored.spanOf(setOf(SourceId.Juggluco)).last
        val back = page.newest?.let(::recent) == true
        safely("whose it is") {
            change(r) { was ->
                val waits = was.waits?.takeUnless { it.address == was.address || (back && !it.chosen) }
                was
                    .copy(read = read, waits = waits)
                    .with(read) { it.saw(page, sensors, at).missing(since) }
                    .let { it.copy(picked = it.person.untold) }
            }
        }
        if (read != r.read) {
            // whose it is has just been found out: their history opens first, and that starts this anew
            if (memory.now.value.read == read) awaitCancellation()
            return ended(at, CallOutcome.Network, End.Gone)
        }
        says(at) { it.copy(newest = listOfNotNull(it.newest, page.newest).maxOrNull()) }
        return when (val end = readFrom(at, asked.secret, read, since, out)) {
            End.Gone -> ended(at, CallOutcome.Network, end)
            End.Refused -> ended(at, CallOutcome.Refused, end)
            else -> end
        }
    }

    /** [with] for the phone [r] is about, unless another one was chosen meanwhile. */
    private suspend fun change(
        r: LanRecord,
        with: (LanRecord) -> LanRecord,
    ) = memory.update { if (it.address == r.address && it.read == r.read) with(it) else it }

    /** What a connection says of [who], whose it was as it began: by now somebody else may be read. */
    private suspend fun learn(
        who: String,
        change: (LanPerson) -> LanPerson,
    ) = memory.update { r -> if (who in r.people) r.with(who, change) else r }

    /** Reads [who]'s phone until the connection ends, whatever ends it: a new one asks first whose it is. */
    private suspend fun readFrom(
        at: LanAddress,
        key: String?,
        who: String,
        since: Instant?,
        out: SendChannel<List<Reading>>,
    ): End =
        coroutineScope {
            val end = CompletableDeferred<End>()
            val opened = CompletableDeferred<Unit>()
            val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)
            val sink = sinkOf(at, who, work, end, opened, out)
            var connections = 0
            val source =
                JugglucoSource(
                    upTo(countOf(since)),
                    at.url,
                    secret = {
                        check(connections++ == 0) { "one connection" }
                        key
                    },
                    now = { clock.now().epochSecond },
                    remembered = { memory.now.value.people[who]?.turns ?: JugglucoTurns() },
                    elapsed = { elapsed() / 1000 },
                ) { clock.zone }
            val told = launch { for (what in work) safely("what it said", what) }
            val reader = launch(io) { source.run(sink) }
            val back =
                launch(io) {
                    opened.await()
                    missed(who, source, work, out)
                    val history = historyOf(who)
                    history.connected(true)
                    history.run(source) { batch -> work.trySend { out.send(batch) } }
                }
            val quiet =
                launch {
                    opened.await()
                    while (true) {
                        if (live.value.newest?.let(::recent) != true && due(pace.lookQuiet) && looks(answers = true)) end.complete(End.Moved)
                        delay(pace.check)
                    }
                }
            // one from while it connected asked for what has just been done
            val asks =
                launch {
                    withTimeoutOrNull(pace.short) { opened.await() }
                    kicks.tryReceive()
                    kicks.receive()
                    end.complete(End.Again)
                }
            connection = Connection(source, sink, work)
            val how =
                try {
                    end.await()
                } finally {
                    connection = null
                    live.update { it.copy(open = false) }
                    // the read-back first: cut off, it would count as failed
                    listOf(back, quiet, asks, reader).forEach { it.cancel() }
                    source.cancelCall()
                }
            // what it said before its end is stored
            joinAll(back, reader)
            work.close()
            told.join()
            how
        }

    /** What the reader says, done one after the other: the readings first, so that a sensor never shows without one. */
    private fun sinkOf(
        at: LanAddress,
        who: String,
        work: Channel<suspend () -> Unit>,
        end: CompletableDeferred<End>,
        opened: CompletableDeferred<Unit>,
        out: SendChannel<List<Reading>>,
    ) = object : JugglucoSink {
        @Volatile private var had = false

        override fun onReadings(
            readings: List<Reading>,
            live: Boolean,
        ) {
            had = true
            work.trySend { store(at, who, readings, out) }
        }

        override fun onStatus(status: JugglucoStatus) {
            when (status) {
                JugglucoStatus.FetchingHistory -> {
                    Unit
                }

                JugglucoStatus.Live -> {
                    says(at) { it.copy(open = true) }
                    opened.complete(Unit)
                }

                JugglucoStatus.Refused -> {
                    end.complete(End.Refused)
                }

                is JugglucoStatus.Unreachable -> {
                    end.complete(if (had) End.Lost else End.Gone)
                }
            }
        }

        override fun onSensor(info: SensorInfo) {
            work.trySend {
                says(at) { it.copy(info = info) }
                publish()
                if (info.serial.isNotEmpty()) learn(who) { it.copy(sensors = it.sensors + info.serial) }
            }
        }

        override fun onPair(pair: JugglucoPair?) {
            work.trySend {
                says(at) { it.copy(pair = pair) }
                pair?.other?.let { other -> learn(who) { it.copy(sensors = it.sensors + other) } }
            }
        }

        override fun onTurns(turns: JugglucoTurns) {
            work.trySend { remember(who, turns) }
        }
    }

    private suspend fun store(
        at: LanAddress,
        who: String,
        batch: List<Reading>,
        out: SendChannel<List<Reading>>,
    ) {
        out.send(batch)
        // taken once the one before is stored: from then on it has answered
        out.send(emptyList())
        val newest = batch.mapNotNull { GlucoseRange.normalise(it)?.t }.filter { it <= clock.now() + LanHttp.AHEAD }.maxOrNull()
        says(at) { it.copy(outcome = CallOutcome.Ok, newest = listOfNotNull(it.newest, newest).maxOrNull()) }
        answeredBy(clock.now().epochSecond)
        publish()
        rounds.update { it + 1 }
        if (newest == null) return
        // theirs reads again: nobody has to say anything of one that a look found
        if (recent(newest) && memory.now.value.waits?.chosen == false) {
            memory.update { if (it.address == at.toString() && !it.picked && it.waits?.chosen == false) it.copy(waits = null) else it }
        }
        // one that names no sensor is known by these from now on
        if (memory.now.value.people[who]?.untold == true) {
            val seenS = minOf(newest, clock.now()).epochSecond
            memory.update { r ->
                val picked = r.picked && (r.read != who || r.address != at.toString())
                if (r.people[who]?.untold == true) r.with(who) { it.copy(seenS = seenS) }.copy(picked = picked) else r
            }
        }
    }

    /** Whose readings count is kept over a restart. One that can't be saved is decided again by the next start. */
    private suspend fun remember(
        who: String,
        turns: JugglucoTurns,
    ) {
        val serial = turns.serial?.takeUnless { it.startsWith(JugglucoTurns.UNNAMED) }
        learn(who) { p -> p.copy(turns = turns, reads = serial ?: p.reads, sensors = p.sensors + listOfNotNull(serial)) }
    }

    // endregion
    // region how much of its history

    /** How many of its readings a connection asks for, one a minute: all since the last one here, a day of them the first time. */
    private fun countOf(since: Instant?): Int {
        since ?: return JugglucoSource.FIRST_COUNT
        val minutes = Duration.between(since, clock.now()).toMinutes() + 10
        return minutes.coerceIn(JugglucoSource.AGAIN_COUNT.toLong(), JugglucoSource.HISTORY_PAGE.toLong()).toInt()
    }

    /**
     * The client for a reader, which asks for a sensor's whole life at once (23,000 readings, more than this process has room for): it
     * gets the newest [most]. What is older comes a page at a time ([missed], [JugglucoHistory]).
     */
    private fun upTo(most: Int): OkHttpClient =
        http.client
            .newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url
                val count = url.queryParameter("count")?.toIntOrNull() ?: 0
                val everyMinute = url.queryParameter("interval") == "0"
                chain.proceed(
                    if (everyMinute && count > most) {
                        request.newBuilder().url(url.newBuilder().setQueryParameter("count", most.toString()).build()).build()
                    } else {
                        request
                    },
                )
            }.build()

    /** What was seen of them in [page], at the phone [at]. */
    private fun LanPerson.saw(
        page: LanPage,
        sensors: Set<String>,
        at: LanAddress,
    ): LanPerson {
        val newest = page.newest ?: return copy(sensors = this.sensors + sensors)
        return copy(
            sensors = this.sensors + sensors,
            unnamed = sensors.isEmpty(),
            // one that names none is known by its readings, once they are here ([store])
            seenS = if (sensors.isEmpty() && seenS == 0L) 0 else maxOf(seenS, minOf(newest, clock.now()).epochSecond),
            reads = turns.serial?.takeIf { it in sensors } ?: page.last ?: at.toString(),
        )
    }

    /** The days since [since] that a connection doesn't bring; none of theirs here at all: everything is to come back again. */
    private fun LanPerson.missing(since: Instant?): LanPerson {
        since ?: return if (fill.whole) copy(fill = fill.copy(whole = false, wholeTo = 0)) else this
        val reached = clock.now().minusSeconds(JugglucoSource.HISTORY_PAGE * 60L)
        if (since >= reached) return this
        return copy(missed = LanMissed(minOf(missed?.fromS ?: since.epochSecond, since.epochSecond), reached.epochSecond))
    }

    /** Those days, newest first. The place it got to is kept with each page. */
    private suspend fun missed(
        who: String,
        source: JugglucoSource,
        work: SendChannel<suspend () -> Unit>,
        out: SendChannel<List<Reading>>,
    ) {
        var left = memory.now.value.people[who]?.missed ?: return
        try {
            while (true) {
                val page = source.historyPage(left.toS * 1000)
                val oldest = page.oldest?.epochSecond
                val done = page.sent < JugglucoSource.HISTORY_PAGE || oldest == null || oldest >= left.toS || oldest <= left.fromS
                val next = if (done) null else left.copy(toS = oldest ?: left.fromS)
                work.send {
                    out.send(page.readings)
                    learn(who) { it.copy(missed = next) }
                }
                left = next ?: return
                delay(PAGE_PAUSE_MS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("juggluco: the days away: ${e.javaClass.simpleName}") // the next connection goes on
        }
    }

    // endregion
    // region whose it is, and where

    /** Most of the readings of [page] taken near one that is here are that same one: two sensors read at other seconds, or other values. */
    private suspend fun isHere(page: LanPage): Boolean {
        // while another source is read, another history may be here
        if (!live.value.running) return false
        val from = page.readings.minOfOrNull { it.t } ?: return false
        val to = page.newest ?: return false
        val here = stored.range(from.minusSeconds(60), to.plusSeconds(61)).filter { it.source == SourceId.Juggluco }
        val values = here.associate { it.t to it.mgdl }
        val minutes = here.mapTo(HashSet()) { Math.floorDiv(it.t.epochSecond, 60L) }
        val near = page.readings.mapNotNull(GlucoseRange::normalise).filter { r -> (-1L..1L).any { Math.floorDiv(r.t.epochSecond, 60L) + it in minutes } }
        return near.isNotEmpty() && near.count { values[it.t] == it.mgdl } * 2 >= near.size
    }

    private fun recent(t: Instant) = Duration.between(t, clock.now()) <= OnlineHealth.SILENT_AFTER

    private suspend fun looks(answers: Boolean): Boolean {
        var moved = false
        safely("a look") { moved = lookAround(answers) }
        return moved
    }

    /**
     * Looks for their phone in the network of its address, for one that has gone or ([answers]) answers and has nothing new. One with a
     * sensor of theirs is theirs, wherever it is now; one with none waits for the person, unless theirs is there. True = another
     * address is read from now on.
     */
    private suspend fun lookAround(answers: Boolean): Boolean {
        looked = elapsed()
        val r = memory.now.value
        val was = LanAddress.of(r.address) ?: return false
        val hosts = home.networks().filter { was in it }.flatMap { it.others(was.port) }.distinct()
        val seen = ConcurrentHashMap<LanAddress, LanAnswer>()
        http.sweep(hosts) { at, answer -> seen[at] = answer }
        val key = secret.read()
        val theirs = ArrayList<Pair<LanAddress, Instant?>>()
        val others = ArrayList<Pair<LanStranger, Instant?>>()
        for (at in seen.keys.sortedBy { it.ip }) {
            // the one that is being read
            if (answers && at == was) continue
            val asked = if (seen[at] == LanAnswer.Juggluco) LanAsked(LanAnswer.Juggluco) else http.ask(at, key ?: continue)
            if (asked.answer != LanAnswer.Juggluco) continue
            val page = http.newest(at, asked.secret) ?: continue
            when (val w = r.person.whose(page, r.waits, { http.before(at, asked.secret, it) }, ::isHere)) {
                is LanWhose.Theirs -> theirs += at to page.newest
                is LanWhose.Another -> others += LanStranger(at.toString(), w.sensors) to page.newest
                LanWhose.Unsaid, null -> Unit
            }
        }
        val best = theirs.maxByOrNull { it.second ?: NEVER }
        val reads = best?.takeIf { it.second?.let(::recent) == true }?.first
        val to = reads ?: best?.first.takeIf { !answers }
        // one that reads now comes before an old phone that is still on; any other only when theirs isn't there
        val asks =
            others.firstOrNull { (s, newest) -> newest?.let(::recent) == true && s.names.none { it in r.declined } }
                ?: others.firstOrNull().takeIf { !answers && theirs.isEmpty() }
        if (to == null && asks == null) return false
        change(r) { now ->
            val waiting = now.waits?.takeUnless { it.address == to?.toString() }
            val waits =
                when {
                    // the one the person chose waits for their answer, whatever a look finds
                    waiting?.chosen == true && (reads != null || asks == null || !now.refused || asks.first.address == waiting.address) -> waiting
                    reads != null -> null
                    else -> asks?.first ?: waiting
                }
            now.copy(address = to?.toString() ?: now.address, waits = waits)
        }
        if (to == null) {
            log("juggluco: another phone answers, and waits for the person")
            return false
        }
        // another one was chosen meanwhile
        if (memory.now.value.address != to.toString()) return false
        if (to != was) log("juggluco: the phone has another address")
        says(was) { it.copy(of = to.toString()) }
        return true
    }

    // endregion
    // region how it goes

    private fun outcomeOf(answer: LanAnswer) =
        when (answer) {
            LanAnswer.Juggluco -> CallOutcome.Ok
            LanAnswer.Refused -> CallOutcome.Refused
            LanAnswer.Other -> CallOutcome.Retired
            LanAnswer.Nobody -> CallOutcome.Network
        }

    /** The sensor with the length the person gave it. */
    private fun lifeOf(l: Live): SensorInfo? = l.info?.let { SensorLife.fromStart(it.serial, it.startEpoch, wear) }

    /** While it warms up the readings from before its start are the last one's. */
    private fun stateOf(info: SensorInfo): SensorState {
        val state = SensorLife.state(info, live.value.newest?.epochSecond, clock.now().epochSecond)
        return if (state is SensorState.WarmingUp) state.copy(from = Instant.ofEpochSecond(info.startEpoch)) else state
    }

    private fun health(l: Live): OnlineHealth {
        // what a phone said that isn't read any more was so when it was asked
        val now = if (l.running) clock.now() else l.at ?: clock.now()
        val warming = lifeOf(l)?.let { SensorLife.warming(it, l.newest?.epochSecond, now.epochSecond) } == true
        val age = l.newest?.let { Duration.between(it, now).coerceAtLeast(Duration.ZERO) }
        return OnlineHealth.of(l.outcome, network.online(), age, warming)
    }

    private fun publish() {
        val l = live.value
        if (!l.running) return
        sensorFlow.value = lifeOf(l)?.let(::stateOf) ?: SensorState.Active(endsAt = null)
        val h = health(l)
        statusFlow.value =
            when {
                l.of.isEmpty() -> SourceStatus.NotStarted
                h == OnlineHealth.Connecting || h == OnlineHealth.WarmingUp -> SourceStatus.Connecting
                h.fine -> l.newest?.let { SourceStatus.Live(it) } ?: SourceStatus.Connecting
                else -> SourceStatus.Interrupted(l.newest ?: NEVER, h.problem)
            }
    }

    // endregion

    companion object {
        /** Tries without an answer after which the phone is looked for. */
        private const val TRIES = 3
        private const val TICK_MS = 30_000L

        /** A stream that says nothing for so long is closed ([JugglucoSource]). */
        private const val SILENT_S = 90L

        /** The longest that what waits for a try does. */
        private const val ASKED_MS = 15_000L
        private const val TELL_MS = 5_000L
        private const val PAGE_PAUSE_MS = 1_000L

        /** [SourceStatus.Interrupted.since] of a phone that has no reading at all. */
        val NEVER: Instant = Instant.EPOCH
    }
}
