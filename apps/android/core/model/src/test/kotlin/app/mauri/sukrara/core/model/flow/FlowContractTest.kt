// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.flow

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * [FlowMap] against every case of contracts/sources/flow.json and [FlowLayout] against flow-layout.json (the Mac runs
 * the same: FlowContractTests). With FLOW_WRITE=1 it writes what they draw now into both files instead.
 */
class FlowContractTest {
    private val write = System.getenv("FLOW_WRITE") == "1"
    private val file = Contracts.file("sources/flow.json")
    private val layoutFile = File(file.parentFile, "flow-layout.json")
    private val doc = Json.parseToJsonElement(file.readText()).jsonObject
    private val cases = doc.getValue("cases").jsonArray.map { it.jsonObject }

    @Test
    fun `the drops keep the contract's beat`() {
        val beat = doc.getValue("beat").jsonObject
        assertEquals(beat.text("every"), FlowBeat.EVERY_MS.toString())
        assertEquals(beat.text("rest"), FlowBeat.REST_MS.toString())
        // short runs leave together, whatever their length; a long one still rests
        assertEquals(FlowBeat.EVERY_MS - 400, FlowBeat.rest(400f))
        assertEquals(FlowBeat.EVERY_MS - 1700, FlowBeat.rest(1700f))
        assertEquals(FlowBeat.REST_MS, FlowBeat.rest(6000f))
    }

    @Test
    fun `every state gives the stops, ways and sentences the contract expects`() {
        if (write) {
            writeMap()
            return
        }
        for (c in cases) {
            val name = c.text("name")
            val got = picture(c)
            assertEquals("$name: stops", c.strings("stops"), got.stops.map(::stop))
            assertEquals("$name: ways", c.strings("ways"), got.ways.map { way(got, it) })
            assertEquals(
                "$name: says",
                c.getValue("says").jsonArray.map { s ->
                    s.jsonArray.map { it.jsonPrimitive.content }
                },
                got.says.map(::said),
            )
        }
        assertTrue("cases ran", cases.size > 80)
    }

    /** What no drawing may say, whatever the state: more than the cases, every mix of what the hub can answer. */
    @Test
    fun `no state draws something untrue`() {
        var seen = 0
        for (s in everyState()) {
            val p = FlowMap.of(s)
            seen++
            val whole = p.ways.filter { it.now == FlowNow.Works && !p.faint(it) }
            // a pump not known to be this person's never reaches Sukrara
            if (FlowMap.held(s) && s.source != FlowSource.MiniMed && s.pump != FlowPump.Sukrara) {
                val from = mutableSetOf(FlowPlace.Pump)
                repeat(p.stops.size) { for (w in whole) if (w.from in from && w.to != FlowPlace.Sukrara) from += w.to }
                assertTrue("$s: a held pump arrives", whole.none { it.to == FlowPlace.Sukrara && it.from in from })
            }
            // a link that doesn't work isn't drawn as if it did
            for ((link, now) in s.links) {
                if (now == FlowNow.Works) continue
                val into = p.ways.count { it.now == now }
                val there = link in shownLinks(s)
                if (there) assertTrue("$s: $link is $now, the map doesn't say it", into > 0)
            }
            // what isn't set up is never whole, and nothing of the clinic without it or after a no
            for (w in p.ways.filter { it.from == FlowPlace.Sukrara }) {
                assertEquals("$s: ${w.to}", s.clinic.sends.none { it.place == w.to }, w.now == FlowNow.Offered)
                assertTrue("$s: the person said no", w.now != FlowNow.Offered || s.clinic.suggest)
                assertTrue("$s: a Mac sends nothing", s.device == FlowDevice.Phone)
            }
            // grey = no way; every other stop has one
            for (stop in p.stops.filter { it.place != FlowPlace.Sukrara }) {
                val joined = p.ways.any { it.from == stop.place || it.to == stop.place }
                assertEquals("$s: ${stop.place}", joined, !stop.grey || stop.offer.isNotEmpty())
            }
            assertTrue("$s: nothing is said", p.says.isNotEmpty())
        }
        assertTrue("$seen states", seen > 5_000)
    }

