// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** A card's pump input as the graph fixtures write it (contracts/graph/pump/slots.json `pump`; status.json, scenes.json). */
internal object PumpFixture {
    fun card(
        c: JsonObject,
        now: Long,
    ): PumpCard {
        val b = (
            (c["bolus"] as? JsonArray)?.let { PumpCard.Bolus(it[0].double()!!, it[1].double()!!) }
                ?: c["bolusPercent"]?.double()?.let { PumpCard.Bolus(0.0, 0.0, it) }
        )
        val e = (c["extended"] as? JsonArray)?.let { PumpCard.Extended(now + it[0].long()!!, it[1].long()!!, it.getOrNull(2)?.double()) }
        return PumpCard(
            t = now - (c["age"].long() ?: 60L),
            // `iob` / `rate` absent = 2.4u / 0.8 u/h; null = none sent
            iob = if (c.containsKey("iob")) c["iob"].double() else 2.4,
            sendsIob = c["sendsIob"].bool() ?: true,
            rate = if (c.containsKey("rate")) c["rate"].double() else 0.8,
            flow = PumpFlow.of(c["flow"].str()) ?: PumpFlow.Flowing,
            usual = 0.6,
            bolus = b,
            extended = e,
            states =
                c["states"]?.jsonArray.orEmpty().map { it.jsonObject }.map { s ->
                    PumpCard.State(
                        OverrideKind.of(s["kind"].str())!!,
                        s["since"].long()?.let { now + it },
                        s["end"].long()?.let { now + it },
                        s["name"].str(),
                        s["target"].double(),
                        s["percent"].double(),
                    )
                },
            alarm = AlarmKind.of(c["alarm"].str()),
            automation = c["automation"].str()?.let { checkNotNull(Automation.of(it)) },
            automationT = c["automationAge"].long()?.let { now - it },
            iobT = c["iobAge"].long()?.let { now - it },
            chart = c["chart"]?.jsonObject?.let { chart(it, now) },
            parts =
                c["parts"]?.jsonArray.orEmpty().map { it.jsonObject }.map { o ->
                    PumpCard.Part(
                        checkNotNull(PartKind.of(o["kind"].str())),
                        look = SiteLook.of(o["look"].str()),
                        days = o["days"].long()?.toInt(),
                        units = o["units"].double(),
                        pct = o["pct"].double(),
                        leftS = o["left"].long(),
                    )
                },
        )
    }

    /**
     * scenes.json's `chart`: the stored active insulin every `every` s from `from` (s from now) to now, a triangle wave
     * `lo`..`hi` over `period`; the floor line's segments and the mode bands' spans (`kind`, `start`, `end` s from now).
     */
    private fun chart(
        c: JsonObject,
        now: Long,
    ): PumpChart {
        val iob = c["iob"]!!.jsonObject
        val from = now + iob["from"].long()!!
        val every = iob["every"].long()!!
        val lo = iob["lo"].double()!!
        val hi = iob["hi"].double()!!
        val period = iob["period"].long()!!
        val points =
            generateSequence(from) { it + every }.takeWhile { it <= now }.map { t ->
                val k = Math.floorMod(t - from, period).toDouble() / period
                IobPoint(t, lo + (hi - lo) * (if (k <= 0.5) 2 * k else 2 - 2 * k))
            }
        return PumpChart(
            iob = points.toList(),
            floor =
                c["floor"]?.jsonArray.orEmpty().map { it.jsonObject }.map { f ->
                    FloorSegment(floorKind(f["kind"].str()), now + f["start"].long()!!, now + f["end"].long()!!, f["icon"].bool() ?: true)
                },
            states =
                c["states"]?.jsonArray.orEmpty().map { it.jsonObject }.map { f ->
                    StateSpan(floorKind(f["kind"].str()), now + f["start"].long()!!, now + f["end"].long()!!)
                },
        )
    }

    private fun floorKind(id: String?) = FloorKind.entries.first { it.id == id }
}
