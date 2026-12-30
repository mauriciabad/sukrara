// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourcing
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.integrations.garmin.NotLogged
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.monitor.AlertsHost
import app.mauri.sukrara.monitor.BootReceiver
import app.mauri.sukrara.monitor.MonitorHost
import app.mauri.sukrara.monitor.MonitorModule
import app.mauri.sukrara.monitor.MonitorReceiver
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.alerts.AlertRecord
import app.mauri.sukrara.monitor.alerts.AlertsModule
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import app.mauri.sukrara.monitor.service.StartReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * #315: since a failure in the background no longer ends the process, whatever readings, alerts or followers depend on
 * starts again by itself or is said to the person. Each test makes one such piece fail in the app's own graph.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = WorkGoesOnTest.Host::class)
class WorkGoesOnTest {
    class Host :
        Application(),
        MonitorHost,
        AlertsHost {
        val graph by lazy { AppGraph(this) }

        /** The app's storage never gets ready (a phone so slow or full that a broadcast's time runs out). */
        var hangs = false

        override val monitor: MonitorModule get() = graph.monitor

        override suspend fun awaitReady() = graph.ready.await()

        override suspend fun awaitMonitor() = if (hangs) awaitCancellation() else graph.awaitMonitor()

        override suspend fun awaitAlerts(): AlertsModule? = if (hangs) null else graph.runningAlerts()

        override val alertsNow: AlertsModule? get() = graph.runningAlertsNow
    }

    private val host: Host = ApplicationProvider.getApplicationContext()
    private val nm = host.getSystemService(NotificationManager::class.java)
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val states = File(host.createDeviceProtectedStorageContext().filesDir, "state")

    @After
    fun tearDown() {
        running.cancel()
        host.graph.end()
    }

    private fun notice(): Notification? = shadowOf(nm).getNotification(NotificationIds.MONITORING_STOPPED)

    /** Both copies of the source damaged, and nothing on the phone that says what it read: MiniMed's readings don't. */
    @Test
    fun `a phone that lost what it monitors says so, without the app being opened`() =
        runBlocking {
            states.mkdirs()
            for (name in listOf("source.json", "source-backup.json")) File(states, name).writeText("\u0000\u0001 garbage")
            host.graph.monitorReady.start()
            host.graph.ready.start()
            withTimeout(30_000) { while (notice() == null) delay(50) }
            assertEquals(host.getString(R.string.monitor_lost_title), notice()!!.extras.getString(Notification.EXTRA_TITLE))
            // #156: ungrouped, Android bundles it with the glucose notification, where it is missed
            assertEquals(NotificationGroups.Group.INFO.key, notice()!!.group)
            assertTrue(
                "setup says it too",
                withTimeout(5_000) {
                    host.graph.setup.sourceLost
                        .first { it }
                },
            )

            // the person chooses again: monitoring starts, the notice goes
            host.graph.setup.sources
                .set(SourceSpec(Person.Yours, SourceKind.MiniMed))
            host.graph.startMonitoring(StartReason.App) // what setup does next
            withTimeout(10_000) { while (notice() != null) delay(50) }
            withTimeout(5_000) {
                host.graph.setup.sourceLost
                    .first { !it }
            }
            Unit
        }

    @Test
    fun `a new install with nothing chosen says nothing`() =
        runBlocking {
            host.graph.monitorReady.start()
            host.graph.ready.start()
            withTimeout(30_000) { host.graph.ready.await() }
            delay(300)
            assertNull(notice())
        }

