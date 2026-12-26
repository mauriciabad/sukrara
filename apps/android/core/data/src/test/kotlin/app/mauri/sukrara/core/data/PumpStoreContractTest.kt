// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.RoomPumpStore
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRecord
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakePumpStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The pump stores against contracts/pump/cases/store.json (the Mac runs the same: PumpStoreTests): Room's `pump.db`
 * ([RoomPumpStore]) and the in-memory fake the hub's tests use ([FakePumpStore]), case for case.
 */
@RunWith(RobolectricTestRunner::class)
class PumpStoreContractTest {
    private val doc = Json.parseToJsonElement(Contracts.file("pump/cases/store.json").readText()).jsonObject
    private val now = 1_797_249_600L

    @Test
    fun keepIsTheHubs() = assertEquals(PumpFeed.KEEP_S, doc.getValue("keep_s").jsonPrimitive.long)

    @Test
    fun recordIds() {
        for (c in doc
            .getValue("record")
            .jsonObject
            .getValue("cases")
            .jsonArray
            .map { it.jsonObject }) {
            assertEquals(c.str("id"), PumpRecord.id(c.str("source")!!, c.str("record")!!))
        }
    }

    @Test
    fun room() =
        cases {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PumpDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            RoomPumpStore(db.pump()) to { db.close() }
        }

    @Test
    fun fake() = cases { FakePumpStore() to {} }

