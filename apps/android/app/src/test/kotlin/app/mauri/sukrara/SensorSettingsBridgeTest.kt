// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.libreview.LibreViewAccountState
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.StopReason
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.feature.settings.sensor.LifeRows
import app.mauri.sukrara.feature.settings.sensor.SourceChoice
import app.mauri.sukrara.feature.settings.sensor.SourceLink
import app.mauri.sukrara.feature.settings.sensor.TwoSensorsNow
import app.mauri.sukrara.feature.settings.sensor.WornSensor
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.juggluco.JugglucoPair
import app.mauri.sukrara.sensor.juggluco.JugglucoStatus
import app.mauri.sukrara.sensor.source.SensorSourceKind
import app.mauri.sukrara.sensor.source.SensorStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Sensor over a fake sensor module: the link, a stopped service, and what a source change starts or stops. */
class SensorSettingsBridgeTest {
    private class FakeSensors : SensorSettingsSensors {
        override val sensor = MutableStateFlow<SensorState>(SensorState.None)
        override val detail = MutableStateFlow<SensorStatus>(SensorStatus.NotRunning)
        override val sensorInfo: Flow<SensorInfo?> = flowOf(null)
        override val account: Flow<LibreViewAccountState> = flowOf(LibreViewAccountState.SignedOut)
        override val receiverId: Flow<Long?> = flowOf(null)
        override val tapAvailable = false
        override val tapOn = MutableStateFlow(false)
        var paired = false
        var forgotten = false

        override fun tapBlocked() = false

        override fun setTap(on: Boolean) {
            tapOn.value = on
        }

        override fun openTapAllow() = Unit

        override suspend fun paired() = paired

        var profile: SensorProfile? = null

        override suspend fun pairedProfile() = profile.takeIf { paired }

        override suspend fun forgetPairing() {
            paired = false
            forgotten = true
        }

        override val jugglucoSecretSet = MutableStateFlow<Boolean?>(null)
        var secret: String? = null
        var retries = 0

        override suspend fun refreshJugglucoSecret() {
            jugglucoSecretSet.value = secret != null
        }

        override suspend fun saveJugglucoSecret(secret: String) {
            this.secret = secret.trim().ifEmpty { null }
            refreshJugglucoSecret()
        }

        override fun retry() {
            retries++
            detail.value = if (paired) detail.value else SensorStatus.NoSensor
        }

        override val jugglucoPair = MutableStateFlow<JugglucoPair?>(null)
        var other: String? = null

        override fun useOther(serial: String) {
            other = serial
        }
    }

    private val spec = MutableStateFlow<SourceSpec?>(SourceSpec.YourSensor)
    private val juggluco = SourceSpec(Person.Yours, SourceKind.PhoneApp)
    private val sensors = FakeSensors()
    private val service = MutableStateFlow<ServiceState>(ServiceState.Running)
    private val events = mutableListOf<String>()

    private fun TestScope.bridge() =
        SensorSettingsBridge(
            sensors = sensors,
            spec = spec,
            setKind = { kind -> spec.value = SourceSpec(Person.Yours, kind) },
            scope = backgroundScope,
            service = service,
            startMonitoring = { events += "start" },
            resetMonitoring = { events += "reset" },
            sourceChanged = { events += "source changed" },
            hubSensor = hubSensor,
            life = life,
            saveWear = { events += "wear $it" },
            picked = picked,
            saveSensor = { events += "sensor $it" },
            lluLibre3 = lluLibre3,
            saveStart = { events += "start ${it?.epochSecond}" },
        )

    private val hubSensor = MutableStateFlow<SensorState>(SensorState.None)
    private val life = MutableStateFlow<LifeRows?>(null)
    private val picked = MutableStateFlow<String?>(null)
    private val lluLibre3 = MutableStateFlow(false)

