// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.core.model.DurationWords
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** The pump model and its rules against every case of contracts/pump (the Mac runs the same: PumpTests). */
class PumpContractTest {
    private fun doc(path: String): JsonObject = Json.parseToJsonElement(Contracts.file("pump/$path").readText()).jsonObject

    private fun JsonObject.opt(key: String): JsonElement? = get(key)?.takeIf { it != JsonNull }

    private fun JsonObject.d(key: String): Double? = opt(key)?.jsonPrimitive?.double

    private fun JsonObject.s(key: String): String? = opt(key)?.jsonPrimitive?.content

    /** A string field, null when missing or JSON null. */
    private fun JsonObject.text(key: String): String? = (opt(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.cases(key: String = "cases"): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

    private fun JsonObject.name(): String = getValue("name").jsonPrimitive.content

    /** Minutes from [now] → epoch s. */
    private fun JsonObject.min(
        key: String,
        now: Long,
    ): Long? = d(key)?.let { now + Math.round(it * 60) }

    private fun near(
        name: String,
        expect: Double?,
        got: Double?,
    ) {
        if (expect == null) {
            assertNull(name, got)
        } else {
            assertEquals(name, expect, requireNotNull(got) { name }, 1e-6)
        }
    }

    private class Input(
        val status: PumpStatus,
        val slots: List<AutoSlot>,
        val intervals: List<DeliveryInterval>,
        val modes: List<PumpMode>,
    )

    private fun input(
        c: JsonObject,
        now: Long,
    ): Input {
        val st = c.opt("status")?.jsonObject ?: JsonObject(emptyMap())
        val auto = Automation.of(st.s("automation") ?: "automatic")!!
        val delivery =
            st.opt("delivery")?.jsonObject?.let {
                PumpDeliveryNow(
                    DeliveryKind.of(it.s("kind"))!!,
                    SuspendWhy.of(it.s("why")),
                    it.d("rate"),
                    it.min("until", now),
                    now,
                )
            }
        val status =
            PumpStatus(
                t = st.min("t", now) ?: now,
                automation = PumpAutomation(auto, st.s("automationName"), st.min("automationSince", now), now),
                delivery = delivery,
                bolus =
                    st.opt("bolus")?.jsonObject?.let {
                        PumpBolus(
                            BolusPhase.of(it.s("phase"))!!,
                            delivered = it.d("delivered"),
                            programmed = it.d("programmed"),
                            extUnits = it.d("extUnits"),
                            extMinutes = it.d("extMinutes")?.toInt(),
                            end = it.min("end", now),
                            t = now,
                        )
                    },
            )
        val slots = mutableMapOf<Long, AutoSlot>()

        fun add(
            start: Long,
            basal: Double,
            bolus: Double,
        ) {
            val o = slots[start] ?: AutoSlot(start)
            slots[start] = AutoSlot(start, o.basal + basal, o.bolus + bolus, o.count + 1)
        }
        c.opt("runs")?.jsonArray?.forEach { r ->
            val o = r.jsonObject
            var m = o.getValue("from").jsonPrimitive.int
            val to = o.getValue("to").jsonPrimitive.int
            while (m < to) {
                add(now + m * 60L, o.d("basal") ?: 0.0, o.d("bolus") ?: 0.0)
                m += 5
            }
        }
        c.opt("slots")?.jsonArray?.forEach { s ->
            val a = s.jsonArray
            add(now + Math.round(a[0].jsonPrimitive.double * 60), a[1].jsonPrimitive.double, a[2].jsonPrimitive.double)
        }
        val intervals =
            c.opt("intervals")?.jsonArray?.map { i ->
                val o = i.jsonObject
                DeliveryInterval(
                    DeliveryKind.of(o.s("kind"))!!,
                    o.min("start", now)!!,
                    o.min("end", now),
                    o.min("expectedEnd", now),
                    o.d("rate"),
                    o.d("percent"),
                    o.d("units"),
                    SuspendWhy.of(o.s("why")),
                )
            } ?: emptyList()
        val modes =
            c.opt("modes")?.jsonArray?.mapIndexed { n, m ->
                val o = m.jsonObject
                PumpMode(
                    id = "m$n",
                    kind = ModeKind.of(o.s("kind"))!!,
                    name = o.s("name"),
                    target = o.d("target"),
                    percent = o.d("percent"),
                    start = o.min("start", now)!!,
                    expectedEnd = o.min("expectedEnd", now),
                    end = o.min("end", now),
                )
            } ?: emptyList()
        return Input(status, slots.values.sortedBy { it.start }, intervals, modes)
    }

    @Test
    fun `every enum has model json's ids`() {
        val enums = doc("model.json").getValue("enums").jsonObject
        val ours: Map<String, List<String>> =
            mapOf(
                "algorithm" to PumpAlgorithm.entries.map { it.id },
                "automation" to Automation.entries.map { it.id },
                "delivery" to DeliveryKind.entries.map { it.id },
                "suspendWhy" to SuspendWhy.entries.map { it.id },
                "iobCounts" to IobCounts.entries.map { it.id },
                "part" to PartKind.entries.map { it.id },
                "siteLook" to SiteLook.entries.map { it.id },
                "partBy" to PartBy.entries.map { it.id },
                "mode" to ModeKind.entries.map { it.id },
                "modeBy" to ModeBy.entries.map { it.id },
                "bolusPhase" to BolusPhase.entries.map { it.id },
                "bolusEnd" to BolusEnd.entries.map { it.id },
                "mealSize" to MealSize.entries.map { it.id },
                "alarm" to AlarmKind.entries.map { it.id },
                "flow" to PumpFlow.entries.map { it.id },
                "override" to OverrideKind.entries.map { it.id },
                "level" to CareLevel.entries.map { it.id },
                "link" to PumpLink.entries.map { it.id },
                "rank" to PumpRank.entries.map { it.id },
            )
        assertEquals(enums.keys, ours.keys)
        for ((k, ids) in ours) {
            val want =
                enums
                    .getValue(k)
                    .jsonObject
                    .getValue("values")
                    .jsonArray
                    .map { it.jsonPrimitive.content }
            assertEquals(k, want, ids)
        }
    }

    private fun rateCases(file: String) {
        val d = doc(file)
        val cases = d.cases()
        for (c in cases) {
            val name = c.name()
            val now = d.getValue("now").jsonPrimitive.long + (c.opt("at")?.jsonPrimitive?.long ?: 0L)
            val i = input(c, d.getValue("now").jsonPrimitive.long)
            val got =
                PumpRate.now(
                    now,
                    i.status,
                    i.modes,
                    i.slots,
                    i.intervals,
                    c.opt("windowMin")?.jsonPrimitive?.int ?: 30,
                    c.opt("corrections")?.jsonPrimitive?.boolean ?: true,
                    c.opt("bolusWindowMin")?.jsonPrimitive?.int,
                    c.opt("liveRate")?.jsonPrimitive?.boolean ?: false,
                )
            val e = c.getValue("expect").jsonObject
            near(name, e.d("uh"), got.uh)
            assertEquals(name, e.s("flow"), got.flow.id)
        }
        check(cases.isNotEmpty())
    }

    @Test
    fun `the rate`() = rateCases("cases/rate.json")

    @Test
    fun `holding and the flow`() = rateCases("cases/holding.json")

    @Test
    fun `her usual and the daily dose`() {
        val d = doc("cases/usual.json")
        val now = d.getValue("now").jsonPrimitive.long
        for (c in d.cases("usual")) {
            val i = input(c, now)
            val got =
                PumpUsual.uh(
                    now,
                    i.slots,
                    i.intervals,
                    c.opt("corrections")?.jsonPrimitive?.boolean ?: true,
                    c.opt("days")?.jsonPrimitive?.int ?: 7,
                )
            near(c.name(), c.d("expect"), got)
        }
        for (c in d.cases("daily")) {
            val i = input(c, now)
            val boluses =
                c.getValue("boluses").jsonArray.map {
                    now + it.jsonArray[0].jsonPrimitive.long * 60 to
                        it.jsonArray[1].jsonPrimitive.double
                }
            near(c.name(), c.d("expect"), PumpUsual.daily(now, i.slots, i.intervals, boluses))
        }
    }

    private fun local(
        s: String,
        zone: ZoneId,
    ): Long = LocalDateTime.parse(s).atZone(zone).toEpochSecond()

    @Test
    fun `her typical peak`() {
        val d = doc("cases/peak.json")
        val zone = ZoneId.of(d.s("tz"))
        val dayStart = d.getValue("dayStart").jsonPrimitive.int
        for (c in d.cases()) {
            val iob =
                c.getValue("iob").jsonArray.map {
                    IobPoint(local(it.jsonArray[0].jsonPrimitive.content, zone), it.jsonArray[1].jsonPrimitive.double)
                }
            near(
                c.name(),
                c.d("expect"),
                PumpPeak.typical(
                    iob,
                    local(c.s("now")!!, zone),
                    dayStart,
                    zone,
                    c.opt("days")?.jsonPrimitive?.int ?: 7,
                ),
            )
        }
    }

    @Test
    fun `the scale`() {
        for (c in doc("cases/scale.json").cases()) {
            val o = c.opt("scale")?.jsonObject
            val start = PumpScale()
            val s =
                PumpScale(
                    auto = o?.opt("auto")?.jsonPrimitive?.boolean ?: true,
                    colourTimes = o?.d("colourTimes") ?: start.colourTimes,
                    colourExtra = o?.d("colourExtra") ?: start.colourExtra,
                    tipTimes = o?.d("tipTimes") ?: start.tipTimes,
                    tipExtra = o?.d("tipExtra") ?: start.tipExtra,
                )
            val e = c.getValue("expect").jsonObject
            near(c.name(), e.d("colour"), s.colour(c.d("typical")!!))
            near(c.name(), e.d("tip"), s.tip(c.d("usual")))
        }
    }

    @Test
    fun `set days`() {
        val d = doc("cases/days.json")
        for (c in d.cases()) {
            val zone = ZoneId.of(c.s("tz") ?: d.s("tz"))
            val dayStart = (c.opt("dayStart") ?: d.getValue("dayStart")).jsonPrimitive.int
            val left =
                PumpDays.left(
                    local(c.s("start")!!, zone),
                    c.getValue("lifeDays").jsonPrimitive.int,
                    local(c.s("now")!!, zone),
                    dayStart,
                    zone,
                )
            val e = c.getValue("expect").jsonObject
            assertEquals(c.name(), e.getValue("left").jsonPrimitive.int, left)
            assertEquals(c.name(), e.s("text"), PumpDays.text(left))
            assertEquals(c.name(), e.s("level"), PumpDays.level(left).id)
        }
    }

    @Test
    fun `set and sensor due the same day`() {
        val d = doc("cases/days.json")
        val zone = ZoneId.of(d.s("tz"))
        val dayStart = d.getValue("dayStart").jsonPrimitive.int
        for (c in d.getValue("sameDay").jsonArray.map { it.jsonObject }) {
            val got =
                PumpDays.sameDay(
                    local(c.s("start")!!, zone),
                    c.getValue("lifeDays").jsonPrimitive.int,
                    c.text("sensorEnd")?.let { local(it, zone) },
                    local(c.s("now")!!, zone),
                    dayStart,
                    zone,
                )
            assertEquals(
                c.name(),
                c.text("expect")?.let {
                    java.time.LocalDate
                        .parse(it)
                        .toEpochDay()
                },
                got,
            )
        }
    }

    /** The generated catalogue is the contract's (tools/looks/gen.py), and every set has a drawing. */
    @Test
    fun `the set catalogue`() {
        val catalog = doc("sets.json")
        val sets =
            catalog.getValue("sets").jsonArray.map { it.jsonObject }.map { s ->
                CatalogSet(
                    s.s("id")!!,
                    s.s("brand")!!,
                    s.s("name")!!,
                    s.getValue("days").jsonPrimitive.int,
                    SetKind.entries.first { it.name.equals(s.s("kind"), ignoreCase = true) },
                    s.s("look")!!,
                    s.getValue("pumps").jsonArray.map { it.jsonPrimitive.content },
                    SetStatus.entries.first { it.name.equals(s.s("status"), ignoreCase = true) },
                )
            }
        assertEquals(sets, SetCatalog.SETS)
        assertEquals(catalog.getValue("pumps").jsonArray.associate { it.jsonObject.s("id") to it.jsonObject.s("name") }, SetCatalog.PUMPS)
        assertEquals(catalog.getValue("customLooks").jsonArray.map { it.jsonPrimitive.content }, SetCatalog.CUSTOM_LOOKS)
    }

    @Test
    fun `the day a set is due`() {
        val d = doc("cases/days.json")
        val zone = ZoneId.of(d.s("tz"))
        for (c in d.cases("due")) {
            val got =
                PumpDays.due(
                    local(c.s("start")!!, zone),
                    c.getValue("lifeDays").jsonPrimitive.int,
                    d.getValue("dayStart").jsonPrimitive.int,
                    zone,
                )
            assertEquals(
                c.name(),
                c.s("expect"),
                java.time.LocalDate
                    .ofEpochDay(got)
                    .toString(),
            )
        }
    }

    @Test
    fun `the quick actions dialog's Set side`() {
        val d = doc("cases/sets.json")
        for (c in d.cases("correct")) {
            val entries =
                c.getValue("entries").jsonArray.map { it.jsonObject }.map { e ->
                    SiteEntry(
                        e.getValue("t").jsonPrimitive.long,
                        deleted = e.opt("deleted")?.jsonPrimitive?.boolean ?: false,
                        logged = e.getValue("logged").jsonPrimitive.long,
                    )
                }
            val want =
                c
                    .opt("expect")
                    ?.jsonPrimitive
                    ?.int
                    ?.let(entries::get)
            assertEquals(c.name(), want, PumpSets.correct(entries, c.getValue("now").jsonPrimitive.long))
        }
        for (c in d.cases("opens")) {
            fun on(key: String) = c.getValue(key).jsonPrimitive.boolean
            val got = PumpSets.opens(on("refill"), on("correcting"), on("low"), on("ringing"), on("treatment"))
            assertEquals(c.name(), c.s("expect"), got.id)
        }
        for (c in d.cases("word")) {
            val look = c.s("look")?.let(SiteLook::of)
            assertEquals(c.name(), c.s("expect"), PumpSets.word(c.s("model"), look).id)
        }
    }

    @Test
    fun `the set`() {
        val d = doc("cases/sets.json")

        fun JsonObject.ids(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

        fun JsonObject.mine() =
            SetConfig(
                getValue("mine").jsonArray.map { it.jsonObject }.map {
                    MySet(it.s("id")!!, it.getValue("days").jsonPrimitive.int, it.text("name"), it.text("look"))
                },
            )

        fun JsonObject.entries() =
            getValue("entries").jsonArray.map { it.jsonObject }.map { e ->
                SiteEntry(
                    e.getValue("t").jsonPrimitive.long,
                    e.s("type"),
                    e.opt("days")?.jsonPrimitive?.int,
                    e.text("by")?.let(PartBy::of) ?: PartBy.Person,
                    e.opt("deleted")?.jsonPrimitive?.boolean ?: false,
                )
            }
        for (c in d.cases("forPump")) assertEquals(c.name(), c.ids("expect"), PumpSets.forPump(c.s("model")).map { it.id })
        for (c in d.cases("brands")) {
            val want = c.getValue("expect").jsonObject.map { (k, v) -> k to v.jsonPrimitive.int }
            assertEquals(c.name(), want, PumpSets.brands(c.s("model")).map { (k, v) -> k to v.size })
        }
        for (c in d.cases("search")) assertEquals(c.name(), c.ids("expect"), PumpSets.search(c.s("text")!!).map { it.id })
        for (c in d.cases("choice")) {
            val want = c.getValue("expect").jsonObject
            val got = PumpSets.choice(c.mine(), c.entries())
            assertEquals(c.name(), want.ids("types"), got.types)
            assertEquals(c.name(), want.opt("next")?.jsonPrimitive?.content, got.next)
            assertEquals(c.name(), want.opt("days")?.jsonPrimitive?.int, got.days(got.next))
        }
        for (c in d.cases("site")) {
            val parts =
                c.getValue("parts").jsonArray.map { it.jsonObject }.map { p ->
                    PumpPart(
                        PartKind.Site,
                        SiteLook.of(p.s("look")),
                        p.s("type"),
                        p.opt("lifeDays")?.jsonPrimitive?.int,
                        p.getValue("start").jsonPrimitive.long,
                        PartBy.of(p.s("by"))!!,
                    )
                }
            val now = c.getValue("now").jsonPrimitive.long
            val got = PumpSets.site(parts, c.entries(), now, c.mine())
            val want =
                c.opt("expect")?.jsonObject?.let { e ->
                    PumpPart(
                        PartKind.Site,
                        SiteLook.of(e.s("look")),
                        e.s("type"),
                        e.opt("lifeDays")?.jsonPrimitive?.int,
                        e.getValue("start").jsonPrimitive.long,
                        PartBy.of(e.s("by"))!!,
                    )
                }
            assertEquals(c.name(), want, got)
            // a follower has no list of hers: from the part as it is told, the same set and the same days
            if (want != null && parts.any { it.start == want.start }) {
                val told = PumpSets.told(parts, c.entries(), now, c.mine())
                assertEquals("told: " + c.name(), want, PumpSets.site(told, c.entries(), now))
            }
        }
        for (c in d.cases("refill")) {
            val got =
                PumpSets.refillAsk(
                    c.getValue("now").jsonPrimitive.long,
                    c.getValue("refill").jsonPrimitive.long,
                    c.opt("site")?.jsonPrimitive?.long,
                    c.opt("asked")?.jsonPrimitive?.long,
                )
            assertEquals(c.name(), c.getValue("expect").jsonPrimitive.boolean, got)
        }
        for (c in d.cases("first")) {
            assertEquals(
                c.name(),
                c.s("expect"),
                PumpSets.first(c.opt("typeDays")?.jsonPrimitive?.int, c.opt("left")?.jsonPrimitive?.int).id,
            )
        }
        for (c in d.cases(
            "jump",
        )) {
            assertEquals(c.name(), c.getValue("expect").jsonPrimitive.boolean, PumpSets.jumped(c.d("before"), c.d("after")))
        }
    }

    /** The card's English duration words (values/strings.xml), as the sensor badge writes a time left. */
    private val words = DurationWords("%1\$dm", "%1\$dh", "%1\$dh %2\$dm", "%1\$dd", "%1\$d min", "%1\$d h", "%1\$d h %2\$d min")

    private fun checkLeft(
        name: String,
        e: JsonObject?,
        got: Long?,
    ) {
        if (e == null) {
            assertNull(name, got)
            return
        }
        assertEquals(name, e.getValue("s").jsonPrimitive.long, requireNotNull(got) { name })
        assertEquals(name, e.s("text"), Durations.whole(got / 60, words))
    }

    @Test
    fun `time left`() {
        val d = doc("cases/timeleft.json")
        val now = d.getValue("now").jsonPrimitive.long
        for (c in d.cases("insulin")) {
            val own = c.d("ownEnd")?.let { now + Math.round(it * 3600) }
            checkLeft(c.name(), c.opt("expect")?.jsonObject, PumpTimeLeft.insulin(c.d("units"), c.d("daily"), own, now))
        }
        for (c in d.cases("battery")) {
            val readings =
                c.getValue("readings").jsonArray.map {
                    now + Math.round(it.jsonArray[0].jsonPrimitive.double * 3600) to
                        it.jsonArray[1].jsonPrimitive.double
                }
            val charging = c.opt("charging")?.jsonPrimitive?.boolean ?: false
            checkLeft(c.name(), c.opt("expect")?.jsonObject, PumpTimeLeft.battery(readings, now, charging, c.d("typicalH")))
        }
    }

    @Test
    fun amounts() {
        val en = Locale.ENGLISH
        val es = Locale.forLanguageTag("es")
        for (c in doc("cases/amounts.json").cases()) {
            val a = c.d("a")!!
            val name = c.name()
            when (c.s("k")) {
                "iob" -> {
                    assertEquals(name, c.s("n"), PumpAmount.number(a))
                    assertEquals(name, c.s("en"), PumpAmount.units(a, en))
                    assertEquals(name, c.s("es"), PumpAmount.units(a, es))
                }

                "rate" -> {
                    assertEquals(name, c.s("n"), PumpAmount.number(a))
                    assertEquals(name, c.s("en"), PumpAmount.rate(a, en))
                    assertEquals(name, c.s("es"), PumpAmount.rate(a, es))
                    assertEquals(name, c.s("short"), PumpAmount.rate(a, en, short = true))
                }

                "dose" -> {
                    assertEquals(name, c.s("n"), AmountText.exact(a))
                    assertEquals(name, c.s("en"), AmountText.units(a, en))
                    assertEquals(name, c.s("es"), AmountText.units(a, es))
                }

                else -> {
                    error("unknown kind in $name")
                }
            }
        }
    }

    @Test
    fun overrides() {
        val d = doc("cases/overrides.json")
        val now = d.getValue("now").jsonPrimitive.long
        for (c in d.cases()) {
            val i = input(c, now)
            val treatment =
                c.opt("treatment")?.jsonArray?.let {
                    PumpOverride(OverrideKind.Treatment, now + it[0].jsonPrimitive.long * 60, now + it[1].jsonPrimitive.long * 60)
                }
            val got = PumpOverrides.active(now, i.status, i.modes, treatment)
            val want =
                c.getValue("expect").jsonArray.map {
                    val o = it.jsonObject
                    PumpOverride(OverrideKind.of(o.s("kind"))!!, o.min("since", now), o.min("end", now))
                }
            assertEquals(c.name(), want, got)
        }
    }

    @Test
    fun `reading traps`() {
        val d = doc("cases/delivery.json")
        val now = d.getValue("now").jsonPrimitive.long
        for (c in d.cases()) {
            val records =
                c.getValue("records").jsonArray.map {
                    val o = it.jsonObject
                    TempRecord(
                        o.min("t", now)!!,
                        o.d("duration")!!,
                        o.d("absolute"),
                        o.d("percent"),
                        o.opt("suspend")?.jsonPrimitive?.boolean ?: false,
                    )
                }
            val got = PumpDelivery.fromTemps(records, c.d("scheduled"), now)
            val want = c.getValue("expect").jsonArray.map { it.jsonArray }
            assertEquals(c.name(), want.size, got.size)
            for ((w, g) in want.zip(got)) {
                fun at(n: Int): JsonElement? = (w as JsonArray)[n].takeIf { it != JsonNull }
                assertEquals(c.name(), at(0)!!.jsonPrimitive.content, g.kind.id)
                assertEquals(c.name(), now + at(1)!!.jsonPrimitive.long * 60, g.start)
                assertEquals(c.name(), at(2)?.let { now + it.jsonPrimitive.long * 60 }, g.end)
                near(c.name(), at(3)?.jsonPrimitive?.double, g.rate)
                near(c.name(), at(4)?.jsonPrimitive?.double, g.percent)
                assertEquals(c.name(), at(5)?.jsonPrimitive?.content, g.why?.id)
            }
        }
    }
}
