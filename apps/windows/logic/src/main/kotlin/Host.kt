// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.share.transport.NetworkWatch
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import app.mauri.sukrara.core.model.wake.Wakes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withTimeoutOrNull

/** The network as the windows' process hears it from the system (`network` messages), for the relays and the sources. */
class HostNetwork : NetworkState, NetworkWatch {
    @Volatile private var up = true
    private val watchers = CopyOnWriteArraySet<() -> Unit>()
    override val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun online() = up

    override fun watch(onAvailable: () -> Unit): AutoCloseable {
        watchers += onAvailable
        return AutoCloseable { watchers -= onAvailable }
    }

    /** [again]: a network came (also another one, and after sleep). */
    fun set(online: Boolean, again: Boolean = online) {
        up = online
        if (!again) return
        watchers.forEach { it() }
        back.tryEmit(Unit)
    }
}

/**
 * What waits for something outside goes on when it is due by [elapsed], whatever the PC's clock says meanwhile: put back an hour, it
 * would else keep a source that counts by it waiting for that hour.
 */
fun wakesOn(
    scope: CoroutineScope,
    elapsed: () -> Long,
): Wakes {
    lateinit var wakes: Wakes
    var timer: Job? = null
    wakes =
        Wakes(elapsed) { ms ->
            timer?.cancel()
            timer =
                ms?.let {
                    scope.launch {
                        delay(it)
                        // apart: ringing sets the next one, which ends this one
                        scope.launch { wakes.rang() }
                    }
                }
        }
    return wakes
}

/** What time it is here, and how long nothing could run. */
interface Moment {
    val clock: Clock

    /** A clock that never jumps and runs on through a sleep. */
    fun elapsedMs(): Long

    /** How long nothing ran since this was last asked (s): asleep, or stopped by Windows. */
    fun slept(): Long
}

/**
 * The machine's own time. A sleep is measured by a thread that looks every [LOOK_MS]: whatever is missing between two looks is time in
 * which nobody could hear anything. So it needs no word of the window, which can come after a timer that was due, and Windows' own
 * short wakings of a sleeping PC count as what they are.
 *
 * Two clocks are asked, and the longer gap counts. The [counter] goes on through a sleep: Java's nanoTime is Windows'
 * QueryPerformanceCounter, which "includes the time when the machine was in a sleep state" (Microsoft). Should a machine's stand still
 * all the same, the [wall] clock tells. A wall clock put forward by hand looks like a sleep then: No data waits up to two minutes for
 * the source, no more.
 */
class RealTime(
    private val counter: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wall: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = System.err::println,
    watch: Boolean = true,
) : Moment {
    override val clock = SystemClock
    private var seen = counter()
    private var seenWall = wall()
    private var missing = 0L

    init {
        if (watch) {
            thread(isDaemon = true, name = "sleep watch") {
                while (true) {
                    Thread.sleep(LOOK_MS)
                    look()
                }
            }
        }
    }

    override fun elapsedMs() = counter()

    @Synchronized
    fun look() {
        val now = counter()
        val nowWall = wall()
        val gap = maxOf(now - seen, nowWall - seenWall)
        if (gap > ASLEEP_MS) {
            missing += gap
            log("nothing ran for ${(now - seen) / 1_000} s by the counter, ${(nowWall - seenWall) / 1_000} s by the clock")
        }
        seen = now
        seenWall = nowWall
    }

    @Synchronized
    override fun slept(): Long {
        look()
        return (missing / 1_000).also { missing = 0 }
    }

    private companion object {
        const val LOOK_MS = 5_000L

        /** Longer than any pause of a busy machine that the rules would mind. */
        const val ASLEEP_MS = 60_000L
    }
}

/** `--test`: the time the messages say. */
class ToldTime : Moment {
    @Volatile var t = 0L

    @Volatile var elapsed = 0L

    @Volatile var told = 0L
    override val clock =
        object : Clock {
            override fun now(): Instant = Instant.ofEpochSecond(t)

            override val zone: ZoneId get() = ZoneId.systemDefault()
        }

    override fun elapsedMs() = elapsed * 1_000

    override fun slept() = told.also { told = 0 }
}

/**
 * The one loop that runs the rules by the time ([look]): at [set]'s time, a minute after the last time at most, and every [BEAT_MS] it
 * takes the rules' turn and says when they last ran. So a rule that hangs, or that can't run, is seen by the guard.
 */
class RulesLoop(
    private val clock: Clock,
    private val alerts: () -> AlertRuntime,
    private val send: (ToWindow) -> Unit,
    private val log: (String) -> Unit,
) : AlertAlarm {
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    @Volatile var at: Long? = null
        private set
    private var ran = 0L
    private var plan: Plan? = null

    override fun set(at: Long?) {
        this.at = at
        kicks.trySend(Unit)
    }

    private fun now() = clock.now().epochSecond

    /** The rules look when something is due ([force]: in any case). */
    suspend fun look(force: Boolean = false) {
        val now = now()
        val due = at?.let { it <= now } == true
        if (force || due || now - ran !in 0 until AGAIN_S) {
            alerts().tick()
            ran = now
        } else {
            alerts().refreshUi() // its turn, no more: it waits while a rule hangs
        }
        val next = Plan(alerts().noDataRingsAt())
        if (next != plan) send(next)
        plan = next
    }

    suspend fun run(): Nothing {
        while (true) {
            try {
                look()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("the rules can't look: ${e.javaClass.simpleName}")
            }
            send(Beat(ran = ran))
            val wait = at?.let { (it - now()) * 1_000 } ?: BEAT_MS
            withTimeoutOrNull(wait.coerceIn(50, BEAT_MS)) { kicks.receive() }
        }
    }

    companion object {
        const val BEAT_MS = 5_000L
        private const val AGAIN_S = 60L
    }
}
