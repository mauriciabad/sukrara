// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.omnipod.Omnipod5Post
import app.mauri.sukrara.core.model.omnipod.Omnipod5Read
import app.mauri.sukrara.core.model.omnipod.Omnipod5Words
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** The Omnipod 5 pump source (docs/54 I4): posts read with the app's own words (reader.json's English) → the pump hub. */
@OptIn(ExperimentalCoroutinesApi::class)
class Omnipod5SourceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val en: Map<String, String> by lazy {
        Json
            .parseToJsonElement(Contracts.file("sources/omnipod5/reader.json").readText())
            .jsonObject
            .getValue("words")
            .jsonObject
            .getValue("en")
            .jsonObject
            .mapValues { it.value.jsonPrimitive.content }
    }

    private val words by lazy { Omnipod5Read.words(listOf(en)) }

    private class Phone(
        var w: Omnipod5Words?,
        override val worker: CoroutineDispatcher,
    ) : Omnipod5Phone {
        var access = true
        val bound = MutableStateFlow(true)
        var rebinds = 0
        var installed = 1L

        override fun installed(): String = Omnipod5App.PACKAGE

        override fun versionCode(pkg: String): Long = 4_001_000

        override fun versionName(pkg: String): String = "4.1.0"

        override fun installedAt(pkg: String): Long = installed

        override fun accessGranted(): Boolean = access

        override fun restriction(): AccessRestriction = AccessRestriction.None

        override fun words(
            pkg: String,
            versionCode: Long,
        ): Omnipod5Words? = w

        override val connected: StateFlow<Boolean> = bound

        override fun rebind() {
            rebinds++
        }

        override fun toggle() = Unit
    }

    private class Run(
        val source: Omnipod5Source,
        val on: MutableStateFlow<Boolean>,
        val logs: MutableList<String>,
        val updates: MutableList<PumpUpdate>,
        val clock: FakeClock,
        val phone: Phone,
        /** What the hub had got when each new installation was noticed. */
        val again: List<Int>,
    ) {
        val last: PumpUpdate get() = updates.last()
    }

    private fun TestScope.run(w: Omnipod5Words? = words): Run {
        val d = UnconfinedTestDispatcher(testScheduler)
        val on = MutableStateFlow(true)
        val logs = ArrayList<String>()
        val clock = FakeClock(Instant.ofEpochSecond(T + 60))
        val updates = ArrayList<PumpUpdate>()
        val again = ArrayList<Int>()
        val phone = Phone(w, d)
        val log: (String) -> Unit = {
            logs += it
            SentLog.line(it)
        }
        val source = Omnipod5Source(phone, Omnipod5Settings.inMemory(), on, clock, log) { again += updates.size }
        source.start(backgroundScope)
        backgroundScope.launch(d) { source.pump.updates.collect { updates += it } }
        runCurrent()
        return Run(source, on, logs, updates, clock, phone, again)
    }

    private fun post(
        title: String?,
        text: String? = null,
        ongoing: Boolean = false,
        t: Long = T,
    ) = Omnipod5Post(ongoing, "ch", t, title, text)

    private fun status(
        mode: String,
        iob: String,
        text: String? = null,
        t: Long = T,
    ) = post(en.getValue(Omnipod5Read.STATUS).replace("%1\$s", en.getValue(mode)).replace("%2\$s", iob), text, true, t)

    @Test
    fun `who the source is - an app on this phone, active insulin only, no rate, the neutral shape`() {
        val i = Omnipod5Pump.INFO
        assertEquals("omnipod5", i.id)
        assertEquals("omnipod_5", i.model)
        assertEquals(PumpRank.PhoneApp, i.rank)
        assertTrue(i.caps.sendsIob)
        assertFalse(i.caps.liveRate || i.caps.separatesAutoBoluses || i.caps.sendsMinus || i.caps.liveBolus || i.caps.sendsMax)
    }

    /** #315: the listener unbound itself while no pump was chosen, then Omnipod 5 was. */
    @Test
    fun `chosen while the listener isn't bound, it is asked for until it is`() =
        runTest {
            val r = run()
            r.on.value = false
            r.phone.bound.value = false
            runCurrent()
            r.phone.rebinds = 0
            r.on.value = true
            runCurrent()
            assertEquals(1, r.phone.rebinds)
            advanceTimeBy(20_000)
            assertTrue("a lost request is asked again", r.phone.rebinds > 1)
            r.phone.bound.value = true
            runCurrent()
            val asked = r.phone.rebinds
            advanceTimeBy(600_000)
            assertEquals(asked, r.phone.rebinds)
        }

    /** Removed and installed again, another person may have set it up: said first, and nothing of the one before is left. */
    @Test
    fun `an app installed again is another one, noticed before its first post is read`() =
        runTest {
            val r = run()
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_automated_mode", "3.2"))
            runCurrent()
            assertEquals(
                3.2,
                r.last.status!!
                    .iob!!
                    .units,
                1e-9,
            )
            assertTrue("an update of the app or the same one", r.again.isEmpty())
            r.phone.installed = 2L
            val before = r.updates.size
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_manual_mode", "0.4", t = T + 60))
            runCurrent()
            assertEquals("said once, before anything of it reached the hub", listOf(before), r.again)
            assertNull("the one before's active insulin is gone", r.updates[before].status?.iob)
            assertEquals(
                0.4,
                r.last.status!!
                    .iob!!
                    .units,
                1e-9,
            )
        }

    @Test
    fun `the status line becomes the mode and active insulin, Limited and Activity become modes`() =
        runTest {
            val r = run()
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_automated_mode", "0.85"))
            runCurrent()
            var s = r.last.status!!
            assertEquals(Automation.Automatic, s.automation?.state)
            assertEquals("Automated Mode", s.automation?.name)
            assertEquals(DeliveryKind.Automated, s.delivery?.kind)
            assertEquals(0.85, s.iob?.units)
            assertEquals(IobCounts.Delivered, s.iob?.counts)
            assertEquals(T, s.t)
            assertEquals(listOf(0.85), r.last.iob.map { it.units })
            // Limited: a mode from its first post; back to Automated ends it there
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_limited_mode", "1.2", t = T + 300))
            runCurrent()
            assertEquals(
                Automation.Limited,
                r.last.status
                    ?.automation
                    ?.state,
            )
            assertEquals(listOf(ModeKind.Limited to null), r.last.modes.map { it.kind to it.end })
            r.source.posted(
                Omnipod5App.PACKAGE,
                "s",
                status("status_bar_automated_mode", "1.0", en.getValue(Omnipod5Read.ACTIVITY), T + 600),
            )
            runCurrent()
            val modes = r.last.modes.associateBy { it.kind }
            assertEquals(T + 300, modes.getValue(ModeKind.Limited).start)
            assertEquals(T + 600, modes.getValue(ModeKind.Limited).end)
            assertEquals(Omnipod5Pump.ACTIVITY_TARGET_MGDL, modes.getValue(ModeKind.Less).target)
            assertNull(modes.getValue(ModeKind.Less).end)
            // Manual: no delivery said (scheduled, temp or paused: the line doesn't say)
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_manual_mode", "0", t = T + 900))
            runCurrent()
            s = r.last.status!!
            assertEquals(Automation.Manual, s.automation?.state)
            assertNull(s.delivery)
            assertEquals(0.0, s.iob?.units)
            assertTrue(r.logs.isEmpty())
        }

    @Test
    fun `an alarm stays until its post goes, the same post again keeps its start, a generic one only alone`() =
        runTest {
            val r = run()
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_automated_mode", "0.5"))
            r.source.posted(Omnipod5App.PACKAGE, "a", post(en.getValue("occlusion_alarm"), "Insulin delivery stopped.", t = T + 10))
            runCurrent()
            assertEquals(
                AlarmKind.Occlusion,
                r.last.status
                    ?.alarm
                    ?.kind,
            )
            assertEquals(
                "Blockage Detected",
                r.last.status
                    ?.alarm
                    ?.code,
            )
            // it stops insulin: stopped by the pump while its post shows
            assertEquals(
                DeliveryKind.Suspended,
                r.last.status
                    ?.delivery
                    ?.kind,
            )
            assertEquals(
                listOf(T + 10 to null),
                r.last.modes
                    .filter { it.kind == ModeKind.Stopped }
                    .map { it.start to it.end },
            )
            // the app repeats it every 15 min: one alarm
            r.source.posted(Omnipod5App.PACKAGE, "a", post(en.getValue("occlusion_alarm"), t = T + 910))
            runCurrent()
            assertEquals(listOf(T + 10), r.last.alarms.map { it.t })
            // a title the app's words lack: a generic alarm, its line in the diagnostic log (digits masked)
            r.source.posted(Omnipod5App.PACKAGE, "b", post("Pod Out of Insulin", "0 U left", t = T + 20))
            runCurrent()
            assertEquals(
                AlarmKind.Occlusion,
                r.last.status
                    ?.alarm
                    ?.kind,
            )
            assertEquals(
                setOf(AlarmKind.Occlusion, AlarmKind.Other),
                r.last.alarms
                    .map { it.kind }
                    .toSet(),
            )
            assertTrue(r.logs.single().contains("text \"# U left\""))
            r.source.removed("a")
            runCurrent()
            assertEquals(
                AlarmKind.Other,
                r.last.status
                    ?.alarm
                    ?.kind,
            )
            assertEquals(
                r.clock.now().epochSecond,
                r.last.alarms
                    .first { it.kind == AlarmKind.Occlusion }
                    .cleared,
            )
            assertEquals(
                DeliveryKind.Automated,
                r.last.status
                    ?.delivery
                    ?.kind,
            )
            assertEquals(
                r.clock.now().epochSecond,
                r.last.modes
                    .single { it.kind == ModeKind.Stopped }
                    .end,
            )
            // the listener's connect: what isn't showing any more is over
            r.source.showing(setOf("s"))
            runCurrent()
            assertNull(r.last.status?.alarm)
        }

    @Test
    fun `glucose alerts, action items and ongoing posts it doesn't know are never pump alarms`() =
        runTest {
            val r = run()
            r.source.posted(Omnipod5App.PACKAGE, "g", post(en.getValue("below_threshold_title")))
            r.source.posted(Omnipod5App.PACKAGE, "i", post(en.getValue("turn_bluetooth_on_title")))
            r.source.posted(Omnipod5App.PACKAGE, "o", post("Bolus 1.5 U", ongoing = true))
            runCurrent()
            assertTrue(r.updates.all { it.alarms.isEmpty() })
            assertEquals(1, r.logs.size)
            assertTrue(r.logs.single().contains("title \"Bolus #.# U\""))
        }

    @Test
    fun `off, nothing is read, and words it cannot read are said once and read nothing`() =
        runTest {
            val r = run()
            r.on.value = false
            runCurrent()
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_automated_mode", "0.85"))
            runCurrent()
            assertTrue(r.updates.all { it.status == null })
            assertFalse(r.source.view.value.on)
            val broken = run(Omnipod5Words())
            broken.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_automated_mode", "0.85"))
            broken.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_automated_mode", "0.85"))
            runCurrent()
            assertTrue(broken.updates.all { it.status == null })
            assertEquals(false, broken.source.view.value.words)
            assertEquals(1, broken.logs.size)
        }

    @Test
    fun `a status line read in part keeps active insulin and says what it missed`() =
        runTest {
            val r = run()
            r.source.posted(Omnipod5App.PACKAGE, "s", post("Turbo (IOB: 2 U)", ongoing = true))
            runCurrent()
            assertEquals(
                Automation.Unknown,
                r.last.status
                    ?.automation
                    ?.state,
            )
            assertEquals(
                2.0,
                r.last.status
                    ?.iob
                    ?.units,
            )
            assertTrue(r.logs.single().contains("(status mode)"))
            r.source.posted(Omnipod5App.PACKAGE, "s", status("status_bar_no_active_pod", "0.1", t = T + 60))
            runCurrent()
            assertNull(r.last.status?.automation)
            assertEquals(
                0.1,
                r.last.status
                    ?.iob
                    ?.units,
            )
        }

    private companion object {
        const val T = 1_797_120_000L
    }
}
