// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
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
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The badge stack against contracts/graph/pump/badges.json (the Mac's PumpBadgesFixtureTests runs the same file):
 * parts → items, their order, texts (English and Spanish), colours, fills and spoken words; and the dent's cases of
 * contracts/graph/place/place.json.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpBadgesFixtureTest {
    private val en by lazy { Scenes.words() }
    private val es by lazy { Scenes.words(Locale.forLanguageTag("es")) }

    private fun part(o: JsonObject) =
        PumpCard.Part(
            kind = PartKind.of(o["kind"].str())!!,
            look = o["look"].str()?.let { id -> SiteLook.entries.first { it.id == id } },
            days = o["days"].long()?.toInt(),
            units = o["units"].double(),
            atLeast = o["atLeast"].double(),
            pct = o["pct"].double(),
            charging = o["charging"].bool() ?: false,
            leftS = o["leftS"].long(),
            alarm = o["alarm"].str()?.let { id -> CareLevel.entries.first { it.id == id } },
        )

    private fun items(
        c: JsonObject,
        w: CardWords,
    ): List<PumpBadges.Item> {
        val format = BadgeFormat.of(c["format"].str())
        val all = PumpBadges.items(c["parts"]!!.jsonArray.map { part(it.jsonObject) }, w, format, format)
        return c["room"].long()?.let { PumpBadges.pick(all, it.toInt()) } ?: all
    }

    @Test
    fun items() {
        val cases = Fixtures.read("pump/badges.json")["cases"]!!.jsonArray.map { it.jsonObject }
        assertTrue(cases.size >= 20)
        val fails = ArrayList<String>()
        for (c in cases) {
            val name = c["name"].str()
            val e = c["expect"]!!.jsonObject
            val a = items(c, en)
            val b = items(c, es)
            val want = e["items"]!!.jsonArray.map { it.jsonObject }
            val got =
                a.map {
                    listOf(it.kind.id, it.icon.id, it.text, it.level.id, it.charging, (it.fill * 100).roundToLong() / 100.0)
                }
            val exp =
                want.map {
                    listOf(
                        it["kind"].str(),
                        it["icon"].str(),
                        it["text"].str(),
                        it["level"].str(),
                        it["charging"].bool(),
                        it["fill"].double(),
                    )
                }
            val spoken = e["spoken"]!!.jsonObject
            val ok =
                got == exp && e["es"]!!.jsonArray.map { it.str() } == b.map { it.text } &&
                    spoken["en"]!!.jsonArray.map { it.str() } == a.map { it.spoken } &&
                    spoken["es"]!!.jsonArray.map { it.str() } == b.map { it.spoken }
            if (!ok) fails += "$name\n  want $e\n  got  $got ${b.map { it.text }} ${a.map { it.spoken }} ${b.map { it.spoken }}"
        }
        assertTrue("badge fixtures failed:\n" + fails.joinToString("\n"), fails.isEmpty())
    }

    /** place.json `dent`: the rows the bottom part holds, their tops, and where each dented layer starts again. */
    @Test
    fun dent() {
        val cases = Fixtures.read("place/place.json")["dent"]!!.jsonArray.map { it.jsonObject }
        assertTrue(cases.size >= 6)
        for (c in cases) {
            val name = c["name"].str()
            val h = c["chart"]!!.jsonObject["h"].double()!!.toFloat()
            val ts = GlucoseGraph.textScale(c["fontScale"].double()?.toFloat() ?: 1f)
            val band = PumpArea.fits(h, 1f, ts)
            val dent =
                PumpDent.of(
                    items(c, en),
                    0f,
                    h,
                    c["lane1"].double()?.toFloat() ?: 0f,
                    PumpArea.Strip().takeIf {
                        band
                    },
                    c["sensor"].str(),
                    1f,
                    ts,
                )
            val e = c["expect"]!!.jsonObject
            assertEquals(name, e["band"].bool(), band)
            assertEquals(name, e["room"].long()!!.toInt(), dent.room)
            val rows = e["rows"]!!.jsonArray.map { it.jsonArray }
            assertEquals(name, rows.size, dent.rows.size)
            for ((r, got) in rows.zip(dent.rows)) {
                assertEquals(name, r[0].str(), got.item.text)
                assertEquals(name, r[1].double()!!, got.y.toDouble(), 0.051)
            }
            val xs = e["x"]!!.jsonArray
            for ((k, got) in listOf(dent.bandX, dent.laneX, dent.hourX).withIndex()) {
                if (xs[k] is JsonNull) {
                    assertEquals("$name x$k", null, got)
                } else {
                    assertTrue("$name x$k: ${xs[k]} vs $got", got != null && abs(xs[k].double()!! - got) <= 0.051)
                }
            }
        }
    }

    /**
     * [PumpCard.parts] from the hub's state: the site's days, insulin's time from a pod's own life counted from the
     * status's time, the battery's drop since the part's start, the pump's own alarms as levels.
     */
    @Test
    fun partsFromTheHub() {
        val t = 1_800_000_000L
        val now = t + 3600
        val s =
            PumpState(
                status =
                    PumpStatus(
                        t,
                        insulin = PumpInsulin(112.0, t = t),
                        battery = PumpBattery(80.0, false, t),
                        controller = PumpBattery(46.0, t = t),
                    ),
                parts =
                    listOf(
                        PumpPart(PartKind.Site, SiteLook.Pod, lifeDays = 3, start = t - 86_400),
                        PumpPart(PartKind.Battery, start = t - 5 * 86_400),
                    ),
                alarms =
                    listOf(
                        PumpAlarm(AlarmKind.InsulinLow, t = t - 60),
                        PumpAlarm(AlarmKind.BatteryLow, t = t - 600, cleared = t - 300),
                    ),
            )
        val p = PumpCard.parts(s, now, PumpParams(zone = ZoneOffset.UTC))
        assertEquals(listOf(PartKind.Site, PartKind.Insulin, PartKind.Battery, PartKind.Controller), p.map { it.kind })
        assertEquals(SiteLook.Pod, p[0].look)
        assertEquals(2, p[0].days)
        assertEquals(null, p[0].alarm)
        assertEquals(112.0, p[1].units)
        assertEquals(2 * 86_400L - 3600, p[1].leftS)
        assertEquals(CareLevel.Warning, p[1].alarm)
        assertTrue("battery ${p[2].leftS}", abs(p[2].leftS!! - (1_728_000L - 3600)) <= 60)
        assertEquals(null, p[2].alarm)
        assertEquals(46.0, p[3].pct)
    }
}
