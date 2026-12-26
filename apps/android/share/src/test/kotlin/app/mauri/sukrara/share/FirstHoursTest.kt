// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertMachine
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.EventFactory
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.RosterPayload
import app.mauri.sukrara.protocol.event.Rumor
import app.mauri.sukrara.protocol.event.WireReading
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.follow.FollowerState
import app.mauri.sukrara.protocol.testing.ContractFiles
import app.mauri.sukrara.protocol.testing.OgsVectors
import app.mauri.sukrara.share.OwnerFixtures.NOW
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.FollowerRecord
import app.mauri.sukrara.share.follower.FollowerStore
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.RelayPolicy
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.PublishReadings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant

/** A follower's own rules, given what its hub gives them: its source's start, then the newest reading. [rang]: the alerts, in order. */
private class Rules(private val now: () -> Long) {
    val rang = mutableListOf<AlertKind>()
    val got = mutableListOf<Reading>()
    private var started = false
    private val machine = AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings())

    fun link(link: LinkState?) {
        if (link?.active != true || started) return
        started = true
        tell(AlertInput.Source(now()))
    }

    fun take(batch: List<Reading>) {
        got += batch
        val newest = got.maxBy { it.t }
        tell(AlertInput.Reading(AlertReading(newest.t.epochSecond, newest.mgdl, newest.sensorRate)))
    }

    private fun tell(input: AlertInput) {
        machine.handle(input, now()).forEach { if (it is AlertEffect.Fire && !it.silent) rang += it.firing.kind }
    }
}

/**
 * The second in which the wearer's phone lets somebody in (25 Dec 2026: *No data* rang for that second on the owner's PC): it sends
 * the last day's hours again, and the first one a follower gets is the first glucose its new source delivers, which *No data* counts
 * from (contracts/alerts/SPEC.md "The source's start"). Both engines as the apps run them, over one relay in memory that hands out what
 * it stores as the real ones do, and the follower's alert rules. Synthetic readings.
 */
class FirstHoursTest {
    private val ctx = OwnerFixtures.context()
    private val now = Wire.hourOf(NOW) + 16 * 60
    private val clock = FakeClock(Instant.ofEpochSecond(now))
    private val bus = RelayBus()
    private val hub = FakeHub()

    private val rules = Rules { clock.now().epochSecond }

    /** The hours in the order they came. */
    private val hours get() = rules.got.map { Wire.hourOf(it.t.epochSecond) }.distinct()

    /** The wearer's last 30 hours, a reading every 5 minutes, the newest [ago] seconds old and [mgdl]. */
    private fun wearerHas(ago: Long, mgdl: Int = 120) {
        val all = (30 * Wire.HOUR downTo ago step 300).map { Reading(Instant.ofEpochSecond(now - it), 120, 0.0, SourceId.Libre3) }
        val newest = Reading(Instant.ofEpochSecond(now - ago), mgdl, 0.0, SourceId.Libre3)
        hub.state.value = hub.state.value.copy(latest = newest, recent = all.dropLast(1) + newest)
    }

    /** Their phone sends as [policy] says; [meanwhile] is between its start and the invite. */
    private suspend fun TestScope.letsSomebodyIn(policy: RelayPolicy = RelayPolicy(), meanwhile: () -> Unit = {}) {
        val store = OwnerIdentityStore(InMemorySecureStore())
        store.save(CreateIdentity(ctx)(Profile("Ana", null), now).state.copy(rosterPublishedAt = now, backupPublishedAt = now))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val wearer =
            OwnerEngine(
                ctx,
                store,
                bus.link(),
                hub,
                SeenWraps.None,
                InMemoryTreatmentsRepository(),
                clock,
                dispatcher,
                relayPolicy = MutableStateFlow(policy),
            ).also { it.start(backgroundScope) }
        runCurrent()
        meanwhile()
        runCurrent()
        val follower =
            FollowerEngine(
                crypto,
                FollowerStore(InMemorySecureStore(), crypto),
                { _, _ -> bus.link() },
                InMemoryReadingsRepository(),
                InMemoryTreatmentsRepository(),
                clock,
                dispatcher,
                setLink = rules::link,
            )
        var link: String? = null
        backgroundScope.launch { link = wearer.createInvite("PC") }
        runCurrent()
        var found: InviteLookup? = null
        backgroundScope.launch { found = follower.lookUp(link!!) }
        runCurrent()
        backgroundScope.launch { follower.join((found as InviteLookup.Found).invite, Profile("PC", null)) }
        runCurrent()
        backgroundScope.launch { follower.readings.collect(rules::take) }
        runCurrent()
        assertEquals("nothing before the yes", 0, rules.got.size)
        val request = (wearer.state.value as OwnerShareState.Sharing).pending.single()
        // quicker than the wearer's phone sends: they ask for the hours the moment the key is there
        bus.onPublished = { if (it.kind == Wire.KIND_WRAP) runCurrent() }
        backgroundScope.launch { wearer.approve(request.follower, null) }
        runCurrent()
    }

