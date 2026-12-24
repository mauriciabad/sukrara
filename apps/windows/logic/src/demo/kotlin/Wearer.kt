// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.crypto.SdkNostrCrypto
import app.mauri.sukrara.share.owner.usecase.OwnerContext
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.usecase.RandomBytes
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.usecase.WearerSettings
import app.mauri.sukrara.share.transport.OkHttpWebSockets
import app.mauri.sukrara.share.transport.RelayAccess
import app.mauri.sukrara.share.transport.RelayPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.time.Instant
import kotlin.system.exitProcess

/**
 * A made-up wearer's phone for the probe: Android's own sharing engine over a relay of this machine, giving away an invite,
 * allowing whoever asks and publishing the readings it is told to (`reading` t mgdl). Never a real relay or a real reading.
 */
object Wearer {
    private class Hub : GlucoseHub {
        override val state = MutableStateFlow(GlucoseState.Initial.copy(spec = SourceSpec(Person.Yours, SourceKind.Sensor), source = SourceStatus.Live(Instant.now())))

        override suspend fun ingest(readings: List<Reading>, from: SourceId) = Unit

        override fun setSource(status: SourceStatus) = Unit

        override fun setSensor(sensor: SensorState) = Unit

        override fun setAlerts(alerts: AlertUiState) = Unit

        override fun setLink(link: LinkState?) = Unit
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val pipe = Pipe(System.`in`, System.out)
        System.setOut(System.err)
        val crypto = SdkNostrCrypto()
        val hub = Hub()
        val random = SecureRandom()
        val settings = MutableStateFlow(WearerSettings(Json.parseToJsonElement("{}").jsonObject, Json.parseToJsonElement("{}").jsonObject))
        lateinit var engine: OwnerEngine
        val pool =
            RelayPool(
                Wire.DEFAULT_RELAYS, { engine.identityKey() }, crypto, OkHttpWebSockets(OkHttpClient()), Dispatchers.IO,
                { Instant.now().epochSecond }, access = RelayAccess.Local(listOf(args[0])),
            )
        engine =
            OwnerEngine(
                OwnerContext(crypto, RandomBytes { n -> ByteArray(n).also { b -> random.nextBytes(b) } }), OwnerIdentityStore(InMemorySecureStore()), pool, hub,
                SeenWraps.None, InMemoryTreatmentsRepository(), SystemClock, Dispatchers.Default, settings = { settings },
                onRequest = { r -> scope.launch { pipe.send("allowed", "result" to engine.approve(r.follower).toString(), "name" to r.name) } },
            )
        runBlocking {
            engine.start(scope)
            engine.createIdentity(scope, Profile("Ana", null))
            pipe.send("invite", "link" to engine.createInvite("PC"))
            while (true) {
                val m = pipe.next() ?: exitProcess(0)
                when (m.text("m")) {
                    "readings" -> {
                        val new = m.need("list").split(' ').map { it.split(':') }.map { (t, v) -> Reading(Instant.ofEpochSecond(t.toLong()), v.toInt(), 0.0, SourceId.Libre3) }
                        val all = (hub.state.value.recent + new).distinctBy { it.t }.sortedBy { it.t }
                        hub.state.value = hub.state.value.copy(recent = all, latest = all.last())
                    }
                    "treatment" -> {
                        val at = Instant.ofEpochSecond(m.need("t").toLong())
                        engine.publishTreatment(TreatmentRecord(Treatment(java.util.UUID.randomUUID().toString(), TreatmentKind.Carbs, m.need("g").toDouble(), at, modifiedAt = Instant.now(), origin = TreatmentOrigin.Phone)))
                    }
                    "settings" -> settings.value = WearerSettings(Json.parseToJsonElement(m.need("graph")).jsonObject, Json.parseToJsonElement(m.need("alerts")).jsonObject)
                    "alert" -> engine.publishAlert(AlertPayload(m.need("id"), m.need("kind"), true, Instant.now().epochSecond, m.need("t").toLong(), m.need("sgv").toInt(), null, 55.0, 1, 0))
                }
            }
        }
    }
}
