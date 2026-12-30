// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.feature.treatments.NewEntry
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.monitor.notify.CardFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * #443, in the app's own graph: a set change logged two days ago counts on the widgets and the notification as it does in the app
 * (contracts/pump/README.md "The log a card is given"). They were given only the last day's log, so the change was gone from them a day
 * later and they went back to the set before, the last one the pump had told of: "−5d" beside the app's "5d".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = SetLoggedDaysAgoTest.Host::class)
class SetLoggedDaysAgoTest {
    class Host : Application() {
        val graph by lazy { AppGraph(this) }
    }

    private val graph get() = ApplicationProvider.getApplicationContext<Host>().graph
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val now: Instant = Instant.now()

    @After
    fun tearDown() {
        running.cancel()
        graph.end()
    }

    /** The same time of day, also over a clock change. */
    private fun ago(days: Long): Instant = now.atZone(ZoneId.systemDefault()).minusDays(days).toInstant()

    /** A pump with 150 units left that gives half a unit an hour; of its sets only [known] is told. */
    private fun pump(known: List<PumpPart>) =
        object : PumpSource {
            override val info = EasyViewPumpMap.INFO.copy(id = AapsSystem.ID)
            override val updates =
                flow {
                    val t = now.epochSecond - 30
                    val doses = (0L..6 * 24).map { AutoDose(t - it * 3600, 0.5, bolus = false) }
                    emit(PumpUpdate(PumpStatus(t, insulin = PumpInsulin(150.0, t = t)), doses = doses, parts = known))
                    awaitCancellation()
                }
        }

    private suspend fun logged() {
        graph.source.update { it.with(SourceSpec(Person.Yours, SourceKind.LibreLinkUp)) }
        graph.ready.await()
        graph.pump.choose(PumpSystem.Aaps)
        val log = graph.treatments.log
        log.add(listOf(NewEntry(TreatmentKind.SiteChange, 0.0, site = SiteSet("minimed-extended", 7))), ago(2))
        for (day in 0L..5) log.add(listOf(NewEntry(TreatmentKind.RapidInsulin, 20.0)), ago(day) - Duration.ofHours(2))
    }

    /** The parts as the whole month's log gives them, which is what home is given. */
    private suspend fun everyPlaceSays(days: Int) {
        val state =
            withTimeout(20_000) {
                graph.monitor.pumpHub.state
                    .first { it.status != null && it.slots.isNotEmpty() }
            }
        val config = graph.graphConfig.first()
        val month =
            graph.data.treatments
                .since(ago(31))
                .first()
        val home = PumpCard.forCard(state, now.epochSecond, month, config.pumpParams())!!.parts
        assertEquals(days, home.single { it.kind == PartKind.Site }.days)
        // counted from the week's doses, hers of five days among them
        assertNotNull(home.single { it.kind == PartKind.Insulin }.leftS)

        graph.widgets.updater.start()
        val given =
            withTimeout(20_000) {
                // each entry comes to them on its own: on a slow machine they are asked before the last one is there
                val widgets = graph.widgets.updater
                while (widgets.current().treatments.size < month.size) delay(20)
                mapOf(
                    "the widgets" to widgets.current().treatments,
                    "the notification" to
                        graph.monitor.notificationInputs
                            .first { it.treatments.size >= month.size }
                            .treatments,
                )
            }
        assertEquals(
            given.mapValues { home },
            given.mapValues { (_, log) -> CardFrame(GlucoseState.Initial, log, config, dark = false, pump = state).pumpCard(now)!!.parts },
        )
    }

    /** The pump told of the set before, twelve days ago, and not of this one (CareLink's file was read before the change). */
    @Test
    fun `it counts from the change logged, not from the pump's older set`() =
        runBlocking {
            logged()
            running.launch {
                graph.monitor.pumpHub.attach(
                    pump(listOf(PumpPart(PartKind.Site, lifeDays = 7, start = ago(12).epochSecond, by = PartBy.Pump))),
                )
            }
            everyPlaceSays(days = 5)
        }

    /** A pump that tells nothing of its sets: the badge was gone. */
    @Test
    fun `the set stays there when the pump tells of none`() =
        runBlocking {
            logged()
            running.launch { graph.monitor.pumpHub.attach(pump(emptyList())) }
            everyPlaceSays(days = 5)
        }
}
