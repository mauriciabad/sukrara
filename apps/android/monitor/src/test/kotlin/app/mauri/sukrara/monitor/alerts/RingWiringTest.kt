// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Every notification that rings is watched, on the channel it rings on, and none that shows without sound (#372). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class RingWiringTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    /** The channels whose choices were read right before a post, and how many notifications were up then. */
    private val read = mutableListOf<Pair<String, Int>>()
    private val sounds = FakeRingPhone()
    private val phone =
        object : RingPhone by sounds {
            override fun facts(
                channelId: String,
                kind: AlertKind,
                alarm: Boolean,
            ): RingFacts {
                read += channelId to nm.activeNotifications.count { !it.notification.isGroupSummary() }
                return sounds.facts(channelId, kind, alarm)
            }
        }
    private val notifier = AlertNotifier(ctx, RingProof(phone, clock = { 0 }))
    private val settings =
        AlertSettings().let { it.withRule(AlertKind.LOW, it.rule(AlertKind.LOW).copy(on = true, alarm = true)) }
    private val low = Firing(AlertKind.LOW, "e", 1, AlertReading(1_000, 62, -2.5), 70.0, 1_000)
    private val lowChannel get() = AlertChannels.id(ctx, AlertKind.LOW, alarm = true)

    private fun Notification.isGroupSummary() = flags and Notification.FLAG_GROUP_SUMMARY != 0

    @Before fun setUp() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        AlertChannels.ensure(ctx)
    }

    private fun reads(post: () -> Unit): List<String> {
        nm.cancelAll()
        read.clear()
        post()
        assertEquals("read before the post", emptyList<Int>(), read.map { it.second }.filter { it != 0 })
        return read.map { it.first }
    }

    @Test fun `each ring is watched on its own channel`() {
        assertEquals(listOf(lowChannel), reads { notifier.show(low, settings, silent = false, who = null, relaxedMin = 0) })
        assertEquals(listOf(lowChannel), reads { notifier.showPlain(low, settings, silent = false, who = null) })
        assertEquals(listOf(Channels.STATUS), reads { notifier.showProblem(AlertGroup.LEVEL, AlertKind.LOW, silent = false) })
        assertEquals(listOf(lowChannel), reads { notifier.showTest(AlertKind.LOW, settings) })
        val occlusion = PumpAlarm(AlarmKind.Occlusion, "occlusion", 1_000)
        assertEquals(
            listOf(Channels.ALERT_PUMP),
            reads { notifier.showPump(PumpAlertKind.entries.first(), occlusion, who = null, silent = false) },
        )
        assertEquals(
            listOf(AlertChannels.id(ctx, AlertKind.NO_DATA, alarm = true)),
            reads { notifier.showSensorEnded(who = null, sure = true, alarm = true, silent = false) },
        )
    }

    @Test fun `what shows without sound isn't, nor the checklist's test of the unlocked phone`() {
        val quiet =
            reads {
                notifier.show(low, settings, silent = true, who = null, relaxedMin = 0)
                notifier.showPlain(low, settings, silent = true, who = null)
                notifier.showSensorEnded(who = null, sure = true, alarm = null, silent = false)
                notifier.showTest(AlertKind.LOW, settings, ownSound = false)
            }
        assertEquals(emptyList<String>(), quiet)
    }

    private val falling = Firing(AlertKind.FALLING_FAST, "f", 1, AlertReading(1_000, 62, -2.5), 2.0, 1_000)

    /** Whether the louder one sounds for both is the proof's to say, so it must know the person's choices for each. */
    @Test fun `the glucose notification's ring is watched, and so is a line under a louder one`() {
        val presenter = presenter(notifier, Glucose())
        val rings =
            reads {
                presenter.show(low, settings, silent = false, who = null, relaxedMin = 0, now = 1_000)
                presenter.show(falling, settings, silent = false, who = null, relaxedMin = 0, now = 1_000)
            }
        assertEquals(listOf(lowChannel, AlertChannels.id(ctx, AlertKind.FALLING_FAST, alarm = false)), rings)
    }

    /** The app's presenter, its clock and its ring windows moved by hand. */
    private fun presenter(
        notifier: AlertNotifier,
        glucose: Glucose,
        fullScreen: Boolean = false,
        later: MutableList<() -> Unit> = mutableListOf(),
        clock: () -> Long = { 0 },
    ) = GlucoseAlertPresenter(
        notifier,
        glucose,
        watch = { false },
        clock = clock,
        canFullScreen = { fullScreen },
        onPage = { false },
        later = { _, run -> later += run },
    )

    private fun GlucoseAlertPresenter.show(
        firing: Firing,
        silent: Boolean = false,
    ) = show(firing, settings, silent, who = null, relaxedMin = 0, now = 1_000)

    /** Less than 10 s after the low's ring *Falling fast* is a line under it. That one's sound does for both, but only while it lasts. */
    @Test fun `a milder alert rings by itself where the louder one's sound was stopped`() =
        runTest {
            val stops =
                listOf<Pair<String, (RingProof) -> Unit>>(
                    "nothing" to { },
                    "Close" to { it.close(AlertGroup.LEVEL.wire) },
                    "an answer" to { it.stop(AlertGroup.LEVEL.wire) },
                )
            for ((what, stop) in stops) {
                sounds.stop("the next one")
                sounds.played.clear()
                val proof = RingProof(sounds, clock = { currentTime })
                val glucose = Glucose()
                val presenter = presenter(AlertNotifier(ctx, proof), glucose, clock = { currentTime })
                launch {
                    delay(200)
                    proof.asked(AlertKind.LOW)
                }
                presenter.show(low)
                assertEquals(Rang.By.ANDROID, presenter.prove(listOf(DueRing("level", AlertKind.LOW, alarm = true))).single().by)
                delay(3_000)
                stop(proof)
                delay(2_000)
                presenter.show(falling)
                val rang = presenter.prove(listOf(DueRing("rate", AlertKind.FALLING_FAST, alarm = false))).single()
                val itself = what != "nothing"
                assertEquals(what, if (itself) Rang.By.SUKRARA else Rang.By.QUIET, rang.by)
                assertEquals(what, listOf(AlertKind.FALLING_FAST).filter { itself }, sounds.played.map { it.kind })
                assertEquals("$what: shown as a line", AlertKind.LOW to GlucoseAlertSink.Post.UPDATE, glucose.posts.last())
            }
        }

    /** The end of a ring's 10 s is that ring's: a try has the same firing. */
    @Test fun `the end of a closed ring's window leaves the next try's notification`() {
        val later = mutableListOf<() -> Unit>()
        val presenter = presenter(notifier, Glucose(), fullScreen = true, later)
        presenter.show(low)
        presenter.late(AlertGroup.LEVEL)
        assertEquals(emptyList<String>(), up())
        presenter.show(low)
        later[0]()
        assertEquals(listOf(lowChannel), up())
        later[1]()
        assertEquals("its own does", emptyList<String>(), up())
    }

    /** Android plays a full-screen ring for as long as its own notification is up. */
    @Test fun `a post without sound leaves a full-screen ring its time, unless it was stopped`() {
        for (answered in listOf(false, true)) {
            nm.cancelAll()
            var now = 0L
            val proof = RingProof(sounds, clock = { now })
            val later = mutableListOf<() -> Unit>()
            val presenter = presenter(AlertNotifier(ctx, proof), Glucose(), fullScreen = true, later)
            presenter.show(low)
            now += 1_000
            if (answered) proof.stop(AlertGroup.LEVEL.wire)
            presenter.show(low, silent = true)
            assertEquals("answered $answered", if (answered) emptyList<String>() else listOf(lowChannel), up())
            later.single()()
            assertEquals(emptyList<String>(), up())
        }
    }

    /** The swipe is told late: by then another alert has brought the glucose notification back, and rings by it. */
    @Test fun `a swipe that is told late leaves the sound of the alert that rings by then`() {
        var now = 0L
        val glucose = Glucose()
        val presenter = presenter(notifier, glucose, clock = { now })
        presenter.show(low)
        now += 60_000
        presenter.show(falling)
        now += 100
        presenter.swiped(AlertKind.LOW, "e")
        assertEquals(AlertKind.FALLING_FAST to GlucoseAlertSink.Post.UPDATE, glucose.posts.last())
        now += 60_000
        presenter.swiped(AlertKind.LOW, "older")
        assertEquals("nothing rings", AlertKind.FALLING_FAST to GlucoseAlertSink.Post.QUIET, glucose.posts.last())
    }

    private fun up() = nm.activeNotifications.filter { !it.notification.isGroupSummary() }.map { it.notification.channelId }

    /** The pump's occlusion is over as it reports that it stopped: one pass takes the one away and rings the other. */
    @Test fun `what goes takes only its own ring along`() {
        val kinds = listOf(PumpAlertKind.STOPPED, PumpAlertKind.BLOCKED)
        var now = 0L
        val proof = RingProof(sounds, clock = { now })
        val notifier = AlertNotifier(ctx, proof)
        notifier.showPump(kinds[0], PumpAlarm(AlarmKind.DeliveryStopped, "stopped", 1_000), who = null, silent = false)
        now += 5
        notifier.answered(kinds[1].wire)
        assertEquals(true, proof.asked(AlertKind.NO_DATA))
        // no data rings as Sensor ended goes: a new sensor that nobody said is on
        now += 60_000
        val noData = Firing(AlertKind.NO_DATA, "n", 1, null, 0.0, 1_000)
        notifier.show(noData, settings, silent = false, who = null, relaxedMin = 0)
        now += 5
        notifier.answered(DueRing.SENSOR_ENDED)
        assertEquals(true, proof.asked(AlertKind.NO_DATA))
        notifier.answered(AlertGroup.NO_DATA.wire)
        now += 5
        assertEquals("it went itself", false, proof.asked(AlertKind.NO_DATA))
    }

    /** Android may do all of these late, when the next alert of the same place sounds: the runtime stops the sound, before it asks. */
    @Test fun `what takes a notification away or changes it never stops a sound`() =
        runTest {
            fun due(
                slot: String,
                kind: AlertKind,
            ) = DueRing(slot, kind, alarm = true, posted = false)

            fun muted() = notifier.showMuted(AlertGroup.LEVEL, AlertKind.LOW.side, AlertKind.LOW, until = 5_000, settings, now = 1_000)
            val low = due(AlertGroup.LEVEL.wire, AlertKind.LOW)
            val changes =
                listOf<Pair<DueRing, () -> Unit>>(
                    low to { notifier.clear(AlertGroup.LEVEL) },
                    low to { muted() },
                    due(PumpAlertKind.BLOCKED.wire, AlertKind.NO_DATA) to { notifier.clearPump(PumpAlertKind.BLOCKED) },
                    due(DueRing.SENSOR_ENDED, AlertKind.NO_DATA) to { notifier.clearSensorEnded() },
                )
            for ((ring, change) in changes) {
                notifier.prove(listOf(ring))
                assertEquals(true, sounds.sounding)
                change()
                assertEquals(ring.slot, true, sounds.sounding)
                notifier.answered(ring.slot)
                assertEquals(ring.slot, false, sounds.sounding)
            }
        }

    /** The glucose notification: whose alert each post shows, and how. */
    private class Glucose : GlucoseAlertSink {
        val posts = mutableListOf<Pair<AlertKind?, GlucoseAlertSink.Post>>()

        override fun alert(
            alert: GlucoseAlert?,
            how: GlucoseAlertSink.Post,
        ) {
            posts += alert?.kind to how
        }

        override fun showing() = true
    }

    /** Android plays an alert for as long as the notification it rings by is up: a tone that starts over never ends by itself. */
    @Test fun `Close takes the notification away that Android rings by, and the alert stays`() =
        runTest {
            for (separate in listOf(false, true)) {
                nm.cancelAll()
                val glucose = Glucose()
                val posts = glucose.posts
                val presenter =
                    GlucoseAlertPresenter(
                        AlertNotifier(ctx, RingProof(sounds, clock = { currentTime })),
                        glucose,
                        watch = { separate },
                        canFullScreen = { true },
                        onPage = { false },
                        later = { _, _ -> },
                    )

                var stopped: List<String>? = null
                val android =
                    object : AlertPresenter by presenter {
                        override suspend fun prove(due: List<DueRing>) = due.map { Rang(Rang.By.ANDROID, "rang") }

                        override fun late(group: AlertGroup) {
                            presenter.late(group)
                            stopped = up()
                        }
                    }
                val rig = AlertRig()
                val runtime = rig.runtime(presenter = android)
                runtime.onState(rig.wearerState(rig.reading(45)))
                val ring = listOf(AlertChannels.id(ctx, AlertKind.VERY_LOW, alarm = true))
                assertEquals(ring, up())
                posts.clear()
                delay(3_000)
                runtime.closed()
                assertEquals("it goes, and its sound with it", emptyList<String>(), stopped)
                assertEquals(if (separate) ring else emptyList<String>(), up())
                val still = listOf(GlucoseAlertSink.Post.QUIET, GlucoseAlertSink.Post.UPDATE).map { AlertKind.VERY_LOW to it }
                assertEquals(if (separate) emptyList<Any>() else still, posts)
            }
        }

    /** The same down to the notifications: the low's page is closed as the very low is decided and not posted yet. */
    @Test fun `Close tapped right before a ring is posted takes none of its notification`() =
        runTest {
            for (separate in listOf(false, true)) {
                nm.cancelAll()
                val proof = RingProof(sounds, clock = { currentTime })
                val presenter =
                    GlucoseAlertPresenter(
                        AlertNotifier(ctx, proof),
                        Glucose(),
                        watch = { separate },
                        canFullScreen = { true },
                        onPage = { false },
                        later = { _, _ -> },
                    )
                val stopped = mutableListOf<AlertGroup>()
                val shade =
                    object : AlertPresenter by presenter {
                        override fun late(group: AlertGroup) {
                            stopped += group
                            presenter.late(group)
                        }
                    }
                val rig = AlertRig()
                val runtime = rig.runtime(presenter = shade)

                suspend fun rings(
                    mgdl: Int,
                    kind: AlertKind,
                ) {
                    launch {
                        delay(200)
                        proof.asked(kind)
                    }
                    runtime.onState(rig.wearerState(rig.reading(mgdl)))
                }
                rings(60, AlertKind.LOW)
                delay(5_000)
                rig.clock.instant = rig.clock.now().plusSeconds(60)
                rig.asksLocked = {
                    rig.asksLocked = {}
                    launch(start = CoroutineStart.UNDISPATCHED) { runtime.closed() }
                }
                rings(45, AlertKind.VERY_LOW)
                advanceUntilIdle()
                assertEquals(emptyList<AlertGroup>(), stopped)
                runtime.closed()
                assertEquals("its own page's does", listOf(AlertGroup.LEVEL), stopped)
            }
        }

    /**
     * A follower's *No data* begins to ring by the glucose notification as the page of the wearer's *Very low* is closed. That is a post
     * on the silent channel for the one, and must not be one for the other: Android stops the sound, and it counts as rung.
     */
    @Test fun `Close leaves the ring of another alert that has the glucose notification by then`() {
        val glucose = Glucose()
        val posts = glucose.posts
        var now = 0L
        val presenter =
            GlucoseAlertPresenter(
                notifier,
                glucose,
                watch = { false },
                clock = { now },
                canFullScreen = { true },
                onPage = { false },
                later = { _, _ -> },
            )
        val quietly = settings.withRule(AlertKind.NO_DATA, settings.rule(AlertKind.NO_DATA).copy(on = true, alarm = false))
        val noData = Firing(AlertKind.NO_DATA, "n", 1, null, 0.0, 1_000)

        fun show(
            firing: Firing,
            silent: Boolean,
        ) = presenter.show(firing, quietly, silent, who = null, relaxedMin = 0, now = 1_000)
        show(low, silent = false)
        now += 60_000
        posts.clear()
        show(noData, silent = false)
        // what the runtime does for the closed page's alert
        presenter.late(AlertGroup.LEVEL)
        show(low, silent = true)
        val rings = listOf(GlucoseAlertSink.Post.RING, GlucoseAlertSink.Post.UPDATE, GlucoseAlertSink.Post.UPDATE)
        assertEquals(rings.map { AlertKind.NO_DATA to it }, posts)
        posts.clear()
        presenter.late(AlertGroup.NO_DATA)
        assertEquals("its own ring stops", listOf(AlertKind.NO_DATA to GlucoseAlertSink.Post.QUIET), posts)
    }

    /** Found in the car test's log: the thread that takes the *Low* away had waited over 3 s to begin, and then stopped the *Very low*. */
    @Test fun `a clear that begins late leaves the sound of the next alert alone`() =
        runTest {
            /** What Android does only once it was given up: until then every call after it fails at once. */
            var waits: (() -> Unit)? = null
            val calls =
                object : AndroidCalls {
                    override val stuck get() = waits != null

                    override suspend fun <T> run(
                        late: () -> Unit,
                        block: () -> T,
                    ): T {
                        if (stuck) throw AndroidHangs()
                        val got = block()
                        return if (stuck) throw AndroidHangs() else got
                    }
                }
            val notifier = AlertNotifier(ctx, RingProof(sounds, clock = { currentTime }))
            val shade =
                object : AlertPresenter by notifier {
                    override fun clear(group: AlertGroup) {
                        waits = { notifier.clear(group) }
                    }
                }
            val rig = AlertRig()
            val runtime = rig.runtime(presenter = shade, calls = calls)
            runtime.onState(rig.wearerState(rig.reading(60)))
            delay(60_000)
            rig.clock.instant = rig.clock.now().plusSeconds(60)
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals(listOf(AlertKind.LOW, AlertKind.VERY_LOW), sounds.played.map { it.kind })
            assertEquals(listOf("answered, or over"), sounds.stops)
            waits!!.invoke()
            assertEquals("the low's notification goes, no more", true, sounds.sounding)
            assertEquals(listOf("answered, or over"), sounds.stops)
        }
}
