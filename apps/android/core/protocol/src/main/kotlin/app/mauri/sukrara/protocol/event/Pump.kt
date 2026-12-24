// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol.event

import app.mauri.sukrara.core.platform.roundHalfUp
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.Payload.bool
import app.mauri.sukrara.protocol.event.Payload.long
import app.mauri.sukrara.protocol.event.Payload.longOrNull
import app.mauri.sukrara.protocol.event.Payload.numberOrNull
import app.mauri.sukrara.protocol.event.Payload.obj
import app.mauri.sukrara.protocol.event.Payload.requireV
import app.mauri.sukrara.protocol.event.Payload.string
import app.mauri.sukrara.protocol.event.Payload.strings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The wearer's pump on the wire (PROTOCOL-v2 "Pump", sharing format 4): the `pump` event and the hour chunk's `p` rows.
 * Enum values travel as contracts/pump/model.json ids and stay strings here: `:share` maps them to the model (an id it
 * doesn't know reads as `unknown` where the enum has one, else the row is dropped). Times are unix s, units insulin
 * units, rates u/h.
 */

/** The wearer's source as its hub knows it (model.json `PumpSourceInfo`); [caps] ids: rate, split, iob, minus, max, bolus. */
data class PumpSrc(
    val id: String,
    val rank: String,
    val every: Long,
    val delay: Long,
    val bw: Int? = null,
    val caps: List<String> = emptyList(),
)

data class WireAuto(val st: String, val name: String? = null, val since: Long? = null, val t: Long)

/** What the basal does now; [uh] = the reported basal rate (null for a source that sends only doses). */
data class WireDelivery(val k: String, val why: String? = null, val uh: Double? = null, val until: Long? = null, val t: Long)

data class WireIob(val u: Double, val counts: String, val t: Long)

data class WireInsulin(val u: Double? = null, val min: Double? = null, val t: Long)

data class WireBattery(val pct: Double, val chg: Boolean? = null, val t: Long)

data class WireBolus(
    val ph: String,
    val u: Double? = null,
    val of: Double? = null,
    val xu: Double? = null,
    val xm: Int? = null,
    val est: Boolean = false,
    val end: Long? = null,
    val ended: String? = null,
    val meal: String? = null,
    val t: Long,
)

data class WireAlarm(val k: String, val code: String? = null, val t: Long, val clr: Long? = null)

/** The status (model.json `PumpStatus`), each part with its own time. */
data class WirePumpStatus(
    val model: String? = null,
    val algo: String,
    val t: Long,
    val auto: WireAuto? = null,
    val dlv: WireDelivery? = null,
    val iob: WireIob? = null,
    val ins: WireInsulin? = null,
    val bat: WireBattery? = null,
    val ctl: WireBattery? = null,
    val bolus: WireBolus? = null,
    val unc: Boolean = false,
    val alarm: WireAlarm? = null,
)

data class WireIobPoint(val t: Long, val u: Double)

/** An automatic dose; [b] = an automatic bolus (correction, SMB), else an auto basal pulse. */
data class WireDose(val t: Long, val u: Double, val b: Boolean)

data class WireInterval(
    val k: String,
    val start: Long,
    val end: Long? = null,
    val exp: Long? = null,
    val uh: Double? = null,
    val pct: Double? = null,
    val u: Double? = null,
    val why: String? = null,
)

data class WireMode(
    val id: String,
    val k: String,
    val name: String? = null,
    val target: Double? = null,
    val pct: Double? = null,
    val start: Long,
    val exp: Long? = null,
    val end: Long? = null,
    val by: String,
)

data class WirePart(
    val k: String,
    val look: String? = null,
    val type: String? = null,
    val life: Int? = null,
    val start: Long,
    val by: String,
)

/** Pump rows: the hub's series (a chunk's hour, or what the card needs now inside the event). */
data class PumpRows(
    val iob: List<WireIobPoint> = emptyList(),
    val dose: List<WireDose> = emptyList(),
    val ivl: List<WireInterval> = emptyList(),
    val mode: List<WireMode> = emptyList(),
    val part: List<WirePart> = emptyList(),
    val alarm: List<WireAlarm> = emptyList(),
) {
    /** The rows' own times (`t` or `start`): none may be in the future (PROTOCOL-v2 "Acceptance rules"). */
    fun times(): List<Long> =
        iob.map { it.t } + dose.map { it.t } + ivl.map { it.start } + mode.map { it.start } + part.map { it.start } +
            alarm.map { it.t }

    fun isEmpty() = iob.isEmpty() && dose.isEmpty() && ivl.isEmpty() && mode.isEmpty() && part.isEmpty() && alarm.isEmpty()

    override fun toString() =
        "PumpRows(iob=${iob.size}, dose=${dose.size}, ivl=${ivl.size}, mode=${mode.size}, part=${part.size}, alarm=${alarm.size})"
}

/**
 * The pump event's content. [src] null = the wearer has no pump source any more (`{"v":5,"type":"pump"}`); otherwise
 * [status] is there. [usual] / [peak]: her usual (u/h) and typical peak (u) as the wearer works them out. [rows]: the
 * last 75 min of doses and intervals, the modes running and each part's newest session.
 */
data class PumpPayload(
    val src: PumpSrc? = null,
    val status: WirePumpStatus? = null,
    val max: Double? = null,
    val usual: Double? = null,
    val peak: Double? = null,
    val rows: PumpRows = PumpRows(),
) {
    val none: Boolean get() = src == null

    override fun toString() = "PumpPayload(src=${src?.id}, t=${status?.t}, $rows)"
}

/** The pump event's content codec (kind 30078, `d` = H("cgm2:pump:"+sid)) and the chunk's `p` rows. */
object PumpCodec {
    private const val MAX_TEXT = 64
    private const val MAX_ROWS = 2000

    fun encode(p: PumpPayload): String =
        buildJsonObject {
            put("v", Wire.V)
            put("type", "pump")
            val src = p.src ?: return@buildJsonObject
            val st = p.status ?: return@buildJsonObject
            put(
                "src",
                buildJsonObject {
                    put("id", src.id)
                    put("rank", src.rank)
                    put("every", src.every)
                    put("delay", src.delay)
                    src.bw?.let { put("bw", it) }
                    put("caps", buildJsonArray { src.caps.forEach { add(JsonPrimitive(it)) } })
                },
            )
            st.model?.let { put("model", it) }
            put("algo", st.algo)
            put("t", st.t)
            st.auto?.let { a ->
                put(
                    "auto",
                    obj {
                        put("st", a.st)
                        a.name?.let { put("name", it) }
                        a.since?.let { put("since", it) }
                        put("t", a.t)
                    },
                )
            }
            st.dlv?.let { d ->
                put(
                    "dlv",
                    obj {
                        put("k", d.k)
                        d.why?.let { put("why", it) }
                        put("uh", num(d.uh))
                        d.until?.let { put("until", it) }
                        put("t", d.t)
                    },
                )
            }
            st.iob?.let { i ->
                put(
                    "iob",
                    obj {
                        put("u", num(i.u))
                        put("counts", i.counts)
                        put("t", i.t)
                    },
                )
            }
            st.ins?.let { i ->
                put(
                    "ins",
                    obj {
                        i.u?.let { put("u", num(it)) }
                        i.min?.let { put("min", num(it)) }
                        put("t", i.t)
                    },
                )
            }
            st.bat?.let { put("bat", battery(it)) }
            st.ctl?.let { put("ctl", battery(it)) }
            st.bolus?.let { b ->
                put(
                    "bolus",
                    obj {
                        put("ph", b.ph)
                        b.u?.let { put("u", num(it)) }
                        b.of?.let { put("of", num(it)) }
                        b.xu?.let { put("xu", num(it)) }
                        b.xm?.let { put("xm", it) }
                        if (b.est) put("est", true)
                        b.end?.let { put("end", it) }
                        b.ended?.let { put("ended", it) }
                        b.meal?.let { put("meal", it) }
                        put("t", b.t)
                    },
                )
            }
            if (st.unc) put("unc", true)
            st.alarm?.let { put("alarm", alarm(it)) }
            p.max?.let { put("max", num(it)) }
            p.usual?.let { put("usual", num(it)) }
            p.peak?.let { put("peak", num(it)) }
            put("rows", rows(p.rows))
        }.toString()

    fun decode(json: String): PumpPayload {
        val o = Payload.parse(json)
        o.requireV(Wire.V)
        if (o.string("type") != "pump") throw InvalidPayload("type must be pump")
        val s = o.obj("src") ?: return PumpPayload()
        val src =
            PumpSrc(
                text(s, "id") ?: throw InvalidPayload("missing src.id"),
                text(s, "rank") ?: throw InvalidPayload("missing src.rank"),
                s.long("every").also { if (it < 0) throw InvalidPayload("every < 0") },
                s.long("delay").also { if (it < 0) throw InvalidPayload("delay < 0") },
                s.longOrNull("bw")?.toInt(),
                s.strings("caps").filter { it.length <= MAX_TEXT },
            )
        val status =
            WirePumpStatus(
                model = text(o, "model"),
                algo = text(o, "algo") ?: "unknown",
                t = o.long("t"),
                auto = o.obj("auto")?.let { WireAuto(need(it, "st"), text(it, "name"), it.longOrNull("since"), it.long("t")) },
                dlv =
                    o.obj("dlv")?.let {
                        WireDelivery(need(it, "k"), text(it, "why"), units(it, "uh"), it.longOrNull("until"), it.long("t"))
                    },
                iob =
                    o
                        .obj(
                            "iob",
                        )?.let { WireIob(finite(it, "u") ?: throw InvalidPayload("missing iob.u"), need(it, "counts"), it.long("t")) },
                ins = o.obj("ins")?.let { WireInsulin(units(it, "u"), units(it, "min"), it.long("t")) },
                bat = o.obj("bat")?.let(::battery),
                ctl = o.obj("ctl")?.let(::battery),
                bolus =
                    o.obj("bolus")?.let {
                        WireBolus(
                            need(it, "ph"),
                            units(it, "u"),
                            units(it, "of"),
                            units(it, "xu"),
                            it.longOrNull("xm")?.toInt(),
                            it.bool("est") ?: false,
                            it.longOrNull("end"),
                            text(it, "ended"),
                            text(it, "meal"),
                            it.long("t"),
                        )
                    },
                unc = o.bool("unc") ?: false,
                alarm = o.obj("alarm")?.let(::alarm),
            )
        return PumpPayload(
            src,
            status,
            units(o, "max"),
            units(o, "usual"),
            units(o, "peak"),
            o.obj("rows")?.let(::decodeRows) ?: PumpRows(),
        )
    }

    /** A chunk's `p`: the hour's pump rows. */
    fun rows(r: PumpRows): JsonObject =
        buildJsonObject {
            if (r.iob.isNotEmpty()) {
                put(
                    "iob",
                    array(r.iob) {
                        buildJsonArray {
                            add(JsonPrimitive(it.t))
                            add(num(it.u))
                        }
                    },
                )
            }
            if (r.dose.isNotEmpty()) {
                put(
                    "dose",
                    array(r.dose) {
                        buildJsonArray {
                            add(JsonPrimitive(it.t))
                            add(num(it.u))
                            add(JsonPrimitive(if (it.b) 1 else 0))
                        }
                    },
                )
            }
            if (r.ivl.isNotEmpty()) {
                put(
                    "ivl",
                    array(r.ivl) { i ->
                        obj {
                            put("k", i.k)
                            put("start", i.start)
                            i.end?.let { put("end", it) }
                            i.exp?.let { put("exp", it) }
                            i.uh?.let { put("uh", num(it)) }
                            i.pct?.let { put("pct", num(it)) }
                            i.u?.let { put("u", num(it)) }
                            i.why?.let { put("why", it) }
                        }
                    },
                )
            }
            if (r.mode.isNotEmpty()) {
                put(
                    "mode",
                    array(r.mode) { m ->
                        obj {
                            put("id", m.id)
                            put("k", m.k)
                            m.name?.let { put("name", it) }
                            m.target?.let { put("target", num(it)) }
                            m.pct?.let { put("pct", num(it)) }
                            put("start", m.start)
                            m.exp?.let { put("exp", it) }
                            m.end?.let { put("end", it) }
                            put("by", m.by)
                        }
                    },
                )
            }
            if (r.part.isNotEmpty()) {
                put(
                    "part",
                    array(r.part) { p ->
                        obj {
                            put("k", p.k)
                            p.look?.let { put("look", it) }
                            p.type?.let { put("type", it) }
                            p.life?.let { put("life", it) }
                            put("start", p.start)
                            put("by", p.by)
                        }
                    },
                )
            }
            if (r.alarm.isNotEmpty()) put("alarm", array(r.alarm, ::alarm))
        }

    fun decodeRows(o: JsonObject): PumpRows {
        fun list(key: String): List<JsonElement> {
            val a = o[key] ?: return emptyList()
            if (a is JsonNull) return emptyList()
            val arr = a as? JsonArray ?: throw InvalidPayload("$key must be an array")
            if (arr.size > MAX_ROWS) throw InvalidPayload("too many $key rows")
            return arr
        }

        fun cells(e: JsonElement, n: Int): JsonArray {
            val a = e as? JsonArray ?: throw InvalidPayload("bad pump row")
            if (a.size < n) throw InvalidPayload("bad pump row")
            return a
        }

        fun row(e: JsonElement) = e as? JsonObject ?: throw InvalidPayload("bad pump row")

        return PumpRows(
            iob =
                list("iob").map {
                    val c = cells(it, 2)
                    WireIobPoint(t(c[0]), cell(c[1]) ?: throw InvalidPayload("bad iob row"))
                },
            dose =
                list("dose").map {
                    val c = cells(it, 3)
                    val u = cell(c[1])?.takeIf { u -> u >= 0 } ?: throw InvalidPayload("bad dose row")
                    WireDose(t(c[0]), u, flag(c[2]))
                },
            ivl =
                list("ivl").map {
                    val i = row(it)
                    WireInterval(
                        need(i, "k"),
                        i.long("start"),
                        i.longOrNull("end"),
                        i.longOrNull("exp"),
                        units(i, "uh"),
                        units(i, "pct"),
                        units(i, "u"),
                        text(i, "why"),
                    )
                },
            mode =
                list("mode").map {
                    val m = row(it)
                    WireMode(
                        need(m, "id"),
                        need(m, "k"),
                        text(m, "name"),
                        units(m, "target"),
                        units(m, "pct"),
                        m.long("start"),
                        m.longOrNull("exp"),
                        m.longOrNull("end"),
                        text(m, "by") ?: "person",
                    )
                },
            part =
                list("part").map {
                    val p = row(it)
                    WirePart(
                        need(p, "k"),
                        text(p, "look"),
                        text(p, "type"),
                        p.longOrNull("life")?.toInt(),
                        p.long("start"),
                        text(p, "by") ?: "person",
                    )
                },
            alarm = list("alarm").map { alarm(row(it)) },
        )
    }

    private fun battery(b: WireBattery) =
        obj {
            put("pct", num(b.pct))
            b.chg?.let { put("chg", it) }
            put("t", b.t)
        }

    private fun battery(o: JsonObject) = WireBattery(units(o, "pct") ?: throw InvalidPayload("missing pct"), o.bool("chg"), o.long("t"))

    private fun alarm(a: WireAlarm) =
        obj {
            put("k", a.k)
            a.code?.let { put("code", it) }
            put("t", a.t)
            a.clr?.let { put("clr", it) }
        }

    private fun alarm(o: JsonObject) = WireAlarm(need(o, "k"), text(o, "code"), o.long("t"), o.longOrNull("clr"))

    private inline fun obj(block: JsonObjectBuilder.() -> Unit) = buildJsonObject(block)

    private fun <T> array(
        xs: List<T>,
        f: (T) -> JsonElement,
    ) = buildJsonArray { xs.forEach { add(f(it)) } }

    /** Amounts on the wire: 4 decimals (no float noise like 0.15000000000000002), JSON null when unknown. */
    private fun num(x: Double?): JsonElement = if (x == null) JsonNull else JsonPrimitive((x * 10_000).roundHalfUp() / 10_000.0)

    /** A dose's `b`: 1 / 0, or a JSON bool. */
    private fun flag(e: JsonElement): Boolean {
        (e as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull?.let { return it }
        return when (Payload.asLong(e, "b")) {
            1L -> true
            0L -> false
            else -> throw InvalidPayload("bad dose row")
        }
    }

    private fun t(e: JsonElement): Long = Payload.asLong(e, "t") ?: throw InvalidPayload("bad pump row time")

    private fun cell(e: JsonElement): Double? {
        if (e is JsonNull) return null
        val p = e as? JsonPrimitive ?: throw InvalidPayload("bad pump number")
        if (p.isString) throw InvalidPayload("bad pump number")
        val d = p.content.toDoubleOrNull() ?: throw InvalidPayload("bad pump number")
        if (!d.isFinite()) throw InvalidPayload("bad pump number")
        return d
    }

    private fun finite(
        o: JsonObject,
        key: String,
    ): Double? = o.numberOrNull(key)?.also { if (!it.isFinite()) throw InvalidPayload("$key not finite") }

    /** A number that can't be negative (units, rates, a share, a battery level). */
    private fun units(
        o: JsonObject,
        key: String,
    ): Double? = finite(o, key)?.also { if (it < 0) throw InvalidPayload("$key < 0") }

    private fun text(
        o: JsonObject,
        key: String,
    ): String? = o.string(key)?.takeIf { it.length <= MAX_TEXT }

    private fun need(
        o: JsonObject,
        key: String,
    ): String = text(o, key) ?: throw InvalidPayload("missing $key")
}
