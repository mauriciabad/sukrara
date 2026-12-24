// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.minimed.MiniMedAlerts
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.MiniMedPath
import app.mauri.sukrara.core.model.minimed.MiniMedPicture
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedView
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.notifications.AppCheckResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The MiniMed source over its notification channel (docs/51 M2): trust, readings on the pump's grid, every state. */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniMedSourceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val t0 = Instant.ofEpochSecond(1_797_120_000)
    private val clock = FakeClock(t0, ZoneOffset.UTC)
    private val store = InMemoryStateStore(MiniMedSourceState())

    private val words =
        MiniMedVocabulary(
            mgdl = setOf("mg/dl"),
            mmol = setOf("mmol/l"),
            high = mapOf("over 400" to 400),
            low = mapOf("under 40" to 40),
            arrows = MiniMedVocabulary.ARROWS,
            messages = mapOf("sensor getting ready" to MiniMedMessageKind.WarmUp),
            alerts =
                MiniMedAlerts.words(
                    listOf(
                        mapOf(
                            "BC_SID_INSULIN_FLOW_BLOCKED" to "Flow stuck",
                            "BC_SID_LOW_RESERVOIR_TEXT" to "Little insulin",
                            "BC_SID_LOW_BATTERY_PUMP" to "Battery getting low",
                            "BC_SID_REPLACE_BATTERY_NOW" to "Battery out",
                            "BC_TITLE_LOW_SG" to "Sensor low %s",
                        ),
                    ),
                ),
        )

    private inner class Phone(
        override val worker: CoroutineDispatcher,
    ) : MiniMedPhone {
        var access = true
        var code = 1L
        var result = AppCheck.Passed
        var checks = 0
        var rebinds = 0
        var pkg: String? = PKG
        override val connected = MutableStateFlow(true)

        override fun installed() = pkg

        override fun versionCode(pkg: String) = code

        override fun versionName(pkg: String) = "3.4.$code"

        override fun accessGranted() = access

        override fun restriction() = AccessRestriction.None

        override fun vocabulary(
            pkg: String,
            versionCode: Long,
        ) = vocab(versionCode)

        override fun check(
            v: LoadedVocabulary,
            progress: (Int, Int) -> Unit,
        ): AppCheckResult {
            checks++
            progress(1, 2)
            progress(2, 2)
            return AppCheckResult(result, if (result == AppCheck.Failed) 1 else 2, 2)
        }

        override fun devOptionsOn() = false

        override val devOptions: Flow<Boolean> = MutableStateFlow(false)

        override fun rebind() {
            rebinds++
        }

        override fun toggle() = Unit
    }

    private fun vocab(code: Long) = LoadedVocabulary(PKG, code, emptyMap(), words, emptyMap(), emptyList(), layout = true)

    private fun value(
        text: String,
        arrow: String? = null,
    ) = mapOf(
        "sg" to MiniMedView(true),
        "sg_value" to MiniMedView(true, text = text),
        "sg_trend" to MiniMedView(arrow != null, drawable = arrow),
        "updating" to MiniMedView(false),
        "reconnecting_to_pump" to MiniMedView(false),
        "message" to MiniMedView(false),
        "message_active_insulin_value" to MiniMedView(true, text = "1.250 U"),
        "auto_mode_shield" to MiniMedView(true),
    )

    private fun reconnecting() = value("137 mg/dL") + ("reconnecting_to_pump" to MiniMedView(true, text = "Looking for the pump…"))

    private fun message(text: String) =
        value("137 mg/dL") + ("sg" to MiniMedView(false)) + ("message" to MiniMedView(true, text = text))

    private fun snap(
        at: Instant,
        views: Map<String, MiniMedView>,
        pictures: Map<String, MiniMedPicture> = emptyMap(),
    ) = MiniMedSnapshot(true, "STATUS_CHANNEL_ID_1", at, null, null, views, pictures = pictures)

    private class Run(
        val source: MiniMedSource,
        val phone: MiniMedPhone,
        val got: MutableList<Reading>,
    )

    /** The monotonic clock less the wall clock, ms. */
    private var up = 0L

    private val logged = mutableListOf<String>()
    private val news = mutableListOf<Long>()
    private val changes = mutableListOf<Long>()

    private fun TestScope.run(
        phone: Phone = Phone(UnconfinedTestDispatcher(testScheduler)),
        careLink: CareLinkFeed = CareLinkFeed(),
    ): Run {
        val source =
            MiniMedSource(
                phone,
                store,
                clock,
                careLink = careLink,
                log = {
                    logged += it
                    SentLog.line(it)
                },
                onNews = { news += it },
                onChanged = { changes += it },
                wakes = wakes,
                elapsed = { clock.now().toEpochMilli() + up },
            )
        source.start(backgroundScope)
        val got = mutableListOf<Reading>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { source.readings.collect { got += it } }
        runCurrent()
        return Run(source, phone, got)
    }

    /** MiniMed posts [views] [afterS] seconds after the last post; time moves past the settle time. */
    private fun TestScope.post(
        r: Run,
        afterS: Long,
        views: Map<String, MiniMedView>,
        pictures: Map<String, MiniMedPicture> = emptyMap(),
    ) {
        clock.advance(Duration.ofSeconds(afterS))
        r.source.posted(PKG, (r.phone as Phone).code, snap(clock.now(), views, pictures), vocab(r.phone.code))
        runCurrent()
    }

    private var alarm: Long? = null
    private val wakes = Wakes({ clock.now().toEpochMilli() }) { alarm = it }

    /** The phone falls asleep right after MiniMed's post: its alarm decides the glucose, not the next post 5 minutes later. */
    @Test
    fun `a glucose that waits for its post's double wakes the sleeping phone seconds later`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            assertEquals(emptyList<Reading>(), r.got)
            assertEquals(7_000L, alarm)
            clock.advance(Duration.ofSeconds(7))
            backgroundScope.launch { wakes.rang() }
            runCurrent()
            assertEquals(listOf(120), r.got.map { it.mgdl })
            assertEquals("decided: nothing left to wake for", null, alarm)
        }

    private fun TestScope.settle(r: Run) {
        clock.advance(Duration.ofSeconds(6))
        r.source.refresh()
        runCurrent()
    }

    @Test
    fun `a checked version's posts become readings with the pump's arrow, and the source is live`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            post(r, 300, value("126 mg/dL", "sg_rate_1_arrow_up_white"))
            settle(r)
            assertEquals(listOf(120, 126), r.got.map { it.mgdl })
            assertEquals(listOf(0.0, 1.5), r.got.map { it.sensorRate })
            assertTrue(r.got.all { it.source == SourceId.MiniMed })
            assertEquals(t0, r.got.first().t)
            assertEquals(1, (r.phone as Phone).checks)
            assertEquals(MiniMedChannelState.Live, r.source.page.value.channel)
            assertEquals(SourceStatus.Live(r.got.last().t), r.source.status.value)
        }

    /** One colour over the whole picture. */
    private fun picture(colour: Long) = MiniMedPicture.of(IntArray(64 * 64) { colour.toInt() }, 64, 64)!!

    @Test
    fun `a reading, another picture and a message each tell CareLink's channel, and nothing is claimed from them`() =
        runTest {
            val r = run()
            val shield = mapOf("auto_mode_shield" to picture(0xFF2A62D6))
            val paused = mapOf("auto_mode_shield" to picture(0xFFDF0552))
            post(r, 65, value("120 mg/dL"), shield)
            settle(r)
            assertEquals("the reading's post", listOf(t0.epochSecond + 66), news)
            assertEquals("the first picture is no change", emptyList<Long>(), changes)
            // the insulin paused between two readings: the same glucose, another picture
            post(r, 30, value("120 mg/dL"), paused)
            assertEquals(listOf(t0.epochSecond + 101), changes)
            assertEquals("no new reading", 1, news.size)
            // the pump out of range hides the shield, and it comes back the same: nothing changed
            post(r, 60, reconnecting())
            post(r, 60, value("120 mg/dL"), paused)
            assertEquals(1, changes.size)
            post(r, 60, message("Getting ready 1 h 20 min"), paused)
            assertEquals(2, changes.size)
            // its countdown isn't a change
            post(r, 60, message("Getting ready 1 h 19 min"), paused)
            assertEquals(2, changes.size)
            assertTrue(logged.any { it == "minimed shows: auto_mode_shield=${paused.values.single().line} plgm_state=- message_icon=-" })
            assertTrue("no digit of a message is kept", logged.none { "19 min" in it })
        }

    @Test
    fun `the notification's active insulin comes with each post while the pump is in range`() =
        runTest {
            val r = run()
            val iob = mutableListOf<IobPoint>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { r.source.pumpIob.collect { iob += it } }
            post(r, 65, value("120 mg/dL"))
            assertEquals(listOf(IobPoint(t0.epochSecond + 65, 1.25)), iob)
            post(r, 60, reconnecting())
            assertEquals("out of range: the number there is an old one", 1, iob.size)
            post(r, 60, value("120 mg/dL") + ("message_active_insulin_value" to MiniMedView(true, text = "--- U")))
            post(r, 60, value("120 mg/dL") + ("message_active_insulin_value" to MiniMedView(false, text = "1.250 U")))
            assertEquals(1, iob.size)
        }

    @Test
    fun `a version whose check failed is never read, and says MiniMed changed`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler)).apply { result = AppCheck.Failed }
            val r = run(phone)
            post(r, 65, value("120 mg/dL"))
            settle(r)
            assertEquals(emptyList<Reading>(), r.got)
            assertEquals(MiniMedChannelState.AppChanged, r.source.page.value.channel)
            assertEquals(SourceProblem.PumpAppChanged, (r.source.status.value as SourceStatus.Interrupted).problem)
            // an update of MiniMed is checked again; a pass reads its posts
            phone.code = 2
            phone.result = AppCheck.Passed
            post(r, 300, value("124 mg/dL"))
            settle(r)
            assertEquals(listOf(124), r.got.map { it.mgdl })
            assertEquals(2, phone.checks)
        }

    @Test
    fun `out of range, not posting, access off and two refusals each say so`() =
        runTest {
            val r = run()
            val phone = r.phone as Phone
            post(r, 65, value("120 mg/dL"))
            post(r, 300, reconnecting())
            settle(r)
            assertEquals(SourceProblem.PumpOutOfRange, (r.source.status.value as SourceStatus.Interrupted).problem)
            clock.advance(Duration.ofMinutes(7))
            r.source.refresh()
            runCurrent()
            assertEquals(MiniMedChannelState.NotPosting, r.source.page.value.channel)
            assertEquals(SourceProblem.PumpAppQuiet, (r.source.status.value as SourceStatus.Interrupted).problem)
            post(r, 0, value("Lorem ipsum"))
            post(r, 300, value("Lorem ipsum"))
            settle(r)
            assertEquals(MiniMedChannelState.NotRecognised, r.source.page.value.channel)
            phone.access = false
            r.source.refresh()
            runCurrent()
            assertEquals(SourceProblem.NotificationAccess, (r.source.status.value as SourceStatus.Interrupted).problem)
        }

    @Test
    fun `MiniMed's warm-up message is the sensor warming up, without a problem`() =
        runTest {
            val r = run()
            post(r, 65, message("Sensor getting ready"))
            settle(r)
            assertEquals(MiniMedChannelState.WarmingUp, r.source.page.value.channel)
            assertEquals(SourceStatus.Connecting, r.source.status.value)
            assertEquals("no end is known", SensorState.WarmingUp(readyAt = null, saidAt = t0.plusSeconds(65)), r.source.sensor.value)
            assertEquals("Sensor getting ready", r.source.page.value.message)
        }

    private fun warmingSince(afterS: Long) = SensorState.WarmingUp(readyAt = null, saidAt = t0.plusSeconds(afterS))

    /** *No data*'s quiet counts from the message (#344): one that comes and goes never makes it longer. */
    @Test
    fun `a warm-up message that comes back goes on from the first one, until a glucose`() =
        runTest {
            val r = run()
            post(r, 65, message("Sensor getting ready"))
            post(r, 3600, reconnecting())
            assertEquals("not said now", SensorState.Active(endsAt = null), r.source.sensor.value)
            post(r, 60, message("Sensor getting ready"))
            assertEquals(warmingSince(65), r.source.sensor.value)
            post(r, 60, message("Sensor out of touch"))
            post(r, 60, message("Sensor getting ready"))
            assertEquals(warmingSince(65), r.source.sensor.value)
            // the sensor runs, and days later another one starts
            post(r, 60, value("120 mg/dL"))
            settle(r)
            assertEquals(SensorState.Active(endsAt = null), r.source.sensor.value)
            clock.instant = t0.plusSeconds(500_000)
            post(r, 0, message("Sensor getting ready"))
            assertEquals(warmingSince(500_000), r.source.sensor.value)
        }

    /** Nothing new to say, so MiniMed may post its message once: it is said while the notification is up. */
    @Test
    fun `a warm-up message goes on without another post, until its notification goes or 2 h 15 min`() =
        runTest {
            val r = run()
            post(r, 65, message("Sensor getting ready"))
            clock.advance(Duration.ofHours(2))
            settle(r)
            assertEquals(MiniMedChannelState.WarmingUp, r.source.page.value.channel)
            assertEquals(warmingSince(65), r.source.sensor.value)
            clock.advance(Duration.ofMinutes(15))
            settle(r)
            assertEquals(MiniMedChannelState.NotPosting, r.source.page.value.channel)
            assertEquals(SensorState.Active(endsAt = null), r.source.sensor.value)
            post(r, 60, value("120 mg/dL"))
            post(r, 60, message("Sensor getting ready"))
            r.source.removed()
            settle(r)
            assertEquals(MiniMedChannelState.NotPosting, r.source.page.value.channel)
            assertEquals(SensorState.Active(endsAt = null), r.source.sensor.value)
        }

    @Test
    fun `the current post handed again at the listener's connect is read once`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            settle(r)
            r.source.posted(PKG, 1, snap(t0.plusSeconds(65), value("120 mg/dL")), vocab(1))
            settle(r)
            assertEquals(1, r.got.size)
        }

    /** Its posts are on the phone's clock: until that caught up they all looked read already (#355). */
    @Test
    fun `after the phone's clock is set back every post is a reading, also with the value from before`() =
        runTest {
            val r = run()
            post(r, 65, value("62 mg/dL"))
            post(r, 300, value("62 mg/dL"))
            settle(r)
            assertEquals(2, r.got.size)
            // 62 minutes: the pump's grid falls elsewhere on the phone's clock too
            clock.advance(Duration.ofMinutes(-62))
            r.source.posted(PKG, 1, snap(t0.plusSeconds(365), value("62 mg/dL")), vocab(1))
            settle(r)
            assertEquals("the post from before, handed again", 2, r.got.size)
            repeat(3) {
                post(r, if (it == 0) 60 else 294, value("62 mg/dL"))
                val posted = clock.now()
                settle(r)
                assertEquals("post $it", 3 + it, r.got.size)
                assertEquals("post $it", posted.minusSeconds(65), r.got.last().t)
            }
            assertEquals(SourceStatus.Live(r.got.last().t), r.source.status.value)
        }

    /** Put right again, or set back by less than the time between two posts: the grid falls elsewhere on the clock. */
    @Test
    fun `after the phone's clock is changed by minutes either way a steady value is a reading at once`() =
        runTest {
            val r = run()
            post(r, 65, value("62 mg/dL"))
            post(r, 300, value("62 mg/dL"))
            settle(r)
            assertEquals(2, r.got.size)
            for ((i, by) in listOf(-2L, 62L).withIndex()) {
                clock.advance(Duration.ofMinutes(by))
                up -= by * 60_000 // the monotonic clock never jumps
                post(r, 294, value("62 mg/dL"))
                val posted = clock.now()
                settle(r)
                assertEquals("changed by $by min", 3 + i, r.got.size)
                assertEquals(posted.minusSeconds(65), r.got.last().t)
            }
        }

    @Test
    fun `wanted with access but no listener asks for a rebind`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler))
            phone.connected.value = false
            val r = run(phone)
            r.source.setSource(true)
            runCurrent()
            assertEquals(true, MiniMedFeed.wanted.value)
            assertTrue(phone.rebinds >= 1)
            r.source.setSource(false)
            runCurrent()
            assertEquals(false, MiniMedFeed.wanted.value)
        }

    @Test
    fun `MiniMed Mobile + CareLink without MiniMed Mobile says it's missing, never notification access`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler))
            phone.pkg = null
            phone.access = false
            val careLink = MutableStateFlow<OnlineHealth?>(null)
            val r = run(phone, CareLinkFeed(health = careLink))
            r.source.setSource(true)
            r.source.refresh()
            runCurrent()
            assertEquals(MiniMedChannelState.AppMissing, r.source.page.value.channel)
            assertEquals(SourceProblem.PumpAppQuiet, (r.source.status.value as SourceStatus.Interrupted).problem)
            // CareLink signed in carries the glucose meanwhile; the missing app stays a quiet line
            careLink.value = OnlineHealth.Live
            r.source.refresh()
            runCurrent()
            assertEquals(MiniMedPath.CareLink, r.source.page.value.health.path)
            assertEquals(MiniMedChannelState.AppMissing, r.source.page.value.health.quietNotification)
        }

    @Test
    fun `CareLink alone never reads nor asks for the notification, even with MiniMed Mobile installed`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler))
            phone.access = false
            val careLink = MutableStateFlow<OnlineHealth?>(OnlineHealth.SignedOut)
            val r = run(phone, CareLinkFeed(health = careLink))
            r.source.setCareLinkOnly(true)
            r.source.refresh()
            runCurrent()
            assertEquals(null, r.source.page.value.health.notification)
            assertEquals(null, r.source.page.value.health.quietNotification)
            assertEquals(OnlineHealth.SignedOut, r.source.page.value.health.careLink)
            careLink.value = OnlineHealth.Live
            r.source.refresh()
            runCurrent()
            assertEquals(MiniMedPath.CareLink, r.source.page.value.health.path)
            assertEquals(null, r.source.page.value.health.quietNotification)
            // a post of this phone's MiniMed Mobile is never read
            post(r, 65, value("120 mg/dL"))
            settle(r)
            assertTrue(r.got.none { it.source == SourceId.MiniMed })
        }

    /** The phone's clock set back an hour: CareLink's 62 of an hour ago would look taken now (#355). */
    @Test
    fun `beside the notification CareLink's old readings that look new are left out`() =
        runTest {
            val hourAgo = MutableStateFlow(true)
            val batches = MutableSharedFlow<List<Reading>>()
            val r = run(careLink = CareLinkFeed(readings = batches, ahead = MutableStateFlow(true), old = hourAgo))
            val old = Reading(t0, 62, null, SourceId.CareLink)
            batches.emit(listOf(old))
            runCurrent()
            assertEquals(emptyList<Reading>(), r.got)
            // a phone a few minutes slow: a new low, also with the notification dead
            hourAgo.value = false
            batches.emit(listOf(old))
            runCurrent()
            assertEquals(listOf(old), r.got)
            // CareLink alone has no other clock beside it
            hourAgo.value = true
            r.source.setCareLinkOnly(true)
            batches.emit(listOf(old))
            runCurrent()
            assertEquals(2, r.got.size)
        }

    /** MiniMed's alert layout (#288) with [header] as its title, posted as [key] [afterS] seconds on. */
    private fun TestScope.alert(
        r: Run,
        afterS: Long,
        key: String,
        header: String?,
        views: Map<String, MiniMedView>? = mapOf(MiniMedAlerts.HEADER to MiniMedView(true, text = header)),
    ) {
        clock.advance(Duration.ofSeconds(afterS))
        val snap =
            MiniMedSnapshot(
                false,
                "PUMP_CHANNEL",
                clock.now(),
                null,
                null,
                views,
                views
                    ?.mapNotNull { (k, v) ->
                        v.text?.let {
                            k to
                                it
                        }
                    }?.toMap()
                    .orEmpty(),
            )
        r.source.alert(PKG, (r.phone as Phone).code, key, snap, vocab(r.phone.code))
        runCurrent()
    }

    private suspend fun alarms(r: Run) = r.source.pumpAlarms.first()

    @Test
    fun `a pump alert with a documented title opens its alarm until its post goes`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            val title = "Flow stuck"
            alert(r, 10, "k1", title)
            val t = clock.now().epochSecond
            assertEquals(listOf(PumpAlarm(AlarmKind.Occlusion, title, t, null)), alarms(r))
            // the same post handed again (the listener's connect) changes nothing
            alert(r, 0, "k1", title)
            assertEquals(1, alarms(r).size)
            clock.advance(Duration.ofMinutes(3))
            r.source.alertRemoved("k1")
            runCurrent()
            assertEquals(listOf(PumpAlarm(AlarmKind.Occlusion, title, t, t + 180)), alarms(r))
            assertTrue("a recognised alert isn't logged", logged.none { it.contains("alert") })
        }

    @Test
    fun `an unknown title is a generic pump alarm, written once to the diagnostic log with its numbers masked`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            alert(r, 10, "k1", "Pump said something 42")
            assertEquals(listOf(AlarmKind.Other), alarms(r).map { it.kind })
            assertEquals("Pump said something 42", alarms(r).single().code)
            alert(r, 0, "k2", "Pump said something 42")
            val lines = logged.filter { it.contains("alert NotRecognised") }
            assertEquals(1, lines.size)
            assertTrue(lines.single(), lines.single().contains("channel PUMP_CHANNEL"))
            assertTrue(lines.single(), lines.single().contains("notification_header=\"Pump said something #\""))
            assertTrue(lines.single(), !lines.single().contains("42"))
        }

    @Test
    fun `a documented glucose alert is no pump alarm, and a post without the alert layout only logs`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            val glucose = "Sensor low 65 mg/dL"
            alert(r, 10, "k1", glucose)
            alert(r, 10, "k2", null, views = null)
            assertEquals(emptyList<PumpAlarm>(), alarms(r))
            assertEquals(1, logged.count { it.contains("alert NotAlert") })
        }

    @Test
    fun `alerts that went while the listener was away end at its connect, a post with other words ends the old one`() =
        runTest {
            val r = run()
            post(r, 65, value("120 mg/dL"))
            alert(r, 10, "k1", "Little insulin")
            alert(r, 10, "k2", "Battery getting low")
            alert(r, 10, "k2", "Battery out")
            assertEquals(
                setOf(AlarmKind.InsulinLow, AlarmKind.BatteryEmpty),
                alarms(r).filter { it.cleared == null }.map { it.kind }.toSet(),
            )
            assertEquals(listOf(AlarmKind.BatteryLow), alarms(r).filter { it.cleared != null }.map { it.kind })
            r.source.alertsShowing(setOf("k2"))
            runCurrent()
            assertEquals(listOf(AlarmKind.BatteryEmpty), alarms(r).filter { it.cleared == null }.map { it.kind })
        }

    @Test
    fun `alerts are never read for CareLink alone, nor from a version whose check failed`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler)).apply { result = AppCheck.Failed }
            val r = run(phone)
            post(r, 65, value("120 mg/dL"))
            alert(r, 10, "k1", "Pump said something")
            assertEquals(emptyList<PumpAlarm>(), alarms(r))
            phone.result = AppCheck.Passed
            phone.code = 2
            post(r, 300, value("124 mg/dL"))
            r.source.setCareLinkOnly(true)
            alert(r, 10, "k1", "Pump said something")
            assertEquals(emptyList<PumpAlarm>(), alarms(r))
        }

    @Test
    fun `a status post Sukrara can't place writes its diagnostic line once`() =
        runTest {
            val r = run()
            post(r, 65, value("Lorem ipsum 7"))
            post(r, 300, value("Lorem ipsum 7"))
            assertEquals(1, logged.count { it.contains("(NotRecognised)") })
        }

    private companion object {
        const val PKG = "com.medtronic.diabetes.minimedmobile.eu"
    }
}
