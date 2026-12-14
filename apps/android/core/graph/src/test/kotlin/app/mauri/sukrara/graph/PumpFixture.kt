// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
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
        val b = (c["bolus"] as? JsonArray)?.let { PumpCard.Bolus(it[0].double()!!, it[1].double()!!) }
        val e = (c["extended"] as? JsonArray)?.let { PumpCard.Extended(now + it[0].long()!!, it[1].long()!!, it.getOrNull(2)?.double()) }
        return PumpCard(
            t = now - (c["age"].long() ?: 60L),
            iob = 2.4,
            sendsIob = c["sendsIob"].bool() ?: true,
            rate = 0.8,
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
        )
    }
}