    /** A source that comes with a pump, whose pump side always fails. */
    private class WithBrokenPump :
        ReadingSource,
        PumpSourcing {
        val batches = MutableStateFlow<List<Reading>>(emptyList())
        var asked = 0

        override val readings: Flow<List<Reading>> = batches
        override val sensor: StateFlow<SensorState> = MutableStateFlow(SensorState.None)
        override val status: StateFlow<SourceStatus> = MutableStateFlow(SourceStatus.Connecting)
        override val pumps: Flow<PumpSource?> =
            flow {
                asked++
                error("a pump nothing expected")
            }

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    /**
     * #354: the app's own change of whose glucose. Its reset lands while the source reads on, and a source is stored before
     * its sign-in: *No data* counts anew each time, and not while nothing is set up (`NoDataAfterChangeTest` has the ways).
     */
    @Test
    fun `no data counts through a change of whose glucose, a sign-in after it and another site`() =
        runBlocking {
            val graph = host.graph
            graph.monitorReady.start()
            graph.ready.start()
            withTimeout(30_000) { graph.ready.await() }

            suspend fun counts(since: (Instant?) -> Boolean): Instant? =
                withTimeout(10_000) {
                    graph.monitor.hub.state
                        .first { since(it.monitoringStartedAt) }
                        .monitoringStartedAt
                }
            graph.setup.sources.set(SourceSpec(Person.Yours, SourceKind.MiniMed))
            graph.startMonitoring(StartReason.App)
            running.launch { graph.monitor.read(object : ReadingSource by WithBrokenPump() {}) }
            val yours = counts { it != null }!!

            // someone else's site, stored before it is connected
            graph.setup.sources.set(SourceSpec(Person.Theirs, SourceKind.Nightscout))
            graph.startMonitoring(StartReason.App)
            counts { it == null }
            graph.nightscoutSourceConfig.set(NsSourceSettings("https://site.invalid"))
            graph.startMonitoring(StartReason.App)
            val theirs = counts { it != null }!!
            assertTrue(theirs > yours)

            // another person's site in the source already read
            graph.setup.sources.leavePerson(SourceKind.Nightscout)
            graph.startMonitoring(StartReason.App)
            counts { it != null && it > theirs }
            Unit
        }

    /** #429: a dose the watch sent too late for the person before is never offered to log as the new one's. */
    @Test
    fun `what a watch sent too late for the person before goes with them`() =
        runBlocking {
            val graph = host.graph
            graph.monitorReady.start()
            graph.ready.start()
            withTimeout(30_000) { graph.ready.await() }
            graph.setup.sources.set(SourceSpec(Person.Yours, SourceKind.MiniMed))
            assertEquals(
                "nobody was before",
                0L,
                graph.source.data
                    .first()
                    .cameAt,
            )
            val watches = checkNotNull(graph.integrations.watchSettings)
            watches.keep(NotLogged("a", "rapid", "4.5", Instant.now().epochSecond))
            assertEquals(1, watches.notLogged.first().size)
            graph.setup.sources.set(SourceSpec(Person.Theirs, SourceKind.Nightscout))
            assertEquals(emptyList<NotLogged>(), watches.notLogged.first())
            // and what it keeps for later is told from the new person's by this moment (WatchKey), which another source of theirs leaves
            val came =
                graph.source.data
                    .first()
                    .cameAt
            assertTrue(came > 0)
            graph.setup.sources.set(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp), same = true)
            assertEquals(
                came,
                graph.source.data
                    .first()
                    .cameAt,
            )
            graph.setup.sources.leavePerson(null)
            assertTrue(
                "somebody else's again",
                graph.source.data
                    .first()
                    .cameAt > came,
            )
        }

