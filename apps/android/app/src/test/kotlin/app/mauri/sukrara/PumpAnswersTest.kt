// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertRinger
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsState
import app.mauri.sukrara.feature.settings.sensor.SourceChoice
import app.mauri.sukrara.feature.sharing.setup.SetupRecord
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.feature.treatments.NewEntry
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.integrations.medtrum.EasyViewView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

/**
 * What was said of one pump never stands for another, and nothing a pump needs goes missing without a word: where the alarms
 * ring (contracts/alerts/SPEC.md §2 "Alert sources"), and the update from 0.25.0, whose pump answers aren't carried over.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PumpAnswersTest.Host::class)
class PumpAnswersTest {
    class Host : Application() {
        val graph by lazy { AppGraph(this) }
    }

    private val host: Host = ApplicationProvider.getApplicationContext()
    private val graph get() = host.graph
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val now = System.currentTimeMillis() / 1000

    @After
    fun tearDown() {
        running.cancel()
        graph.end()
    }

    private suspend fun reads(
        person: Person,
        kind: SourceKind,
    ) = graph.source.update { it.with(SourceSpec(person, kind)) }

    /** What 0.25.0 left: its setup walked every step, and [switches] (`store:key`) on. */
    private suspend fun updated(vararg switches: String) {
        for ((store, keys) in switches.map { it.split(':') }.groupBy({ it[0] }, { it[1] })) {
            // a Preferences DataStore's file: a map entry per key (1: key, 2: value (1: bool))
            val bytes =
                keys.fold(byteArrayOf()) { all, key ->
                    val entry = byteArrayOf(0x0A, key.length.toByte()) + key.toByteArray() + byteArrayOf(0x12, 2, 0x08, 1)
                    all + byteArrayOf(0x0A, entry.size.toByte()) + entry
                }
            // the graph's settings are device-protected, the integrations' credential-encrypted
            val files = if (store == "graph") host.createDeviceProtectedStorageContext().filesDir else host.filesDir
            File(files.parentFile, "datastore").apply { mkdirs() }.resolve("$store.preferences_pb").writeBytes(bytes)
        }
        graph.setup.setupStore.update { SetupRecord(completed = SetupStep.entries.toSet() - SetupStep.Sets) }
    }

    private suspend fun setYesterday() =
        graph.treatments.log.add(
            listOf(NewEntry(TreatmentKind.SiteChange, 0.0, site = SiteSet("set3", 3))),
            Instant.now().minusSeconds(86_400),
        )

    private suspend fun rings() =
        graph.alerts.store.settings
            .first()
            .rings

    /** *Your pump* ticked, its home tip closed long ago. */
    private suspend fun pumpRings() {
        graph.home.bannerMemory.update { it.dismiss(BannerKind.AlertSources, Instant.now()) }
        graph.alerts.store.updateSettings { it.copy(rings = setOf(AlertRinger.PUMP)) }
    }

    private suspend fun goneAndAskedAgain(why: String) {
        withTimeout(10_000) {
            graph.alerts.store.settings
                .first { it.rings.isEmpty() }
        }
        val memory =
            withTimeout(10_000) {
                graph.home.bannerMemory.data
                    .first { !it.dismissed(BannerKind.AlertSources, Instant.now()) }
            }
        assertFalse(why, memory.dismissed(BannerKind.AlertSources, Instant.now()))
    }

    /** Her low alert is quiet because the 780G rings; then she changes pump, in every way there is. */
    @Test
    fun `where the alarms ring is gone with another pump, and asked again`() =
        runBlocking {
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            for (next in listOf(PumpSystem.Omnipod5, PumpSystem.Tandem, PumpSystem.Other, null)) {
                graph.pump.choose(PumpSystem.MiniMed)
                pumpRings()
                delay(300)
                assertEquals("chosen again: the same pump", setOf(AlertRinger.PUMP), rings())
                graph.pump.choose(PumpSystem.MiniMed)
                assertEquals(setOf(AlertRinger.PUMP), rings())
                graph.pump.choose(next)
                assertEquals("gone before anything else runs: ${next?.id}", emptySet<AlertRinger>(), rings())
                goneAndAskedAgain("${next?.id}")
            }
        }

    /** Nobody opened *Choose pump*: the pump left with the source, or the glucose is someone else's. */
    @Test
    fun `where the alarms ring is gone with the source or the person too`() =
        runBlocking {
            reads(Person.Yours, SourceKind.MiniMed)
            graph.ready.await()
            pumpRings()
            delay(300)
            assertEquals(setOf(AlertRinger.PUMP), rings())
            reads(Person.Yours, SourceKind.LibreLinkUp)
            goneAndAskedAgain("the 780G brought the glucose, and went with it")

            graph.pump.choose(PumpSystem.Tandem)
            pumpRings()
            delay(300)
            assertEquals(setOf(AlertRinger.PUMP), rings())
            reads(Person.Theirs, SourceKind.LibreLinkUp)
            goneAndAskedAgain("someone else's glucose")
        }

    /** 0.25.0 stored the answer without its pump; a settings file could bring another phone's. */
    @Test
    fun `an answer that names no pump, or comes in a settings file, counts for nothing`() =
        runBlocking {
            val old = """{"v":1,"rings":"pump"}"""
            graph.followerSettings.settings.set(app.mauri.sukrara.monitor.alerts.AlertStateStore.SETTINGS, old)
            reads(Person.Yours, SourceKind.MiniMed)
            graph.ready.await()
            goneAndAskedAgain("the answer of 0.25.0")

            pumpRings()
            val file =
                graph.settingsUi.deps.advanced
                    .exportSettings()
            assertTrue(file, "\"rings\": \"pump\"" in file)
            graph.settingsUi.deps.advanced
                .importSettings(file)
            assertEquals(emptySet<AlertRinger>(), rings())
            goneAndAskedAgain("imported")
        }

    /** 0.25.0 read Omnipod 5. Updated, its notifications aren't read until it is chosen: the phone asks, with it offered. */
    @Test
    fun `an update that lost Omnipod 5 asks for the pump and offers it`() =
        runBlocking {
            updated("graph:pumpUser", "integrations:pumpOmnipod5")
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            val signs = withTimeout(10_000) { graph.pumpSigns.first { it != null } }!!
            assertTrue(signs.switched && signs.omnipod5)
            assertEquals(PumpSystem.Omnipod5, signs.pump)
            assertEquals("never chosen by itself", "", graph.pump.chosen.first())
            val facts = withTimeout(10_000) { graph.setup.pumpFact.first { it?.suggested != null } }!!
            assertEquals(PumpSystem.Omnipod5, facts.suggested)
            assertFalse(facts.answered)

            // *No pump* is an answer
            graph.pump.choose(null)
            withTimeout(10_000) { graph.pumpSigns.first { it == null } }
            Unit
        }

    /** A pump Sukrara can't read, or none: only what this phone has says it. */
    @Test
    fun `the signs of a pump, and none for a pen user or someone else's glucose`() =
        runBlocking {
            updated()
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            delay(500)
            assertNull("a pen user", graph.pumpSigns.first())
            setYesterday()
            val signs = withTimeout(10_000) { graph.pumpSigns.first { it != null } }!!
            assertTrue(signs.sets)
            assertNull(signs.pump)
            reads(Person.Theirs, SourceKind.LibreLinkUp)
            withTimeout(10_000) { graph.pumpSigns.first { it == null } }
            assertNull(PumpSigns(omnipod5 = true, miniMed = true).pump)
            assertEquals(PumpSystem.MiniMed, PumpSigns(switched = true, miniMed = true).pump)
        }

    /** The set she logged goes on being counted until she answers; *No pump* ends it. */
    @Test
    fun `an update keeps the set's reminders until the question is answered`() =
        runBlocking {
            updated("graph:pumpUser")
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            setYesterday()
            assertNotNull(withTimeout(10_000) { graph.setCareInputs().first { it.site != null } }.site)
            graph.pump.choose(null)
            assertNull(withTimeout(10_000) { graph.setCareInputs().first { it.site == null } }.site)
        }

    /** An automatic pump nothing is heard of may be correcting the high: no surface asks for insulin on top (#315). */
    @Test
    fun `never Take insulin while a pump may be used that nothing is heard of`() =
        runBlocking {
            suspend fun unheard(
                why: String,
                want: Boolean,
            ) = assertEquals(why, want, withTimeout(10_000) { graph.pumpUnheard.first { it == want } })

            val high = AlertUiState(status = CardStatus.Needed(lowSide = false))

            suspend fun pill(want: CardStatus) {
                graph.monitor.hubImpl.setAlerts(high)
                withTimeout(10_000) {
                    graph.monitor.hub.state
                        .first { it.alerts.status == want }
                }
            }
            updated("graph:pumpUser", "integrations:pumpOmnipod5")
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            unheard("home asks which pump", true)
            pill(CardStatus.None)
            graph.pump.choose(PumpSystem.Omnipod5)
            unheard("chosen, nothing read yet", true)
            pill(CardStatus.None)
            graph.pump.choose(null)
            unheard("*No pump*", false)
            pill(high.status)
            graph.pump.choose(PumpSystem.Tandem)
            unheard("one Sukrara can't read", true)
        }

    @Test
    fun `Take insulin stays for a pen user, and goes for a followed person whose sets are in the log`() =
        runBlocking {
            updated()
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            assertFalse(withTimeout(10_000) { graph.pumpUnheard.first() })
            graph.monitor.hubImpl.setAlerts(AlertUiState(status = CardStatus.Needed(lowSide = false)))
            withTimeout(10_000) {
                graph.monitor.hub.state
                    .first { it.alerts.status == CardStatus.Needed(lowSide = false) }
            }
            reads(Person.Theirs, SourceKind.LibreLinkUp)
            delay(300)
            assertFalse(graph.pumpUnheard.first())
            setYesterday()
            assertTrue(withTimeout(10_000) { graph.pumpUnheard.first { it } })
        }

    private fun aaps(ageS: Long) =
        object : PumpSource {
            override val info = EasyViewPumpMap.INFO.copy(id = AapsSystem.ID)
            override val updates =
                flow {
                    val t = now - ageS
                    emit(PumpUpdate(PumpStatus(t, iob = PumpIob(2.0, IobCounts.Bolus, t)), listOf(IobPoint(t, 2.0))))
                    awaitCancellation()
                }
        }

    /** Setup's pump step was done in 0.25.0, so a pump that speaks used to answer nothing. */
    @Test
    fun `Source never says no pump while a pump's data shows`() =
        runBlocking {
            updated()
            reads(Person.Yours, SourceKind.LibreLinkUp)
            graph.ready.await()
            val old = running.launch { graph.monitor.pumpHub.attach(aaps(5 * 3600)) }
            withTimeout(20_000) {
                graph.pump.now
                    .first { it.pumpState.status != null && it.pump == PumpSystem.Aaps }
            }
            assertEquals("old data chooses nothing", "", graph.pump.chosen.first())
            old.cancelAndJoin()
            running.launch { graph.monitor.pumpHub.attach(aaps(30)) }
            withTimeout(20_000) { graph.pump.chosen.first { it == PumpSystem.Aaps.id } }
            Unit
        }

    /** Signed in to EasyView and no pump chosen: its question comes, and an account signed out asks nothing. */
    @Test
    fun `an EasyView account is asked about before a pump is chosen`() =
        runBlocking {
            fun pump(
                chosen: String,
                account: EasyViewView,
            ) = AppPump(
                InMemorySettingsRepository().also { runBlocking { it.set(GraphSettings.Pump.System, chosen) } },
                flowOf(SourceSpec.YourSensor),
                flowOf(PumpGlucose(Person.Yours, SourceKind.Sensor, shown = "p1")),
                flowOf(GlucoseState.Initial),
                flowOf(PumpState.None),
                { flowOf(account) },
                { flowOf(false) },
                { flowOf(MiniMedWays()) },
                { emptyFlow<SensorSettingsState>() },
                { flowOf(FlowClinic()) },
                { flowOf(null) },
            )
            val account = EasyViewView(signedIn = true, name = "Lucía", pump = "medtrum:0000000a")
            val whose = pump("", account).whose.first()!!
            assertTrue(whose.asks)
            assertEquals("medtrum:0000000a" to "Lucía", whose.id to whose.follows)
            assertEquals(PumpSystem.Medtrum, whose.system)
            assertTrue(pump("medtrum", account).whose.first()!!.asks)
            assertNull("*No pump* was said", pump(PumpSystem.NONE, account).whose.first())
            assertNull(pump("", EasyViewView()).whose.first())
        }

    /** The history stays when the source changes: *the last one 1 min ago* was the old source's reading. */
    @Test
    fun `Settings Source gives a source only the readings it brought`() =
        runBlocking {
            fun last(
                source: SourceId,
                started: Instant? = Instant.now(),
            ): Pair<Instant?, FlowNow> {
                val reading = Reading(Instant.now(), 120, null, source)
                val spec = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
                val state =
                    GlucoseState.Initial.copy(spec = spec, latest = reading, recent = listOf(reading), monitoringStartedAt = started)
                val shown =
                    runBlocking {
                        AppPump(
                            InMemorySettingsRepository(),
                            flowOf(spec),
                            flowOf(null),
                            flowOf(state),
                            flowOf(PumpState.None),
                            { flowOf(EasyViewView()) },
                            { flowOf(false) },
                            { flowOf(MiniMedWays()) },
                            { flowOf(SensorSettingsState(SourceChoice.Libre3Direct, SensorState.None, null, null)) },
                            { flowOf(FlowClinic()) },
                            { flowOf(null) },
                        ).now.first()
                    }
                return shown.latest to shown.glucoseNow
            }
            assertEquals(null to FlowNow.Waiting, last(SourceId.Libre3))
            assertEquals(FlowNow.Works, last(SourceId.LibreLinkUp).second)
            // signed out: nothing arrives, however new its last reading is
            assertEquals(FlowNow.Broken, last(SourceId.LibreLinkUp, started = null).second)
        }

    /** The default alert settings name no pump. */
    @Test
    fun `nothing answered, nothing about a pump`() = assertEquals("", AlertSettings().ringsPump)
}