    @Test
    fun `the layout puts every case where the contract says`() {
        if (write) {
            writeLayout()
            return
        }
        val expected = Json.parseToJsonElement(layoutFile.readText()).jsonObject
        val rows = expected.getValue("cases").jsonArray.map { it.jsonObject }
        for (row in rows) {
            val got = layout(row)
            near("${row.text("case")} ${row["width"]} ${row["text"]} ${row["lang"]}", row.getValue("expect"), got)
        }
        assertEquals("every layout ran", layouts().size, rows.size)
    }

    /** Nothing leaves the card, touches another circle or runs over a name, at any width and text size. */
    @Test
    fun `every map fits from 320 to 600 dp and from 1x to 2x`() {
        val wrong = sortedSetOf<String>()

        fun check(
            what: String,
            ok: Boolean,
        ) {
            if (!ok) wrong += what
        }
        for (c in cases) {
            val p = picture(c)
            for (lang in listOf("en", "es")) {
                for (text in listOf(1.0, 1.15, 1.3, 1.5, 1.8, 2.0)) {
                    for (width in listOf(272.0, 296.0, 312.0, 344.0, 364.0, 432.0, 552.0)) {
                        val ink = ink(text)
                        val plan = FlowLayout.of(p, width, ink) { word(lang, it) }
                        val where = "${c.text("name")} $lang ${text}x $width dp"
                        for (s in plan.spots) {
                            check(
                                "$where: ${s.stop.place} is off the card",
                                s.at.x - s.radius >= 0 && s.at.x + s.radius <= width && s.at.y - s.radius >= 0 &&
                                    s.at.y + s.radius <= plan.height,
                            )
                            for (o in plan.spots) {
                                if (o !==
                                    s
                                ) {
                                    check("$where: ${s.stop.place} on ${o.stop.place}", (s.at - o.at).length >= s.radius + o.radius)
                                }
                            }
                        }
                        for (t in plan.texts) {
                            val w = ink.width(t.text) * plan.textScale
                            val left = if (t.start) t.x else t.x - w / 2
                            check(
                                "$where: \"${t.text}\" is off the card",
                                left >= -0.5 && left + w <= width + 0.5 && t.y >= 0 && t.y + plan.lineHeight <= plan.height,
                            )
                            for (o in plan.texts) {
                                if (o === t || o.place == t.place) continue
                                val ow = ink.width(o.text) * plan.textScale
                                val ol = if (o.start) o.x else o.x - ow / 2
                                val apart =
                                    left + w <= ol + 0.5 || ol + ow <= left + 0.5 || t.y + plan.lineHeight <= o.y + 0.5 ||
                                        o.y + plan.lineHeight <= t.y + 0.5
                                check("$where: \"${t.text}\" over \"${o.text}\"", apart)
                            }
                            for (s in plan.spots) {
                                val hit =
                                    s.at.x + s.radius > left + 1 && s.at.x - s.radius < left + w - 1 && s.at.y + s.radius > t.y + 1 &&
                                        s.at.y - s.radius < t.y + plan.lineHeight - 1
                                check("$where: \"${t.text}\" on ${s.stop.place}", !hit)
                            }
                        }
                        for (k in plan.tracks) {
                            if (!k.faint && (k.way.now == FlowNow.Broken || k.way.now == FlowNow.Held)) {
                                val c = k.points[k.cut]
                                for (t in plan.texts) {
                                    val w = ink.width(t.text) * plan.textScale
                                    val left = if (t.start) t.x else t.x - w / 2
                                    val r = k.disc / 2
                                    val on = c.x + r > left && c.x - r < left + w && c.y + r > t.y && c.y - r < t.y + plan.lineHeight
                                    check("$where: the disc of ${k.way.from} > ${k.way.to} on \"${t.text}\"", !on)
                                }
                            }
                            check("$where: ${k.way} is ${k.length} long", k.length >= 5)
                            for (s in plan.spots) {
                                val touches = k.points.any { (it - s.at).length < s.radius + 1 }
                                check("$where: ${k.way.from} > ${k.way.to} runs over ${s.stop.place}", !touches)
                            }
                        }
                    }
                }
            }
        }
        assertTrue("${wrong.size}:\n${wrong.joinToString("\n")}", wrong.isEmpty())
    }