    /**
     * #423: every way in which this phone comes to show another person's glucose. A watch's key goes by `cameAt` (`WatchKey`), what it
     * sent too late by the list. *Follow* does what *Stop following* does here, but makes a key that no test of the app can
     * (`FollowerEngineTest` has it). A source that is changed before it brought anything leaves nobody behind: nothing is asked then.
     */
    @Test
    fun `whoever's glucose comes next, what a watch has of the person before isn't theirs`() =
        runBlocking {
            val graph = host.graph
            graph.monitorReady.start()
            graph.ready.start()
            withTimeout(30_000) { graph.ready.await() }
            val watches = checkNotNull(graph.integrations.watchSettings)
            val sources = graph.setup.sources

            suspend fun cameAt(): Long =
                graph.source.data
                    .first()
                    .cameAt

            suspend fun change(
                how: String,
                another: Boolean = true,
                make: suspend () -> Unit,
            ) {
                watches.keep(NotLogged("a", "rapid", "4.5", Instant.now().epochSecond))
                val before = cameAt()
                delay(5)
                make()
                assertEquals("$how: another key", another, cameAt() > before)
                assertEquals("$how: offered to log", if (another) 0 else 1, watches.notLogged.first().size)
            }
            sources.set(SourceSpec(Person.Theirs, SourceKind.Sukrara))
            change("Stop following, their history kept", another = false) { graph.follower.engine.unfollow(keepHistory = true) }
            change("Stop following") { graph.follower.engine.unfollow() }
            change("your own") { sources.set(SourceSpec(Person.Yours, SourceKind.MiniMed)) }
            change("another source of yours", another = false) { sources.set(SourceSpec(Person.Yours, SourceKind.LibreLinkUp)) }
            change("someone else's") { sources.set(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)) }
            change("another person in LibreLinkUp") { graph.sources.another(SourceKind.LibreLinkUp) }
            change("another person in CareLink") { graph.sources.another(SourceKind.MiniMed) }
            change("another person's site") { sources.leavePerson(SourceKind.Nightscout) }
            change("another person's Dexcom account") { sources.leavePerson(null) }
        }

    @Test
    fun `a pump that fails never stops the glucose beside it`() =
        runBlocking {
            val graph = host.graph
            graph.source.update { SourceRecord.of(SourceSpec(Person.Yours, SourceKind.Nightscout)) }
            graph.monitorReady.start()
            graph.ready.start()
            withTimeout(30_000) { graph.ready.await() }
            val source = WithBrokenPump()
            val reading = running.launch { graph.monitor.read(source) }
            withTimeout(10_000) { while (source.asked < 2) delay(50) }
            assertTrue(reading.isActive)
            source.batches.value = listOf(Reading(Instant.now(), 111, null, SourceId.Nightscout))
            withTimeout(10_000) {
                while (graph.monitor.hub.state.value.latest
                        ?.mgdl != 111
                ) {
                    delay(50)
                }
            }
        }

    @Test
    fun `vital work that keeps failing shows as alerts that may not ring`() =
        runBlocking {
            val graph = host.graph
            graph.monitorReady.start()
            graph.ready.start()
            withTimeout(30_000) { graph.ready.await() }
            val work = running.keep("glucose hub", vital = true) { throw IOException() }
            // its own: what an earlier test left failing can still be there on a slow machine
            withTimeout(20_000) {
                graph.alerts.readiness.readiness
                    .first { r -> AlertRequirement.AlertDelivery in r.missing && r.failedSteps.any { "glucose hub" in it } }
            }
            work.cancel()
            withTimeout(10_000) {
                graph.alerts.readiness.readiness
                    .first { r -> r.failedSteps.none { "glucose hub" in it } }
            }
            Unit
        }

    /** The alert settings' reader used to end for good at its first failure: later changes never reached the sounds. */
    @Test
    fun `alert settings that fail once still follow every later change`() =
        runBlocking {
            val graph = host.graph
            val stored = MutableStateFlow("")
            var failures = 1
            val flaky =
                object : SettingsRepository by graph.data.settings {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T> flow(spec: SettingSpec<T>): Flow<T> =
                        if (spec.key != "alerts") {
                            graph.data.settings.flow(spec)
                        } else {
                            flow {
                                if (failures-- > 0) throw IOException("EIO")
                                emitAll(stored as Flow<T>)
                            }
                        }
                }
            val alerts =
                AlertsModule(
                    host,
                    graph.monitor.hub,
                    flaky,
                    InMemoryStateStore(AlertRecord()),
                    InMemoryStateStore(SensorEndMemory()),
                    flowOf(emptyList()),
                    { },
                    graph.clock,
                    running,
                    graph.dispatchers,
                    flowOf(false),
                )
            val first = withTimeout(40_000) { alerts.sounds.first { it != null } }
            val changed =
                app.mauri.sukrara.alerts
                    .AlertSettings()
                    .let { s -> s.copy(sounds = s.sounds.copy(shuffle = false)) }
            stored.value = AlertSettingsCodec.encode(changed)
            assertEquals(changed.sounds, withTimeout(5_000) { alerts.sounds.first { it != first } })
        }

    /** The 15-minute check is armed before anything that may take longer than a broadcast: monitoring is tried again. */
    @Test
    fun `a boot that can't finish is tried again by the health check`() =
        runBlocking {
            host.hangs = true
            BootReceiver().onReceive(host, Intent(Intent.ACTION_BOOT_COMPLETED))
            val alarms = shadowOf(host.getSystemService(AlarmManager::class.java))

            // not just any: the alert check beside it sets one too, and takes it back when it is done
            fun healthCheck() =
                alarms.scheduledAlarms.firstOrNull { a ->
                    a.operation?.let { shadowOf(it).savedIntent.action } == MonitorReceiver.ACTION_HEALTH_CHECK
                }
            var alarm = healthCheck()
            withTimeout(8_000) {
                while (alarm == null) {
                    delay(50)
                    alarm = healthCheck()
                }
            }
            assertEquals(15.0, (alarm!!.triggerAtMs - SystemClock.elapsedRealtime()) / 60_000.0, 0.5)
        }
}
