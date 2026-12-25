// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.invite.InviteLink
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.OwnerNearby
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.PendingRequest
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.transport.OkHttpWebSockets
import app.mauri.sukrara.share.transport.RelayAccess
import app.mauri.sukrara.share.transport.RelayPool
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient

/** tools/relay on this machine. */
class LocalRelay : AutoCloseable {
    private val port = ServerSocket(0).use { it.localPort }
    val url = "ws://127.0.0.1:$port"
    private var process = started()

    private fun started(): Process {
        val python = if ("windows" in System.getProperty("os.name").lowercase()) "python" else "python3"
        val file = File(System.getProperty("sukrara.contracts")).resolveSibling("tools/relay/relay.py")
        val relay = ProcessBuilder(python, file.path, "--port", "$port", "--quiet").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val end = System.nanoTime() + 20_000_000_000
        while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) {
            check(System.nanoTime() < end && relay.isAlive) { "no relay" }
            Thread.sleep(50)
        }
        return relay
    }

    /** Nobody answers at [url], until it is [back], empty. */
    fun away() = close()

    fun back() {
        process = started()
    }

    override fun close() {
        process.destroyForcibly().waitFor()
    }
}

/** A made-up wearer's phone: Android's own sharing over [relay] (null = without internet) and [nearby], with a reading a minute of [mgdl]. */
class Wearer(
    name: String,
    relay: String?,
    private val nearby: PhoneNearby? = null,
) : AutoCloseable {
    constructor(name: String, relay: LocalRelay, nearby: PhoneNearby? = null) : this(name, relay.url, nearby)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val hub =
        object : GlucoseHub {
            override val state = MutableStateFlow(GlucoseState.Initial)

            override suspend fun ingest(readings: List<Reading>, from: SourceId) = Unit

            override fun setSource(status: SourceStatus) = Unit

            override fun setSensor(sensor: SensorState) = Unit

            override fun setAlerts(alerts: AlertUiState) = Unit

            override fun setLink(link: LinkState?) = Unit
        }
    private val store = OwnerIdentityStore(InMemorySecureStore())
    private val log = InMemoryTreatmentsRepository()

    /** What her phone knows of her sensor and her pump. */
    val sensor = MutableStateFlow<SensorLife?>(null)
    val pump = MutableStateFlow(PumpState.None)
    private val engine: OwnerEngine

    init {
        lateinit var self: OwnerEngine
        val urls = listOfNotNull(relay)
        val access = if (relay == null) RelayAccess.Off else RelayAccess.Local(urls)
        engine =
            OwnerEngine(
                OwnerFixtures.context(name.hashCode()),
                store,
                RelayPool(urls, { self.identityKey() }, OwnerFixtures.crypto, OkHttpWebSockets(OkHttpClient()), Dispatchers.IO, { now() }, access = access),
                hub,
                SeenWraps.None,
                log,
                SystemClock,
                Dispatchers.Default,
                nearby = nearby ?: OwnerNearby.None,
                sensor = sensor,
                pump = pump,
            )
        self = engine
        runBlocking { check(engine.createIdentity(scope, Profile(name, null))) }
    }

    private fun now() = Instant.now().epochSecond

    /** The last [minutes] minutes, one a minute, up to now. */
    fun reads(mgdl: Int, minutes: Int = 30) {
        val to = now() / 60 * 60
        val all = (minutes downTo 0).map { Reading(Instant.ofEpochSecond(to - it * 60), mgdl, null, SourceId.Libre3) }
        hub.state.value =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor, latest = all.last(), recent = all, monitoringStartedAt = all.first().t,
                source = SourceStatus.Live(all.last().t), sensor = SensorState.Active(null),
            )
    }

    fun invite(): String = runBlocking { checkNotNull(engine.createInvite("a PC")) }

    /** *Pair nearby* opens on her phone. */
    fun pairs() = runBlocking { check(engine.openNearbyPairing()) }

    /** Somebody else follows her already, who was near: from then on her phone is there to be found, also without *Pair nearby*. */
    fun isFollowed() {
        val other = OwnerFixtures.crypto.generate()
        val token = checkNotNull(InviteLink.parse(invite())).token
        val state = runBlocking { (store.load() as OwnerIdentityStore.Load.Loaded).state }
        checkNotNull(nearby).hears(OwnerFixtures.request(other, state, token, "Marta", now()))
        allow()
    }

    private fun sharing() = engine.state.value as? OwnerShareState.Sharing

    fun request(): PendingRequest =
        runBlocking { withTimeout(30_000) { (engine.state.first { (it as? OwnerShareState.Sharing)?.pending?.isNotEmpty() == true } as OwnerShareState.Sharing).pending.first() } }

    fun allow() = request().let { r -> runBlocking { println("ALLOW: ${engine.approve(r.follower, r.code)}") } }

    fun deny() = request().let { r -> runBlocking { engine.deny(r.follower) } }

    /** Nobody follows her any more. */
    fun remove() = sharing()!!.followers.filter { it.active }.forEach { f -> runBlocking { engine.remove(f.key) } }

    private var firing = 0

    /** Her phone rings for [kind], or stops ([fire] false, with the id of the last ring): told to who follows. */
    fun alert(kind: String, mgdl: Int, fire: Boolean = true) {
        if (fire) firing++
        runBlocking {
            engine.publishAlert(
                AlertPayload(
                    id = "made-up-$firing", kind = kind, fire = fire, at = now(), t = now() / 60 * 60, sgv = mgdl, rate = null,
                    threshold = null, n = 1, tr = 0,
                ),
            )
        }
    }

    /** Whoever follows her may add treatments, or not. */
    fun writers(allowed: Boolean) {
        runBlocking { sharing()?.followers?.forEach { engine.setWriter(it.key, allowed) } }
    }

    /** She logs [t]. */
    fun logs(t: Treatment) =
        runBlocking {
            val r = TreatmentRecord(t)
            log.replace(r)
            engine.publishTreatment(r)
        }

    /** The entry [id] as her phone has it. */
    fun entry(id: String): Treatment? = runBlocking { log.get(id)?.treatment }

    /** What her log has of the last day: hers and what the followers added. */
    fun treatments(): String =
        runBlocking { log.since(Instant.now().minusSeconds(86_400)).first().joinToString(" ") { "${it.kind} ${it.amount}" }.ifEmpty { "none" } }

    /** How many follow her now. */
    fun followers() = sharing()?.followers?.count { it.active } ?: 0

    fun waiting() = sharing()?.pending?.size ?: 0

    override fun close() {
        runBlocking { engine.stop() }
        scope.cancel()
    }
}