    /** On every map and at every width: the internet slower than what is nearby, one phone faster than both. */
    @Test
    fun `a drop's speed says how it goes`() {
        val pace = doc.getValue("pace").jsonObject
        for (v in FlowVia.entries) assertEquals(v.id, pace.getValue(v.id).jsonPrimitive.double, FlowBeat.pace(v), 0.0)
        assertEquals(pace.getValue("shortest").jsonPrimitive.double, FlowBeat.SHORTEST_MS, 0.0)
        assertEquals(pace.getValue("longest").jsonPrimitive.double, FlowBeat.LONGEST_MS, 0.0)
        var longest = 0.0 to ""
        var together = 0.0 to ""
        for (c in cases) {
            for (width in listOf(272.0, 312.0, 344.0, 552.0, 900.0)) {
                val plan = FlowLayout.of(picture(c), width, ink(1.0)) { word("en", it) }
                val runs = plan.runs()
                val where = "${c.text("name")} $width"
                runs.maxOfOrNull { it.end }?.let { if (it > longest.first) longest = it to where }
                // the maps that share a page: the sections of the lists
                if (c["list"] != null) runs.maxOfOrNull { it.end }?.let { if (it > together.first) together = it to where }

                fun speeds(vararg via: FlowVia) =
                    runs.filter { plan.tracks[it.track].way.via in via }.map {
                        val t = plan.tracks[it.track]
                        t.length * it.until / t.points.lastIndex / (it.end - it.start)
                    }
                val slow = speeds(FlowVia.Internet, FlowVia.Either)
                val near = speeds(FlowVia.Bluetooth, FlowVia.Network)
                val fast = speeds(FlowVia.Phone)
                val said = "$where: $slow $near $fast"
                // whatever the ways' lengths: the slowest of a kind is faster than the fastest of the next
                assertTrue(said, (slow.maxOrNull() ?: 0.0) < (near.minOrNull() ?: 1.0))
                assertTrue(said, (near.maxOrNull() ?: 0.0) < (fast.minOrNull() ?: 1.0))
                assertTrue(said, (slow.maxOrNull() ?: 0.0) * 2 < (fast.minOrNull() ?: 1.0))
            }
        }
        // the maps of one page fit the beat with its rest, so they leave together; the longest of all takes little more
        assertTrue("$together", together.first + 320 <= FlowBeat.EVERY_MS - FlowBeat.REST_MS)
        assertTrue("$longest", longest.first + 320 <= 6_500)
    }

    /** One reading goes the whole way: no way starts before it has come out of the stop it goes into, and a fork's start together. */
    @Test
    fun `the drop goes through every stop`() {
        for (c in cases) {
            for (width in listOf(272.0, 344.0, 552.0)) {
                val plan = FlowLayout.of(picture(c), width, ink(1.0)) { word("en", it) }
                val runs = plan.runs()

                fun way(r: FlowRun) = plan.tracks[r.track].way
                for ((from, out) in runs.groupBy { way(it).from }) {
                    val where = "${c.text("name")} $width: ${from.id}"
                    assertEquals(where, 1, out.map { it.start }.distinct().size)
                    val into = runs.filter { way(it).to == from && way(it).now == FlowNow.Works }
                    if (into.isEmpty()) {
                        assertEquals(where, 0.0, out[0].start, 0.0)
                        continue
                    }
                    val spot = plan.spots.first { it.stop.place == from }
                    val paces = out.map { FlowBeat.pace(way(it).via) }.average()
                    val first =
                        into.minOf {
                            val t = plan.tracks[it.track]
                            it.end + (spot.at - t.points.last()).length * (FlowBeat.pace(t.way.via) + paces)
                        }
                    assertEquals(where, first, out[0].start, 0.001)
                    // seen as a passage: neither a jump nor a stop
                    assertTrue("$where: ${out[0].start - into.minOf { it.end }}", out[0].start - into.minOf { it.end } in 100.0..900.0)
                }
            }
        }
        // MiniMed 780G: Bluetooth to Bluetooth is crossed at 8 ms a dp, Bluetooth to a phone's app and the internet at 9
        val plan = FlowLayout.of(picture(cases.first { it.text("name") == "MiniMed 780G" }), 312.0, ink(1.0)) { word("en", it) }
        val runs = plan.runs().associateBy { plan.tracks[it.track].way.let { w -> w.from to w.to } }
        val pump = runs.getValue(FlowPlace.Sensor to FlowPlace.Pump)
        val phone = runs.getValue(FlowPlace.Pump to FlowPlace.MiniMed)
        assertEquals(8 * 38.6, phone.start - pump.end, 3.0)
        for (to in listOf(FlowPlace.Sukrara, FlowPlace.CareLink)) {
            assertEquals(9 * 38.7, runs.getValue(FlowPlace.MiniMed to to).start - phone.end, 4.0)
        }
        // the notification's reading is there long before CareLink's
        assertTrue(
            runs.getValue(FlowPlace.MiniMed to FlowPlace.Sukrara).end + 1_000 <
                runs.getValue(FlowPlace.CareLink to FlowPlace.Sukrara).end,
        )
    }

