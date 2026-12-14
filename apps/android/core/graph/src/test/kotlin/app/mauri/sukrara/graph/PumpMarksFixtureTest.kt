// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.MealSize
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/**
 * The pump's marks on the treatment row against contracts/graph/pump/marks.json (the Mac's PumpMarksFixtureTests runs
 * the same file): each alarm kind's icon and their rank, the status's entries (the ball pile, a meal's level), the
 * alarms drawn, carbs riding on a bolus, an entry's own words, and the icons' place on a plot.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpMarksFixtureTest {
    private val root = Fixtures.read("pump/marks.json")
    private val now = 1_800_000_000L

    private fun list(key: String) = root[key]!!.jsonArray.map { it.jsonObject }

    private fun icon(id: String?) = AlarmIcon.entries.first { it.id == id }

    @Test
    fun iconsAndRank() {
        assertEquals(PumpMarks.RIDE_S, root["rideS"].long())
        assertEquals(PumpMarks.ICON_DP, root["iconDp"].double()!!.toFloat())
        val icons = root["icons"]!!.jsonObject
        assertEquals(AlarmKind.entries.map { it.id }.toSet(), icons.keys)
        for ((k, v) in icons) assertEquals(k, v.str(), AlarmKind.of(k)?.let { AlarmIcon.of(it) }?.id)
        assertEquals(root["rank"]!!.jsonArray.map { it.str() }, AlarmIcon.entries.sortedByDescending { it.rank }.map { it.id })
    }

    @Test
    fun entries() {
        for (c in list("entries")) {
            val b = c["bolus"]?.takeIf { it !is JsonNull }?.jsonObject
            val bolus =
                b?.let {
                    PumpBolus(
                        BolusPhase.entries.first { p -> p.id == it["phase"].str() },
                        it["delivered"].double(),
                        it["programmed"].double(),
                        estimated = it["estimated"].bool() ?: false,
                        ended = BolusEnd.of(it["ended"].str()),
                        t = now + it["t"].long()!!,
                        meal = MealSize.of(it["meal"].str()),
                    )
                }
            val boluses =
                c["boluses"]?.jsonArray.orEmpty().map { e ->
                    val r = e.jsonArray
                    PumpBolusDetail(
                        r[0].str()!!,
                        now + r[1].long()!!,
                        r[2].str(),
                        programmed = r[3].double(),
                        delivered = r[4].double(),
                        unconfirmed = r[5].bool()!!,
                    )
                }
            val got = PumpMarks.entries(PumpStatus(now, bolus = bolus), boluses).map { listOf(it.look.id, it.t - now, it.units) }
            val want = c["expect"]!!.jsonArray.map { e -> e.jsonArray.let { listOf(it[0].str(), it[1].long(), it[2].double()) } }
            assertEquals(c["name"].str(), want, got)
        }
    }

    private fun alarm(e: JsonArray) = PumpAlarm(AlarmKind.of(e[0].str())!!, e[0].str(), now + e[1].long()!!)

    @Test
    fun alarms() {
        for (c in list("alarms")) {
            val status = c["status"]?.takeIf { it !is JsonNull }?.jsonArray?.let(::alarm)
            val got = PumpMarks.alarms(c["alarms"]!!.jsonArray.map { alarm(it.jsonArray) }, status)
            val want = c["expect"]!!.jsonArray.map { e -> e.jsonArray.let { ChartAlarm(now + it[0].long()!!, icon(it[1].str())) } }
            assertEquals(c["name"].str(), want, got)
        }
    }

    private fun mark(o: JsonObject): Treatment {
        val at = Instant.ofEpochSecond(now + o["t"].long()!!)
        return Treatment(
            id = o["id"].str()!!,
            kind = TreatmentKind.entries.first { it.id == o["k"].str() },
            amount = 1.0,
            at = at,
            modifiedAt = at,
            origin = TreatmentOrigin.Phone,
        )
    }

    @Test
    fun rides() {
        for (c in list("rides")) {
            val marks = c["marks"]!!.jsonArray.map { it.jsonObject }
            val looks = marks.mapNotNull { o -> o["look"].str()?.let { o["id"].str()!! to MarkLook.of(it)!! } }.toMap()
            val list = marks.map(::mark)
            val got = list.filter { PumpMarks.rides(it, list, looks) }.map { it.id }
            assertEquals(c["name"].str(), c["expect"]!!.jsonArray.map { it.str() }, got)
        }
    }

    @Test
    fun text() {
        val words = mapOf("en" to Scenes.words(), "es" to Scenes.words(Locale.forLanguageTag("es")))
        for (c in list("text")) {
            val look = MarkLook.of(c["look"].str())!!
            val at = Instant.ofEpochSecond(now)
            val tr =
                Treatment(
                    "e",
                    if (look.kind == "rapid") TreatmentKind.RapidInsulin else TreatmentKind.Carbs,
                    c["units"].double() ?: 0.0,
                    at,
                    modifiedAt = at,
                    origin = TreatmentOrigin.Phone,
                )
            assertEquals(c.toString(), c["expect"].str(), TreatmentMarks.own(tr, look, words.getValue(c["locale"].str()!!)))
        }
    }

    @Test
    fun place() {
        val plot = root["plot"]!!.jsonObject
        val left = plot["left"].double()!!.toFloat()
        val right = plot["right"].double()!!.toFloat()
        val from = plot["from"].long()!!
        val end = plot["end"].long()!!

        fun x(t: Long) = left + (t - from).toFloat() / (end - from) * (right - left)
        val cases = list("place")
        assertTrue(cases.size >= 6)
        for (c in cases) {
            val alarms = c["alarms"]!!.jsonArray.map { e -> e.jsonArray.let { ChartAlarm(it[0].long()!!, icon(it[1].str())) } }
            val got = PumpMarks.place(alarms, ::x, left, right, c["avoid"]!!.jsonArray.map { x(it.long()!!) }, 1f)
            val want = c["expect"]!!.jsonArray.map { it.jsonArray }
            val ok =
                want.size == got.size &&
                    want.zip(got).all { (w, g) -> abs(w[0].double()!! - g.x) <= 0.5 && w[1].str() == g.icon.id }
            assertTrue("${c["name"].str()}: want $want got $got", ok)
        }
    }
}
