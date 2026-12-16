// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** The hub's rules against contracts/pump/cases/hub.json (the Mac runs the same: PumpTests), plus the merge. */
class PumpHubContractTest {
    private val doc = Json.parseToJsonElement(Contracts.file("pump/cases/hub.json").readText()).jsonObject
    private val now = 1_797_249_600L
    private val all = PumpCaps(true, true, true, true, true, true)

    private fun info(
        id: String = "s",
        rank: PumpRank = PumpRank.Online,
        every: Long = 300,
        delay: Long = 60,
        caps: PumpCaps = all,
    ) = PumpSourceInfo(id, null, PumpAlgorithm.Pump, caps, rank, every, delay)

    private fun JsonObject.l(key: String): Long = getValue(key).jsonPrimitive.long

    private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it != JsonNull }?.jsonPrimitive?.content

    @Test
    fun freshness() {
        assertEquals(PumpFresh.FLOOR_S, doc.l("floor_s"))
        assertEquals(PumpFresh.MARGIN_S, doc.l("margin_s"))
        assertEquals(PumpFresh.LOST_S, doc.l("lost_s"))
        for (c in doc.getValue("fresh").jsonArray.map { it.jsonObject }) {
            val stale = PumpFresh.staleAfterS(c.l("every"), c.l("delay"))
            assertEquals(c.str("name"), c.l("stale"), stale)
            assertEquals(c.str("name"), c.l("lost"), PumpFresh.lostAfterS(stale))
        }
        for (c in doc.getValue("link").jsonArray.map { it.jsonObject }) {
            val got = PumpFresh.link(now, now - c.l("age"), info(every = c.l("every"), delay = c.l("delay")))
            assertEquals(c.str("name"), c.str("expect"), got.id)
        }
    }

    @Test
    fun pick() {
        for (c in doc.getValue("pick").jsonArray.map { it.jsonObject }) {
            val feeds =
                c.getValue("sources").jsonArray.map { it.jsonObject }.map { s ->
                    val age = s["age"]?.takeIf { it != JsonNull }?.jsonPrimitive?.long
                    PumpFeed(info(s.str("id")!!, PumpRank.of(s.str("rank"))!!), status = age?.let { PumpStatus(now - it) })
                }
            assertEquals(c.str("name"), c.str("expect"), PumpPick.pick(now, feeds)?.info?.id)
            assertEquals(c.str("name"), c.str("expect"), PumpState.of(now, feeds).source?.id)
        }
    }

    /** The caps cases' one update. */
    private val update =
        PumpUpdate(
            status =
                PumpStatus(
                    now,
                    delivery = PumpDeliveryNow(DeliveryKind.Automated, rate = 1.0, t = now),
                    iob = PumpIob(-0.4, IobCounts.Net, now),
                    bolus = PumpBolus(BolusPhase.Delivering, 1.0, 3.0, t = now),
                ),
            iob = listOf(IobPoint(now, -0.4)),
            doses = listOf(AutoDose(now - 300, 0.05, bolus = false), AutoDose(now - 300, 0.2, bolus = true)),
            intervals = listOf(DeliveryInterval(DeliveryKind.Automated, now - 600, rate = 0.8)),
            maxBasal = 3.0,
        )

    @Test
    fun capabilities() {
        val cases =
            doc
                .getValue("caps")
                .jsonObject
                .getValue("cases")
                .jsonArray
                .map { it.jsonObject }
        assertTrue(cases.isNotEmpty())
        for (c in cases) {
            val name = c.str("name")!!
            val k = c.getValue("caps").jsonObject

            fun cap(key: String) = k[key]?.jsonPrimitive?.boolean ?: true
            val caps =
                PumpCaps(
                    cap("liveRate"),
                    cap("separatesAutoBoluses"),
                    cap("sendsIob"),
                    cap("sendsMinus"),
                    cap("sendsMax"),
                    cap("liveBolus"),
                )
            val f = PumpFeed(info(caps = caps)).apply(update, now)
            val e = c.getValue("expect").jsonObject

            fun num(key: String) = e[key]?.takeIf { it != JsonNull }?.jsonPrimitive?.double
            assertEquals(name, num("rate"), f.status?.delivery?.rate)
            assertEquals(name, num("intervalRate"), f.intervals.single().rate)
            val doses =
                e.getValue("doses").jsonArray.map {
                    it.jsonArray.let { a ->
                        a[0].jsonPrimitive.double to a[1].jsonPrimitive.boolean
                    }
                }
            assertEquals(name, doses, f.doses.map { it.units to it.bolus })
            val iob = num("iob")
            if (iob == null) {
                assertNull(name, f.status?.iob)
                assertTrue(name, f.iob.isEmpty())
            } else {
                assertEquals(name, iob, f.status?.iob?.units!!, 1e-9)
                assertEquals(name, iob, f.iob.single().units, 1e-9)
            }
            assertEquals(name, e.getValue("bolus").jsonPrimitive.boolean, f.status?.bolus != null)
            assertEquals(name, num("maxBasal"), f.maxBasal)
        }
    }

    @Test
    fun mergeUpsertsByKeyCoversItsSpanAndKeepsFifteenDays() {
        val src = info(caps = all.copy(liveRate = false))
        var f = PumpFeed(src)
        f =
            f.apply(
                PumpUpdate(
                    iob = listOf(IobPoint(now - 600, 1.0), IobPoint(now - 300, 1.2), IobPoint(now - 16 * 86_400L, 3.0)),
                    modes = listOf(PumpMode("m", ModeKind.Less, start = now - 900)),
                    parts = listOf(PumpPart(PartKind.Site, start = now - 20 * 86_400L)),
                ),
                now,
            )
        // older than 15 days goes, except each part's newest session
        assertEquals(listOf(now - 600, now - 300), f.iob.map { it.t })
        assertEquals(1, f.parts.size)
        f =
            f.apply(
                PumpUpdate(
                    iob = listOf(IobPoint(now - 300, 1.3)),
                    modes = listOf(PumpMode("m", ModeKind.Less, start = now - 900, end = now - 60)),
                ),
                now,
            )
        assertEquals(listOf(1.0, 1.3), f.iob.map { it.units })
        assertEquals(now - 60, f.modes.single().end)
        // an answer that mirrors its span: the doses and bolus details there that it no longer holds go; active
        // insulin, modes and alarms are said as seen and stay
        f =
            f.apply(
                PumpUpdate(
                    doses = listOf(AutoDose(now - 600, 0.1, false), AutoDose(now - 300, 0.1, false)),
                    boluses = listOf(PumpBolusDetail("r1", now - 300, unconfirmed = true)),
                ),
                now,
            )
        f =
            f.apply(
                PumpUpdate(
                    iob = listOf(IobPoint(now, 0.9)),
                    doses = listOf(AutoDose(now, 0.1, false)),
                    covers = PumpSpan(now - 450, now),
                ),
                now,
            )
        assertEquals(listOf(now - 600, now - 300, now), f.iob.map { it.t })
        assertEquals(listOf(now - 600, now), f.doses.map { it.t })
        assertEquals(emptyList<PumpBolusDetail>(), f.boluses)
        assertEquals(1, f.modes.size)
        // a status update leaves the series alone; null status leaves the status
        val st = PumpStatus(now)
        f = f.apply(PumpUpdate(status = st), now)
        assertEquals(st, f.status)
        assertEquals(st, f.apply(PumpUpdate(), now).status)
    }

    @Test
    fun aSentUsualAndPeakAreTakenAsSent() {
        val said = doc.getValue("said").jsonObject
        val at = said.l("now")
        val doses =
            said.getValue("doses").jsonArray.map {
                val r = it.jsonArray
                AutoDose(r[0].jsonPrimitive.long, r[1].jsonPrimitive.double, r[2].jsonPrimitive.boolean)
            }
        val src = info(every = 300, delay = 0, caps = PumpCaps(false, false, false, false, false, false))
        for (c in said.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.str("name")

            fun num(o: JsonObject, key: String) = o[key]?.takeIf { it != JsonNull }?.jsonPrimitive?.double
            val st = PumpStatus(at, usual = num(c, "usual"), peak = num(c, "peak"))
            val state = PumpState(src, st, doses = doses, slots = PumpRate.slots(doses))
            val n = state.now(at, PumpParams(scale = longestTip(num(c, "tipFixed")), zone = ZoneOffset.UTC))!!
            val e = c.getValue("expect").jsonObject
            assertEquals(name, num(e, "usual"), n.usual)
            assertEquals(name, num(e, "full"), n.full)
            assertEquals(name, num(e, "peak")!!, n.peak, 1e-9)
            assertEquals(name, num(e, "rate")!!, n.rate.uh!!, 1e-9)
        }
    }

    @Test
    fun theA1LogicIsWiredWithTheSourcesBolusWindow() {
        // a Control-IQ-like rate source: its automatic boluses count over 60 min, not the 30-min window
        val src = info(caps = all).copy(bolusWindowMin = 60)
        val f =
            PumpFeed(src).apply(
                PumpUpdate(
                    status =
                        PumpStatus(
                            now,
                            automation = PumpAutomation(Automation.Automatic, t = now),
                            delivery = PumpDeliveryNow(DeliveryKind.Automated, rate = 1.0, t = now),
                        ),
                    doses = listOf(AutoDose(now - 45 * 60, 1.2, bolus = true)),
                    intervals = listOf(DeliveryInterval(DeliveryKind.Automated, now - 3600, rate = 1.0)),
                ),
                now,
            )
        val n = PumpState.of(now, listOf(f)).now(now, PumpParams(zone = ZoneOffset.UTC))!!
        assertEquals(PumpFlow.Flowing, n.rate.flow)
        assertEquals(2.2, n.rate.uh!!, 1e-9)
        assertEquals(PumpLink.Fresh, n.link)
        // corrections off: the reported rate alone
        assertEquals(
            1.0,
            PumpState
                .of(now, listOf(f))
                .now(now, PumpParams(corrections = false))!!
                .rate.uh!!,
            1e-9,
        )
        // under a day of data: no usual, no Full at unless fixed; before 7 days the typical peak is 5u
        assertNull(n.usual)
        assertNull(n.full)
        assertEquals(3.0, PumpState.of(now, listOf(f)).now(now, PumpParams(scale = longestTip(3.0)))!!.full!!, 1e-9)
        assertEquals(PumpPeak.UNTIL_WEEK, n.peak, 1e-9)
        // old data: the last rate known, struck; nothing heard → no PumpNow
        val old = PumpState.of(now + 1200, listOf(f)).now(now + 1200)!!
        assertEquals(PumpLink.Old, old.link)
        assertEquals(2.2, old.rate.uh!!, 1e-9)
        assertNull(PumpState.of(now, listOf(PumpFeed(src))).now(now))
        assertNull(PumpState.None.now(now))
    }

    @Test
    fun history() {
        val cases =
            doc
                .getValue("history")
                .jsonObject
                .getValue("cases")
                .jsonArray
                .map { it.jsonObject }

        fun ages(
            o: JsonObject,
            k: String,
        ) = o.getValue(k).jsonArray.map { now - it.jsonPrimitive.long }

        fun spans(o: JsonObject) =
            o
                .getValue("intervals")
                .jsonArray
                .map { it.jsonArray }
                .map { now - it[0].jsonPrimitive.long to now - it[1].jsonPrimitive.long }

        fun feed(
            o: JsonObject,
            info: PumpSourceInfo,
            status: PumpStatus?,
        ) = PumpFeed(
            info,
            status = status,
            iob = ages(o, "iob").map { IobPoint(it, 1.0) },
            doses = ages(o, "doses").map { AutoDose(it, 0.1, bolus = true) },
            intervals = spans(o).map { (s, e) -> DeliveryInterval(DeliveryKind.Automated, s, e, rate = 1.0) },
            alarms = ages(o, "alarms").map { PumpAlarm(AlarmKind.Occlusion, t = it, cleared = it) },
            parts = ages(o, "parts").map { PumpPart(PartKind.Insulin, start = it) },
        )
        for (c in cases) {
            val name = c.str("name")
            val read = feed(c.getValue("read").jsonObject, info("ns"), PumpStatus(now))
            // one history, or several (each with its id)
            val imported =
                when (val i = c.getValue("imported")) {
                    is JsonObject -> listOf(feed(i, info("tidepool", PumpRank.Imported), null))
                    else -> i.jsonArray.map { feed(it.jsonObject, info(it.jsonObject.str("id")!!, PumpRank.Imported), null) }
                }
            val e = c.getValue("expect").jsonObject
            for (st in listOf(PumpState.of(now, listOf(read) + imported), PumpState.of(now, imported.reversed() + read))) {
                assertEquals(name, "ns", st.source?.id)
                assertEquals(name, spans(e), st.intervals.map { it.start to it.end })
                assertEquals(name, ages(e, "iob"), st.iob.map { it.t })
                assertEquals(name, ages(e, "doses"), st.doses.map { it.t })
                assertEquals(name, ages(e, "alarms"), st.alarms.map { it.t })
                assertEquals(name, ages(e, "parts"), st.parts.map { it.start })
            }
        }
    }

    @Test
    fun kin() {
        val cases =
            doc
                .getValue("kin")
                .jsonObject
                .getValue("cases")
                .jsonArray
                .map { it.jsonObject }

        fun ages(
            o: JsonObject,
            k: String,
        ) = o.getValue(k).jsonArray.map { now - it.jsonPrimitive.long }

        fun spans(o: JsonObject) =
            o
                .getValue("intervals")
                .jsonArray
                .map { it.jsonArray }
                .map { now - it[0].jsonPrimitive.long to now - it[1].jsonPrimitive.long }

        fun feed(o: JsonObject): PumpFeed {
            val info = info(o.str("id")!!, PumpRank.of(o.str("rank"))!!).copy(system = o.str("system"))
            val automation =
                o["automation"]?.jsonArray?.let { a ->
                    PumpAutomation(Automation.of(a[0].jsonPrimitive.content)!!, t = now - a[1].jsonPrimitive.long)
                }
            val insulin = o["insulin"]?.jsonPrimitive?.double?.let { PumpInsulin(it, t = now - o.l("age")) }
            return PumpFeed(
                info,
                status = PumpStatus(now - o.l("age"), automation = automation, insulin = insulin),
                iob = ages(o, "iob").map { IobPoint(it, 1.0) },
                doses = ages(o, "doses").map { AutoDose(it, 0.1, bolus = true) },
                intervals = spans(o).map { (s, e) -> DeliveryInterval(DeliveryKind.Automated, s, e, rate = 1.0) },
                alarms = ages(o, "alarms").map { PumpAlarm(AlarmKind.Occlusion, t = it, cleared = it) },
                parts = ages(o, "parts").map { PumpPart(PartKind.Insulin, start = it) },
            )
        }
        for (c in cases) {
            val name = c.str("name")
            val feeds = c.getValue("feeds").jsonArray.map { feed(it.jsonObject) }
            val e = c.getValue("expect").jsonObject
            for (st in listOf(PumpState.of(now, feeds), PumpState.of(now, feeds.reversed()))) {
                assertEquals(name, e.str("source"), st.source?.id)
                assertEquals(name, spans(e), st.intervals.map { it.start to it.end })
                assertEquals(name, ages(e, "iob"), st.iob.map { it.t })
                assertEquals(name, ages(e, "doses"), st.doses.map { it.t })
                assertEquals(name, ages(e, "alarms"), st.alarms.map { it.t })
                assertEquals(name, ages(e, "parts"), st.parts.map { it.start })
                assertEquals(
                    name,
                    e.str("automation"),
                    st.status
                        ?.automation
                        ?.state
                        ?.id,
                )
                assertEquals(name, e["insulin"]?.takeIf { it != JsonNull }?.jsonPrimitive?.double, st.status?.insulin?.units)
            }
        }
    }

    @Test
    fun `the newest active insulin is the number now, the rest as old as it is`() {
        fun pair(
            c: JsonObject,
            k: String,
        ) = c
            .getValue(k)
            .takeIf { it != JsonNull }
            ?.jsonArray
            ?.map { it.jsonPrimitive.double }
        for (j in doc
            .getValue("iob")
            .jsonObject
            .getValue("cases")
            .jsonArray) {
            val c = j.jsonObject
            val name = c.str("name")
            val own = pair(c, "status")?.let { (u, age) -> PumpIob(u, IobCounts.Bolus, now - age.toLong()) }
            val points = c.getValue("points").jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.double } }
            val feed =
                PumpFeed(
                    info("minimed", PumpRank.Online),
                    status = PumpStatus(now - c.l("age"), iob = own),
                    iob = points.map { (age, u) -> IobPoint(now - age.toLong(), u) },
                )
            val st = PumpState.of(now, listOf(feed)).status!!
            assertEquals(name, now - c.l("age"), st.t)
            assertEquals(name, pair(c, "expect"), st.iob?.let { listOf(it.units, (now - it.t).toDouble()) })
        }
    }

    /** A scale whose longest tip is [uh] u/h, whatever her usual is; null = the automatic one. */
    private fun longestTip(uh: Double?) = uh?.let { PumpScale(auto = false, tipTimes = 0.0, tipExtra = it) } ?: PumpScale()
}