    @Test
    fun `the drop leaves every device and stops at a break`() {
        fun runs(name: String): List<String> {
            val plan = FlowLayout.of(picture(cases.first { it.text("name") == name }), 344.0, ink(1.0)) { word("en", it) }
            return plan.runs().map { r ->
                plan.tracks[r.track].way.let { "${it.from.id} > ${it.to.id}" } +
                    if (r.until < plan.tracks[r.track].points.lastIndex) " stops" else ""
            }
        }
        assertEquals(
            listOf("sensor > dexcomApp", "sensor > sukrara", "sensor > pump", "pump > omnipod5", "omnipod5 > sukrara stops"),
            runs("Omnipod 5 + Dexcom G7: the notification isn't read"),
        )
        assertEquals(listOf("sensor > pump", "pump > miniMed stops"), runs("MiniMed 780G: the pump is out of the phone's reach"))
        assertEquals(emptyList<String>(), runs("Nothing connected yet"))
    }

    // MARK: reading the contract

    private fun picture(c: JsonObject): FlowPicture {
        val state = state(c["state"]?.jsonObject ?: JsonObject(emptyMap()))
        val list = c["list"]?.jsonPrimitive?.content ?: return FlowMap.of(state)
        return FlowMap.list(FlowList.entries.first { it.id == list }, state)
    }

    private fun state(o: JsonObject): FlowState {
        val none = FlowState()

        fun <T> one(
            key: String,
            of: Iterable<T>,
            id: (T) -> String,
        ): T? = o[key]?.jsonPrimitive?.content?.let { v -> of.first { id(it) == v } }
        val clinic = o["clinic"]?.jsonObject
        return FlowState(
            device = one("device", FlowDevice.entries) { it.id } ?: none.device,
            whose = one("whose", FlowWhose.entries) { it.id } ?: none.whose,
            name = o["name"]?.jsonPrimitive?.content,
            source = one("source", FlowSource.entries) { it.id },
            sensor = one("sensor", FlowSensor.entries) { it.id },
            pump = one("pump", FlowPump.entries) { it.id },
            pumpHeld = o["pumpHeld"]?.jsonPrimitive?.boolean ?: false,
            pumpSaid = o["pumpSaid"]?.jsonPrimitive?.boolean ?: false,
            links =
                o["links"]?.jsonObject.orEmpty().entries.associate { (k, v) ->
                    FlowLink.entries.first { it.id == k } to FlowNow.of(v.jsonPrimitive.content)
                },
            notification = o["notification"]?.jsonPrimitive?.boolean ?: true,
            careLink = o["careLink"]?.jsonPrimitive?.boolean ?: true,
            looper = o["looper"]?.jsonPrimitive?.content,
            otherSource = one("otherSource", FlowSource.entries) { it.id },
            clinic =
                FlowClinic(
                    sends =
                        clinic?.get("sends")?.jsonArray.orEmpty().map { it.jsonObject }.map { s ->
                            FlowSend(
                                FlowPlace.of(s.text("place")),
                                s["glucose"]?.jsonPrimitive?.boolean ?: true,
                                s["now"]?.jsonPrimitive?.content?.let(FlowNow::of) ?: FlowNow.Works,
                            )
                        },
                    suggest = clinic?.get("suggest")?.jsonPrimitive?.boolean ?: false,
                ),
        )
    }

    private fun name(n: FlowName) = n.word.id + (n.arg?.let { "($it)" } ?: "")

