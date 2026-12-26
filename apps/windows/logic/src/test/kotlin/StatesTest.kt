// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.AutoSlot
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.MealSize
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.protocol.event.SensorLife
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

/** The states beside the glucose: `flow`, `sensor`, `treatments`, `pump`, and `log` that writes to them. */
class StatesTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    // region each by itself

    private fun plain(e: JsonElement): Any? =
        when (e) {
            is JsonObject -> e.mapValues { plain(it.value) }
            is JsonArray -> e.map(::plain)
            is JsonPrimitive -> if (e.isString) "\"${e.content}\"" else e.doubleOrNull ?: e.content
        }

    /** The pump of logic.json's example, made here of the hub's own types: every field has the window's name. */
    @Test fun thePumpAsTheWindowReadsIt() {
        val file = System.getProperty("sukrara.messages")?.let(::File)?.takeIf { it.exists() }
        assumeTrue("contracts/windows/logic.json isn't here yet", file != null)
        val example =
            Json.parseToJsonElement(file!!.readText()).jsonObject.getValue("logic").jsonArray.map { it.jsonObject }
                .single { it.getValue("m").jsonPrimitive.content == "pump" && "unheard" !in it }
        val at = 1798135100L
        val state =
            PumpState(
                source =
                    PumpSourceInfo(
                        "minimed", "minimed_780g", PumpAlgorithm.Pump, PumpCaps(false, true, true, false, false, false), PumpRank.Online, 300, 90, 60,
                    ),
                status =
                    PumpStatus(
                        at, "minimed_780g", PumpAlgorithm.Pump,
                        automation = PumpAutomation(Automation.Limited, "Safe Basal", 1798134000, at),
                        delivery = PumpDeliveryNow(DeliveryKind.Automated, rate = 0.8, t = at),
                        iob = PumpIob(2.4, IobCounts.Bolus, at),
                        insulin = PumpInsulin(84.0, t = at),
                        battery = PumpBattery(60.0, t = at),
                        controller = PumpBattery(80.0, true, at),
                        bolus =
                            PumpBolus(
                                BolusPhase.Extended, delivered = 1.0, programmed = 4.0, extUnits = 3.0, extMinutes = 60, end = 1798138600, t = 1798135000,
                                meal = MealSize.Usual,
                            ),
                        alarm = PumpAlarm(AlarmKind.BgRequired, "110", at),
                        usual = 0.9,
                        peak = 5.2,
                    ),
                iob = listOf(IobPoint(1798134800, 2.6)),
                doses = listOf(AutoDose(1798134900, 0.05, false)),
                slots = listOf(AutoSlot(1798134900, 0.05, 0.0, 1)),
                intervals = listOf(DeliveryInterval(DeliveryKind.Suspended, 1798120000, 1798121800, rate = 0.0, why = SuspendWhy.Low)),
                modes = listOf(PumpMode("m1", ModeKind.Less, "Temp Target", 150.0, start = 1798128000, expectedEnd = 1798135200)),
                parts = listOf(PumpPart(PartKind.Site, SiteLook.Set, "minimed-extended", 7, 1797900000, PartBy.Pump)),
                alarms = listOf(PumpAlarm(AlarmKind.Occlusion, "7", 1798110000, 1798110600)),
                maxBasal = 2.0,
                attached = listOf("minimed"),
                boluses =
                    listOf(
                        PumpBolusDetail(
                            "5f1c", 1798131000, "2d9be2ad-6d3a-4bd1-a3f1-9df0c5b6a001", delivered = 6.0, programmed = 7.0, ended = BolusEnd.Cancelled,
                        ),
                    ),
            )
        assertEquals(plain(example), plain(Json.parseToJsonElement(lineOf(pumpOf(state)))))
        assertEquals(Pump(), pumpOf(PumpState.None))
    }

    private val t = 1_798_000_000L

    private fun at(s: Long) = Instant.ofEpochSecond(s)

    private fun state(
        spec: SourceSpec,
        of: SourceId,
        sensor: SensorState = SensorState.None,
        status: SourceStatus = SourceStatus.Live(at(t)),
        read: Boolean = true,
    ) = Reading(at(t), 120, null, of).takeIf { read }.let {
        GlucoseState.Initial.copy(
            spec = spec, latest = it, recent = listOfNotNull(it), sensor = sensor, sensorOf = spec, source = status, name = "Ana",
            monitoringStartedAt = at(t - 600),
        )
    }

    private val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)

    private fun way(
        s: GlucoseState,
        site: String = "",
    ) = States.wayOf(s, SourceRecord(nightscoutUrl = site), null) as Flow

    @Test fun theWayOfTheGlucose() {
        val cut = SourceStatus.Interrupted(at(t))
        assertEquals(Flow(name = "Ana"), way(state(llu, SourceId.LibreLinkUp)))
        assertEquals(mapOf("account" to "broken"), way(state(llu, SourceId.LibreLinkUp, status = cut)).links)
        assertEquals(mapOf("account" to "waiting"), way(state(llu, SourceId.LibreLinkUp, read = false)).links)
        // another source's reading, from before, is no sign that this one works
        assertEquals(mapOf("account" to "waiting"), way(state(llu, SourceId.Nightscout)).links)
        // signed out: nothing is read, whatever the history has
        assertEquals(mapOf("account" to "broken"), way(state(llu, SourceId.LibreLinkUp).copy(monitoringStartedAt = null)).links)
        // a site only while it is what is read
        assertNull(way(state(llu, SourceId.LibreLinkUp), "https://made-up.example.com").site)
        val nightscout = SourceSpec(Person.Yours, SourceKind.Nightscout)
        assertEquals("made-up.example.com", way(state(nightscout, SourceId.Nightscout), "https://made-up.example.com").site)
        val hers = state(SourceSpec.TheirSukrara, SourceId.Relayed.first())

        fun says(st: String) = hers.copy(link = LinkState("Ana", at(t), false, true, null, WearerSource("sensor", st, "libre3", at = at(t))))
        assertEquals(Flow(name = "Ana", otherSource = "sensor"), way(says("live")))
        assertEquals(mapOf("otherSource" to "broken"), way(says("bluetoothOff")).links)
        assertEquals(Flow(), way(GlucoseState.Initial))
    }

    @Test fun theSensorThatIsRead() {
        val dates = SensorDates("A", t - 100, t + 900, t + 60, kind = "libre3")

        fun said(
            s: GlucoseState,
            d: SensorDates? = dates,
        ) = States.sensorOf(s, d) as Sensor
        val active = state(llu, SourceId.LibreLinkUp, SensorState.Active(at(t + 900), "A"))
        assertEquals(Sensor("libre3", "A", t - 100, t + 900, t + 60, "asked"), said(active))
        // its readings stopped after its end: the hub knows no sensor any more, its dates stay for the card
        assertEquals(Sensor("libre3", "A", t - 100, t + 900, t + 60, "asked"), said(active.copy(sensor = SensorState.Ended)))
        // a new one, whose dates haven't come yet; the source before's; nothing chosen
        assertEquals(Sensor(id = "B", end = t + 5_000, says = "asked"), said(active.copy(sensor = SensorState.Active(at(t + 5_000), "B"))))
        assertEquals(Sensor(), said(active.copy(spec = SourceSpec.TheirSukrara)))
        assertEquals(Sensor(), said(GlucoseState.Initial))
        assertEquals(Sensor(), said(active.copy(sensor = SensorState.None), null))
        assertTrue(said(active, dates.copy(manual = true)).manual)

        // her phone said that it ended: only once its end is there
        fun hers(end: Long) =
            state(SourceSpec.TheirSukrara, SourceId.Relayed.first(), SensorState.Ended)
                .copy(link = LinkState("Ana", at(t), false, true, null, WearerSource("sensor", "ended", "dexcom-g7", at = at(t))))
                .let { said(it, SensorDates(null, t - 100, end, t - 50)) }
        assertEquals(Sensor("dexcom-g7", null, t - 100, t - 10, t - 50, "asked", ended = t), hers(t - 10))
        assertNull(hers(t + 10).ended)
    }

    // endregion
    // region over the pipe

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    /** The last [T] is [so], now or in [s] s. */
    private inline fun <reified T> LogicProcess.sees(
        what: String,
        s: Long = PATIENCE_S,
        so: (T) -> Boolean,
    ): T {
        val end = System.nanoTime() + s * 1_000_000_000
        while (true) {
            val now = got.mapNotNull { it.m as? T }.lastOrNull()
            if (now != null && so(now)) return now
            check(System.nanoTime() < end) { "no $what in $s s: $now" }
            Thread.sleep(50)
        }
    }

    private fun entry(
        id: Int,
        amount: Double,
        version: Long,
        kind: String = "carbs",
        deleted: Boolean = false,
    ) = buildJsonObject {
        put("id", "2d9be2ad-6d3a-4bd1-a3f1-9df0c5b6a%03d".format(id))
        put("k", kind)
        put("a", amount)
        put("t", Instant.now().epochSecond - 600)
        put("n", "")
        put("u", version)
        put("del", deleted)
        put("o", "mac")
    }

    private fun JsonObject.id() = getValue("id").jsonPrimitive.content

    private fun Treatments.amounts() = entries.associate { it.id() to it.getValue("a").jsonPrimitive.doubleOrNull }

    @Test fun beforeReadyWithNothingChosen() =
        LogicProcess(dir).use { p ->
            p.ready()
            assertEquals(Flow(), p.last<Flow>())
            assertEquals(Sensor(), p.last<Sensor>())
            assertEquals(Pump(), p.last<Pump>())
            assertEquals(Treatments(canWrite = false), p.last<Treatments>())
            assertEquals("notAllowed", p.ask { LogTreatment(it, entry(1, 15.0, System.currentTimeMillis())) })
        }

    /** LibreLinkUp's sensor and way, and this PC's own log: written, changed, deleted, kept over a start and apart from another's. */
    @Test fun ownLogBesideLibreLinkUp(): Unit =
        FakeLibreLinkUp().use { server ->
            server.two = true
            val now = System.currentTimeMillis()
            LogicProcess(dir, "--llu", server.url).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                assertNull(p.ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
                // signed in, and nobody of the account chosen: nothing is read, as on Android
                p.sees<Flow>("way") { it.links == mapOf("account" to "broken") }
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                p.shows(120)
                val way = p.sees<Flow>("way that works") { it.links.isEmpty() && it.name != null }
                assertTrue("${way.name}", way.name!!.startsWith("Ana"))
                assertEquals(way.name, p.last<Glucose>().name)
                val sensor = p.sees<Sensor>("sensor") { it.start != null }
                assertNotNull(sensor.id)
                assertEquals("libre3", sensor.kind)
                assertEquals("asked", sensor.says)
                // LibreLinkUp says no length: Android's own
                assertEquals(SensorTiming.DEFAULT_WEAR_MIN * 60L, sensor.end!! - sensor.start!!)
                assertEquals(3_600L, sensor.warmUntil!! - sensor.start)
                assertTrue(!sensor.manual && sensor.ended == null)

                assertTrue(p.last<Treatments>().canWrite)
                val history = p.history
                val first = entry(1, 15.0, now)
                assertNull(p.ask { LogTreatment(it, first, history) })
                // told before its answer
                assertEquals(mapOf(first.id() to 15.0), p.last<Treatments>().amounts())
                assertEquals(mapOf(first.id() to "accepted"), p.last<Treatments>().deliveries)
                assertEquals(first.keys, p.last<Treatments>().entries.single().keys)
                // changed, with a version as old as the one that is here: moved after it
                assertNull(p.ask { LogTreatment(it, entry(1, 20.0, now - 5_000)) })
                val changed = p.last<Treatments>().entries.single()
                assertEquals(20.0, changed.getValue("a").jsonPrimitive.doubleOrNull)
                assertEquals(now + 1, changed.getValue("u").jsonPrimitive.long)
                assertNull(p.ask { LogTreatment(it, entry(2, 2.5, now, "rapid")) })
                assertNull(p.ask { LogTreatment(it, entry(2, 2.5, now + 10, "rapid", deleted = true)) })
                assertEquals(setOf(first.id()), p.last<Treatments>().amounts().keys)
                // what isn't an entry, and one that was typed for another's log
                assertEquals("invalid", p.ask { LogTreatment(it, JsonObject(first + ("k" to JsonPrimitive("wine")))) })
                assertEquals("invalid", p.ask { LogTreatment(it, JsonObject(first + ("a" to JsonNull) - "t")) })
                assertEquals("changed", p.ask { LogTreatment(it, entry(3, 1.0, now), history!! - 1) })
                // Bea's log is her own
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, history = p.history) })
                p.sees<Treatments>("empty log") { it.entries.isEmpty() }
                assertEquals("changed", p.ask { LogTreatment(it, entry(3, 1.0, now), history) })
            }
            LogicProcess(dir, "--llu", server.url).use { p ->
                p.ready()
                assertEquals(emptyList<JsonObject>(), p.last<Treatments>().entries)
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                p.sees<Treatments>("her log again") { it.amounts().values.toList() == listOf(20.0) }
            }
        }

    private fun pumps(now: Long): PumpState {
        val info = PumpSourceInfo("minimed", "minimed_780g", PumpAlgorithm.Pump, PumpCaps(false, false, true, false, true, true), PumpRank.Online, 300, 90)
        val update =
            PumpUpdate(
                status =
                    PumpStatus(
                        now - 30, "minimed_780g", PumpAlgorithm.Pump, PumpAutomation(Automation.Automatic, "SmartGuard", t = now - 30),
                        PumpDeliveryNow(DeliveryKind.Automated, t = now - 30), PumpIob(2.4, IobCounts.Bolus, now - 30),
                    ),
                iob = listOf(IobPoint(now - 330, 2.6), IobPoint(now - 30, 2.4)),
            )
        return PumpState.of(now, listOf(PumpFeed(info).apply(update, now)))
    }

    /** What Ana's phone says of her sensor, her pump and her log, and what this PC adds to it while she lets it. */
    @Test fun whatHerPhoneSays() =
        LocalRelay().use { relay ->
            Wearer("Ana", relay).use { ana ->
                val now = Instant.now().epochSecond
                ana.pump.value = pumps(now)
                ana.reads(143)
                LogicProcess(dir, "--relay", relay.url).use { p ->
                    p.ready()
                    assertNull(p.ask(60) { Invite(it, ana.invite()) })
                    assertNull(p.ask { Join(it, "A PC", history = p.history) })
                    ana.allow()
                    p.await("following", 60) { it is Link && it.state == "following" }
                    p.shows(143)
                    // said at once as it changes, and else with her next reading
                    ana.sensor.value = SensorLife(now - 86_400, now + 13 * 86_400, now - 82_800)
                    val sensor = p.sees<Sensor>("sensor") { it.start != null }
                    assertEquals(listOf(now - 86_400, now + 13 * 86_400, now - 82_800), listOf(sensor.start, sensor.end, sensor.warmUntil))
                    assertEquals("asked", sensor.says)
                    val way = p.sees<Flow>("way") { it.otherSource != null && it.links.isEmpty() }
                    assertEquals("Ana" to "sensor", way.name to way.otherSource)
                    val pump = p.sees<Pump>("pump", 60) { it.status != null }
                    assertEquals("sukrara", pump.source!!.getValue("id").jsonPrimitive.content)
                    assertEquals(2.4, pump.status!!.getValue("iob").jsonObject.getValue("units").jsonPrimitive.doubleOrNull)

                    // hers: seen, and not this PC's to change
                    val hers = entry(7, 30.0, System.currentTimeMillis())
                    ana.logs(
                        Treatment(hers.id(), TreatmentKind.Carbs, 30.0, Instant.ofEpochSecond(now - 600), modifiedAt = Instant.now(), origin = TreatmentOrigin.Phone),
                    )
                    p.sees<Treatments>("her entry") { it.amounts() == mapOf(hers.id() to 30.0) }
                    assertEquals(false to emptyMap<String, String>(), p.last<Treatments>().let { it.canWrite to it.deliveries })
                    val mine = entry(8, 12.0, System.currentTimeMillis())
                    assertEquals("notAllowed", p.ask { LogTreatment(it, mine) })
                    ana.writers(true)
                    p.sees<Treatments>("leave to write") { it.canWrite }
                    assertEquals("notAllowed", p.ask { LogTreatment(it, entry(7, 1.0, System.currentTimeMillis() + 1_000)) })
                    assertNull(p.ask { LogTreatment(it, mine) })
                    assertTrue(p.last<Treatments>().deliveries.getValue(mine.id()) in setOf("sending", "sent"))
                    p.sees<Treatments>("that it was sent") { it.deliveries == mapOf(mine.id() to "sent") }
                    val end = System.nanoTime() + 30_000_000_000
                    while (ana.entry(mine.id()) == null && System.nanoTime() < end) Thread.sleep(50)
                    assertEquals(12.0, ana.entry(mine.id())?.amount)
                    ana.writers(false)
                    p.sees<Treatments>("no more leave") { !it.canWrite && it.deliveries.isEmpty() }
                    // left, and kept: her log stays, nothing of it can be changed here
                    assertNull(p.ask { LeaveThem(it, keep = true) })
                    assertEquals(Flow(), p.last<Flow>())
                    assertEquals(Sensor(), p.last<Sensor>())
                    assertEquals(Pump(), p.last<Pump>())
                    assertNull(p.ask { Choose(it, "yours", "libreLinkUp", same = true, history = p.history) })
                    val kept = p.sees<Treatments>("the kept log") { it.canWrite }
                    assertEquals(setOf(hers.id(), mine.id()), kept.amounts().keys)
                    assertEquals(emptyMap<String, String>(), kept.deliveries)
                }
            }
        }

    // endregion
}
