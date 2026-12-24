// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomPost
import app.mauri.sukrara.core.model.dexcomapp.DexcomReason
import app.mauri.sukrara.core.model.dexcomapp.DexcomView
import app.mauri.sukrara.core.model.dexcomapp.DexcomWords
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.notifications.AppCheckResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * The Dexcom app's notification as a source (docs/56): a number is a reading only when it was seen changing, what can't be
 * dated goes to the alerts alone, and every way it can stop says so.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DexcomAppSourceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val t0 = Instant.ofEpochSecond(1_797_120_000)
    private val clock = FakeClock(t0, ZoneOffset.UTC)
    private val store = InMemoryStateStore(DexcomAppState())

    private val words =
        DexcomWords(
            high = setOf("high"),
            low = setOf("low"),
            empty = setOf("---"),
            mgdl = setOf("mg/dl"),
            mmol = setOf("mmol/l"),
            reasons = mapOf("sensor warming up" to DexcomReason.WarmingUp, "sensor ended" to DexcomReason.SensorEnded),
        )

    private fun app(
        pkg: String,
        code: Long,
    ) = LoadedDexcom(pkg, code, DexcomApps.QuickGlance, emptyMap(), words, emptyMap(), settingName = "Quick Glance")

    private inner class Phone(
        override val worker: CoroutineDispatcher,
    ) : DexcomPhone {
        var access = true
        var code = 1L
        var result = AppCheck.Passed
        var checks = 0
        var loads = 0
        var rebinds = 0
        var here = listOf(G7)
        override val connected = MutableStateFlow(true)

        override fun installed() = here.firstOrNull()

        override fun apps() = here

        override fun name(pkg: String) = DexcomApp.name(pkg)

        override fun versionCode(pkg: String) = code.takeIf { pkg in here }

        override fun versionName(pkg: String) = "2.10.$code"

        override fun accessGranted() = access

        override fun restriction() = AccessRestriction.None

        override fun load(
            pkg: String,
            versionCode: Long,
        ): LoadedDexcom {
            loads++
            return app(pkg, versionCode)
        }

        override fun check(
            app: LoadedDexcom,
            progress: (Int, Int) -> Unit,
        ): AppCheckResult {
            checks++
            progress(2, 2)
            return AppCheckResult(result, if (result == AppCheck.Failed) 1 else 2, 2)
        }

        override fun rebind() {
            rebinds++
        }

        override fun toggle() = Unit
    }

    private class Run(
        val source: DexcomAppSource,
        val phone: Phone,
        val got: MutableList<Reading>,
    ) {
        val undated get() = source.undated.value
        val page get() = source.page.value
        val problem get() = (source.status.value as SourceStatus.Interrupted).problem
    }

    private var alarm: Long? = null
    private val wakes = Wakes({ clock.now().toEpochMilli() }) { alarm = it }

    private fun TestScope.run(
        phone: Phone = Phone(UnconfinedTestDispatcher(testScheduler)),
        chosen: Boolean = true,
    ): Run {
        val source = DexcomAppSource(phone, store, clock, log = SentLog::line, wakes = wakes)
        source.start(backgroundScope)
        val got = mutableListOf<Reading>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { source.readings.collect { got += it } }
        source.setSource(chosen)
        runCurrent()
        return Run(source, phone, got)
    }

    @After
    fun tearDown() {
        DexcomFeed.receiver = null
        DexcomFeed.wanted.value = null
    }

    private fun value(
        text: String,
        arrow: String? = "ic_trend_arrow_flat",
        status: String? = null,
    ) = mapOf(
        "glucose_value_text" to DexcomView(true, text = text),
        "glucose_unit_of_measure_text" to DexcomView(true, text = "mg/dL"),
        "arrow_icon" to DexcomView(arrow != null, drawable = arrow),
        "warning_info_label_text" to DexcomView(status != null, text = status),
    )

    /** The Dexcom app posts [views] [afterS] seconds after what came before. */
    private fun TestScope.post(
        r: Run,
        afterS: Long,
        views: Map<String, DexcomView>,
        pkg: String = G7,
        key: String = "glucose",
    ) {
        clock.advance(Duration.ofSeconds(afterS))
        r.source.posted(pkg, r.phone.code, key, DexcomPost(clock.now().epochSecond, views, views), app(pkg, r.phone.code))
        runCurrent()
    }

    /** [text] again every 30 s for [forS] seconds. */
    private fun TestScope.keepPosting(
        r: Run,
        forS: Long,
        text: String,
        arrow: String? = "ic_trend_arrow_flat",
    ) = repeat((forS / 30).toInt()) { post(r, 30, value(text, arrow)) }

    /** The notification goes now. */
    private fun TestScope.removed(
        r: Run,
        key: String,
    ) {
        r.source.removed(key)
        runCurrent()
    }

    private fun TestScope.wait(
        r: Run,
        s: Long,
    ) {
        clock.advance(Duration.ofSeconds(s))
        r.source.refresh()
        runCurrent()
    }

    /** A first number that nobody can date, then a reading of 120 at the second post. */
    private fun TestScope.reading(r: Run): Instant {
        post(r, 30, value("117"))
        post(r, 60, value("120"))
        return clock.now()
    }

    @Test
    fun `the first number is held, the next one is a reading at its post's time`() =
        runTest {
            val r = run()
            assertEquals(SourceStatus.Connecting, r.source.status.value)
            post(r, 30, value("117"))
            val first = UndatedNumber(clock.now(), 117)
            assertEquals(emptyList<Reading>(), r.got)
            assertEquals(first, r.undated?.shows)
            assertEquals(listOf(first), r.undated?.held)
            assertEquals(SourceStatus.Connecting, r.source.status.value)
            keepPosting(r, 120, "117")
            assertEquals("the same post again", emptyList<Reading>(), r.got)
            post(r, 30, value("120", "ic_trend_arrow_rising_slowly"))
            assertEquals(listOf(Reading(clock.now(), 120, 1.5, SourceId.DexcomApp)), r.got)
            assertEquals(SourceStatus.Live(clock.now()), r.source.status.value)
            assertNull("dated now", r.undated?.shows)
            assertEquals("a newer reading ends it", emptyList<UndatedNumber>(), r.undated?.held)
            assertEquals(1, r.phone.checks)
        }

    /** The heart of it: 120 again is no reading, and with a flat arrow it can be a steady glucose, believed for a while. */
    @Test
    fun `a number that repeats is no reading, and is said to be the same while the app keeps posting it`() =
        runTest {
            val r = run()
            val at = reading(r)
            keepPosting(r, 360, "120")
            assertEquals("the sensor's next one isn't late yet", SourceStatus.Live(at), r.source.status.value)
            assertNull(r.undated?.sameUntil)
            keepPosting(r, 60, "120")
            assertEquals(1, r.got.size)
            assertEquals(SourceStatus.Interrupted(at, SourceProblem.DexcomSame), r.source.status.value)
            assertEquals(DexcomHealth.Unchanged, r.page.health)
            assertEquals(at, r.undated?.readingAt)
            assertEquals(clock.now().plusSeconds(DexcomHealth.ALIVE_S), r.undated?.sameUntil?.plusSeconds(30))
            // believed on in steps, never past the last post + 12 min
            keepPosting(r, 1200, "120")
            val until = r.undated?.sameUntil!!
            val left = Duration.between(clock.now(), until).seconds
            assertTrue("$left s", left in DexcomHealth.ALIVE_S - DexcomAppSource.STEP_S..DexcomHealth.ALIVE_S)
            post(r, 30, value("121"))
            assertEquals(2, r.got.size)
            assertNull(r.undated?.sameUntil)
            assertEquals(SourceStatus.Live(clock.now()), r.source.status.value)
        }

    @Test
    fun `under another arrow the same number can't be a steady glucose`() =
        runTest {
            val r = run()
            post(r, 30, value("117"))
            post(r, 60, value("120", "ic_trend_arrow_falling"))
            keepPosting(r, 420, "120", "ic_trend_arrow_falling")
            assertNull(r.undated?.sameUntil)
            assertNotNull("it is still there: a low goes on", r.undated?.stillUntil)
            assertEquals(SourceProblem.DexcomOld, r.problem)
            assertFalse(r.page.repeats.steady)
        }

    /** The review: LOW is one word for everything below 40, so a long severe low always looks like a number that repeats. */
    @Test
    fun `LOW that stays is said to be there still, as long as the app keeps posting it`() =
        runTest {
            val r = run()
            val at = reading(r)
            post(r, 300, value("LOW", null))
            val low = clock.now()
            keepPosting(r, 2400, "LOW", null)
            assertEquals(listOf(120, 39), r.got.map { it.mgdl })
            assertEquals(SourceStatus.Interrupted(low, SourceProblem.DexcomOld), r.source.status.value)
            assertTrue(r.undated?.stillUntil!!.isAfter(clock.now().plusSeconds(DexcomHealth.ALIVE_S - DexcomAppSource.STEP_S - 1)))
            assertEquals(UndatedNumber(low, 39), r.page.repeats.bound)
            assertTrue(low.isAfter(at))
            // Signal Loss, or ---
            post(r, 30, value("---", null))
            assertNull(r.undated?.stillUntil)
        }

    @Test
    fun `an app that posts nothing for over 12 min isn't believed, whatever it left up`() =
        runTest {
            val r = run()
            reading(r)
            post(r, 300, value("LOW", null))
            wait(r, DexcomHealth.ALIVE_S)
            assertNotNull(r.undated?.stillUntil)
            wait(r, 1)
            assertNull(r.undated?.stillUntil)
        }

    /** The phone sleeps and the app posts nothing: the next number being late is said all the same. */
    @Test
    fun `a sleeping phone wakes when the next number is late`() =
        runTest {
            val r = run()
            reading(r)
            assertEquals((DexcomHealth.STEADY_AFTER_S + 1) * 1000, alarm)
            clock.advance(Duration.ofSeconds(DexcomHealth.STEADY_AFTER_S + 1))
            backgroundScope.launch { wakes.rang() }
            runCurrent()
            assertEquals(SourceProblem.DexcomSame, r.problem)
        }

    /** A restart in the middle: the number that shows then may be old, so it is held again; the last reading is known. */
    @Test
    fun `after a restart another number is held, the same one is the last reading's`() =
        runTest {
            val at = reading(run())
            val r = run()
            assertEquals(at, r.undated?.readingAt)
            assertEquals("only what was saved, until the app is heard", false, r.undated?.heard)
            post(r, 30, value("120"))
            assertEquals(true, r.undated?.heard)
            assertEquals("known", emptyList<UndatedNumber>(), r.undated?.held)
            assertEquals(SourceStatus.Live(at), r.source.status.value)

            val again = run()
            post(again, 60, value("61"))
            assertEquals(emptyList<Reading>(), again.got)
            assertEquals(listOf(61), again.undated?.held?.map { it.mgdl })
            assertEquals("the version was checked before", 0, again.phone.checks)
            post(again, 300, value("58"))
            assertEquals(listOf(58), again.got.map { it.mgdl })
        }

    @Test
    fun `a number of unknown age is for the alerts for 15 minutes`() =
        runTest {
            val r = run()
            post(r, 30, value("52"))
            val held = r.undated?.held
            assertEquals(listOf(52), held?.map { it.mgdl })
            keepPosting(r, 600, "52")
            assertEquals("its first post's time stays", held, r.undated?.held)
            assertEquals("the followers hear that it is still there", SourceProblem.DexcomUnsure, r.problem)
            keepPosting(r, 330, "52")
            assertEquals("it still shows it: its low goes on", held, r.undated?.held)
            assertNotNull(r.undated?.stillUntil)
            assertEquals("still said in words", 52, r.undated?.shows?.mgdl)
            // the app stops: too old for the alerts
            removed(r, "glucose")
            wait(r, 61)
            assertEquals(emptyList<UndatedNumber>(), r.undated?.held)
            assertNull(r.undated?.stillUntil)
        }

    @Test
    fun `one post Sukrara can't read changes nothing of what the last one said, the second does`() =
        runTest {
            val r = run()
            reading(r)
            keepPosting(r, 1500, "120")
            val until = r.undated?.sameUntil
            assertNotNull(until)
            post(r, 30, value("Lorem"))
            assertNotNull("the wait goes on", r.undated?.sameUntil)
            assertEquals(SourceProblem.DexcomSame, r.problem)
            r.source.refused(G7, "glucose")
            runCurrent()
            assertEquals(DexcomHealth.NotRecognised, r.page.health)
            assertNull(r.undated?.sameUntil)
            post(r, 30, value("120"))
            assertNotNull("read again", r.undated?.sameUntil)
        }

    /** Another signature, or resources that don't load: the notification is there, so *it has no notification* would be false. */
    @Test
    fun `an app Sukrara refuses isn't said to have no notification`() =
        runTest {
            val r = run()
            repeat(4) {
                clock.advance(Duration.ofSeconds(30))
                r.source.refused(G7, "glucose")
                runCurrent()
            }
            assertEquals(DexcomHealth.NotRecognised, r.page.health)
            assertEquals(SourceProblem.DexcomChanged, r.problem)
        }

    /** Back after days with the number of then: it isn't known, so a low is said; setup's last tap forgets nothing. */
    @Test
    fun `read again after another source, the number of last time counts as new`() =
        runTest {
            val r = run()
            post(r, 30, value("70"))
            post(r, 300, value("64"))
            assertEquals(listOf(64), r.got.map { it.mgdl })
            // the step's page lets go and the source takes over
            r.source.setSource(false)
            runCurrent()
            r.source.setSource(true)
            runCurrent()
            post(r, 30, value("64"))
            assertEquals("known", emptyList<UndatedNumber>(), r.undated?.held)
            r.source.setSource(false)
            runCurrent()
            clock.advance(Duration.ofSeconds(300))
            r.source.setSource(true)
            runCurrent()
            post(r, 30, value("64"))
            assertEquals(listOf(UndatedNumber(clock.now(), 64)), r.undated?.held)
            assertNull(r.undated?.readingAt)
        }

    @Test
    fun `access taken away and given back`() =
        runTest {
            val r = run()
            reading(r)
            r.phone.access = false
            wait(r, 5)
            assertEquals(SourceProblem.DexcomAccess, r.problem)
            assertEquals(DexcomHealth.AccessNeeded, r.page.health)
            assertNull(r.undated?.sameUntil)
            r.phone.access = true
            r.source.connected()
            post(r, 30, value("126"))
            assertEquals("it may have changed while nobody looked", 1, r.got.size)
            assertEquals(126, r.undated?.shows?.mgdl)
            post(r, 300, value("130"))
            assertEquals(listOf(120, 130), r.got.map { it.mgdl })
        }

    @Test
    fun `a new version whose check fails is never read, an update that passes is`() =
        runTest {
            val r = run()
            reading(r)
            r.phone.code = 2
            r.phone.result = AppCheck.Failed
            r.source.updated(G7)
            runCurrent()
            post(r, 30, value("126"))
            post(r, 300, value("131"))
            assertEquals(1, r.got.size)
            assertEquals(SourceProblem.DexcomChanged, r.problem)
            assertEquals("nothing of it reaches the alerts", emptyList<UndatedNumber>(), r.undated?.held)
            r.phone.code = 3
            r.phone.result = AppCheck.Passed
            r.source.updated(G7)
            r.source.connected()
            post(r, 30, value("133"))
            post(r, 60, value("135"))
            assertEquals(listOf(120, 135), r.got.map { it.mgdl })
            assertEquals(3, r.phone.checks)
        }

    @Test
    fun `the app removed`() =
        runTest {
            val r = run()
            reading(r)
            r.phone.here = emptyList()
            wait(r, 5)
            assertEquals(SourceProblem.DexcomMissing, r.problem)
            assertNull(r.page.app)
            assertFalse(r.page.choose)
        }

    /** Each may be another person's sensor: nothing is read until the person says which. */
    @Test
    fun `several Dexcom apps wait for the person's choice, and only that one is read`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler)).apply { here = listOf(G7, G6) }
            val r = run(phone)
            assertTrue(r.page.choose)
            post(r, 30, value("117"))
            post(r, 60, value("120"))
            assertEquals(emptyList<Reading>(), r.got)
            r.source.choose(G6)
            runCurrent()
            assertEquals(G6, r.page.app?.pkg)
            post(r, 30, value("201"), pkg = G7)
            post(r, 30, value("117"), pkg = G6)
            post(r, 30, value("205"), pkg = G7)
            post(r, 30, value("119"), pkg = G6)
            assertEquals(listOf(119), r.got.map { it.mgdl })
            // another choice starts over
            r.source.choose(G7)
            runCurrent()
            assertNull(r.undated?.readingAt)
            post(r, 30, value("208"), pkg = G7)
            assertEquals(1, r.got.size)
        }

    @Test
    fun `a Dexcom app replaced by another one is followed, and starts over`() =
        runTest {
            val r = run(Phone(UnconfinedTestDispatcher(testScheduler)).apply { here = listOf(G6) })
            post(r, 30, value("117"), pkg = G6)
            post(r, 60, value("120"), pkg = G6)
            r.phone.here = listOf(G7)
            wait(r, 60)
            assertEquals(G7, r.page.app?.pkg)
            assertNull(r.undated?.readingAt)
            post(r, 30, value("150"))
            post(r, 60, value("152"))
            assertEquals(listOf(120, 152), r.got.map { it.mgdl })
        }

    /** The review: 9 min back while the glucose falls. The posts after it count, and the rules hear of the low at once. */
    @Test
    fun `the clock set back while the glucose falls loses no low`() =
        runTest {
            val r = run()
            post(r, 30, value("104"))
            post(r, 60, value("100"))
            clock.advance(Duration.ofSeconds(-540))
            keepPosting(r, 60, "100")
            post(r, 30, value("60"))
            // the readings of before are left out below the hub (#355): it goes on as a reading, never as a number of unknown age
            assertEquals(listOf(Reading(clock.now(), 60, null, SourceId.DexcomApp)), r.got.drop(1).map { it.copy(sensorRate = null) })
            assertEquals(emptyList<UndatedNumber>(), r.undated?.held)
        }

    /** A parent's G7 app beside their child's G6 app: the G7 app goes, and the child's glucose is never read as the parent's. */
    @Test
    fun `an app that was there beside the one chosen is never followed by itself`() =
        runTest {
            val r = run(Phone(UnconfinedTestDispatcher(testScheduler)).apply { here = listOf(G7, G6) })
            r.source.choose(G7)
            runCurrent()
            reading(r)
            r.phone.here = listOf(G6)
            wait(r, 60)
            post(r, 30, value("201"), pkg = G6)
            post(r, 60, value("205"), pkg = G6)
            assertEquals(listOf(120), r.got.map { it.mgdl })
            assertNull(r.page.app)
            assertTrue("the person says which", r.page.choose)
            // it was only its update: the same one goes on
            r.phone.here = listOf(G7, G6)
            wait(r, 30)
            assertEquals(G7, r.page.app?.pkg)
            r.phone.here = listOf(G6)
            r.source.choose(G6)
            runCurrent()
            post(r, 30, value("207"), pkg = G6)
            post(r, 60, value("209"), pkg = G6)
            assertEquals(listOf(120, 209), r.got.map { it.mgdl })
        }

    /** Omnipod 5 beside a Dexcom: nothing of the Dexcom app is loaded or checked for somebody who never chose it. */
    @Test
    fun `while nobody reads it the app is only listed`() =
        runTest {
            val r = run(chosen = false)
            r.source.updated(G7)
            wait(r, 60)
            assertEquals(listOf(G7), r.page.apps.map { it.pkg })
            assertEquals(0, r.phone.loads)
            assertEquals(0, r.phone.checks)
            assertEquals("", store.data.first().app)
            r.source.setSource(true)
            runCurrent()
            assertEquals("Quick Glance", r.page.settingName)
        }

    /** UNARMED.md: the start after another person's glucose counts as one, so that *No data* is set again. */
    @Test
    fun `another person's glucose starts over, and counts as a start`() =
        runTest {
            val r = run()
            reading(r)
            r.source.leavePerson()
            runCurrent()
            assertEquals(SourceStatus.NotStarted, r.source.status.value)
            assertNull(r.undated?.readingAt)
            assertEquals("the check stays", AppCheck.Passed, r.page.check)
            wait(r, DexcomAppSource.PAUSE_S + 1)
            assertEquals(SourceStatus.Connecting, r.source.status.value)
            post(r, 30, value("126"))
            assertEquals(1, r.got.size)
        }

    @Test
    fun `nothing is read while it isn't the source and no page looks`() =
        runTest {
            val r = run(chosen = false)
            assertEquals(false, DexcomFeed.wanted.value)
            reading(r)
            assertEquals(emptyList<Reading>(), r.got)
            assertNull(r.undated?.shows)
            val hold = r.source.hold()
            runCurrent()
            assertEquals(true, DexcomFeed.wanted.value)
            post(r, 30, value("122"))
            assertNotNull(r.undated?.shows)
            hold.close()
            runCurrent()
            assertEquals(false, DexcomFeed.wanted.value)
        }

    @Test
    fun `its glucose turned off, and no notification at all`() =
        runTest {
            val r = run()
            reading(r)
            // Dexcom app is running: a post without the glucose's view
            post(r, 5, mapOf("title" to DexcomView(true, text = "Running")), key = "other")
            removed(r, "glucose")
            wait(r, 61)
            assertEquals(DexcomHealth.QuickGlanceOff, r.page.health)
            assertEquals(SourceProblem.DexcomQuiet, r.problem)
            removed(r, "other")
            wait(r, 61)
            assertEquals(DexcomHealth.NotPosting, r.page.health)
            assertEquals(SourceProblem.DexcomQuiet, r.problem)
            r.source.connected()
            post(r, 30, value("126"))
            assertEquals(DexcomHealth.Waiting, r.page.health)
        }

    @Test
    fun `the app's own word on its sensor`() =
        runTest {
            val r = run()
            reading(r)
            post(r, 300, value("", null, "Sensor ended"))
            assertEquals(SensorState.Ended, r.source.sensor.value)
            assertEquals(SourceProblem.NoNewReadings, r.problem)
            post(r, 300, value("", null, "Sensor warming up"))
            assertEquals(SourceStatus.Connecting, r.source.status.value)
            assertEquals(SensorState.WarmingUp(clock.now().plusSeconds(30 * 60), from = clock.now()), r.source.sensor.value)
            // its end stays the first post's
            val until = r.source.sensor.value
            post(r, 300, value("", null, "Sensor warming up"))
            assertEquals(until, r.source.sensor.value)
        }

    @Test
    fun `the listener's posts of before are read once`() =
        runTest {
            val r = run()
            val at = reading(r)
            r.source.connected()
            r.source.posted(G7, 1, "glucose", DexcomPost(at.epochSecond, value("120"), value("120")), app(G7, 1))
            runCurrent()
            assertEquals(1, r.got.size)
            assertEquals(emptyList<UndatedNumber>(), r.undated?.held)
        }

    private companion object {
        const val G7 = "com.dexcom.g7"
        const val G6 = "com.dexcom.g6"
    }
}
