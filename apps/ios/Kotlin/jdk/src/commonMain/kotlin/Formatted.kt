// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.jdk

import java.util.Locale
import java.util.point
import kotlin.math.abs

private val SPEC = Regex("""%(?:(\d+)\$)?(0?)(\d*)(?:\.(\d+))?([dsxXf%])""")

/** java.util.Formatter's answers for the few forms the shared files use: a half goes up, over the shortest digits of the number. */
fun formatted(
    form: String,
    locale: Locale,
    args: Array<out Any?>,
): String {
    var next = 0
    return SPEC.replace(form) { m ->
        val (pos, zero, width, places, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val a = args[if (pos.isEmpty()) next++ else pos.toInt() - 1]
        val s =
            when (kind) {
                "x" -> hex(a)
                "X" -> hex(a).uppercase()
                "f" -> fixed((a as Number).toDouble(), places.ifEmpty { "6" }.toInt()).replace('.', locale.point())
                else -> a.toString()
            }
        s.padStart(width.ifEmpty { "0" }.toInt(), if (zero.isEmpty()) ' ' else '0')
    }
}

private fun hex(a: Any?): String =
    when (a) {
        is Long -> a.toULong().toString(16)
        is Byte -> a.toUByte().toString(16)
        else -> (a as Int).toUInt().toString(16)
    }

private fun fixed(v: Double, places: Int): String {
    if (v.isNaN() || v.isInfinite()) return v.toString()
    val (mantissa, exp) = abs(v).toString().split('E', 'e').let { it[0] to (it.getOrNull(1)?.toInt() ?: 0) }
    val point = mantissa.indexOf('.').let { if (it < 0) mantissa.length else it }
    val digits = "0" + mantissa.replace(".", "")
    val cut = 1 + point + exp + places
    val padded = if (cut < 1) "0".repeat(1 - cut) + digits else digits
    val at = maxOf(cut, 1)
    val kept = padded.take(at).padEnd(at, '0').toCharArray()
    if ((padded.getOrNull(at) ?: '0') >= '5') {
        var i = kept.size - 1
        while (kept[i] == '9') kept[i--] = '0'
        kept[i]++
    }
    val s = kept.concatToString().trimStart('0').padStart(places + 1, '0')
    val out = if (places == 0) s else s.dropLast(places) + "." + s.takeLast(places)
    return if (v < 0 || 1 / v < 0) "-$out" else out
}