    /** #315: the drawing and the name are what the phone reads, what the source says, or what the person said. */
    @Test fun `no sensor is claimed that nobody named`() =
        runTest {
            val b = bridge()

            suspend fun worn(kind: SourceKind) = b.state.first { it.spec?.kind == kind }.worn
            assertEquals("nothing paired", WornSensor(), worn(SourceKind.Sensor))
            sensors.paired = true
            sensors.profile = SensorProfile.DexcomG6
            sensors.detail.value = SensorStatus.NoSensor
            assertEquals("the saved one, not read now", SensorLook.DexcomG6, worn(SourceKind.Sensor).look)
            sensors.detail.value = SensorStatus.Direct(SensorProfile.DexcomG7, "G7", "G7", LinkStatus.Live)
            assertEquals(WornSensor(SensorLook.DexcomG7, "Dexcom G7 / ONE+"), worn(SourceKind.Sensor))

            // the saved pairing says nothing about another source's sensor
            for (kind in listOf(SourceKind.Nightscout, SourceKind.PhoneApp, SourceKind.MiniMed, SourceKind.LibreLinkUp)) {
                spec.value = SourceSpec(Person.Yours, kind)
                assertEquals("$kind", WornSensor(canChoose = true), worn(kind))
            }
            lluLibre3.value = true
            assertEquals(WornSensor(SensorLook.Libre3, "FreeStyle Libre 3 / 3 Plus"), worn(SourceKind.LibreLinkUp))
            spec.value = SourceSpec(Person.Yours, SourceKind.Nightscout)
            picked.value = "stelo"
            assertEquals(WornSensor(SensorLook.DexcomG7, "Stelo", canChoose = true, picked = "stelo"), worn(SourceKind.Nightscout))
            b.setSensor(null)
            runCurrent()
            assertEquals(listOf("sensor null"), events)
        }

    @Test fun `an online source's sensor is the hub's, with its life, and the page's choices are stored`() =
        runTest {
            val b = bridge()
            spec.value = SourceSpec(Person.Yours, SourceKind.Nightscout)
            // the sensor module reads nothing then (it would say no sensor): the hub's state is the source's
            sensors.sensor.value = SensorState.None
            hubSensor.value = SensorState.Active(java.time.Instant.ofEpochSecond(2_000_000_000), "manual-1792000000")
            life.value = LifeRows(null, null, manual = false, canSetStart = true, wearMin = 21600, wearSetting = "source.nightscoutWear")
            val st = b.state.first { it.spec?.kind == SourceKind.Nightscout && it.life != null }
            assertEquals(hubSensor.value, st.state)
            assertEquals(true, st.online)
            b.setWear(14400)
            b.setStart(java.time.Instant.ofEpochSecond(1_792_000_000))
            b.setStart(null)
            runCurrent()
            assertEquals(listOf("wear 14400", "start 1792000000", "start null"), events)
        }

    /** #343: its source speaks only when the sensor does; the hub moves it past its end and to its end by itself. */
    @Test fun `the sensor read here is past its end, or has ended, as the hub says`() =
        runTest {
            val b = bridge()
            val end = java.time.Instant.ofEpochSecond(2_000_000_000)
            sensors.paired = true
            sensors.detail.value = SensorStatus.Direct(SensorProfile.Libre3, "3MH01", "3MH01", LinkStatus.Live)
            sensors.sensor.value = SensorState.Active(end, "3MH01")
            assertEquals("the hub doesn't know it yet", SensorState.Active(end, "3MH01"), b.state.first().state)
            hubSensor.value = SensorState.PastEnd(end, "3MH01")
            assertEquals(hubSensor.value, b.state.first().state)
            sensors.sensor.value = SensorState.PastEnd(end, "3MH01")
            hubSensor.value = SensorState.Ended
            assertEquals(SensorState.Ended, b.state.first().state)
            // what only its source says stays: a new sensor warming up, none any more
            for (own in listOf(SensorState.WarmingUp(end), SensorState.None)) {
                sensors.sensor.value = own
                assertEquals(own, b.state.first().state)
            }
        }