    @Test fun nobodyHearsNoDataAsTheyAreLetIn() =
        runTest {
            wearerHas(ago = 60)
            letsSomebodyIn()
            assertEquals("the whole day", 25, hours.size)
            assertEquals("the newest hour first", hours.sortedDescending(), hours)
            assertEquals(emptyList<AlertKind>(), rules.rang)
        }

    @Test fun aLowRingsAtOnce() =
        runTest {
            wearerHas(ago = 60, mgdl = 60)
            letsSomebodyIn()
            assertEquals(listOf(AlertKind.LOW), rules.rang)
        }

    /** Their phone has heard nothing for hours: that is no data, today as ever. */
    @Test fun aPhoneThatIsSilentRingsNoData() =
        runTest {
            wearerHas(ago = 3 * Wire.HOUR)
            letsSomebodyIn()
            assertEquals(listOf(AlertKind.NO_DATA), rules.rang)
        }

    /** With an *Upload interval* what the relays keep of this hour is old: the one of now is there when they ask, so before the key. */
    @Test fun theHourOfNowIsThereBeforeTheKey() =
        runTest {
            wearerHas(ago = 60)
            letsSomebodyIn(RelayPolicy(intervalMin = 60)) {
                clock.advance(Duration.ofMinutes(35))
                val later = (4..34L step 5).map { Reading(Instant.ofEpochSecond(now + it * 60), 120, 0.0, SourceId.Libre3) }
                hub.state.value = hub.state.value.copy(latest = later.last(), recent = hub.state.value.recent + later)
            }
            assertEquals(emptyList<AlertKind>(), rules.rang)
            assertEquals("the whole day", 25, hours.size)
        }

