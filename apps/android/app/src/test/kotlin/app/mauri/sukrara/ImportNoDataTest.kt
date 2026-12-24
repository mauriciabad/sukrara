// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.integrations.healthconnect.HcApp
import app.mauri.sukrara.integrations.healthconnect.HcKind
import app.mauri.sukrara.integrations.healthconnect.HcMemory
import app.mauri.sukrara.integrations.healthconnect.HcPage
import app.mauri.sukrara.integrations.healthconnect.HcPermissions
import app.mauri.sukrara.integrations.healthconnect.HcRecord
import app.mauri.sukrara.integrations.healthconnect.HealthConnectImport
import app.mauri.sukrara.integrations.healthconnect.HealthReader
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.monitor.alerts.AlertPresenter
import app.mauri.sukrara.monitor.alerts.AlertRecord
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.AlertStateStore
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * An import from Health Connect against *No data* itself (docs/57 D6, SPEC §1 "Imported readings"): the real importer, hub
 * and alert runtime. The alarm rings in the very minute it would have without the import: neither sooner nor later.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportNoDataTest {
    private class Shade : AlertPresenter {
        val rang = mutableListOf<AlertKind>()

        override fun show(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
            relaxedMin: Int,
            now: Long,
        ) {
            if (!silent) rang += firing.kind
        }

        override fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?) = error("show didn't fail")

        override fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean) = error("show didn't fail")

        override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) = Unit

        override fun clear(group: AlertGroup) = Unit
    }

    private class Source : ReadingSource {
        val out = MutableSharedFlow<List<Reading>>()
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
        override val sensor = MutableStateFlow<SensorState>(SensorState.Active(null))
        override val readings = out

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    /** A phone whose glucose source started now, and another app's records from now back 12 hours, one each 5 minutes. */
    private class Phone(
        private val test: TestScope,
        /** How old the app's newest record is at [clock]'s start (a Dexcom app's: 3 h). */
        lateMin: Long,
    ) {
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private val scope = CoroutineScope(test.backgroundScope.coroutineContext + dispatchers.dispatcher)
        val clock = FakeClock(Instant.ofEpochSecond(1_760_000_040L))
        private val start = clock.now()
        private val readings = InMemoryReadingsRepository()
        private val shade = Shade()
        private val source = Source()
        private val store = AlertStateStore(InMemorySettingsRepository(), InMemoryStateStore(AlertRecord()))
        private val hub =
            GlucoseHubImpl(
                scope,
                dispatchers,
                clock,
                readings,
                InMemoryStateStore(MonitorRecord()),
                MutableStateFlow(SourceSpec.YourSensor),
            )
        private val alerts = AlertRuntime(store, flowOf(emptyList()), shade, { }, { }, { }, clock)
        private val records =
            (-24L until 144L).map { HcRecord(start - Duration.ofMinutes(lateMin + it * 5), DEXCOM, 6.0, 0, 0) }
        private val health =
            object : HealthReader {
                override fun permissions() = HcPermissions(available = true, read = true, history = true)

                override fun inFront() = true

                override suspend fun page(
                    app: String?,
                    from: Instant?,
                    until: Instant?,
                    after: Long?,
                ) = HcPage(
                    // what the app has written by now
                    records
                        .filter { it.t <= clock.now() - Duration.ofMinutes(lateMin) }
                        .filter { (from == null || it.t >= from) && (until == null || it.t < until) },
                    null,
                )
            }
        private val importer =
            HistoryImporter(
                InMemoryHistoryImport(readings, InMemoryTreatmentsRepository(), clock::now),
                { null },
                clock,
                dispatchers.io,
                healthConnect = HealthConnectImport(health, InMemorySettingsRepository(), InMemoryStateStore(HcMemory())),
                sourceStart = { hub.state.value.monitoringStartedAt },
            )

        suspend fun begin(noDataMin: Int) {
            store.updateSettings { it.withRule(AlertKind.NO_DATA, it.rule(AlertKind.NO_DATA).copy(threshold = noDataMin.toDouble())) }
            hub.start()
            test.runCurrent()
            alerts.observe(scope, hub.state, flowOf(null), emptyFlow())
            test.runCurrent()
            // attached until the test ends
            scope.launch { hub.attach(source) }
            test.runCurrent()
        }

        suspend fun reads() {
            source.out.emit(listOf(Reading(clock.now(), 120, null, SourceId.DexcomG7)))
            test.runCurrent()
        }

        suspend fun imports(): Int {
            val before = readings.all.size
            importer.importHealthConnect(listOf(HcApp(DEXCOM, HcKind.Sensor, records.size, null, null)))
            test.runCurrent()
            return readings.all.size - before
        }

        suspend fun fills(): Int = importer.fillFromHealthConnect(own = true).also { test.runCurrent() }

        /** A minute goes by; whether *No data* rang in it. */
        suspend fun minute(): Boolean {
            shade.rang.clear()
            clock.advance(Duration.ofMinutes(1))
            alerts.tick()
            test.runCurrent()
            return AlertKind.NO_DATA in shade.rang
        }
    }

    /** The first minute *No data* rang in, with [steps] done at their minutes. */
    private suspend fun TestScope.rings(
        lateMin: Long,
        noDataMin: Int,
        steps: Map<Int, suspend Phone.() -> Unit>,
    ): Int? {
        val phone = Phone(this, lateMin)
        phone.begin(noDataMin)
        steps[0]?.invoke(phone)
        for (m in 1..180) {
            if (phone.minute()) return m
            steps[m]?.invoke(phone)
        }
        return null
    }

    /** Setup: the sensor connects, nothing was read yet, and the history is imported meanwhile. */
    @Test
    fun `an import before the source's first reading neither rings No data at once nor puts it off`() =
        runTest {
            for (late in listOf(0L, 180L)) {
                val without = rings(late, 20, emptyMap())
                assertEquals("the person's time after the start", 20, without)
                val imported = mutableListOf<Int>()
                val with = rings(late, 20, mapOf(2 to { imported += imports() }))
                assertTrue("$imported", imported.single() > 50)
                assertEquals("$late min late", without, with)
            }
        }

    @Test
    fun `nor does an import or a fill while the source is silent`() =
        runTest {
            val quiet = mapOf<Int, suspend Phone.() -> Unit>(1 to { reads() })
            val without = rings(0, 60, quiet)
            assertEquals(61, without)
            val filled = mutableListOf<Int>()
            val with =
                rings(
                    0,
                    60,
                    quiet +
                        mapOf(
                            3 to { imports() },
                            25 to { filled += fills() },
                            45 to { filled += fills() },
                            50 to { imports() },
                        ),
                )
            assertEquals(2, filled.size)
            assertEquals(without, with)
        }

    private companion object {
        const val DEXCOM = "com.dexcom.g7"
    }
}
