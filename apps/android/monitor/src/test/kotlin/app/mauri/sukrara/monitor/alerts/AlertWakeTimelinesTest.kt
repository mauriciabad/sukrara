// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Headlines
import app.mauri.sukrara.alerts.ScenarioDevice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random
import app.mauri.sukrara.monitor.alerts.Rang as Proof

/**
 * Every shared timeline twice: on a phone that never sleeps (Android's [AlertRuntime], its alarm on time), and on one where Sukrara
 * runs only for the moment in which something comes ([AlertWakes]), dead in between, so that whatever is due there rings by the plan or
 * not at all. Both must ring the same, at the same second: none lost and none more.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertWakeTimelinesTest {
    data class Rang(
        val s: Long,
        val what: String,
    )

    class Awake(
        settings: AlertSettings,
        private val t0: Long,
        /** It looks then too (s from [t0]), for nothing: what the rules decide hangs on when they look (an episode's hold). */
        looks: List<Long> = emptyList(),
    ) : ScenarioDevice {
        private val looks = ArrayDeque(looks.sorted())
        private val clock = FakeClock(Instant.ofEpochSecond(t0))
        private val rig = AlertRig(clock)
        val rang = mutableListOf<Rang>()

        /** [hears]: nobody hears it ring, and until the next thing comes nothing runs, its alarm neither. */
        private var unheard = false
        private val shade =
            object : AlertPresenter by rig.presenter {
                override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
                    rig.presenter.show(firing, settings, silent, who, relaxedMin, now)
                    if (silent || unheard) return
                    rang += Rang((rig.elapsed ?: t0) - t0, Headlines.english(firing.kind, firing.treated, firing.escalated))
                }

                override suspend fun prove(due: List<DueRing>) =
                    if (unheard) due.map { Proof(Proof.By.NOBODY, "") } else rig.presenter.prove(due)
            }
        private var runtime = rig.runtime(presenter = shade)
        private var offset = 0L
        private var zoned: ZoneId = ZoneOffset.UTC

        init {
            runBlocking {
                rig.store.setSettings(settings)
                runtime.onState(rig.wearerState(latest = null))
            }
        }

        /** The time goes on, with the alarm on its time: before [elapsed], or at it too. */
        private suspend fun at(t: Long, elapsed: Long, too: Boolean = false) {
            val offset = clock.now().epochSecond - (rig.elapsed ?: t0)
            while (true) {
                val alarm =
                    rig.alarm.at
                        ?.minus(offset)
                        ?.takeIf { if (too) it <= elapsed else it < elapsed }
                val look = looks.firstOrNull()?.plus(t0)?.takeIf { it < elapsed }
                val due = listOfNotNull(alarm, look).minOrNull() ?: break
                if (due == look) looks.removeFirst()
                rig.elapsed = maxOf(due, rig.elapsed ?: t0)
                clock.instant = Instant.ofEpochSecond(rig.elapsed!! + offset)
                if (due == alarm) rig.alarm.at = null
                runtime.tick()
            }
            clock.instant = Instant.ofEpochSecond(t)
            rig.elapsed = elapsed
        }

        fun ends(s: Long) {
            if (unheard) return
            runBlocking { (t0 + s).let { at(it + clock.now().epochSecond - (rig.elapsed ?: t0), it, too = true) } }
        }

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                // its own timer is the alarm
                if (input is AlertInput.Tick && t - elapsed == offset && zoned == rig.zone) return@runBlocking emptyList()
                offset = t - elapsed
                zoned = rig.zone
                take(input)
            }

        private suspend fun take(input: AlertInput): List<AlertEffect> {
            if (input is AlertInput.Settings) rig.store.setSettings(input.settings)
            if (input is AlertInput.Treatments) rig.treatments.value = treatmentsOf(input.doses)
            return runtime.process(input)
        }

        /** What an [Asleep] phone took by its [look], at that moment and by the clock it had then. Where that one ended half way, this one is off until the next. */
        fun hears(look: Looked) =
            runBlocking {
                val elapsed = t0 + look.moment.elapsed
                if (unheard) {
                    clock.instant = Instant.ofEpochSecond(look.moment.t)
                    rig.elapsed = elapsed
                } else {
                    at(look.moment.t, elapsed)
                }
                rig.zone = ZoneId.of(look.moment.zone)
                unheard = !look.done
                val inputs = look.events.filterIsInstance<WakeEvent.Given>().map { it.input }
                inputs.ifEmpty { listOf(AlertInput.Tick) }.forEach { take(it) }
            }

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                runtime = rig.runtime(presenter = shade)
                runtime.start()
            }

        override fun zone(zone: ZoneOffset) {
            rig.zone = zone
        }

        override fun swiped(kind: AlertKind) =
            runBlocking {
                val id =
                    rig.presenter.posts
                        .last { it.kind.group == kind.group }
                        .id
                rig.presenter.gone += kind.group
                runtime.dismissed(kind.wire, id)
            }
    }

    /** What can come in the way of the looks of one day. */
    class Chaos(
        seed: Int,
        /** Looks also for nothing, at any moment. */
        val moments: Boolean = false,
        /** Whatever comes, comes to both processes, or beside a look of the other for nothing. */
        val two: Boolean = false,
        /** One look in thirty ends between its claim and its end. */
        val crashes: Boolean = false,
        /** One look in thirty is suspended somewhere, for up to an hour. */
        val freezes: Boolean = false,
    ) {
        val random = Random(seed)
    }

    private class Ended : Exception()

    /** One look of an [Asleep] phone: what it took and when, what it rang itself, and whether it came to its end. */
    class Looked(
        val moment: Moment,
        val events: List<WakeEvent>,
        /** Since when it waited for its turn, or was suspended before it (s). */
        val asked: Long,
    ) {
        val rang = HashSet<String>()
        var done = false
    }

    class Asleep(
        settings: AlertSettings,
        private val t0: Long,
        private val chaos: Chaos? = null,
    ) : ScenarioDevice {
        private val scheduler = TestCoroutineScheduler()
        private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
        var count = 0
            private set
        var crashes = 0
            private set

        /** The seconds from [t0] in which something came, and in which it looked for nothing. */
        val came = HashSet<Long>()
        val forNothing = mutableListOf<Long>()
        val two get() = chaos?.two == true

        /** The app has started once, before anything can come in its way. */
        private var began = false
        private val phone =
            WakePhone(
                t0,
                { scheduler.currentTime },
                step@{ step ->
                    if (!began) return@step
                    if (chaos?.crashes == true && step in AFTER_CLAIM && chaos.random.nextInt(4 * 30) == 0) {
                        crashes++
                        throw Ended()
                    }
                    if (chaos?.freezes == true && chaos.random.nextInt(6 * 30) == 0) {
                        crashes++
                        delay(chaos.random.nextLong(1000, 3_600_000))
                    }
                    if (chaos?.two == true) delay(chaos.random.nextLong(8))
                },
                { delay(it) },
            )

        /** Every look that was claimed, in order. */
        val log = mutableListOf<Looked>()

        /** Since when others wait for theirs, and never got it. */
        val waiting = mutableListOf<Long>()

        /** One look of one process, for the [log]. */
        private inner class OneLook(
            private var news: List<WakeEvent>,
            private val asked: Long = scheduler.currentTime / 1000,
        ) : WakeShelf by phone,
            WakeDevice by phone {
            private lateinit var mine: Looked

            init {
                waiting += asked
            }

            override suspend fun put(rev: Long, look: String): WakeShelf.Put =
                phone.put(rev, look).also {
                    if (it != WakeShelf.Put.DONE) return@also
                    val moment = checkNotNull(AlertWakes.decode(look)?.moment)
                    mine = Looked(moment, news.map { e -> e.given(moment.elapsed - asked) }, asked)
                    waiting -= asked
                    log += mine
                    news = emptyList()
                }

            override suspend fun replace(rev: Long, look: String) {
                phone.replace(rev, look)
                mine.done = mine == log.last()
            }

            override suspend fun ring(ring: Ring): Boolean = phone.ring(ring).also { if (it) mine.rang += ring.id }
        }

        init {
            val state = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, monitoringStartedAt = Instant.ofEpochSecond(t0))
            look(WakeEvent.Own(settings), WakeEvent.Hub(state))
            began = true
        }

        fun rang() = phone.heard.map { Rang(it.s, it.what) }

        val byPlan get() = phone.heard.count { it.planned }

        /** Each ring by the second it was for, with how it came to be heard. */
        internal val heard: List<WakePhone.Heard> get() = phone.heard

        private fun look(vararg events: WakeEvent) {
            launch(events.toList())
            // the same reading at the same moment, or a look for nothing in the middle of the other: never before it, which is a
            // repeat that rings in the second a reading would have ended it (a limit of a plan, not of two writers)
            if (chaos?.two == true) {
                val again = events.all { it.isAgain() } && chaos.random.nextBoolean()
                if (again) launch(events.toList()) else launch(emptyList(), chaos.random.nextLong(18, 50))
            }
            scheduler.runCurrent()
            // both are done, and a second can have more than one thing in it
            if (chaos?.two == true) scheduler.advanceTimeBy(300)
        }

        /** What both processes can hear of: the same reading, never what the person does. */
        private fun WakeEvent.isAgain() = this is WakeEvent.Given && input is AlertInput.Reading

        private fun launch(events: List<WakeEvent>, late: Long = 0) {
            scope.launch {
                delay(late)
                count++
                try {
                    OneLook(events).let { AlertWakes(it, it) }.look(events)
                } catch (_: Ended) {
                    // the process is gone
                }
            }
        }

        private fun at(t: Long, elapsed: Long) {
            val to = (elapsed - t0) * 1000
            while (chaos?.moments == true && chaos.random.nextInt(3) == 0) {
                val s = scheduler.currentTime / 1000 + 1
                if (s >= to / 1000 - 1) break
                pass(chaos.random.nextLong(s, to / 1000 - 1) * 1000)
                forNothing += scheduler.currentTime / 1000
                look()
            }
            pass(to)
            phone.offset = t - elapsed
        }

        private fun pass(ms: Long) {
            if (ms > scheduler.currentTime) scheduler.advanceTimeBy(ms - scheduler.currentTime)
            phone.settle(before = true)
            scheduler.runCurrent()
        }

        fun ends(s: Long) = pass(s * 1000)

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
            at(t, elapsed)
            // its own timer is what this phone hasn't; the notice of another clock comes with the next thing that wakes it
            if (input !is AlertInput.Tick) {
                came += elapsed - t0
                look(WakeEvent.Given(input))
            }
            return emptyList()
        }

        /** Nothing: it ends after every look as it is. */
        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> {
            at(t, elapsed)
            return emptyList()
        }

        override fun zone(zone: ZoneOffset) {
            phone.zone = zone.id
        }

        override fun swiped(kind: AlertKind) =
            look(
                WakeEvent.Seen(
                    kind.group.wire,
                    phone.standing
                        .firstOrNull {
                            it.slot == kind.group.wire
                        }?.firing
                        ?.id,
                ),
            )

        private companion object {
            val AFTER_CLAIM = setOf("ring", "show", "plan", "confirm")
        }
    }

    @Test fun everyTimeline() {
        val all = AlertScenarios.load()
        val wrong =
            all
                .parallelStream()
                .map { sc ->
                    lateinit var awake: Awake
                    lateinit var asleep: Asleep
                    AlertScenarios.run(sc) { s, t0 -> Awake(s, t0).also { awake = it } }
                    AlertScenarios.run(sc) { s, t0 -> Asleep(s, t0).also { asleep = it } }
                    awake.ends((sc.end + 1) * 60L - 1)
                    asleep.ends((sc.end + 1) * 60L)
                    val a = awake.rang.sortedBy { "${it.s} ${it.what}" }
                    val b = asleep.rang().sortedBy { "${it.s} ${it.what}" }
                    Triple("${sc.file}: ${sc.title}", a to b, asleep)
                }.toList()
        val rings = wrong.sumOf { it.second.first.size }
        val byPlan = wrong.sumOf { it.third.byPlan }
        val lost = wrong.sumOf { (_, r) -> (r.first - r.second.toSet()).size }
        val more = wrong.sumOf { (_, r) -> (r.second - r.first.toSet()).size }
        println(
            "WAKE timelines: ${all.size}, ${wrong.sumOf { it.third.count }} looks, $rings rings, " +
                "$byPlan of them by the plan, $lost lost, $more more",
        )
        val differ = wrong.filter { (_, r) -> r.first != r.second }
        differ.forEach { (title, r) ->
            println("WAKE DIFF $title | lost ${(r.first - r.second.toSet()).take(4)} more ${(r.second - r.first.toSet()).take(4)}")
        }
        assertEquals(emptyList<String>(), differ.map { it.first })
    }
}