    /** What the sender's `created_at`s are for: contracts/protocol/sync/first-hours.json `sent` (all of one second twice over). */
    @Test fun theNewestHourIsSentFirstAndIsTheLatest() {
        val s = CreateIdentity(ctx)(null, now).state
        val publisher = PublishReadings(ctx)
        wearerHas(ago = 60)
        publisher.onReadings(s, hub.state.value.recent, now)
        val hourOf = (0..24L).associateBy { Wire.chunkD(s.sid, Wire.hourOf(now) - it * Wire.HOUR) }
        val sent = publisher.republish(s, now).map { listOf(hourOf.getValue(it.tag("d")!!), it.createdAt - now) }
        assertEquals(fixture.getValue("sent").jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.long } }, sent)
    }

    /** The same hours in one order and another, as contracts/protocol/sync/first-hours.json has them for every follower. */
    @Test fun theFirstHourDecidesWhatNoDataCountsFrom() {
        val events = fixture.getValue("events").jsonObject.mapValues { (_, e) -> SignedEvent.parse(e.toString())!! }
        val at = fixture.getValue("now").jsonPrimitive.long
        for (run in fixture.getValue("runs").jsonArray.map { it.jsonObject }) {
            runTest {
                val store = FollowerStore(InMemorySecureStore(), crypto)
                val stream = FollowerState(v.key("F"), v.key("I").public, FollowStatus.Requested)
                store.save(FollowerRecord(stream, "t", "0000", me = null, wearer = null, joinedAt = at))
                val relay = FakeRelayTransport()
                val rules = Rules { at }
                val follower =
                    FollowerEngine(
                        crypto,
                        store,
                        { _, _ -> relay },
                        InMemoryReadingsRepository(),
                        InMemoryTreatmentsRepository(),
                        FakeClock(Instant.ofEpochSecond(at)),
                        StandardTestDispatcher(testScheduler),
                        setLink = rules::link,
                    )
                backgroundScope.launch { follower.readings.collect(rules::take) }
                runCurrent()
                for (name in run.getValue("order").jsonArray.map { it.jsonPrimitive.content }) {
                    relay.deliver("sync", events.getValue(name))
                    runCurrent()
                }
                val name = run.getValue("name").jsonPrimitive.content
                assertEquals(name, run.getValue("rings").jsonArray.map { it.jsonPrimitive.content }, rules.rang.map { it.wire })
            }
        }
    }

    private val v = OgsVectors()

    /** `-Psukrara.regen=true` writes it (the events are encrypted anew; `sent` and `runs` must not change). */
    private val fixture: JsonObject by lazy {
        if (System.getProperty("sukrara.regen") == "true") {
            val text = PRETTY.encodeToString(JsonElement.serializer(), generated())
            File(Contracts.root, "protocol/sync/first-hours.json").writeText(text + "\n")
        }
        ContractFiles.json("protocol/sync/first-hours.json")
    }

    private fun generated(): JsonObject {
        val at = Wire.hourOf(v.now) + 16 * 60
        val events = EventFactory(crypto)
        val device = v.key("D")
        val group = v.key("G1")
        val relays = listOf("wss://relay.example.org")
        val key = Rumor.KeyDelivery(v.sid, 1, crypto.nsec(group.secret), listOf(device.public.hex), relays)
        val roster = RosterPayload(1, listOf(device.public.hex), emptyList(), relays, null)
        val made =
            mapOf(
                "key" to events.gift(v.key("I"), v.key("F").public, key, at - 2, at + Wire.TTL_KEY_DELIVERY),
                "roster" to events.roster(v.key("I"), group.public, v.sid, roster, at - 1),
            ) +
                (0..4L).associate { ago ->
                    val hour = Wire.hourOf(at) - ago * Wire.HOUR
                    val times = listOf(5L, 15L, 35L, 55L).map { hour + it * 60 }.filter { it <= at }
                    val rows = times.map { WireReading(it, 120, 0.0, "libre3") }
                    "hour-$ago" to events.chunk(device, group.public, v.sid, hour, rows, at - ago)
                }

        fun run(name: String, hours: Iterable<Int>, vararg rings: String) =
            buildJsonObject {
                put("name", name)
                put("order", JsonArray((listOf("key", "roster") + hours.map { "hour-$it" }).map(::JsonPrimitive)))
                put("rings", JsonArray(rings.map(::JsonPrimitive)))
            }
        return buildJsonObject {
            put("v", 1)
            put("about", ABOUT)
            put("now", at)
            put("sid", v.sid)
            put("follower", "F")
            put("identity", v.key("I").public.hex)
            put(
                "keys",
                buildJsonObject {
                    for (k in listOf("I", "D", "G1", "F")) {
                        put(
                            k,
                            buildJsonObject {
                                put("sec", v.key(k).secret.revealHex())
                                put("pub", v.key(k).public.hex)
                            },
                        )
                    }
                },
            )
            put("sent", JsonArray((0..24).map { JsonArray(listOf(JsonPrimitive(it), JsonPrimitive(1 - it))) }))
            put("events", JsonObject(made.mapValues { (_, e) -> Json.parseToJsonElement(e.toJson()) }))
            put(
                "runs",
                JsonArray(
                    listOf(
                        run("the newest hour first, as they are sent", 0..4),
                        run("the oldest first, as relays handed them out when all had one time", 4 downTo 0, "no_data"),
                        run("their phone has been silent for hours", 2..4, "no_data"),
                    ),
                ),
            )
        }
    }

    private companion object {
        val PRETTY = Json { prettyPrint = true }
        const val ABOUT =
            "The hours of the last day as somebody is let in. `sent`: [hours ago, created_at - now] of each, in the order a wearer's " +
                "phone sends them again when it had sent them in this second already. `runs`: what a follower that had no source rings, " +
                "by the hour that comes first. Made by Android FirstHoursTest (-Psukrara.regen=true); read by it and Mac FirstHoursTests."
    }
}