    @Test fun `the link says whether readings really arrive`() =
        runTest {
            val b = bridge()
            sensors.paired = true
            sensors.sensor.value = SensorState.Active(null)
            sensors.detail.value = SensorStatus.Direct(SensorProfile.Libre3, "3MH01", "3MH01", LinkStatus.Connecting)
            assertEquals(SourceLink.Connecting, b.state.first().link)
            sensors.detail.value = SensorStatus.Direct(SensorProfile.Libre3, "3MH01", "3MH01", LinkStatus.Live)
            assertEquals(SourceLink.Receiving, b.state.first().link)
            sensors.detail.value = SensorStatus.Direct(SensorProfile.DexcomG7, "G7", "G7", LinkStatus.Scanning)
            assertEquals(SourceLink.Searching, b.state.first().link)
            sensors.detail.value = SensorStatus.Juggluco(JugglucoStatus.Unreachable("refused"))
            assertEquals(SourceLink.JugglucoUnreachable, b.state.first().link)
            sensors.detail.value = SensorStatus.Juggluco(JugglucoStatus.Refused)
            assertEquals("a wrong or missing API secret is a visible error", SourceLink.JugglucoRefused, b.state.first().link)
        }

    /** #374: only while Juggluco is what is read, and only with two on. */
    @Test fun `two sensors in Juggluco are said, and the other can be used`() =
        runTest {
            val b = bridge()
            sensors.jugglucoPair.value = JugglucoPair("3MH00OLD001", "3MH00NEW002")
            assertEquals("a sensor is read here", null, b.state.first().two)
            spec.value = juggluco
            assertEquals(TwoSensorsNow("3MH00OLD001", "3MH00NEW002"), b.state.first().two)
            b.useOther("3MH00NEW002")
            assertEquals("3MH00NEW002", sensors.other)
            sensors.jugglucoPair.value = JugglucoPair("3MH00NEW002", null)
            assertEquals(null, b.state.first().two)
        }

    @Test fun `a paired sensor with monitoring stopped says stopped, never no sensor`() =
        runTest {
            val b = bridge()
            sensors.paired = true
            sensors.detail.value = SensorStatus.NotRunning
            service.value = ServiceState.NotRunning
            assertTrue(b.state.first().stopped)

            service.value = ServiceState.Stopped(StopReason.StartDenied)
            sensors.detail.value = SensorStatus.Direct(SensorProfile.Libre3, "3MH01", "3MH01", LinkStatus.Live)
            assertTrue("Android stopped the service", b.state.first().stopped)

            b.resume()
            runCurrent()
            assertEquals(listOf("start"), events)
        }

    @Test fun `without a pairing it is no sensor yet, not stopped`() =
        runTest {
            val b = bridge()
            sensors.detail.value = SensorStatus.NoSensor
            service.value = ServiceState.NotRunning
            val s = b.state.first()
            assertFalse(s.stopped)
            assertFalse(s.paired)
            assertEquals(SensorState.None, s.state)
        }

    @Test fun `to the sensor read directly with a pairing starts monitoring`() =
        runTest {
            spec.value = juggluco
            sensors.paired = true
            bridge().setSource(SourceChoice.Libre3Direct)
            runCurrent()
            assertEquals(SourceSpec.YourSensor, spec.value)
            assertEquals(listOf("source changed", "start"), events)
        }

    @Test fun `to the sensor read directly with nothing paired stops and disarms instead`() =
        runTest {
            spec.value = juggluco
            bridge().setSource(SourceChoice.Libre3Direct)
            runCurrent()
            assertEquals(listOf("source changed", "reset"), events)
        }

    @Test fun `to Juggluco always starts monitoring and turns the sensor tap off`() =
        runTest {
            sensors.tapOn.value = true
            bridge().setSource(SourceChoice.Juggluco)
            runCurrent()
            assertEquals(listOf("source changed", "start"), events)
            assertFalse(sensors.tapOn.value)
        }

    @Test fun `the Juggluco secret is saved, shown only as set, and Juggluco is asked again at once`() =
        runTest {
            spec.value = juggluco
            val b = bridge()
            assertEquals(false, b.state.first().jugglucoSecret)
            b.setJugglucoSecret(" s3cret ")
            runCurrent()
            assertEquals("s3cret", sensors.secret)
            assertEquals(true, b.state.first { it.jugglucoSecret == true }.jugglucoSecret)
            assertEquals(1, sensors.retries)
            b.setJugglucoSecret("")
            runCurrent()
            assertEquals(null, sensors.secret)
        }

    @Test fun `forgetting the sensor disarms monitoring, then the service picks its source again`() =
        runTest {
            sensors.paired = true
            bridge().forget()
            runCurrent()
            assertTrue(sensors.forgotten)
            assertEquals(listOf("reset", "source changed"), events)
        }
}
