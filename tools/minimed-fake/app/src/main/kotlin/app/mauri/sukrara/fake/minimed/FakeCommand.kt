// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.minimed

import android.os.Bundle

/** What one status post shows. Every command describes a whole post: what it leaves out takes these defaults. */
data class FakeStatus(
    val state: State = State.VALUE,
    val mgdl: Int = 137,
    val mmol: Boolean = false,
    val arrows: Int = 0,
    val iob: String = "1.250",
    val shield: Boolean = true,
    val mark: Mark = Mark.NONE,
    val message: String? = null,
    val lang: String? = null,
    val renamed: Boolean = false,
    val form: Form = Form.PLAIN,
) {
    enum class State(val arg: String) {
        VALUE("value"),
        HIGH("high"),
        LOW("low"),
        NO_VALUE("novalue"),
        UPDATING("updating"),
        RECONNECTING("reconnecting"),
        MESSAGE("message"),
        WARM_UP("warmup"),
    }

    /** A mark of ours over the shield: MiniMed changes its picture with the pump's state; which is which isn't known. */
    enum class Mark(val arg: String, val colour: Int) {
        NONE("none", 0),
        SQUARE("square", 0xFFB3261E.toInt()),
        DOT("dot", 0xFF2E7D32.toInt()),
    }

    /** The high / low phrase's form: with a line break, without the unit (_NU), or the unit apart (_NO_LINE_BREAK). */
    enum class Form(val arg: String) {
        PLAIN("plain"),
        NO_UNIT("nu"),
        NO_LINE_BREAK("nolinebreak"),
    }
}

/** One adb command: the post, and whether to post it the way MiniMed sometimes does (twice) or to take it down. */
data class FakeCommand(val status: FakeStatus, val double: Boolean, val cancel: Boolean) {
    companion object {
        private val IOB = Regex("""\d{1,3}(\.\d{1,3})?""")

        /** The extras of `am broadcast` / `am start-foreground-service`. Throws IllegalArgumentException on a bad one. */
        fun from(extras: Bundle?): FakeCommand {
            val b = extras ?: Bundle.EMPTY
            fun <T> pick(key: String, all: Array<T>, arg: (T) -> String, default: T): T {
                val v = b.getString(key) ?: return default
                return all.firstOrNull { arg(it) == v }
                    ?: throw IllegalArgumentException("--es $key $v: one of ${all.joinToString("|") { arg(it) }}")
            }
            val state = pick("state", FakeStatus.State.entries.toTypedArray(), { it.arg }, FakeStatus.State.VALUE)
            val form = pick("form", FakeStatus.Form.entries.toTypedArray(), { it.arg }, FakeStatus.Form.PLAIN)
            val mmol = when (val u = b.getString("unit") ?: "mgdl") {
                "mgdl" -> false
                "mmol" -> true
                else -> throw IllegalArgumentException("--es unit $u: mgdl|mmol")
            }
            val renamed = when (val l = b.getString("layout") ?: "status") {
                "status" -> false
                "renamed" -> true
                else -> throw IllegalArgumentException("--es layout $l: status|renamed")
            }
            val arrows = b.getInt("arrows", 0)
            require(arrows in -3..3) { "--ei arrows $arrows: -3..3" }
            val mgdl = b.getInt("mgdl", 137)
            require(mgdl in 1..999) { "--ei mgdl $mgdl: 1..999" }
            val iob = b.getString("iob") ?: "1.250"
            require(IOB.matches(iob)) { "--es iob $iob: a number like 1.250" }
            val status = FakeStatus(
                state = state,
                mgdl = mgdl,
                mmol = mmol,
                arrows = arrows,
                iob = iob,
                shield = b.getBoolean("shield", true),
                mark = pick("mark", FakeStatus.Mark.entries.toTypedArray(), { it.arg }, FakeStatus.Mark.NONE),
                message = b.getString("message"),
                lang = b.getString("lang"),
                renamed = renamed,
                form = form,
            )
            return FakeCommand(status, b.getBoolean("double", false), b.getBoolean("cancel", false))
        }
    }
}
