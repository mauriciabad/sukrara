// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.aaps

import android.os.Bundle
import app.mauri.sukrara.core.model.pump.DeliveryKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** AAPS's broadcast from its documented extras (src/test/resources/aaps/broadcast.json) through the receiver's read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AapsBroadcastTest {
    private val doc =
        Json
            .parseToJsonElement(
                javaClass.getResource("/aaps/broadcast.json")!!.readText(),
            ).jsonObject
    private val types = doc.getValue("types").jsonObject.mapValues { it.value.jsonPrimitive.content }
    private val ages =
        doc
            .getValue("ages")
            .jsonArray
            .map { it.jsonPrimitive.content }
            .toSet()
    private val now = 1_797_249_600L

    private fun bundle(c: JsonObject): Bundle {
        val wrong = c["wrongTypes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
        val b = Bundle()
        for ((k, v) in c.getValue("extras").jsonObject) {
            if (v is JsonNull) {
                // AAPS's pump with no contact yet: 0
                b.putLong(k, 0L)
                continue
            }
            val p = v as JsonPrimitive
            when (wrong[k] ?: types.getValue(k)) {
                "long" -> b.putLong(k, if (k in ages) (now - p.long) * 1000 else p.long)
                "int" -> b.putInt(k, p.double.toInt())
                "double" -> b.putDouble(k, p.double)
                else -> b.putString(k, p.content)
            }
        }
        return b
    }

    private fun JsonObject.age(k: String): Long? = (get(k) as? JsonPrimitive)?.longOrNull?.let { now - it }

    @Test
    fun cases() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val u = AapsPump().read(AapsReceiver.extras(bundle(c)), now)
            val e = c["expect"]
            if (e == null || e is JsonNull) {
                assertNull(name, u)
                continue
            }
            e as JsonObject
            assertNotNull(name, u?.status)
            val st = u!!.status!!
            assertEquals(name, e.age("t"), st.t)
            if ("automation" in
                e
            ) {
                assertEquals(name, (e["automation"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content, st.automation?.state?.id)
            }
            e["delivery"]?.jsonObject?.let { d ->
                assertEquals(name, d.getValue("kind").jsonPrimitive.content, st.delivery?.kind?.id)
                assertEquals(name, (d["rate"] as? JsonPrimitive)?.doubleOrNull, st.delivery?.rate)
                assertEquals(name, d.age("until"), st.delivery?.until)
            }
            if ("iob" in e) assertEquals(name, (e["iob"] as? JsonPrimitive)?.doubleOrNull, st.iob?.units)
            if ("insulin" in e) assertEquals(name, (e["insulin"] as? JsonPrimitive)?.doubleOrNull, st.insulin?.units)
            if ("battery" in e) assertEquals(name, (e["battery"] as? JsonPrimitive)?.doubleOrNull, st.battery?.pct)
            if ("controller" in e) assertEquals(name, (e["controller"] as? JsonPrimitive)?.doubleOrNull, st.controller?.pct)
            if ("bolus" in e) {
                val b = e["bolus"] as? JsonObject
                assertEquals(name, b?.get("phase")?.jsonPrimitive?.content, st.bolus?.phase?.id)
                assertEquals(name, b?.get("percent")?.jsonPrimitive?.double, st.bolus?.percent)
                // its share only: never an amount made up
                assertNull(name, st.bolus?.delivered)
                assertNull(name, st.bolus?.programmed)
            }
            e["intervals"]?.jsonArray?.let { ivs ->
                val want =
                    ivs.map { it.jsonArray }.map {
                        listOf(
                            it[0].jsonPrimitive.content,
                            now - it[1].jsonPrimitive.long,
                            now - it[2].jsonPrimitive.long,
                            it[3].jsonPrimitive.doubleOrNull,
                        )
                    }
                assertEquals(name, want, u.intervals.map { listOf(it.kind.id, it.start, it.end, it.rate) })
            }
        }
    }

    @Test
    fun `the basal across broadcasts is one interval per run, each ended where the next starts`() {
        val p = AapsPump()
        val t0 = now

        fun x(
            at: Long,
            temp: Pair<Long, Double>? = null,
        ) = AapsExtras(
            pumpTimeStamp = at * 1000,
            basalTimeStamp = at * 1000,
            iob = 1.0,
            baseBasal = 0.8,
            tempBasalStart = temp?.first?.times(1000),
            tempBasalDurationInMinutes = temp?.let { 30L },
            tempBasalAbsolute = temp?.second,
            enactedTimeStamp = temp?.first?.times(1000),
        )

        // scheduled, still scheduled: one interval, its end a step ahead
        p.read(x(t0), t0)
        val same = p.read(x(t0 + 300), t0 + 300)!!.intervals
        assertEquals(listOf(DeliveryKind.Scheduled to t0), same.map { it.kind to it.start })
        assertEquals(t0 + 600, same.single().end)
        // a temp starts: the scheduled run ends at its start
        val temp = p.read(x(t0 + 600, (t0 + 550) to 1.5), t0 + 600)!!.intervals
        assertEquals(
            listOf(Triple(DeliveryKind.Scheduled, t0, t0 + 550), Triple(DeliveryKind.Automated, t0 + 550, t0 + 900)),
            temp.map { Triple(it.kind, it.start, it.end) },
        )
        // cancelled before its end: it ends at the broadcast that no longer has it, the scheduled basal from there
        val cancel = p.read(x(t0 + 900), t0 + 900)!!.intervals
        assertEquals(
            listOf(Triple(DeliveryKind.Automated, t0 + 550, t0 + 900), Triple(DeliveryKind.Scheduled, t0 + 900, t0 + 1200)),
            cancel.map { Triple(it.kind, it.start, it.end) },
        )
        // an hour of quiet: the last run ends a step after its last broadcast, the new one starts when heard again
        val back = p.read(x(t0 + 4500), t0 + 4500)!!.intervals
        assertEquals(
            listOf(Triple(DeliveryKind.Scheduled, t0 + 900, t0 + 1200), Triple(DeliveryKind.Scheduled, t0 + 4500, t0 + 4800)),
            back.map { Triple(it.kind, it.start, it.end) },
        )
    }

    @Test
    fun `another action or no extras never reach the feed`() {
        assertEquals(AapsExtras(), AapsReceiver.extras(Bundle()))
    }
}
