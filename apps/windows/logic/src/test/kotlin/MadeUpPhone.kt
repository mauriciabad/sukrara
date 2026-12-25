// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlin.system.exitProcess

/**
 * A made-up wearer's phone ([Wearer]) that a person talks to, to walk following on the app: Android's own sharing over a relay of this
 * machine, never another. In the finished folder's Java: `bin/java -cp lib/logic.jar;phone.jar app.mauri.sukrara.desktop.MadeUpPhoneKt
 * --relay ws://127.0.0.1:7447 --name Ana`. A line in, a line out: `reads 120 [minutes]`, `invite`, `waiting`, `allow`, `deny`,
 * `followers`, `alert very_low 52`, `clear very_low 75`, `writers on`, `treatments`, `logs 22` (g of carbs); the end of the input ends it.
 *
 * With `--nearby` a PC meets it by Bluetooth too (alone without `--relay`), and whoever runs it is that PC's radio: `near connects`,
 * `near writes <base64>`, `near hangs`; `pairs` opens *Pair nearby*, `code` is what it shows, `range off` takes it away. What comes by itself
 * begins with `~`: `~frame <base64>`, `~closed`.
 */
fun main(args: Array<String>) {
    fun arg(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    // refuses whatever isn't of this machine
    TestServers(args)
    val nearby = PhoneNearby("made-up").takeIf { "--nearby" in args }
    val relay = arg("--relay")
    require(relay != null || nearby != null) { "--relay ws://127.0.0.1:<port>, --nearby or both" }
    Wearer(arg("--name") ?: "Ana", relay, nearby).use { phone ->
        println("ready")
        for (line in generateSequence(::readlnOrNull)) {
            val words = line.trim().split(' ')
            val says =
                runCatching {
                    when (words[0]) {
                        "reads" -> phone.reads(words[1].toInt(), words.getOrNull(2)?.toInt() ?: 30)
                        "invite" -> phone.invite()
                        "waiting" -> phone.waiting()
                        "allow" -> phone.allow()
                        "deny" -> phone.deny()
                        "followers" -> phone.followers()
                        "alert" -> phone.alert(words[1], words[2].toInt())
                        "clear" -> phone.alert(words[1], words[2].toInt(), fire = false)
                        "writers" -> phone.writers(words[1] == "on")
                        "treatments" -> phone.treatments()
                        "logs" -> phone.logs(meal(words[1].toDouble()))
                        "pairs" -> phone.pairs()
                        "code" -> phone.request().code
                        "range" -> nearby!!.inRange = words[1] == "on"
                        "near" -> near(nearby!!, words[1], words.getOrNull(2))
                        else -> "unknown"
                    }
                }.getOrElse { "failed: ${it.javaClass.simpleName}" }
            println(if (says == Unit) "ok" else "$says")
        }
    }
    exitProcess(0)
}

private fun meal(grams: Double) =
    Instant.now().let { Treatment(UUID.randomUUID().toString(), TreatmentKind.Carbs, grams, it, modifiedAt = it, origin = TreatmentOrigin.Phone) }

private fun near(phone: PhoneNearby, does: String, frame: String?): String {
    val done =
        when (does) {
            "connects" -> phone.connects(Connection({ println("~frame ${Base64.getEncoder().encodeToString(it)}") }, { println("~closed") }))
            "writes" -> phone.writes(Base64.getDecoder().decode(frame))
            else -> true.also { phone.hangUp() }
        }
    return if (done) "ok" else "no"
}
