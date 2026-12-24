// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.graph.CardPart
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.settings.SettingsSpec
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.transport.RelayAccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

private const val DAMAGED = 75
private const val BEAT_MS = 5_000L

/**
 * The process behind the windows: `--dir <data> --res <words and fonts> --lang en`. It talks over its input and output and
 * ends with them: its parent gone, nothing is left behind.
 */
fun main(args: Array<String>) {
    val began = ProcessHandle.current().info().startInstant().map { it.toEpochMilli() }.orElse(System.currentTimeMillis())
    fun arg(name: String) = args.indexOf("--$name").takeIf { it >= 0 }?.let { args[it + 1] }
    val pipe = Pipe(System.`in`, System.out)
    System.setOut(System.err) // nothing else may write into the pipe
    val language = Locale.forLanguageTag(arg("lang") ?: "en")
    Locale.setDefault(language)
    val logic =
        Logic(
            Start(
                dir = File(requireNotNull(arg("dir"))),
                res = File(requireNotNull(arg("res"))),
                language = language,
                lock = if ("windows" in System.getProperty("os.name").lowercase()) KeyLock.Dpapi else KeyLock.None,
                relays = arg("relay")?.let { RelayAccess.Local(listOf(it)) } ?: RelayAccess.Public,
                lluServer = arg("llu")?.let { it.substringBefore("://") to it.substringAfter("://") },
                restart = { why -> pipe.send("restart", "why" to why); exitProcess(DAMAGED) },
            ),
            pipe,
        )
    runBlocking { logic.start() }
    pipe.send("ready", "ms" to System.currentTimeMillis() - began, "pid" to ProcessHandle.current().pid())
    logic.scope.launch { while (true) { pipe.send("beat"); delay(BEAT_MS) } }
    logic.scope.launch { combine(logic.hub.state, logic.config, ::Pair).distinctUntilChanged().collect { (s, _) -> pipe.send("state", shown(s)) } }
    val pictures by lazy { Pictures(File(requireNotNull(arg("frames"))), logic) }
    while (true) {
        val m = pipe.next() ?: exitProcess(0)
        // a message that fails answers `failed`; the process goes on
        runCatching { runBlocking { answer(m, logic, pipe) { pictures } } }.onFailure { pipe.send("failed", "to" to m.text("m"), "why" to it.toString()) }
    }
}

/** The state in the few words the tray and the window's text need; the card itself is a picture. */
private fun shown(s: GlucoseState) =
    mapOf(
        "source" to s.spec?.kind?.id, "whose" to s.name, "mgdl" to s.latest?.mgdl, "t" to s.latest?.t?.epochSecond, "rate" to s.latest?.rate,
        "readings" to s.recent.size, "link" to s.source.toString(), "firing" to s.alerts.firingKinds, "status" to s.alerts.status.toString(),
        "mutedUntil" to s.alerts.mutedUntil?.epochSecond, "failed" to s.alerts.failedSteps,
    )

private suspend fun answer(m: JsonObject, logic: Logic, pipe: Pipe, pictures: () -> Pictures) {
    when (val what = m.need("m")) {
        "rang" -> logic.rang(m.need("slot"), m.need("ok").toBoolean())
        "mute" -> logic.alerts.mute(m.need("kind"), m.need("minutes").toInt())
        "unmute" -> logic.alerts.unmute(m.need("kind"))
        "muteAll" -> logic.alerts.muteAll(m.text("minutes")?.toInt())
        "unmuteAll" -> logic.alerts.unmuteAll()
        "remindLess" -> logic.alerts.remindLess(m.need("kind"))
        "remindAsUsual" -> logic.alerts.remindAsUsual(m.need("kind"))
        "seen" -> logic.alerts.acknowledge(m.need("kind"))
        "network" -> logic.network.set(m.need("on").toBoolean())
        // the PC woke up, or its clock changed: everything that waited looks again
        "awake" -> {
            logic.network.set(true)
            logic.wakes.rang()
            logic.hub.onClockChanged()
            logic.alerts.tick()
        }
        "invite" ->
            when (val found = logic.follower.engine.lookUp(m.need("link"))) {
                is InviteLookup.Found -> pipe.send("invited", "by" to found.invite.profile?.name).also { logic.invite = found.invite }
                is InviteLookup.Failed -> pipe.send("joined", "result" to found.result.toString())
            }
        "join" -> {
            val r = logic.follower.engine.join(requireNotNull(logic.invite), Profile(m.need("name"), null))
            logic.choose(SourceSpec(Person.Theirs, SourceKind.Sukrara))
            pipe.send("joined", "result" to r.toString())
        }
        "leave" -> pipe.send("left", "ok" to logic.follower.engine.unfollow(keepHistory = m.need("keep").toBoolean()))
        "signIn" -> {
            logic.choose(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            pipe.send("signedIn", "result" to logic.libreLinkUp.connect(m.need("email"), m.need("password")).toString())
        }
        "person" -> logic.libreLinkUp.choose(m.need("id"))
        "set" -> set(logic, m.need("id"), m.need("value"))
        "settings" -> pipe.send("settings", "file" to logic.data.settingsTransfer(emptyMap()).export())
        "draw" -> {
            val at =
                pictures().draw(
                    m.need("w").toInt(), m.need("h").toInt(), m.need("d").toFloat(), m.text("dark") == "true", CardPart.valueOf(m.text("part") ?: "ALL"),
                    m.text("now")?.toLong() ?: (System.currentTimeMillis() / 1000), m.text("end")?.toLong(), m.text("span")?.toLong(),
                )
            pipe.send("frame", "at" to at, "n" to m.text("n"))
        }
        "ping" -> pipe.send("pong")
        "gc" -> System.gc().also { pipe.send("heap", "kb" to Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1024 }) }
        else -> error("unknown message $what")
    }
}

/** One setting by its id in contracts/settings, as the schema's type. */
private suspend fun set(logic: Logic, id: String, value: String) {
    val s = logic.data.settings
    when (SettingsSpec.SETTINGS.first { it.id == id }.type) {
        "number" -> s.set(SchemaSettings.number(id), value.toDouble())
        "bool" -> s.set(SchemaSettings.bool(id, false), value.toBoolean())
        else -> s.set(SchemaSettings.text(id, ""), value)
    }
}