    /** The person's Nightscout site moved (#324): every row goes on as the new source's; what is there already stays once. */
    @Test
    fun movedRowsGoOnUnderTheNewSource() =
        runTest {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PumpDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                for (store in listOf(RoomPumpStore(db.pump()), FakePumpStore())) {
                    fun info(id: String) = PumpSourceInfo(id, null, PumpAlgorithm.Pump, caps(null), PumpRank.Online, 300, 60)
                    val u =
                        PumpUpdate(
                            status = PumpStatus(now, insulin = PumpInsulin(80.0, t = now)),
                            iob = listOf(IobPoint(now, 1.5)),
                            doses = listOf(AutoDose(now, 0.1, bolus = true)),
                            intervals = listOf(DeliveryInterval(DeliveryKind.Suspended, now - 600, now)),
                            modes = listOf(PumpMode("m", ModeKind.Pause, start = now - 600)),
                            parts = listOf(PumpPart(PartKind.Insulin, start = now - 86_400)),
                            alarms = listOf(PumpAlarm(AlarmKind.Occlusion, t = now)),
                            boluses = listOf(PumpBolusDetail("r", now, "t", 2.0)),
                        )
                    store.attach(info("a"))
                    store.store(info("a"), u)
                    val was = store.rows("a")
                    val newer = PumpStatus(now + 300, insulin = PumpInsulin(70.0, t = now + 300))
                    store.attach(info("b"))
                    store.store(info("b"), PumpUpdate(status = newer, iob = listOf(IobPoint(now, 1.4), IobPoint(now + 300, 1.2))))
                    store.detach("a")
                    store.move("a", "b")
                    assertEquals(null, store.rows("a"))
                    assertEquals(listOf("b"), store.attached().map { it.id })
                    val moved = store.rows("b")!!
                    assertEquals(was!!.copy(status = newer, iob = emptyList()), moved.copy(iob = emptyList()))
                    assertEquals("what the new source said itself stays", listOf(1.4, 1.2), moved.iob.map { it.units })
                    store.move("nowhere", "b")
                    assertEquals(moved, store.rows("b"))
                }
            } finally {
                db.close()
            }
        }

    /** Another person's pump read by one source: its rows and status go, the other sources' stay (the Mac's `take`). */
    @Test
    fun deleteDropsOneSource() =
        runTest {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PumpDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                for (store in listOf(RoomPumpStore(db.pump()), FakePumpStore())) {
                    fun info(id: String) = PumpSourceInfo(id, null, PumpAlgorithm.Pump, caps(null), PumpRank.Online, 300, 60)
                    val u =
                        PumpUpdate(
                            status = PumpStatus(now, insulin = PumpInsulin(80.0, t = now)),
                            iob = listOf(IobPoint(now, 1.5)),
                            doses = listOf(AutoDose(now, 0.1, bolus = true)),
                            intervals = listOf(DeliveryInterval(DeliveryKind.Suspended, now - 600, now)),
                            modes = listOf(PumpMode("m", ModeKind.Pause, start = now - 600)),
                            parts = listOf(PumpPart(PartKind.Insulin, start = now - 86_400)),
                            alarms = listOf(PumpAlarm(AlarmKind.Occlusion, t = now)),
                            boluses = listOf(PumpBolusDetail("r", now, "t", 2.0)),
                        )
                    for (id in listOf("a", "b")) {
                        store.attach(info(id))
                        store.store(info(id), u)
                    }
                    store.delete("a")
                    assertEquals(null, store.rows("a"))
                    assertEquals(listOf("b"), store.attached().map { it.id })
                    assertEquals(u.modes, store.rows("b")!!.modes)
                    assertEquals(u.iob, store.rows("b")!!.iob)
                }
            } finally {
                db.close()
            }
        }

    private fun cases(make: () -> Pair<PumpStore, () -> Unit>) =
        runTest {
            for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
                val (store, close) = make()
                try {
                    run(c, store)
                } finally {
                    close()
                }
            }
        }

    private suspend fun run(
        c: JsonObject,
        store: PumpStore,
    ) {
        val name = c.str("name")!!
        val caps = c["caps"]?.jsonObject
        val ids = mutableSetOf("a")

        val rank = PumpRank.of(c["rank"]?.jsonPrimitive?.content) ?: PumpRank.Online

        fun info(id: String) = PumpSourceInfo(id, null, PumpAlgorithm.Pump, caps(caps), rank, 300, 60)
        for (step in c.getValue("steps").jsonArray.map { it.jsonObject }) {
            when {
                "update" in step -> {
                    val id = step.str("source") ?: "a"
                    ids += id
                    store.store(info(id), update(step.getValue("update").jsonObject))
                }

                "attach" in step -> {
                    store.attach(info(step.str("attach")!!).also { ids += it.id })
                }

                "detach" in step -> {
                    store.detach(step.str("detach")!!)
                }

                "deleteAll" in step -> {
                    store.deleteAll()
                }

                else -> {
                    error("$name: unknown step $step")
                }
            }
        }
        val expect = c.getValue("expect").jsonObject
        expect["attached"]?.let { a ->
            assertEquals(name, a.jsonArray.map { it.jsonPrimitive.content }, store.attached().map { it.id }.sorted())
        }
        expect["stored"]?.jsonObject?.forEach { (id, rows) -> assertRows("$name: stored $id", rows, store.rows(id)) }
        expect["replay"]?.jsonObject?.forEach { (id, rows) -> assertRows("$name: replay $id", rows, store.replay(id, now)) }
    }

    private fun caps(o: JsonObject?): PumpCaps {
        fun b(k: String) = o?.get(k)?.jsonPrimitive?.boolean ?: true
        return PumpCaps(b("liveRate"), b("separatesAutoBoluses"), b("sendsIob"), b("sendsMinus"), b("sendsMax"), b("liveBolus"))
    }

    private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it != JsonNull }?.jsonPrimitive?.content

    private fun JsonElement.n(): Double? = takeIf { it != JsonNull }?.jsonPrimitive?.doubleOrNull

    private fun JsonElement.t(): Long? = takeIf { it != JsonNull }?.jsonPrimitive?.longOrNull?.let { now + it }

    private fun JsonObject.rows(key: String): List<JsonArray> = get(key)?.jsonArray?.map { it.jsonArray }.orEmpty()

    private fun update(o: JsonObject) =
        PumpUpdate(
            status =
                o["status"]?.jsonObject?.let { s ->
                    val t = s.getValue("t").t()!!
                    PumpStatus(t, insulin = s["insulin"]?.n()?.let { PumpInsulin(it, t = t) })
                },
            iob = o.rows("iob").map { IobPoint(it[0].t()!!, it[1].n()!!) },
            doses = o.rows("doses").map { AutoDose(it[0].t()!!, it[1].n()!!, it[2].jsonPrimitive.boolean) },
            intervals =
                o.rows("intervals").map {
                    DeliveryInterval(DeliveryKind.of(it[0].jsonPrimitive.content)!!, it[1].t()!!, it[2].t(), rate = it[3].n())
                },
            modes =
                o.rows("modes").map {
                    PumpMode(it[0].jsonPrimitive.content, ModeKind.of(it[1].jsonPrimitive.content)!!, start = it[2].t()!!, end = it[3].t())
                },
            parts = o.rows("parts").map { PumpPart(PartKind.of(it[0].jsonPrimitive.content)!!, start = it[1].t()!!) },
            alarms = o.rows("alarms").map { PumpAlarm(AlarmKind.of(it[0].jsonPrimitive.content)!!, t = it[1].t()!!, cleared = it[2].t()) },
            maxBasal = o["maxBasal"]?.n(),
            covers = o["covers"]?.jsonArray?.let { PumpSpan(it[0].t()!!, it[1].t()!!) },
            boluses =
                o.rows("boluses").map {
                    val ext = it[5].takeIf { e -> e != JsonNull }?.jsonArray
                    PumpBolusDetail(
                        it[0].jsonPrimitive.content,
                        it[1].t()!!,
                        it[2].takeIf { e -> e != JsonNull }?.jsonPrimitive?.content,
                        it[3].n(),
                        it[4].n(),
                        ext?.get(0)?.n(),
                        ext?.get(1)?.jsonPrimitive?.int,
                        BolusEnd.of(it[6].takeIf { e -> e != JsonNull }?.jsonPrimitive?.content),
                        it[7].jsonPrimitive.boolean,
                    )
                },
        )

    /** The rows as the contract writes them, each list in a stable order (time, then key). */
    private fun written(u: PumpUpdate): Map<String, Any?> {
        fun rel(t: Long?) = t?.let { it - now }
        return mapOf(
            "status" to u.status?.let { listOf(rel(it.t), it.insulin?.units) },
            "iob" to u.iob.map { listOf(rel(it.t), it.units) }.sortedBy { it.toString() },
            "doses" to u.doses.map { listOf(rel(it.t), it.units, it.bolus) }.sortedBy { it.toString() },
            "intervals" to u.intervals.map { listOf(it.kind.id, rel(it.start), rel(it.end), it.rate) }.sortedBy { it.toString() },
            "modes" to u.modes.map { listOf(it.id, it.kind.id, rel(it.start), rel(it.end)) }.sortedBy { it.toString() },
            "parts" to u.parts.map { listOf(it.kind.id, rel(it.start)) }.sortedBy { it.toString() },
            "alarms" to u.alarms.map { listOf(it.kind.id, rel(it.t), rel(it.cleared)) }.sortedBy { it.toString() },
            "maxBasal" to u.maxBasal,
            "boluses" to
                u.boluses
                    .map {
                        listOf(
                            it.record,
                            rel(it.t),
                            it.treatment,
                            it.delivered,
                            it.programmed,
                            it.extUnits?.let { e -> listOf(e, it.extMinutes) },
                            it.ended?.id,
                            it.unconfirmed,
                        )
                    }.sortedBy { it.toString() },
        )
    }

    private fun assertRows(
        what: String,
        expect: JsonElement,
        got: PumpUpdate?,
    ) {
        if (expect == JsonNull) return assertEquals(what, null, got)
        val o = expect.jsonObject

        fun row(a: JsonArray): List<Any?> =
            a.map { e ->
                when {
                    e == JsonNull -> null
                    e is JsonArray -> row(e)
                    e.jsonPrimitive.isString -> e.jsonPrimitive.content
                    e.jsonPrimitive.booleanOrNull != null -> e.jsonPrimitive.boolean
                    e.jsonPrimitive.longOrNull != null && !e.jsonPrimitive.content.contains('.') -> e.jsonPrimitive.long
                    else -> e.jsonPrimitive.double
                }
            }
        val want =
            mapOf(
                "status" to
                    o["status"]?.takeIf { it != JsonNull }?.jsonObject?.let {
                        listOf(
                            it.getValue("t").jsonPrimitive.long,
                            it["insulin"]?.n(),
                        )
                    },
                "iob" to o.rows("iob").map { row(it) }.sortedBy { it.toString() },
                "doses" to o.rows("doses").map { row(it) }.sortedBy { it.toString() },
                "intervals" to o.rows("intervals").map { row(it) }.sortedBy { it.toString() },
                "modes" to o.rows("modes").map { row(it) }.sortedBy { it.toString() },
                "parts" to o.rows("parts").map { row(it) }.sortedBy { it.toString() },
                "alarms" to o.rows("alarms").map { row(it) }.sortedBy { it.toString() },
                "maxBasal" to o["maxBasal"]?.n(),
                "boluses" to
                    o.rows("boluses").map { row(it) }.sortedBy { it.toString() },
            )
        assertEquals(what, want.toString(), written(requireNotNull(got) { "$what: nothing stored" }).toString())
    }
}
