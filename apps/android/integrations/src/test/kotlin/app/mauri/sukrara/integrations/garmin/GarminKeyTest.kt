// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.secure.SecretBox
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.integrations.IntegrationsModule
import app.mauri.sukrara.integrations.broadcasts.BcState
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareConfig
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareState
import app.mauri.sukrara.integrations.healthconnect.HcState
import app.mauri.sukrara.integrations.librelinkup.LluSourceConfig
import app.mauri.sukrara.integrations.librelinkup.LluSourceSettings
import app.mauri.sukrara.integrations.librelinkup.LluSourceState
import app.mauri.sukrara.integrations.libreview.LvState
import app.mauri.sukrara.integrations.libreview.LvUnsent
import app.mauri.sukrara.integrations.localserver.HttpAnswer
import app.mauri.sukrara.integrations.localserver.HttpRequest
import app.mauri.sukrara.integrations.localserver.LanPin
import app.mauri.sukrara.integrations.minimed.CareLinkConfig
import app.mauri.sukrara.integrations.minimed.CareLinkSettings
import app.mauri.sukrara.integrations.minimed.CareLinkState
import app.mauri.sukrara.integrations.minimed.MiniMedSourceState
import app.mauri.sukrara.integrations.nightscout.NsState
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import app.mauri.sukrara.integrations.tidepool.TpState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * What the phone gives Garmin's watches to sign with, over the module as the app builds it and the phone's own store of secrets: what
 * is pushed to every Sukrara app on a watch, the public ones and the betas, what they fetch, what their writes are answered, and what
 * is kept. Closed for now (#429): no Garmin watch gets a key until Connect IQ has the watch app that says what waited for it. The
 * commit that opens it turns this test round.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GarminKeyTest {
    @get:Rule
    val sentLog = SentLog()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock(Instant.parse("2026-12-26T10:00:00Z"))
    private val glucose = MutableStateFlow(state(112))
    private val watch = Watch()

    /** A watch with every Sukrara app Garmin has, and what each was sent. */
    private class Watch : ConnectIqPort {
        val got = ArrayList<Pair<String, Map<*, *>>>()

        override fun installed() = true

        override suspend fun devices() = listOf(IqDevice(7, "Venu 3", true))

        override suspend fun appVersion(
            device: IqDevice,
            app: String,
        ): Int? = 1

        override suspend fun send(
            device: IqDevice,
            app: String,
            message: ByteArray,
        ): IqSend {
            got += app to MonkeyCDecode.decode(message) as Map<*, *>
            return IqSend.Delivered
        }
    }

    /** The Keystore isn't there in a test: what is stored is what is written. The store itself, and the names it takes, is the phone's. */
    private object OpenBox : SecretBox {
        override fun seal(
            alias: String,
            plaintext: ByteArray,
            aad: ByteArray,
        ) = plaintext

        override fun open(
            alias: String,
            sealed: ByteArray,
            aad: ByteArray,
        ) = sealed
    }

    @Test
    fun noGarminWatchGetsAKeyYet() =
        runTest {
            val data =
                DataModule(
                    context,
                    "test",
                    TestDispatchers(UnconfinedTestDispatcher(testScheduler)),
                    clock,
                    secretBox = OpenBox,
                    userUnlocked = { true },
                )
            val link = module(data).aura
            link.start(backgroundScope)
            settle()
            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(118)
            settle()
            val ids = GarminApp.entries.flatMap { it.ids }.toSet()
            assertEquals("every app got its glucose", ids, watch.got.map { it.first }.toSet())
            assertEquals("no push has a key", emptyList<String>(), watch.got.filter { "key" in it.second }.map { it.first })

            for (path in WatchProfile.entries.map { it.path }) {
                for (query in listOf(emptyMap<String, String>(), mapOf("w" to "7"))) {
                    val a = link.answer(HttpRequest("GET", path, query, emptyMap()))
                    assertEquals(path, "200 OK", a.status)
                    assertFalse("$path: no key in what is fetched", "\"key\"" in a.body)
                }
            }

            // a watch that has a key of before: it keeps what it sent and sends it again
            for (write in writes(ByteArray(WatchKey.SIZE))) {
                assertEquals(write.path, HttpAnswer("503 Service Unavailable", "{}"), link.answer(write))
            }
            settle()
            assertTrue("nor after its writes", watch.got.none { "key" in it.second })
            assertNull("none was made", data.secureStore.read(WatchKey.NAME))
            link.stop()
        }

    /** An entry, its *Undo* and a mute, signed with [key]: each one's fields in the order they are signed. */
    private fun writes(key: ByteArray): List<HttpRequest> {
        val now = "${clock.now().epochSecond}"
        val id = "id" to "4f8a2c1e-7b3d-4e5f-9a1b-2c3d4e5f6a7b"
        val all =
            mapOf(
                WatchWrites.ENTRIES to listOf(id, "k" to "carbs", "a" to "5", "t" to now, "s" to now, "f" to "0", "late" to "0"),
                WatchWrites.UNDO to listOf(id, "s" to now),
                WatchWrites.MUTE to listOf(id, "do" to "mute", "side" to "low", "min" to "30", "s" to now, "c" to now),
            )
        return all.map { (path, fields) ->
            val body = fields + ("mac" to WatchWrites.sign(key, fields.map { it.second })) + ("v" to "${WatchPayload.VERSION}")
            val json = JsonObject(body.associate { (k, v) -> k to JsonPrimitive(v) }).toString()
            HttpRequest("POST", path, emptyMap(), mapOf("content-type" to "application/json"), body = json)
        }
    }

    private fun TestScope.settle() {
        advanceTimeBy(GarminLink.SETTLE_MS + 1)
        runCurrent()
    }

    private fun state(mgdl: Int): GlucoseState {
        val r = Reading(clock.now(), mgdl, null, SourceId.Libre3)
        return GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = r, recent = listOf(r))
    }

    /** The module as the app builds it, over [data]'s secrets; only the watch, the glucose and what else it reads are made up. */
    private fun TestScope.module(data: DataModule): IntegrationsModule {
        val readings = InMemoryReadingsRepository()
        val treatments = InMemoryTreatmentsRepository()
        return IntegrationsModule(
            context = context,
            settings = InMemorySettingsRepository(),
            secure = data.secureStore,
            nightscoutState = InMemoryStateStore(NsState()),
            libreViewState = InMemoryStateStore(LvState()),
            libreViewUnsent = InMemoryStateStore(LvUnsent()),
            tidepoolState = InMemoryStateStore(TpState()),
            broadcastState = InMemoryStateStore(BcState()),
            healthState = InMemoryStateStore(HcState()),
            nightscoutLan = InMemoryStateStore(LanPin()),
            nightscoutSourceState = InMemoryStateStore(NsSourceState()),
            nightscoutSourceConfig =
                object : NsSourceConfig {
                    override val data: Flow<NsSourceSettings> = flowOf(NsSourceSettings())

                    override suspend fun set(settings: NsSourceSettings) = Unit
                },
            libreLinkUpState = InMemoryStateStore(LluSourceState()),
            libreLinkUpConfig =
                object : LluSourceConfig {
                    override val data: Flow<LluSourceSettings> = flowOf(LluSourceSettings())
                    override val person: Flow<Person?> = flowOf(Person.Yours)

                    override suspend fun set(settings: LluSourceSettings) = Unit
                },
            dexcomShareState = InMemoryStateStore(DexcomShareState()),
            dexcomShareConfig =
                object : DexcomShareConfig {
                    override val account: Flow<String> = flowOf("")

                    override suspend fun set(
                        account: String,
                        samePerson: Boolean,
                    ) = Unit
                },
            miniMedState = InMemoryStateStore(MiniMedSourceState()),
            careLinkState = InMemoryStateStore(CareLinkState()),
            careLinkConfig =
                object : CareLinkConfig {
                    override val data: Flow<CareLinkSettings?> = flowOf(null)

                    override suspend fun setPatient(patient: String) = Unit
                },
            anotherLluPerson = {},
            sensorLife = { flowOf(LifeSettings()) },
            appVersion = "test",
            readings = readings,
            treatments = treatments,
            historyImport = InMemoryHistoryImport(readings, treatments),
            sensor = flowOf(null),
            libreReadings = emptyFlow(),
            libreLive = emptyFlow(),
            libreViewLogin = data.libreViewLogin,
            role = flowOf(SourceSpec.YourSensor),
            jugglucoIsSource = flowOf(false),
            http = OkHttpClient(),
            clock = clock,
            dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler)),
            log = { SentLog.line(it) },
            glucose = glucose,
            connectIq = watch,
            wakes = Wakes.none { clock.now().toEpochMilli() },
        )
    }
}