    private fun stop(s: FlowStop) =
        "${s.place.id}:${name(s.name)}" + (if (s.grey) " grey" else "") + (s.note?.let { " note=${it.id}" } ?: "") +
            if (s.offer.isEmpty()) "" else " offer=${s.offer.joinToString(",") { it.id }}"

    private fun way(
        p: FlowPicture,
        w: FlowWay,
    ) = "${w.from.id} > ${w.to.id} ${w.via.id} ${w.now.id}" + if (p.faint(w)) " faint" else ""

    private fun said(s: FlowSaid) = listOf(s.say.id) + s.args.map(::name)

    private fun word(
        lang: String,
        n: FlowName,
    ) = doc
        .getValue("words")
        .jsonObject
        .getValue(n.word.id)
        .jsonObject
        .text(lang)
        .replace("%1\$s", n.arg.orEmpty())

    /** Every mix the model takes, but for the clinic's and the links', which go one at a time. */
    private fun everyState(): Sequence<FlowState> =
        sequence {
            val clinics =
                listOf(
                    FlowClinic(),
                    FlowClinic(suggest = true),
                    FlowClinic(listOf(FlowSend(FlowPlace.LibreView))),
                    FlowClinic(listOf(FlowSend(FlowPlace.LibreView), FlowSend(FlowPlace.Tidepool, now = FlowNow.Broken)), suggest = true),
                )
            val links =
                listOf(emptyMap<FlowLink, FlowNow>()) +
                    FlowLink.entries.flatMap { l -> listOf(mapOf(l to FlowNow.Broken), mapOf(l to FlowNow.Waiting)) }
            for (device in FlowDevice.entries) {
                for (whose in if (device == FlowDevice.Mac) listOf(FlowWhose.Unsaid) else listOf(FlowWhose.Yours, FlowWhose.Theirs)) {
                    for (source in listOf(null) + FlowSource.entries) {
                        for (sensor in if (source == FlowSource.Sensor) FlowSensor.entries else listOf(null)) {
                            for (pump in listOf(null) + FlowPump.entries) {
                                for (held in listOf(false, true)) {
                                    for (clinic in clinics) {
                                        for (link in links) {
                                            yield(
                                                FlowState(device, whose, null, source, sensor, pump, held, link, clinic = clinic),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    /** The links the map of [s] has at all: a held pump's are behind the eye. */
    private fun shownLinks(s: FlowState): Set<FlowLink> =
        buildSet {
            val phone = s.device == FlowDevice.Phone && s.whose == FlowWhose.Yours
            when (s.source) {
                null -> Unit
                FlowSource.Sensor -> add(FlowLink.Sensor)
                FlowSource.PhoneApp, FlowSource.LanJuggluco -> add(FlowLink.Juggluco)
                FlowSource.DexcomApp -> add(FlowLink.DexcomApp)
                FlowSource.Nightscout, FlowSource.LibreLinkUp, FlowSource.DexcomShare -> addAll(listOf(FlowLink.Account, FlowLink.Upload))
                FlowSource.Sukrara -> addAll(listOf(FlowLink.Other, FlowLink.OtherSource))
                FlowSource.MiniMed -> addAll(listOfNotNull(FlowLink.Pump, FlowLink.CareLink, FlowLink.PumpApp.takeIf { phone }))
            }
            if (FlowMap.held(s) || s.source == FlowSource.MiniMed) return@buildSet
            when (s.pump) {
                FlowPump.Omnipod5, FlowPump.Aaps -> addAll(listOf(FlowLink.Pump, FlowLink.PumpApp))
                FlowPump.MiniMed -> addAll(listOfNotNull(FlowLink.Pump, FlowLink.CareLink, FlowLink.PumpApp.takeIf { phone }))
                FlowPump.Nightscout -> addAll(listOf(FlowLink.Account, FlowLink.Upload))
                else -> Unit
            }
        }

    // MARK: the layout's cases

    /** The contract's own letters, so both apps measure the same: no real font has the same widths on two systems. */
    private fun ink(text: Double) =
        object : FlowInk {
            override val lineHeight = 16 * text

            override fun width(text: String) =
                text.sumOf {
                    if (it in "iljtfI1.,'() ") {
                        3.6
                    } else if (it in "mwMW") {
                        10.2
                    } else {
                        6.8
                    }
                } * text()

            private fun text() = lineHeight / 16
        }

    private fun layouts(): List<JsonObject> =
        cases.flatMap { c ->
            val name = c.text("name")
            val at =
                listOf(Triple(312.0, 1.0, "en")) +
                    if (name in
                        WIDELY
                    ) {
                        listOf(
                            Triple(272.0, 1.0, "es"),
                            Triple(312.0, 2.0, "es"),
                            Triple(312.0, 1.3, "es"),
                            Triple(272.0, 1.3, "en"),
                            Triple(364.0, 1.15, "en"),
                            Triple(552.0, 1.0, "es"),
                            Triple(552.0, 2.0, "en"),
                        )
                    } else {
                        emptyList()
                    }
            at.map { (width, text, lang) ->
                JsonObject(
                    mapOf(
                        "case" to JsonPrimitive(name),
                        "width" to JsonPrimitive(width),
                        "text" to JsonPrimitive(text),
                        "lang" to JsonPrimitive(lang),
                    ),
                )
            }
        }

    private fun layout(row: JsonObject): JsonElement {
        val lang = row.text("lang")
        val plan =
            FlowLayout.of(
                picture(cases.first { it.text("name") == row.text("case") }),
                row.number("width"),
                ink(row.number("text")),
            ) { word(lang, it) }

        fun n(v: Double) = JsonPrimitive(String.format(Locale.ROOT, "%.1f", v).toDouble() + 0.0)

        fun p(v: FlowPoint) = listOf(n(v.x), n(v.y))
        return JsonObject(
            mapOf(
                "turned" to JsonPrimitive(plan.turned),
                "height" to n(plan.height),
                "scale" to JsonPrimitive(String.format(Locale.ROOT, "%.3f", plan.textScale).toDouble()),
                "stops" to JsonObject(plan.spots.associate { it.stop.place.id to JsonArray(p(it.at)) }),
                "texts" to JsonArray(plan.texts.map { t -> JsonArray(listOf(JsonPrimitive(t.text)) + p(FlowPoint(t.x, t.y))) }),
                // the start, the middle and the tip; the sign; the disc
                "ways" to
                    JsonArray(
                        plan.tracks.map { t ->
                            buildJsonArray {
                                for (k in listOf(
                                    0,
                                    t.points.size / 4,
                                    t.points.size / 2,
                                    t.points.size * 3 / 4,
                                    t.points.lastIndex,
                                )) {
                                    p(t.points[k]).forEach(::add)
                                }
                                t.sign?.let { p(it).forEach(::add) }
                                if (t.way.now == FlowNow.Broken ||
                                    t.way.now == FlowNow.Held
                                ) {
                                    (p(t.points[t.cut]) + n(t.disc)).forEach(::add)
                                }
                            }
                        },
                    ),
                "runs" to JsonArray(plan.runs().map { JsonArray(listOf(JsonPrimitive(it.track), n(it.start), n(it.end))) }),
            ),
        )
    }

    private fun near(
        where: String,
        want: JsonElement,
        got: JsonElement,
    ) {
        when (want) {
            is JsonObject -> {
                assertEquals(where, want.keys, got.jsonObject.keys)
                for ((k, v) in want) near("$where $k", v, got.jsonObject.getValue(k))
            }

            is JsonArray -> {
                assertEquals(where, want.size, got.jsonArray.size)
                want.forEachIndexed { i, v -> near("$where [$i]", v, got.jsonArray[i]) }
            }

            is JsonPrimitive -> {
                val a = want.contentOrNull?.toDoubleOrNull()
                val b = got.jsonPrimitive.contentOrNull?.toDoubleOrNull()
                if (a != null && b != null &&
                    !want.isString
                ) {
                    assertTrue("$where: $a, got $b", abs(a - b) <= 0.15)
                } else {
                    assertEquals(where, want, got)
                }
            }
        }
    }

    // MARK: writing it again

    private fun writeMap() {
        val out = StringBuilder("{\n")
        out.append(" \"_about\": [\n").append(doc.getValue("_about").jsonArray.joinToString(",\n") { "  $it" }).append("\n ],\n")
        for (k in listOf("words", "sentences")) {
            out.append(" \"$k\": {\n")
            out.append(
                doc
                    .getValue(
                        k,
                    ).jsonObject.entries
                    .joinToString(
                        ",\n",
                    ) { (id, v) -> "  ${JsonPrimitive(id)}: {\"en\": ${v.jsonObject["en"]}, \"es\": ${v.jsonObject["es"]}}" },
            )
            out.append("\n },\n")
        }
        out.append(" \"beat\": ${spaced(doc.getValue("beat"))},\n \"pace\": ${spaced(doc.getValue("pace"))},\n \"cases\": [\n")
        out.append(
            cases.joinToString(",\n") { c ->
                val p = picture(c)
                val head = listOf("name", "list", "state").mapNotNull { k -> c[k]?.let { "\"$k\": ${spaced(it)}" } }.joinToString(", ")
                "  {$head,\n   \"stops\": ${list(p.stops.map(::stop))},\n   \"ways\": ${list(p.ways.map { way(p, it) })},\n" +
                    "   \"says\": [${p.says.joinToString(", ") { list(said(it)) }}]}"
            },
        )
        out.append("\n ]\n}\n")
        file.writeText(out.toString())
    }

    private fun writeLayout() {
        val out = StringBuilder("{\n \"_about\": [\n")
        out.append(LAYOUT_ABOUT.joinToString(",\n") { "  ${JsonPrimitive(it)}" }).append("\n ],\n \"cases\": [\n")
        out.append(
            layouts().joinToString(",\n") { row ->
                val head = row.entries.joinToString(", ") { (k, v) -> "\"$k\": $v" }
                "  {$head,\n   \"expect\": ${spaced(layout(row))}}"
            },
        )
        out.append("\n ]\n}\n")
        layoutFile.writeText(out.toString())
    }

    private fun list(items: List<String>) = items.joinToString(", ", "[", "]") { JsonPrimitive(it).toString() }

    private fun spaced(e: JsonElement): String =
        when (e) {
            is JsonObject -> e.entries.joinToString(", ", "{", "}") { (k, v) -> "${JsonPrimitive(k)}: ${spaced(v)}" }
            is JsonArray -> e.joinToString(", ", "[", "]") { spaced(it) }
            else -> e.toString()
        }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

    private fun JsonObject.strings(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    private companion object {
        /** The shapes: one of each is laid out at every size. */
        val WIDELY =
            setOf(
                "MiniMed 780G",
                "Omnipod 5 + Dexcom G7",
                "AAPS + Juggluco",
                "AAPS + Dexcom G7: Tidepool set up",
                "Loop",
                "MiniMed 780G + a Libre 3",
                "Medtrum Nano + a Libre 3: nobody said whose it is",
                "Tandem + Dexcom G7",
                "Tandem + Dexcom G7: sensor lost",
                "Omnipod 5 + Dexcom Share",
                "Omnipod 5 + the Dexcom app's notification",
                "Tandem + Dexcom Share",
                "AAPS + Juggluco: AAPS silent",
                "Dexcom G7, no pump: Tidepool could be set up",
                "Libre 3, no pump: LibreView and Tidepool set up",
                "Someone else's, from their Sukrara",
            )

        val LAYOUT_ABOUT =
            listOf(
                "Where every stop, name, way and sign of the map stands (flow.json, #315): both apps lay it out with the same",
                "function, FlowLayout, so they draw the same. Android FlowContractTest, Mac FlowContractTests.",
                "'case' = a case of flow.json; 'width' = the card's inside, dp (pt on the Mac): 272 on a 320 dp phone, 312 on 360; 'text' = the text size; 'lang' = its",
                "words. Both tests measure with the same made-up letters at text 1: 3.6 for one of iljtfI1.,'() and the space,",
                "10.2 for one of mwMW, 6.8 for the rest; a line is 16 high.",
                "'expect': 'scale' = how much of its size the text has; 'stops' = the middle of each circle; 'texts' = each line with",
                "its middle (its start when turned or beside a circle) and its top; 'ways' = in flow.json's order, the points at 0,",
                "1/4, 1/2, 3/4 and the end, then the sign's middle when there is room for one, then the broken or held disc's middle",
                "and width; 'runs' = the drops: the way (counted from 0), when it starts and",
                "when it ends (ms). Within 0.15. Written by FlowContractTest with FLOW_WRITE=1.",
            )
    }
}
