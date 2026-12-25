// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/**
 * #361, #367, #372 in the runtime: the followers are told first; a ring is saved as rung once it has sounded; a post that never
 * returns costs neither its own sound nor the next alert.
 */
class AlertProvenRingTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now()

    /** Everything in the order it happened. */
    private val order = CopyOnWriteArrayList<String>()

    /** A phone that shows [inner] and says how each ring came out. */
    private inner class Proving(
        private val inner: FakePresenter,
    ) : AlertPresenter by inner {
        val due = mutableListOf<DueRing>()
        var by = Rang.By.ANDROID

        /** At the proof, before its answer. */
        var proving: suspend () -> Unit = {}

        override fun show(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
            relaxedMin: Int,
            now: Long,
        ) {
            order += "post"
            inner.show(firing, settings, silent, who, relaxedMin, now)
        }

        override suspend fun awake() {
            order += "awake"
        }

        override suspend fun beforeRing() {
            order += "its turn"
        }

        override suspend fun prove(due: List<DueRing>): List<Rang> {
            order += "prove"
            this.due += due
            proving()
            return due.map { Rang(by, "said") }
        }

        override fun late(group: AlertGroup) {
            order += "late"
        }
    }

    private val phone = Proving(rig.presenter)

    private val low get() = rig.wearerState(rig.reading(60))

    /** The value the saved alerts were last judged by. */
    private suspend fun savedReading(): Int? =
        rig.record.data
            .first()
            .machine
            ?.local
            ?.last
            ?.mgdl

    private fun later(min: Long) {
        rig.clock.instant = rig.clock.now().plusSeconds(min * 60)
    }

    @Test fun `followers are told before this phone shows anything`() =
        runTest {
            rig.runtime(presenter = phone, events = { order += "told" }).onState(low)
            assertEquals(listOf("told", "post", "prove"), order.filter { it != "awake" && it != "its turn" }.take(3))
        }

    /** A reading over Bluetooth finds the phone asleep, and it goes back to sleep in a moment. */
    @Test fun `the phone is kept awake before anything that could hang`() =
        runTest {
            val alarm = AlertAlarm { order += "alarm" }
            rig.locked = true
            rig.runtime(presenter = phone, alarm = alarm).onState(low)
            // the first alarm is the rules' own check, the second the minute until the ring is saved
            assertEquals(listOf("awake", "alarm", "its turn", "post", "prove"), order.dropWhile { it != "awake" }.take(5))
            assertEquals(1, order.count { it == "awake" })
            order.clear()
            rig.runtime(presenter = phone, alarm = alarm).tick()
            assertEquals("shown without sound", 0, order.count { it == "awake" })
        }

    /** #370: the alarm's page lights the screen while its ring is on its way. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `whether an alert is up is said once a ring on its way has sounded`() =
        runTest {
            val sounded = CompletableDeferred<Unit>()
            phone.proving = { sounded.await() }
            val runtime = rig.runtime(presenter = phone)
            assertFalse(runtime.alertUp())
            val ring = launch { runtime.onState(low) }
            runCurrent()
            assertEquals("prove", order.last())
            val up = async { runtime.alertUp() }
            runCurrent()
            assertFalse("it waits", up.isCompleted)
            sounded.complete(Unit)
            assertTrue(up.await())
            ring.join()
            later(1)
            runtime.onState(rig.wearerState(rig.reading(120)))
            later(1)
            runtime.tick()
            assertFalse(runtime.alertUp())
        }

    @Test fun `a ring is saved once it has sounded, and what is up is told before`() =
        runTest {
            phone.proving = {
                assertEquals("not saved yet", null, savedReading())
                assertEquals("a minute away until then", t0.epochSecond + 60, rig.alarm.at)
                assertEquals(setOf("low"), rig.published.firingKinds)
            }
            rig.runtime(presenter = phone).onState(low)
            assertEquals(listOf(DueRing("level", AlertKind.LOW, AlertSettings().rule(AlertKind.LOW).alarm)), phone.due)
            assertEquals("saved with its ring", 60, savedReading())
            assertTrue(rig.alarm.at!! > t0.epochSecond + 60)
            assertEquals(listOf("low: said"), rig.said)
        }

    @Test fun `an app that ends between the post and the proof rings again when it is back`() =
        runTest {
            rig.runtime(presenter = phone).onState(rig.wearerState(rig.reading(120)))
            later(1)
            val before = rig.record.data.first()
            var alarm: Long? = null
            phone.proving = { alarm = rig.alarm.at }
            rig.runtime(presenter = phone).onState(low)
            // as Android left it: the state from before, and the alarm of that moment
            rig.record.update { before }
            assertEquals(rig.clock.now().epochSecond + 60, alarm)
            rig.presenter.log.clear()
            later(1)
            rig.runtime(presenter = phone).onState(low)
            assertEquals(listOf("show low"), rig.presenter.log)
        }

    @Test fun `a ring that nobody sounded rings again in a minute, until it is heard`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            phone.by = Rang.By.NOBODY
            runtime.onState(low)
            assertEquals(t0.epochSecond + 60, rig.alarm.at)
            assertTrue(rig.published.failedSteps.toString(), rig.published.failedSteps.any { it.startsWith("Prove") })
            phone.by = Rang.By.SUKRARA
            later(1)
            runtime.tick()
            assertEquals(2, rig.presenter.log.count { it == "show low" })
            assertTrue(rig.published.failedSteps.isEmpty())
            later(1)
            runtime.tick()
            assertEquals("heard: no more", 2, rig.presenter.log.count { it == "show low" })
        }

    /** The owner, 24 December: the watch may be all there is while the phone can't sound. */
    @Test fun `a ring that nobody heard stays on the wrist, and each try says it anew`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            phone.by = Rang.By.NOBODY
            runtime.onState(low)
            assertEquals(emptyMap<String, Int>(), rig.published.wristAgain)
            rig.publishes.clear()
            later(1)
            runtime.tick()
            assertEquals(mapOf("low" to 1), rig.published.wristAgain)
            phone.by = Rang.By.SUKRARA
            later(1)
            runtime.tick()
            assertEquals(mapOf("low" to 2), rig.published.wristAgain)
            assertEquals("never gone in between", setOf(setOf("low")), rig.publishes.map { it.wristKinds }.toSet())
            // heard: its repeats are the phone's again
            for (i in 1..6) {
                later(1)
                runtime.onState(low)
            }
            assertEquals(3 + 1, rig.presenter.log.count { it == "show low" })
            assertEquals(mapOf("low" to 2), rig.published.wristAgain)
            runtime.unlocked()
            assertEquals(emptySet<String>() to emptyMap<String, Int>(), rig.published.wristKinds to rig.published.wristAgain)
        }

    @Test fun `what this phone couldn't show isn't on the wrist, and what was shown before stays`() =
        runTest {
            /** What Android refuses: the alert itself, and also what stands in for it. */
            var refuses = setOf("alert", "stand-in")

            fun refused(what: String) = if (what in refuses) throw SecurityException("refused") else Unit
            val shade =
                object : AlertPresenter by phone {
                    override fun show(
                        firing: Firing,
                        settings: AlertSettings,
                        silent: Boolean,
                        who: String?,
                        relaxedMin: Int,
                        now: Long,
                    ) {
                        refused("alert")
                        phone.show(firing, settings, silent, who, relaxedMin, now)
                    }

                    override fun showPlain(
                        firing: Firing,
                        settings: AlertSettings,
                        silent: Boolean,
                        who: String?,
                    ) = refused("stand-in")

                    override fun showProblem(
                        group: AlertGroup,
                        kind: AlertKind,
                        silent: Boolean,
                    ) = refused("stand-in")
                }
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = shade)
            runtime.onState(low)
            assertEquals(emptySet<String>(), rig.published.wristKinds)
            refuses = setOf("alert")
            later(1)
            runtime.tick()
            assertEquals("a stand-in", setOf("low"), rig.published.wristKinds)
            refuses = setOf("alert", "stand-in")
            later(1)
            runtime.tick()
            assertEquals("its last notification is still up", setOf("low"), rig.published.wristKinds)
            assertEquals(mapOf("low" to 2), rig.published.wristAgain)
            // over, and another one that can't be shown
            later(1)
            runtime.onState(rig.wearerState(rig.reading(120)))
            later(6)
            runtime.onState(low)
            assertEquals(setOf("low"), rig.published.firingKinds)
            assertEquals(emptySet<String>(), rig.published.wristKinds)
        }

    /** Android ended the app before the minute was over; its exact alarm starts it again. */
    @Test fun `a ring that nobody sounded rings again also in a new process`() =
        runTest {
            phone.by = Rang.By.NOBODY
            rig.runtime(presenter = phone).onState(low)

            suspend fun restarted(): Int {
                rig.presenter.log.clear()
                later(1)
                rig.runtime(presenter = phone).tick()
                return rig.presenter.log.count { it == "show low" }
            }
            assertEquals("once, with its sound", 1, restarted())
            phone.by = Rang.By.SUKRARA
            assertEquals(1, restarted())
            assertEquals("heard", 0, restarted())
        }

    @Test fun `what else is saved meanwhile keeps the minute of a ring that nobody sounded`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            phone.by = Rang.By.NOBODY
            runtime.onState(low)
            rig.clock.instant = rig.clock.now().plusSeconds(20)
            runtime.unlocked()
            runtime.onPumpAlarms(null)
            assertEquals(t0.epochSecond + 60, rig.alarm.at)
            assertEquals(1, rig.presenter.log.count { it == "show low" })
        }

    @Test fun `an answer ends a ring that nobody sounded`() =
        runTest {
            val answers =
                listOf<suspend (AlertRuntime, String) -> Unit>(
                    { r, _ -> r.acknowledge() },
                    { r, id -> r.dismissed("low", id) },
                    { r, _ -> r.mute("low", 30) },
                    { r, _ -> r.muteAll(30) },
                )
            answers.forEachIndexed { i, answer ->
                val rig = AlertRig()
                val phone = Proving(rig.presenter)
                val runtime = rig.runtime(presenter = phone)
                phone.by = Rang.By.NOBODY
                runtime.onState(rig.wearerState(rig.reading(60)))
                val rung = rig.presenter.posts.last()
                answer(runtime, rung.id)
                assertTrue("$i: ${rig.alarm.at}", rig.alarm.at!! > rig.clock.now().epochSecond + 60)
                rig.clock.instant = rig.clock.now().plusSeconds(60)
                runtime.tick()
                assertEquals("$i", 1, rig.presenter.log.count { it == "show low" })
            }
        }

    private fun AlertRig.loud(kind: String) = presenter.log.count { it == "show $kind" }

    private fun AlertRig.after(s: Long) {
        clock.instant = clock.now().plusSeconds(s)
    }

    /** They answer some seconds after the ring that nobody heard: long enough for it to be due again. */
    @Test fun `an answer never makes a ring that nobody sounded ring, nor in a process that it starts`() =
        runTest {
            fun answer(
                name: String,
                how: suspend (AlertRuntime, String) -> Unit,
            ) = name to how
            val answers =
                listOf(
                    answer("remind less") { r, _ -> r.remindLess("low") },
                    answer("mute") { r, _ -> r.mute("low", 30) },
                    answer("mute all") { r, _ -> r.muteAll(30) },
                    answer("the app opened") { r, _ -> r.acknowledge() },
                    answer("swiped") { r, id ->
                        r.swiped("low", id)
                        r.acknowledge("low")
                        r.dismissed("low", id)
                    },
                )
            for (restarted in listOf(false, true)) {
                for ((name, answer) in answers) {
                    val rig = AlertRig()
                    val phone = Proving(rig.presenter)
                    phone.by = Rang.By.NOBODY
                    val before = rig.runtime(presenter = phone)
                    before.onState(rig.wearerState(rig.reading(60)))
                    rig.after(20)
                    val runtime = if (restarted) rig.runtime(presenter = phone) else before
                    answer(
                        runtime,
                        rig.presenter.posts
                            .last()
                            .id,
                    )
                    assertEquals("$name, restarted: $restarted", 1, rig.loud("low"))
                    rig.after(60)
                    runtime.tick()
                    assertEquals("$name, restarted: $restarted, a minute later", 1, rig.loud("low"))
                }
            }
        }

    /** Highs and lows share one notification: what the person says about the highs answers no low. */
    @Test fun `muting the highs leaves a low that nobody heard due`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(low)
            rig.after(20)
            runtime.mute("high", 30)
            runtime.remindLess("high")
            runtime.acknowledge("high")
            assertEquals(1, rig.loud("low"))
            rig.after(40)
            runtime.tick()
            assertEquals(2, rig.loud("low"))
        }

    @Test fun `a treatment that doesn't quiet a ring that nobody sounded doesn't make it ring either`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(low)
            rig.after(20)
            runtime.onDoses(Doses(rapid = listOf(rig.clock.now().epochSecond)))
            assertEquals(1, rig.loud("low"))
            assertEquals("its minute stays", t0.epochSecond + 60, rig.alarm.at)
            rig.after(40)
            runtime.tick()
            assertEquals(2, rig.loud("low"))
        }

    /** The source may have started again with that reading, which the rules are told first ([AlertRig.wearerState]). */
    @Test fun `a reading back in range ends a ring that nobody sounded without posting it loud`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(low)
            later(1)
            runtime.onState(rig.wearerState(rig.reading(120)))
            later(1)
            runtime.tick()
            assertEquals(1, rig.loud("low"))
            assertEquals(emptyMap<AlertGroup, String>(), rig.presenter.slots)
        }

    /** The rules end the worse alert and show the milder one without sound: here it still has to be heard. */
    @Test fun `a very low that nobody heard and is a low now rings as a low`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals(1, rig.loud("very_low"))
            later(1)
            phone.by = Rang.By.SUKRARA
            runtime.onState(rig.wearerState(rig.reading(60)))
            assertEquals(1, rig.loud("very_low"))
            assertEquals(1, rig.loud("low"))
            later(1)
            runtime.tick()
            assertEquals("heard", 1, rig.loud("low"))
        }

    /** The new process shows what was up, and the rules end it in the same input. */
    @Test fun `an alert that is over when the app is back isn't posted loud first`() =
        runTest {
            phone.by = Rang.By.NOBODY
            rig.runtime(presenter = phone).onState(low)
            later(1)
            val settings = AlertSettings()
            rig.store.setSettings(settings.withRule(AlertKind.LOW, settings.rule(AlertKind.LOW).copy(on = false)))
            rig.runtime(presenter = phone).tick()
            assertEquals(1, rig.loud("low"))
            assertEquals(emptyMap<AlertGroup, String>(), rig.presenter.slots)
        }

    @Test fun `Remind as usual and Unmute never make a ring that nobody sounded ring`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(low)
            runtime.remindLess("low")
            later(31)
            phone.by = Rang.By.NOBODY
            runtime.onState(low)
            assertEquals(2, rig.loud("low"))
            rig.after(20)
            runtime.unmute("high")
            runtime.unmuteAll()
            assertEquals("another one's", 2, rig.loud("low"))
            runtime.remindAsUsual("low")
            assertEquals(2, rig.loud("low"))
            later(1)
            runtime.tick()
            assertEquals("answered", 2, rig.loud("low"))
        }

    /** It is a low again right after: the rules show it without sound, and the person was there. */
    @Test fun `opening the app answers an alert that has just gone too`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)

            // one source all along: its start would be an input in between
            suspend fun reads(mgdl: Int) = runtime.onState(rig.wearerState(rig.reading(mgdl)).copy(monitoringStartedAt = t0))
            reads(60)
            later(1)
            reads(120)
            runtime.acknowledge()
            later(1)
            reads(60)
            assertEquals(1, rig.loud("low"))
            assertEquals("resume low", rig.presenter.log.last())
        }

    /** Only the wearer's word ends it here, and their phone went offline after it. */
    @Test fun `the wearer's alert that nobody heard rings no more once the readings are old`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.followerState(rig.reading(45)))
            val at = t0.epochSecond
            val fire = AlertEvent(id = "a", k = AlertKind.VERY_LOW, state = AlertEvent.State.FIRE, at = at, t = at, sgv = 45, th = 55.0)
            runtime.process(AlertInput.Remote(fire))
            assertEquals(1, rig.loud("very_low"))
            later(15)
            runtime.tick()
            assertEquals("15 min old", 2, rig.loud("very_low"))
            later(1)
            runtime.tick()
            assertEquals("older", 2, rig.loud("very_low"))
            assertTrue("nothing wakes the phone for it", rig.alarm.at!! > rig.clock.now().epochSecond + 60)
            later(180)
            runtime.tick()
            assertEquals("hours old", 2, rig.loud("very_low"))
            // back online: the wearer's word that it is over may have been missed, and their repeat rings by itself
            runtime.onState(rig.followerState(rig.reading(120)))
            assertEquals("over long ago", 2, rig.loud("very_low"))
            runtime.onState(rig.followerState(rig.reading(46)))
            assertEquals("whatever the reading", 2, rig.loud("very_low"))
            val now = rig.clock.now().epochSecond
            runtime.process(AlertInput.Remote(fire.copy(id = "b", at = now, t = now, sgv = 46)))
            assertEquals("the wearer's repeat", 3, rig.loud("very_low"))
        }

    /** #399: up again without sound after a restart, unless nobody has heard it yet and its own reading is news. */
    @Test fun `the wearer's alert that nobody heard rings again also in a new process, for 15 min`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val at = t0.epochSecond
            val fire = AlertEvent(id = "a", k = AlertKind.VERY_LOW, state = AlertEvent.State.FIRE, at = at, t = at, sgv = 45, th = 55.0)
            rig.runtime(presenter = phone).run {
                onState(rig.followerState(rig.reading(45)))
                process(AlertInput.Remote(fire))
            }

            suspend fun restarted(min: Long) {
                later(min)
                rig.runtime(presenter = phone).onState(rig.followerState(rig.reading(46 + min.toInt())))
            }
            restarted(1)
            assertEquals(2, rig.loud("very_low"))
            restarted(14)
            assertEquals("15 min old", 3, rig.loud("very_low"))
            restarted(2)
            assertEquals("older, whatever the readings", 3, rig.loud("very_low"))
            assertEquals("still up", "resume very_low", rig.presenter.log.last())
            val last = rig.presenter.posts.last()
            assertEquals("with the glucose of now", 48, last.mgdl)
        }

    @Test fun `the wearer's alert that was heard never rings again in a new process`() =
        runTest {
            val at = t0.epochSecond
            val fire = AlertEvent(id = "a", k = AlertKind.LOW, state = AlertEvent.State.FIRE, at = at, t = at, sgv = 60, th = 70.0)
            rig.runtime(presenter = phone).run {
                onState(rig.followerState(rig.reading(60)))
                process(AlertInput.Remote(fire))
            }
            repeat(20) {
                later(1)
                rig.runtime(presenter = phone).onState(rig.followerState(rig.reading(60)))
            }
            assertEquals(1, rig.loud("low"))
        }

    /** Here this phone's own rules end it, so a new reading says that it goes on. */
    @Test fun `your own alert is tried for as long as new readings have it`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val settings = AlertSettings()
            rig.store.setSettings(settings.withRule(AlertKind.LOW, settings.rule(AlertKind.LOW).copy(repeatMin = 0)))
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(low.copy(monitoringStartedAt = t0))
            repeat(20) {
                later(1)
                runtime.onState(low.copy(monitoringStartedAt = t0))
            }
            assertEquals("its ring, and a try a minute", 21, rig.loud("low"))
        }

    /** It goes on being tried with its own readings only: the follower's phone gets those of the wearer. */
    @Test fun `the wearer's alert is tried for 15 min from its own reading, whatever readings come`() =
        runTest {
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.followerState(rig.reading(45)))
            val at = t0.epochSecond
            val fire = AlertEvent(id = "a", k = AlertKind.VERY_LOW, state = AlertEvent.State.FIRE, at = at, t = at, sgv = 45, th = 55.0)
            runtime.process(AlertInput.Remote(fire))
            repeat(20) {
                later(1)
                runtime.onState(rig.followerState(rig.reading(45)))
            }
            assertEquals("its ring, and a try a minute for 15 min", 16, rig.loud("very_low"))
        }

    @Test fun `the wearer's answer, or their alert's end, never makes a follower's phone ring`() =
        runTest {
            for (end in listOf(AlertEvent.State.ANSWERED, AlertEvent.State.CLEAR)) {
                val rig = AlertRig()
                val phone = Proving(rig.presenter)
                phone.by = Rang.By.NOBODY
                val runtime = rig.runtime(presenter = phone)
                runtime.onState(rig.followerState(rig.reading(45)))

                fun event(state: AlertEvent.State): AlertEvent {
                    val now = rig.clock.now().epochSecond
                    return AlertEvent(id = "a", k = AlertKind.VERY_LOW, state = state, at = now, t = now, sgv = 45, th = 55.0, esc = 5)
                }
                runtime.process(AlertInput.Remote(event(AlertEvent.State.FIRE)))
                assertEquals(1, rig.loud("very_low"))
                rig.after(20)
                runtime.process(AlertInput.Remote(event(end)))
                rig.after(60)
                runtime.tick()
                assertEquals("$end", 1, rig.loud("very_low"))
            }
        }

    @Test fun `Sensor ended that nobody sounded rings again, until it is heard or swiped away`() =
        runTest {
            fun rings() = rig.presenter.endedLog.count { it.startsWith("ring") }
            phone.by = Rang.By.NOBODY
            val old = rig.reading(120, t0.minusSeconds(3600))
            val state = rig.followerState(old).copy(sensor = SensorState.PastEnd(t0.minusSeconds(4000)))
            rig.runtime(presenter = phone).onState(state.copy(monitoringStartedAt = t0.minusSeconds(7200)))
            assertEquals(1, rings())
            assertEquals(t0.epochSecond + 60, rig.alarm.at)
            later(1)
            // also where the app was ended
            val runtime = rig.runtime(presenter = phone)
            runtime.tick()
            assertEquals(2, rings())
            later(1)
            runtime.tick()
            assertEquals(3, rings())
            runtime.sensorEndedSeen()
            later(1)
            runtime.tick()
            assertEquals("swiped away", 3, rings())
        }

    @Test fun `a pump alarm that nobody sounded rings again, until it is heard or over`() =
        runTest {
            fun rings() = rig.presenter.pumpLog.count { it.startsWith("ring") }

            fun alarms(vararg open: PumpAlarm) = PumpAlarmsNow(rig.clock.now().epochSecond, 3600, open.toList())
            val occlusion = PumpAlarm(AlarmKind.Occlusion, "occlusion", t0.epochSecond)
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.followerState(rig.reading(120)))
            runtime.onPumpAlarms(alarms(occlusion))
            assertEquals(1, rings())
            assertEquals(t0.epochSecond + 60, rig.alarm.at)
            later(1)
            phone.by = Rang.By.SUKRARA
            runtime.tick()
            assertEquals(2, rings())
            later(1)
            runtime.tick()
            assertEquals("heard", 2, rings())
            // another one, over before its minute
            phone.by = Rang.By.NOBODY
            runtime.onPumpAlarms(alarms())
            runtime.onPumpAlarms(alarms(PumpAlarm(AlarmKind.Occlusion, "occlusion", rig.clock.now().epochSecond)))
            assertEquals(3, rings())
            runtime.onPumpAlarms(alarms())
            later(1)
            runtime.tick()
            assertEquals("over", 3, rings())
        }

    private fun pumpRings() = rig.presenter.pumpLog.count { it.startsWith("ring") }

    private fun endedRings() = rig.presenter.endedLog.count { it.startsWith("ring") }

    private val occlusion = PumpAlarm(AlarmKind.Occlusion, "occlusion", t0.epochSecond)

    /** What the pump says now, old after 10 min. */
    private fun blocked() = PumpAlarmsNow(rig.clock.now().epochSecond, 600, listOf(occlusion))

    /** A follower's phone where a pump alarm and *Sensor ended* rang and nobody heard them. */
    private suspend fun bothUnheard(): AlertRuntime {
        phone.by = Rang.By.NOBODY
        val runtime = rig.runtime(presenter = phone)
        val old = rig.reading(120, t0.minusSeconds(3600))
        val state = rig.followerState(old).copy(sensor = SensorState.PastEnd(t0.minusSeconds(4000)))
        runtime.onState(state.copy(monitoringStartedAt = t0.minusSeconds(7200)))
        runtime.onPumpAlarms(blocked())
        assertEquals("both rang", 1 to 1, pumpRings() to endedRings())
        return runtime
    }

    /** SPEC §8: insulin isn't going in, and a wearer who goes out of reach then is when a follower needs to know. */
    @Test fun `a pump alarm that nobody heard rings again for 15 min, and as long as fresh data has it`() =
        runTest {
            val runtime = bothUnheard()
            later(9)
            runtime.tick()
            assertEquals("fresh", 2, pumpRings())
            later(6)
            runtime.tick()
            assertEquals("old, 15 min after its first ring", 3, pumpRings())
            for (min in listOf(1L, 180L)) {
                later(min)
                runtime.tick()
                assertEquals("old", 3, pumpRings())
                assertTrue("nothing wakes the phone for it", rig.alarm.at.let { it == null || it > rig.clock.now().epochSecond + 60 })
            }
            runtime.onPumpAlarms(blocked())
            assertEquals("fresh data still has it", 4, pumpRings())
            later(9)
            runtime.tick()
            assertEquals("hours after the first, and fresh", 5, pumpRings())
        }

    /** A slow phone's own sound came out after anybody waited for it ([RingProof]). */
    @Test fun `a pump alarm and Sensor ended that were heard late don't ring again, each by itself`() =
        runTest {
            val runtime = bothUnheard()
            runtime.heardLate(DueRing(PumpAlertKind.BLOCKED.wire, AlertKind.NO_DATA, alarm = false), "rang late")
            assertTrue(rig.said.last(), "rang late" in rig.said.last())
            later(1)
            runtime.tick()
            assertEquals("only the other one", 1 to 2, pumpRings() to endedRings())
            runtime.heardLate(DueRing(DueRing.SENSOR_ENDED, AlertKind.NO_DATA, alarm = true), "rang late")
            later(1)
            runtime.tick()
            assertEquals(1 to 2, pumpRings() to endedRings())
            val said = rig.said.size
            runtime.heardLate(DueRing(DueRing.SENSOR_ENDED, AlertKind.NO_DATA, alarm = true), "rang late")
            assertEquals("told once", said, rig.said.size)
        }

    /** On a computer a ring counts as heard while it waits behind another's sound, and then the speakers go. */
    @Test fun `a ring that lost its turn is due again, unless it was answered`() =
        runTest {
            fun lows() = rig.presenter.posts.count { it.kind == AlertKind.LOW && !it.silent }
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.wearerState(rig.reading(60)))
            val low = phone.due.single()
            later(1)
            runtime.tick()
            assertEquals("heard", 1, lows())
            runtime.lostTurn(low, "the speakers went")
            assertTrue("a minute away at most", rig.alarm.at!! <= rig.clock.now().epochSecond + 60)
            later(1)
            runtime.tick()
            assertEquals(2, lows())
            runtime.process(AlertInput.Mute(AlertKind.LOW, 30))
            runtime.lostTurn(low, "the speakers went")
            later(1)
            runtime.tick()
            assertEquals("answered", 2, lows())
        }

    @Test fun `a pump alarm that lost its turn is due again`() =
        runTest {
            val runtime = bothUnheard()
            val blocked = DueRing(PumpAlertKind.BLOCKED.wire, AlertKind.NO_DATA, alarm = false)
            runtime.heardLate(blocked, "rang late")
            runtime.lostTurn(blocked, "the speakers went")
            later(1)
            runtime.tick()
            assertEquals(2, pumpRings())
        }

    /** Each status comes in its last moments of being fresh, so a try a minute later always finds it old. */
    @Test fun `a pump alarm that nobody heard rings as fresh data arrives, however short it stays fresh`() =
        runTest {
            fun status() = PumpAlarmsNow(rig.clock.now().epochSecond - 570, 600, listOf(occlusion))
            phone.by = Rang.By.NOBODY
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.followerState(rig.reading(120)))
            runtime.onPumpAlarms(status())
            assertEquals(1, pumpRings())
            later(20)
            phone.by = Rang.By.SUKRARA
            runtime.onPumpAlarms(status())
            assertEquals(2, pumpRings())
            later(1)
            runtime.tick()
            runtime.onPumpAlarms(status())
            assertEquals("heard", 2, pumpRings())
        }

    @Test fun `another pump alarm of the same kind has 15 min of its own, also in a new process`() =
        runTest {
            val before = bothUnheard()
            later(10)
            before.onPumpAlarms(blocked().copy(staleS = 60, open = listOf(occlusion.copy(t = rig.clock.now().epochSecond))))
            assertEquals(2, pumpRings())
            later(14)
            val runtime = rig.runtime(presenter = phone)
            runtime.tick()
            assertEquals(3, pumpRings())
            later(2)
            runtime.tick()
            assertEquals(3, pumpRings())
        }

    @Test fun `Sensor ended that nobody heard rings again for 15 min`() =
        runTest {
            val runtime = bothUnheard()
            later(15)
            runtime.tick()
            assertEquals(2, endedRings())
            later(1)
            runtime.tick()
            assertEquals(2, endedRings())
            assertTrue("nothing wakes the phone for it", rig.alarm.at.let { it == null || it > rig.clock.now().epochSecond + 60 })
        }

    /** The pump may work again and the sensor be a new one: nothing has been heard of them yet. */
    @Test fun `a phone that was off for hours doesn't ring for what nobody heard before`() =
        runTest {
            bothUnheard()
            later(180)
            val runtime = rig.runtime(presenter = phone)
            runtime.tick()
            assertEquals(1 to 1, pumpRings() to endedRings())
            runtime.onPumpAlarms(blocked().copy(open = emptyList()))
            later(1)
            runtime.tick()
            assertEquals("it was over", 1 to 1, pumpRings() to endedRings())
        }

    @Test fun `opening the app answers a pump alarm and Sensor ended too, also where it starts the app`() =
        runTest {
            val before = bothUnheard()
            rig.after(20)
            before.acknowledge("very_low")
            before.mute("low", 30)
            assertEquals("no ring at a touch", 1 to 1, pumpRings() to endedRings())
            assertEquals(
                "another alert's answer",
                setOf("pump_blocked", "sensor_ended"),
                rig.record.data
                    .first()
                    .unheardSince.keys,
            )
            val runtime = rig.runtime(presenter = phone)
            runtime.acknowledge()
            assertEquals(
                emptySet<String>(),
                rig.record.data
                    .first()
                    .unheardSince.keys,
            )
            runtime.onPumpAlarms(blocked())
            later(1)
            runtime.tick()
            assertEquals(1 to 1, pumpRings() to endedRings())
        }

    /** Sukrara was opened, and only later is it known that a person did it (SPEC §4, a car): an alert may have begun meanwhile. */
    @Test fun `whether an alert has begun since a moment is said of every kind, also of one that is quiet here`() =
        runTest {
            fun AlertRig.saysSo(
                runtime: AlertRuntime,
                what: String,
            ) {
                val now = clock.now()
                assertTrue("$what, its own second too", runtime.begunSince(now))
                assertFalse("$what is from before", runtime.begunSince(now.plusSeconds(1)))
            }
            val runtime = rig.runtime(presenter = phone)
            runtime.onState(rig.wearerState(rig.reading(120)))
            rig.after(60)
            assertFalse("none yet", runtime.begunSince(t0))
            runtime.onState(rig.wearerState(rig.reading(50)))
            rig.saysSo(runtime, "a very low")
            rig.after(60)
            val restarted = rig.clock.now()
            val next = rig.runtime(presenter = phone)
            next.tick()
            assertEquals("shown again without sound", 1, rig.loud("very_low"))
            assertFalse(next.begunSince(restarted))

            val muted = AlertRig()
            val quiet = muted.runtime()
            quiet.onState(muted.wearerState(muted.reading(120)))
            quiet.muteAll(30)
            muted.after(60)
            assertFalse(quiet.begunSince(t0))
            quiet.onState(muted.wearerState(muted.reading(50)))
            muted.saysSo(quiet, "one only the followers hear")

            val theirs = AlertRig()
            val follower = theirs.runtime()
            follower.onState(theirs.followerState(theirs.reading(120)))
            theirs.after(60)
            assertFalse(follower.begunSince(t0))
            follower.onPumpAlarms(PumpAlarmsNow(theirs.clock.now().epochSecond, 600, listOf(occlusion)))
            theirs.saysSo(follower, "a pump alarm")

            val ended = AlertRig()
            val last = ended.reading(120, t0.minusSeconds(3600))
            val over = ended.followerState(last).copy(sensor = SensorState.PastEnd(t0.minusSeconds(4000)))
            ended.runtime().let {
                it.onState(over.copy(monitoringStartedAt = t0.minusSeconds(7200)))
                ended.saysSo(it, "Sensor ended")
            }
        }

    @Test fun `Sensor ended and a pump alarm are proven too, a silent show never`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            val old = rig.reading(120, t0.minusSeconds(3600))
            val state = rig.followerState(old).copy(sensor = SensorState.PastEnd(t0.minusSeconds(4000)))
            runtime.onState(state.copy(monitoringStartedAt = t0.minusSeconds(7200)))
            assertEquals(listOf(DueRing.SENSOR_ENDED to AlertKind.NO_DATA), phone.due.map { it.slot to it.kind })
            phone.due.clear()
            runtime.onPumpAlarms(
                PumpAlarmsNow(t0.epochSecond, 3600, listOf(PumpAlarm(AlarmKind.Occlusion, "occlusion", t0.epochSecond))),
            )
            assertEquals(listOf(DueRing("pump_blocked", AlertKind.NO_DATA, alarm = false)), phone.due)
            assertEquals(listOf("sensor ended, not sure: said", "pump alert: said"), rig.said)
            phone.due.clear()
            val again = AlertRig()
            again.runtime(presenter = phone).onState(again.wearerState(again.reading(60)))
            phone.due.clear()
            again.runtime(presenter = phone).tick()
            assertEquals("a restart shows it without sound", emptyList<DueRing>(), phone.due)
        }

    // Android hangs: a call into it never returns

    private val hang = CountDownLatch(1)

    @After fun release() = hang.countDown()

    /** The phone's shade from the moment [hangs]: every call into it waits for [hang]. */
    private inner class Hanging : AlertPresenter {
        @Volatile var hangs = true
        val shown = CopyOnWriteArrayList<String>()
        val due = CopyOnWriteArrayList<DueRing>()

        private fun call(what: String) {
            if (hangs) hang.await()
            shown += what
        }

        override fun show(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
            relaxedMin: Int,
            now: Long,
        ) = call((if (silent) "resume " else "show ") + firing.kind.wire)

        override fun isShowing(group: AlertGroup): Boolean = true.also { call("showing") }

        override fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?) = call("plain")

        override fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean) = call("problem")

        override fun showMuted(
            group: AlertGroup,
            side: Side,
            kind: AlertKind,
            until: Long,
            settings: AlertSettings,
            now: Long,
        ) = call("muted")

        override fun clear(group: AlertGroup) = call("clear")

        override suspend fun prove(due: List<DueRing>): List<Rang> {
            this.due += due
            return due.map { Rang(if (it.posted) Rang.By.ANDROID else Rang.By.SUKRARA, "said") }
        }

        override fun late(group: AlertGroup) {
            shown += "late ${group.wire}"
        }
    }

    @Test fun `a post that never returns still tells the followers, rings and is saved, and so does the next alert`() =
        runTest {
            val shade = Hanging()
            val told = CopyOnWriteArrayList<String>()
            val calls = TimedCalls(100)
            val sharing = AlertEventSink { e -> if (e.state == AlertEvent.State.FIRE) told += e.k.wire }
            val runtime = rig.runtime(presenter = shade, calls = calls, events = sharing)
            runtime.onState(low)
            assertEquals(listOf("low"), told)
            assertEquals(listOf(false), shade.due.map { it.posted })
            assertEquals(listOf("low: said"), rig.said)
            assertNotNull(
                rig.record.data
                    .first()
                    .machine,
            )
            assertTrue(calls.stuck)
            later(1)
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals(listOf("low", "very_low"), shade.due.map { it.kind.wire })
            assertEquals(listOf("low", "very_low"), told)
            // it comes back: the late post is put right first, then the alert shows, without another sound
            shade.hangs = false
            hang.countDown()
            while (calls.stuck) Thread.sleep(5)
            assertEquals(listOf("show low", "late level"), shade.shown.toList())
            later(1)
            runtime.onState(rig.wearerState(rig.reading(44)))
            assertEquals("resume very_low", shade.shown.last { it != "showing" })
            assertEquals("no more rings", 2, shade.due.size)
        }

    @Test fun `an alarm that can't be set because Android hangs stops nothing, and is set right when it can`() =
        runTest {
            val set = CopyOnWriteArrayList<Long?>()
            val alarm =
                AlertAlarm {
                    hang.await()
                    set += it
                }
            val calls = TimedCalls(50)
            val runtime = rig.runtime(presenter = phone, alarm = alarm, alarmCalls = calls)
            runtime.onState(low)
            assertEquals(listOf("show low"), rig.presenter.log)
            assertNotNull(
                rig.record.data
                    .first()
                    .machine,
            )
            hang.countDown()
            while (calls.stuck) Thread.sleep(5)
            assertEquals("the old one, then what is wanted now", 2, set.size)
            assertTrue(set.last()!! > t0.epochSecond + 60)
        }
}
