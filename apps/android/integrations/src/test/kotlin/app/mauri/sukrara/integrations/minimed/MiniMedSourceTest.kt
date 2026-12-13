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
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.MiniMedPath
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedView
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The MiniMed source over its notification channel (docs/51 M2): trust, readings on the pump's grid, every state. */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniMedSourceTest {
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
        )

    private inner class Phone(
        override val worker: CoroutineDispatcher,
    ) : MiniMedPhone {
        var access = true
        var code = 1L
        var result = MiniMedCheck.Passed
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
        ): MiniMedCheckResult {
            checks++
            progress(1, 2)
            progress(2, 2)
            return MiniMedCheckResult(result, if (result == MiniMedCheck.Failed) 1 else 2, 2)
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
    ) = MiniMedSnapshot(true, "STATUS_CHANNEL_ID_1", at, null, null, views)

    private class Run(
        val source: MiniMedSource,
        val phone: MiniMedPhone,
        val got: MutableList<Reading>,
    )

    private fun TestScope.run(
        phone: Phone = Phone(UnconfinedTestDispatcher(testScheduler)),
        careLink: CareLinkFeed = CareLinkFeed(),
    ): Run {
        val source = MiniMedSource(phone, store, clock, careLink = careLink)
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
    ) {
        clock.advance(Duration.ofSeconds(afterS))
        r.source.posted(PKG, (r.phone as Phone).code, snap(clock.now(), views), vocab(r.phone.code))
        runCurrent()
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

    @Test
    fun `a version whose check failed is never read, and says MiniMed changed`() =
        runTest {
            val phone = Phone(UnconfinedTestDispatcher(testScheduler)).apply { result = MiniMedCheck.Failed }
            val r = run(phone)
            post(r, 65, value("120 mg/dL"))
            settle(r)
            assertEquals(emptyList<Reading>(), r.got)
            assertEquals(MiniMedChannelState.AppChanged, r.source.page.value.channel)
            assertEquals(SourceProblem.PumpAppChanged, (r.source.status.value as SourceStatus.Interrupted).problem)
            // an update of MiniMed is checked again; a pass reads its posts
            phone.code = 2
            phone.result = MiniMedCheck.Passed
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
            assertTrue(r.source.sensor.value is SensorState.WarmingUp)
            assertEquals("Sensor getting ready", r.source.page.value.message)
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

    private companion object {
        const val PKG = "com.medtronic.diabetes.minimedmobile.eu"
    }
}
