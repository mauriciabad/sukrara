// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.trended
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The runtime and [RingProof] together, as the app wires them, over a made-up shade and player: what is heard in the end. */
class RingJoinedTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val phone = FakeRingPhone()

    /** A post that Android takes too long for. */
    private class Slow : RuntimeException()

    /** The shade with [proof] behind it, as `AlertNotifier`. */
    private class Shade(
        private val inner: FakePresenter,
        private val proof: RingProof,
    ) : AlertPresenter by inner {
        /** The next post of an alert lands only after it was given up. */
        var slow = false

        /** Android refuses the alert's own notification: the plain one stands in for it. */
        var refuses = false

        override fun show(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
            relaxedMin: Int,
            now: Long,
        ) {
            if (slow) throw Slow()
            if (refuses) throw SecurityException("refused")
            if (!silent) proof.expect(firing.kind.group.wire, "channel", firing.kind, settings.rule(firing.kind).alarm || firing.escalated)
            inner.show(firing, settings, silent, who, relaxedMin, now)
        }

        override fun showPlain(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
        ) {
            if (!silent) proof.expect(firing.kind.group.wire, "channel", firing.kind, settings.rule(firing.kind).alarm || firing.escalated)
            inner.showPlain(firing, settings, silent, who)
        }

        override fun showPump(
            kind: PumpAlertKind,
            cause: PumpAlarm,
            who: String?,
            silent: Boolean,
        ) {
            if (!silent) proof.expect(kind.wire, "channel", AlertKind.NO_DATA, alarm = false)
            inner.showPump(kind, cause, who, silent)
        }

        override fun showSensorEnded(
            who: String?,
            sure: Boolean,
            alarm: Boolean?,
            silent: Boolean,
        ) {
            if (!silent && alarm != null) proof.expect(DueRing.SENSOR_ENDED, "channel", AlertKind.NO_DATA, alarm)
            inner.showSensorEnded(who, sure, alarm, silent)
            if (!silent) endedRings()
        }

        override suspend fun prove(due: List<DueRing>) = proof.prove(due)

        override fun answered(slot: String?) = proof.stop(slot)

        override fun closed(slot: String) = proof.close(slot)

        override fun rangAfterClose(slot: String) = proof.rangAfterClose(slot)

        override fun landed() = proof.landed()

        override fun late(group: AlertGroup) {
            soundGoes()
            inner.log += "late ${group.wire}"
        }

        /** What happens as *Sensor ended* is posted, and right before an alert's sound is taken away. */
        var endedRings: () -> Unit = {}
        var soundGoes: () -> Unit = {}
    }

    /** Gives a [Slow] post up after 3 s; it lands [lands] ms later, and [then]. */
    private class Slowly(
        private val scope: CoroutineScope,
        private val shade: Shade,
        private val lands: Long,
        private val then: suspend () -> Unit,
    ) : AndroidCalls {
        override var stuck = false

        override suspend fun <T> run(
            late: () -> Unit,
            block: () -> T,
        ): T {
            if (stuck) throw AndroidHangs()
            try {
                return block()
            } catch (_: Slow) {
                delay(3_000)
                stuck = true
                scope.launch {
                    delay(lands)
                    shade.slow = false
                    block()
                    late()
                    stuck = false
                    then()
                }
                throw AndroidHangs()
            }
        }
    }

    private fun TestScope.proof() = RingProof(phone, clock = { currentTime })

    private val low get() = rig.wearerState(rig.reading(60))

    private fun later(min: Long) {
        rig.clock.instant = rig.clock.now().plusSeconds(min * 60)
    }

    @Test fun `a post that lands after it was given up doesn't cut Sukrara's ring short, and the next one is Android's again`() =
        runTest {
            val proof = proof()
            val shade = Shade(rig.presenter, proof)
            shade.slow = true
            val asked = mutableListOf<Boolean>()
            val calls =
                Slowly(this, shade, lands = 400) {
                    delay(200)
                    asked += proof.asked(AlertKind.LOW)
                }
            val runtime = rig.runtime(presenter = shade, calls = calls)
            runtime.onState(low)
            assertEquals(listOf("low"), phone.played.map { it.kind.wire })
            advanceUntilIdle()
            assertEquals("System UI asked, and got nothing", listOf(false), asked)
            assertTrue("Sukrara's goes on", phone.sounding)
            assertEquals(listOf("show low", "late level"), rig.presenter.log)
            later(1)
            launch {
                delay(300)
                asked += proof.asked(AlertKind.VERY_LOW)
            }
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals(listOf(false, true), asked)
            assertEquals("Android rang", 1, phone.played.size)
        }

    /** A tap takes Android's notification away and its sound with it; Sukrara's own sound hangs on no notification. */
    @Test fun `whatever answers an alert stops Sukrara's own sound at once`() =
        runTest {
            fun answer(
                name: String,
                how: suspend (AlertRuntime, String) -> Unit,
            ) = name to how
            val answers =
                listOf(
                    answer("the app opened, or a tap that opens it") { r, _ -> r.acknowledge() },
                    answer("Treatment, or the lengths of Mute") { r, _ -> r.acknowledge("low") },
                    answer("a length of Mute, here or on the watch") { r, _ -> r.mute("low", 30) },
                    answer("a length that is none") { r, _ -> r.reshow("low") },
                    answer("Mute all") { r, _ -> r.muteAll(30) },
                    answer("Unmute all") { r, _ -> r.unmuteAll() },
                    answer("Remind less") { r, _ -> r.remindLess("low") },
                    answer("Remind as usual") { r, _ -> r.remindAsUsual("low") },
                    answer("Unmute") { r, _ -> r.unmute("low") },
                    answer("a swipe") { r, id -> r.swipe("low", id) },
                )
            val others =
                listOf(
                    answer("a swipe of an older one") { r, _ -> r.swipe("low", "older") },
                    answer("the highs' Mute") { r, _ -> r.mute("high", 30) },
                    answer("the highs' lengths") { r, _ -> r.acknowledge("high") },
                )
            for ((name, answer) in answers + others) {
                val rig = AlertRig()
                val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
                phone.played.clear()
                runtime.onState(rig.wearerState(rig.reading(60)))
                assertEquals(name, 1, phone.played.size)
                assertTrue(name, phone.sounding)
                val rung = rig.presenter.posts.last()
                answer(runtime, rung.id)
                assertEquals(name, others.any { it.first == name }, phone.sounding)
                assertEquals(name, 1, phone.played.size)
                phone.stop("the next answer")
            }
        }

    /** What the swipe's broadcast does (`AlertActionReceiver`). */
    private suspend fun AlertRuntime.swipe(
        kind: String,
        id: String,
    ) {
        swiped(kind, id)
        acknowledge(kind, swipe = true)
        dismissed(kind, id)
    }

    /** The owner, 24 December: *Close* on the alarm's page stops the sound, and the followers are still told. */
    @Test fun `Close on an alarm's page stops the sound and answers nothing`() =
        runTest {
            val told = mutableListOf<AlertEvent>()
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()), events = { told += it })
            val veryLow = { rig.wearerState(rig.reading(45)) }
            runtime.onState(veryLow())
            assertTrue(phone.sounding)
            rig.presenter.log.clear()
            runtime.closed()
            assertEquals(false, phone.sounding)
            assertEquals("Android's too, and the alert is still there", listOf("late level", "resume very_low"), rig.presenter.log)
            assertEquals(setOf("very_low"), rig.published.firingKinds)
            assertTrue(rig.published.failedSteps.isEmpty())
            for (i in 1..4) {
                later(1)
                runtime.onState(veryLow())
            }
            assertEquals("it has rung", 1, phone.played.size)
            later(1)
            runtime.onState(veryLow())
            assertEquals("its repeat, as before", 2, phone.played.size)
            assertEquals("nobody has answered", listOf(5), told.mapNotNull { it.esc })
        }

    /** A stray touch in a pocket, before anything could be heard. */
    @Test fun `Close before anybody has heard the alert leaves it to ring a minute later`() =
        runTest {
            val slow = slow()
            val runtime = slow.runtime()
            for (left in listOf(false, true)) {
                phone.played.clear()
                phone.comesOut = { false }
                launch { runtime.onState(rig.wearerState(rig.reading(if (left) 45 else 60))) }
                // its sound still waited for, or left on its way
                delay(RingProof.EXPECTED_MS + if (left) 7_000L else 500L)
                runtime.closed()
                advanceUntilIdle()
                assertEquals(false, phone.sounding)
                assertEquals("nothing is wrong with the phone", left, rig.published.failedSteps.isNotEmpty())
                phone.comesOut = { true }
                slow.wait(60)
                runtime.tick()
                assertEquals(2, phone.played.size)
                phone.heard?.invoke()
                slow.wait(60)
            }
        }

    /** Android's sound counts as rung once System UI has asked for it, most of a second before anything comes out. */
    @Test fun `Close in the first moment of Android's own sound leaves the alert to ring a minute later`() =
        runTest {
            val proof = proof()
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof))

            /** Android plays what [ring] rings, and its page is closed [ms] later. */
            suspend fun closed(
                ms: Long,
                ring: suspend () -> Unit,
            ) {
                launch {
                    delay(200)
                    proof.asked(AlertKind.VERY_LOW)
                }
                ring()
                delay(ms)
                runtime.closed()
            }

            fun loud() = rig.presenter.posts.count { !it.silent }
            closed(500) { runtime.onState(rig.wearerState(rig.reading(45))) }
            assertEquals(1, loud())
            assertEquals("Android's sound stops all the same", listOf("show very_low", "late level", "resume very_low"), rig.presenter.log)
            assertTrue("nothing is wrong with the phone", rig.published.failedSteps.isEmpty())
            assertEquals(rig.clock.now().epochSecond + 60, rig.alarm.at)
            runtime.closed()
            assertEquals("a second touch changes nothing", rig.clock.now().epochSecond + 60, rig.alarm.at)
            later(1)
            closed(3_000) { runtime.tick() }
            assertEquals(2, loud())
            for (i in 1..3) {
                later(1)
                runtime.tick()
            }
            assertEquals("heard", 2, loud())
            assertEquals(emptyList<Any>(), phone.played)
        }

    /** An app that Android ends as it takes the sound away rings again when it is back. */
    @Test fun `what a Close leaves due is saved before the sound goes`() =
        runTest {
            val proof = proof()
            val shade = Shade(rig.presenter, proof)
            val saved = mutableListOf<Set<String>>()
            shade.soundGoes = {
                val record = runBlocking { rig.record.data.first() }
                saved.add(record.unheardSince.keys)
            }
            val runtime = rig.runtime(presenter = shade)
            launch {
                delay(200)
                proof.asked(AlertKind.LOW)
            }
            runtime.onState(low)
            runtime.closed()
            assertEquals(listOf(setOf(AlertGroup.LEVEL.wire)), saved)
        }

    /** The car test, 24 December: Argon, which starts over by itself, sounded on for 7.3 s after *Close* 3.1 s into it. */
    @Test fun `Close ends a tone picked in Android's settings at once, whoever plays it`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, usage = 4, asksUs = false) }
            for (car in listOf(true, false)) {
                val rig = AlertRig()
                phone.silencer = Silencer.CAR.takeIf { car }
                phone.played.clear()
                phone.sounds = 0
                val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
                if (!car) {
                    launch {
                        delay(900)
                        phone.sounds = 1
                    }
                }
                runtime.onState(rig.wearerState(rig.reading(60)))
                assertEquals("in the car Sukrara's player has it", car, phone.sounding)
                rig.presenter.log.clear()
                delay(3_100)
                runtime.closed()
                assertEquals(false, phone.sounding)
                assertEquals("Android's ends with its notification", listOf("late level", "resume low"), rig.presenter.log)
                for (i in 1..2) {
                    rig.clock.instant = rig.clock.now().plusSeconds(60)
                    runtime.tick()
                }
                assertEquals("heard", 1, rig.presenter.posts.count { !it.silent })
                assertEquals(if (car) 1 else 0, phone.played.size)
            }
        }

    @Test fun `Close leaves a ring due also where only its stand-in can be shown`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val shade = Shade(rig.presenter, proof()).apply { refuses = true }
            val runtime = rig.runtime(presenter = shade)
            launch { runtime.onState(low) }
            delay(RingProof.EXPECTED_MS + 500)
            runtime.closed()
            assertEquals(listOf("plain low", "late level", "plain resume low"), rig.presenter.log)
            phone.comesOut = { true }
            later(1)
            runtime.tick()
            assertEquals(2, phone.played.size)
        }

    @Test fun `Close leaves a ring that comes after it alone`() =
        runTest {
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
            runtime.onState(low)
            later(1)
            rig.presenter.turn = 1_000
            launch { runtime.onState(rig.wearerState(rig.reading(45))) }
            delay(500)
            rig.presenter.log.clear()
            // the low's page, as the very low waits for its turn to ring
            runtime.closed()
            assertEquals(listOf("low", "very_low"), phone.played.map { it.kind.wire })
            assertTrue(phone.sounding)
            assertEquals(listOf("show very_low"), rig.presenter.log)
        }

    /**
     * The very low is decided and not posted yet as the low's page is closed: *Close* waits for the very low's turn to end, and by then
     * that one counts as heard. Cut off, it would be silent until its repeat.
     */
    @Test fun `Close tapped right before a ring is posted leaves that ring alone, whatever the clocks say`() =
        runTest {
            // the ms between the two on the clock that never jumps, and how far the phone's own goes back meanwhile (s)
            for ((ms, back) in listOf(0L to 0L, 5L to 0L, 5L to 3_600L)) {
                val rig = AlertRig()
                var passed = 0L
                val proof = RingProof(phone, clock = { currentTime + passed })
                val runtime = rig.runtime(presenter = Shade(rig.presenter, proof))
                val asked = mutableListOf<Boolean>()

                suspend fun rings(
                    mgdl: Int,
                    kind: AlertKind,
                ) {
                    launch {
                        delay(200)
                        asked += proof.asked(kind)
                    }
                    runtime.onState(rig.wearerState(rig.reading(mgdl)))
                }
                rings(60, AlertKind.LOW)
                delay(5_000)
                rig.clock.instant = rig.clock.now().plusSeconds(60)
                rig.asksLocked = {
                    rig.asksLocked = {}
                    launch(start = CoroutineStart.UNDISPATCHED) { runtime.closed() }
                    passed += ms
                    rig.clock.instant = rig.clock.now().minusSeconds(back)
                }
                rings(45, AlertKind.VERY_LOW)
                advanceUntilIdle()
                val what = "$ms ms, back $back s"
                assertEquals(what, listOf("an alarm's page: closed", "very_low: rang (volume unknown)"), rig.said.takeLast(2))
                assertEquals(what, listOf(true, true), asked)
                assertEquals(what, "show very_low", rig.presenter.log.last())
                assertEquals(what, false, "late level" in rig.presenter.log)
                assertEquals(what, emptyList<Any>(), phone.played)
                // its own page's does stop it
                runtime.closed()
                assertEquals(what, listOf("late level", "resume very_low"), rig.presenter.log.takeLast(2))
            }
        }

    /** A try has its alert's number, so that doesn't tell the two rings apart. */
    @Test fun `Close leaves a try that begins after it alone too`() =
        runTest {
            phone.works = false
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
            runtime.onState(low)
            phone.works = true
            later(1)
            rig.presenter.turn = 1_000
            launch { runtime.tick() }
            delay(500)
            rig.presenter.log.clear()
            // the page of the ring that nobody could hear, as the try waits for its turn
            runtime.closed()
            assertEquals(1, phone.played.size)
            assertTrue(phone.sounding)
            assertEquals(listOf("show low"), rig.presenter.log)
        }

    @Test fun `an alert that is over stops Sukrara's own sound at once, whatever Android does`() =
        runTest {
            val shade = Shade(rig.presenter, proof())
            var hangs = false
            val calls =
                object : AndroidCalls {
                    override val stuck get() = hangs

                    override suspend fun <T> run(
                        late: () -> Unit,
                        block: () -> T,
                    ): T = if (hangs) throw AndroidHangs() else block()
                }
            val runtime = rig.runtime(presenter = shade, calls = calls)
            runtime.onState(low)
            assertTrue(phone.sounding)
            hangs = true
            later(1)
            runtime.onState(rig.wearerState(rig.reading(100)))
            assertEquals(false, phone.sounding)
        }

    /** What a follower's phone hears of a sensor that ended an hour ago. */
    private fun ended(): GlucoseState {
        val now = rig.clock.now()
        val state = rig.followerState(rig.reading(120))
        return state.copy(
            link = state.link!!.copy(source = WearerSource(SourceKind.Sensor.id, "ended", at = now)),
            sensor = SensorState.PastEnd(now.minusSeconds(60)),
            monitoringStartedAt = now.minusSeconds(3600),
        )
    }

    /** It rings once for each stop: a stray touch must not be all that anybody notices of it. */
    @Test fun `Close on the page of Sensor ended stops its sound, and before that sound it rings again`() =
        runTest {
            val slow = slow()
            val runtime = slow.runtime()
            runtime.onState(ended())
            slow.wait(901)
            launch { runtime.tick() }
            delay(RingProof.EXPECTED_MS + 500)
            runtime.closed()
            assertEquals(false, phone.sounding)
            assertEquals(listOf("ring Ana", "clear", "show Ana"), rig.presenter.endedLog)
            phone.comesOut = { true }
            slow.wait(60)
            runtime.tick()
            assertEquals(2, phone.played.size)
            assertTrue(phone.sounding)
            runtime.closed()
            assertEquals(false, phone.sounding)
            for (i in 1..3) {
                slow.wait(60)
                runtime.tick()
            }
            assertEquals("heard", 2, phone.played.size)
        }

    @Test fun `Close in the first moment of Android's own sound leaves Sensor ended to ring again`() =
        runTest {
            val proof = proof()
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof))

            suspend fun closed(ms: Long) {
                launch {
                    delay(200)
                    proof.asked(AlertKind.NO_DATA)
                }
                runtime.tick()
                delay(ms)
                runtime.closed()
            }

            fun rings() = rig.presenter.endedLog.count { it.startsWith("ring") }
            runtime.onState(ended())
            rig.clock.instant = rig.clock.now().plusSeconds(901)
            closed(500)
            assertEquals(1, rings())
            later(1)
            closed(3_000)
            assertEquals(2, rings())
            for (i in 1..3) {
                later(1)
                runtime.tick()
            }
            assertEquals("heard", 2, rings())
            assertEquals(emptyList<Any>(), phone.played)
        }

    /** *Close* comes some ms after its post, before anybody was told that it is up. */
    @Test fun `Close right after Sensor ended was posted takes its sound away too`() =
        runTest {
            var passed = 0L
            val proof = RingProof(phone, clock = { currentTime + passed })
            val shade = Shade(rig.presenter, proof)
            val runtime = rig.runtime(presenter = shade)
            runtime.onState(ended())
            rig.clock.instant = rig.clock.now().plusSeconds(901)
            shade.endedRings = {
                passed += 5
                launch(start = CoroutineStart.UNDISPATCHED) { runtime.closed() }
            }
            runtime.tick()
            advanceUntilIdle()
            assertEquals(listOf("ring Ana", "clear", "show Ana"), rig.presenter.endedLog)
            assertEquals("due again", rig.clock.now().epochSecond + 60, rig.alarm.at)
        }

    /** It rings once for each stop: cut off by a *Close* that was meant for the ring before, it would never ring again. */
    @Test fun `Close leaves a try of Sensor ended that begins after it alone`() =
        runTest {
            val proof = proof()
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof))

            suspend fun rings() {
                launch {
                    delay(rig.presenter.turn + 200)
                    proof.asked(AlertKind.NO_DATA)
                }
                runtime.tick()
            }
            runtime.onState(ended())
            rig.clock.instant = rig.clock.now().plusSeconds(901)
            rings()
            // due again, as nobody has heard it
            runtime.closed()
            later(1)
            rig.presenter.endedLog.clear()
            rig.presenter.turn = 1_000
            launch { rings() }
            delay(500)
            runtime.closed()
            assertEquals(listOf("ring Ana"), rig.presenter.endedLog)
            for (i in 1..3) {
                later(1)
                runtime.tick()
            }
            assertEquals("heard", listOf("ring Ana"), rig.presenter.endedLog)
            assertEquals(emptyList<Any>(), phone.played)
        }

    @Test fun `a pump alarm or Sensor ended that is over stops its own sound`() =
        runTest {
            val slow = slow()
            val runtime = slow.runtime()

            fun alarms(vararg open: PumpAlarm) = PumpAlarmsNow(rig.clock.now().epochSecond, 3600, open.toList())
            runtime.onState(rig.followerState(rig.reading(120)))
            runtime.onPumpAlarms(alarms(PumpAlarm(AlarmKind.Occlusion, "occlusion", rig.clock.now().epochSecond)))
            assertTrue(phone.sounding)
            slow.wait(5)
            runtime.onPumpAlarms(alarms())
            assertEquals(false, phone.sounding)
            runtime.onState(ended())
            slow.wait(901)
            runtime.tick()
            assertTrue(phone.sounding)
            slow.wait(5)
            runtime.onState(rig.followerState(rig.reading(118)))
            assertEquals(false, phone.sounding)
        }

    /** The next alert waits for its turn while Android still hangs, and Android returns in that second. */
    @Test fun `an alert that is posted just as Android returns has a sound of its own`() =
        runTest {
            val proof = proof()
            val shade = Shade(rig.presenter, proof)
            shade.slow = true
            // the first post is given up at 3 s and lands at 8
            val runtime = rig.runtime(presenter = shade, calls = Slowly(this, shade, lands = 5_000) {})
            runtime.onState(low)
            assertEquals(listOf("low"), phone.played.map { it.kind.wire })
            delay(7_500 - currentTime)
            later(1)
            rig.presenter.turn = 1_000
            var asked: Boolean? = null
            launch {
                delay(1_200)
                asked = proof.asked(AlertKind.VERY_LOW)
            }
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals("System UI asked, and got it", true, asked)
            assertEquals("Android rang", 1, phone.played.size)
            assertEquals("very_low: rang (volume unknown)", rig.said.last())
        }

    /** The answer waits for its turn while the ring is being proven, and the ring must not come first. */
    @Test fun `answered while Android's sound is still waited for, it never sounds`() =
        runTest {
            val answers =
                listOf<suspend (AlertRuntime, String) -> Unit>(
                    { r, _ -> r.mute("low", 30) },
                    { r, _ -> r.muteAll(30) },
                    { r, _ -> r.remindLess("low") },
                    { r, id ->
                        r.swipe("low", id)
                    },
                )
            answers.forEachIndexed { i, answer ->
                val rig = AlertRig()
                val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
                launch { runtime.onState(rig.wearerState(rig.reading(60))) }
                launch {
                    delay(500)
                    val rung = rig.presenter.posts.single()
                    answer(runtime, rung.id)
                }
                advanceUntilIdle()
                assertEquals("$i", emptyList<Any>(), phone.played)
            }
            // the swipe of an older notification leaves the ring alone, and so does what is said about the highs
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
            launch { runtime.onState(low) }
            launch {
                delay(500)
                runtime.swiped("low", "older")
                runtime.mute("high", 30)
            }
            advanceUntilIdle()
            assertEquals(1, phone.played.size)
        }

    /** A runtime whose own sounds need longer than anybody waits, wired as in the app. */
    private class SlowPlayer(
        scope: TestScope,
        val rig: AlertRig,
        val phone: FakeRingPhone,
        shade: (RingProof) -> AlertPresenter,
    ) {
        private lateinit var runtime: AlertRuntime
        val proof =
            RingProof(phone, clock = { scope.currentTime }, later = { ring, how -> scope.launch { runtime.heardLate(ring, how) } })
        private val made = rig.runtime(presenter = shade(proof)).also { runtime = it }

        /** [s] seconds later, on the phone's clock too. */
        suspend fun wait(s: Long) {
            delay(s * 1_000)
            rig.clock.instant = rig.clock.now().plusSeconds(s)
        }

        fun runtime() = made
    }

    private fun TestScope.slow(rig: AlertRig = this@RingJoinedTest.rig) =
        SlowPlayer(this, rig, phone) { Shade(rig.presenter, it) }.also {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
        }

    /** The bench, 24 December: a sound that came out was counted as failed, and would have rung a minute later again. */
    @Test fun `a sound that comes out late has rung, and doesn't ring again`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            val minute = rig.clock.now().epochSecond + 60
            assertEquals("still due, should it never come", minute, rig.alarm.at)
            assertTrue(rig.published.failedSteps.isNotEmpty())
            slow.wait(4)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            assertEquals("low: rang late, with Sukrara's own player", rig.said.last())
            assertTrue(rig.published.failedSteps.isEmpty())
            assertTrue("no minute's alarm any more", rig.alarm.at!! > minute)
            for (i in 1..3) {
                slow.wait(60)
                slow.runtime().tick()
            }
            assertEquals(1, phone.played.size)
            // nor in the next process
            rig.runtime(presenter = Shade(rig.presenter, slow.proof)).tick()
            assertEquals(1, phone.played.size)
        }

    @Test fun `a new reading or the next try never cuts off a sound on its way, and one that never comes rings again`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            slow.wait(15)
            slow.runtime().onState(rig.wearerState(rig.reading(59)))
            assertEquals(1, phone.played.size)
            assertEquals(emptyList<String>(), phone.stops)
            slow.wait(60)
            phone.comesOut = { true }
            slow.runtime().tick()
            assertEquals(2, phone.played.size)
            slow.wait(60)
            slow.runtime().tick()
            assertEquals("heard", 2, phone.played.size)
        }

    @Test fun `an answer while the sound is on its way ends it for good`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            slow.runtime().acknowledge("low")
            assertEquals(false, phone.sounding)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            slow.wait(60)
            slow.runtime().tick()
            assertEquals(1, phone.played.size)
            assertTrue(rig.said.none { "rang late" in it })
        }

    /** *Falling fast* on, at notification volume; what a source says that has run since the start of the test, falling 3 mg/dL a minute. */
    private suspend fun fallingFast(rig: AlertRig = this.rig): (Int) -> GlucoseState {
        val s = AlertSettings()
        rig.store.setSettings(s.withRule(AlertKind.FALLING_FAST, s.rule(AlertKind.FALLING_FAST).copy(on = true, alarm = false)))
        val start = rig.clock.now()
        return { mgdl ->
            rig.wearerState(Reading(rig.clock.now(), mgdl, -3.0, SourceId.Libre3).trended()).copy(monitoringStartedAt = start)
        }
    }

    @Test fun `a very low sounds itself as a milder alert that nobody heard is tried again`() =
        runTest {
            val falls = fallingFast()
            val slow = slow()
            slow.runtime().onState(falls(100))
            assertEquals(listOf("falling_fast"), phone.played.map { it.kind.wire })
            slow.wait(15)
            phone.comesOut = { true }
            rig.presenter.log.clear()
            slow.runtime().onState(falls(50))
            assertEquals(listOf("falling_fast", "very_low"), phone.played.map { it.kind.wire })
            assertEquals("the first is the one that Android plays", listOf("show very_low", "show falling_fast"), rig.presenter.log)
            for (i in 1..3) {
                slow.wait(60)
                slow.runtime().tick()
            }
            assertEquals("one sound with the very low", 2, phone.played.size)
        }

    @Test fun `the late sound of two alerts of one reading is both of theirs, and neither rings a minute later`() =
        runTest {
            val falls = fallingFast()
            val slow = slow()
            slow.runtime().onState(falls(62))
            assertEquals(listOf("low"), phone.played.map { it.kind.wire })
            slow.wait(2)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            val said = setOf("low: rang late, with Sukrara's own player", "falling_fast: shown, one sound with the other alert")
            assertEquals(said, rig.said.takeLast(2).toSet())
            for (i in 1..3) {
                slow.wait(60)
                slow.runtime().tick()
            }
            assertEquals(1, phone.played.size)
        }

    /** The wearer's phone tells the follower's of its alert; [esc]: nobody has answered it there for so many minutes (#39). */
    private suspend fun AlertRuntime.told(
        rig: AlertRig,
        kind: AlertKind,
        mgdl: Int,
        esc: Int? = null,
    ) {
        val now = rig.clock.now().epochSecond
        process(AlertInput.Remote(AlertEvent(id = "a", k = kind, state = AlertEvent.State.FIRE, at = now, t = now, sgv = mgdl, esc = esc)))
    }

    /** What the person does about a kind's alert, by its ring's id. *Mute* is a watch's too. */
    private val answers =
        listOf<suspend AlertRuntime.(kind: String, id: String) -> Unit>(
            { kind, _ -> remindLess(kind) },
            { kind, _ -> mute(kind, 30) },
            { kind, id -> swipe(kind, id) },
        )

    /** [slow] as [ring] comes and [answer] with its sound on its way: the kinds that sounded by three minutes later. */
    private suspend fun TestScope.soundsAfter(
        slow: SlowPlayer,
        ring: suspend AlertRuntime.() -> Unit,
        answer: suspend AlertRuntime.() -> Unit,
    ): List<String> {
        phone.stop("the next one")
        phone.played.clear()
        phone.comesOut = { false }
        val runtime = slow.runtime()
        launch { runtime.ring() }
        delay(RingProof.EXPECTED_MS + 500)
        launch { runtime.answer() }
        advanceUntilIdle()
        // a sound that nobody stopped comes out now, and so does every later one
        phone.comesOut = { true }
        if (phone.sounding) phone.says(OwnRing.HEARD)
        for (i in 1..3) {
            slow.wait(60)
            runtime.tick()
        }
        return phone.played.map { it.kind.wire }
    }

    @Test fun `on the wearer's phone an answer to one of two alerts leaves the other to ring`() =
        runTest {
            for (answer in answers) {
                for ((kind, heard) in listOf("low" to listOf("low", "falling_fast"), "falling_fast" to listOf("low"))) {
                    val rig = AlertRig()
                    val falls = fallingFast(rig)
                    val slow = slow(rig)
                    val sounds =
                        soundsAfter(slow, ring = { onState(falls(62)) }) {
                            answer(
                                kind,
                                rig.presenter.posts
                                    .last { it.kind.wire == kind }
                                    .id,
                            )
                        }
                    assertEquals("$kind answered", heard, sounds)
                }
            }
        }

    /** The watch shows the *Low*, never the pump alarm that came right after it. */
    @Test fun `on a follower's phone an answer to the low leaves the pump alarm to ring, and the other way round`() =
        runTest {
            val pump = PumpAlertKind.BLOCKED.wire
            for (answer in answers + listOf<suspend AlertRuntime.(String, String) -> Unit>({ _, _ -> pumpSeen(pump) })) {
                val rig = AlertRig()
                val now = rig.clock.now().epochSecond
                val slow = slow(rig)
                slow.runtime().onState(rig.followerState(rig.reading(60)))
                val sounds =
                    soundsAfter(
                        slow,
                        ring = {
                            told(rig, AlertKind.LOW, 60)
                            onPumpAlarms(PumpAlarmsNow(now, 3600, listOf(PumpAlarm(AlarmKind.Occlusion, "occlusion", now))))
                        },
                        // the low's ring is left on its way by then, and the pump alarm waits for it
                        answer = {
                            delay(RingProof.EXPECTED_MS + RingProof.COMES_OUT_MS)
                            answer("low", "a")
                        },
                    )
                val lowAnswered = answer in answers
                assertEquals(if (lowAnswered) listOf("low", "no_data") else listOf("low"), sounds)
            }
        }

    /** #39: *Very low* at notification volume on this phone. */
    @Test fun `a very low that nobody answered rings anew, though the plain one's sound is still on its way`() =
        runTest {
            val s = AlertSettings()
            rig.store.setSettings(s.withRule(AlertKind.VERY_LOW, s.rule(AlertKind.VERY_LOW).copy(alarm = false)))
            val slow = slow()
            val runtime = slow.runtime()
            runtime.onState(rig.followerState(rig.reading(45)))
            runtime.told(rig, AlertKind.VERY_LOW, 45)
            assertEquals(1, phone.played.size)
            slow.wait(15)
            phone.comesOut = { true }
            runtime.told(rig, AlertKind.VERY_LOW, 45, esc = 5)
            assertEquals(2, phone.played.size)
            assertEquals(listOf("the next ring"), phone.stops)
        }

    /** #39: it shows again without sound here, and Sukrara's own sound hangs on no notification. */
    @Test fun `the wearer's answer stops a sound on its way on the follower's phone`() =
        runTest {
            val slow = slow()
            val runtime = slow.runtime()
            runtime.onState(rig.followerState(rig.reading(45)))

            suspend fun wearer(state: AlertEvent.State) {
                val now = rig.clock.now().epochSecond
                val event = AlertEvent(id = "a", k = AlertKind.VERY_LOW, state = state, at = now, t = now, sgv = 45, th = 55.0, esc = 5)
                runtime.process(AlertInput.Remote(event))
            }
            wearer(AlertEvent.State.FIRE)
            assertTrue(phone.sounding)
            slow.wait(3)
            wearer(AlertEvent.State.ANSWERED)
            assertEquals(false, phone.sounding)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            assertTrue(rig.said.none { "rang late" in it })
        }

    /** The word of the low's late sound comes as the very low that nobody heard has taken its place. */
    @Test fun `a late sound counts for its own alert only`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            slow.wait(60)
            slow.runtime().onState(rig.wearerState(rig.reading(45)))
            assertEquals(listOf("low", "very_low"), phone.played.map { it.kind.wire })
            slow.runtime().heardLate(DueRing(AlertGroup.LEVEL.wire, AlertKind.LOW, alarm = true), "rang late")
            assertEquals("the very low is still due", rig.clock.now().epochSecond + 60, rig.alarm.at)
            slow.wait(60)
            phone.comesOut = { true }
            slow.runtime().tick()
            assertEquals(listOf("low", "very_low", "very_low"), phone.played.map { it.kind.wire })
        }
}
