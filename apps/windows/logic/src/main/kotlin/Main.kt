// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlin.system.exitProcess

private const val FAILED = 1
private const val DAMAGED = 75
private const val OTHER_VERSION = 77

/**
 * The process behind the windows. It talks over its input and output (Messages.kt) and ends with them: its parent gone, nothing is
 * left behind. `--test`: the messages are its clock and its world ([TestWorld]); `--test disk`: that world outlives the process. Its
 * servers: [TestServers].
 */
fun main(args: Array<String>) {
    val pipe = Pipe(System.`in`, System.out)
    System.setOut(System.err) // nothing else may write into the pipe
    // whatever dies takes the process with it: one that lives on and is deaf would look slow for a while, and nobody would be alerted
    Thread.setDefaultUncaughtExceptionHandler { _, e ->
        System.err.println("ended by ${e.javaClass.simpleName}: ${e.stackTrace.firstOrNull()}")
        pipe.flush(300)
        exitProcess(FAILED)
    }
    val servers = TestServers(args).also { it.onlyThisPc() }
    val start = pipe.next() as? Start ?: exitProcess(0)
    pipe.send(Hello(VERSION, Logic.BUILD))
    if (start.v != VERSION) {
        pipe.flush(500)
        exitProcess(OTHER_VERSION)
    }
    Locale.setDefault(Locale.forLanguageTag(start.language))
    TimeZone.setDefault(TimeZone.getTimeZone(start.zone))
    val told = if ("--test" in args) ToldTime() else null
    val dir = File(start.data)
    val logic =
        Logic(
            Setup(
                dir = dir,
                lock = if ("windows" in System.getProperty("os.name").lowercase()) KeyLock.Dpapi else KeyLock.None,
                relays = servers.relays,
                lluServer = servers.libreLinkUp,
                careLinkServer = servers.careLink,
                easyViewServer = servers.easyView,
                // the next start sets it aside and tells the window
                restart = { why ->
                    System.err.println(why)
                    pipe.flush(500)
                    exitProcess(DAMAGED)
                },
            ),
            pipe::send,
            told ?: RealTime(),
        )
    logic.given.put(start.settings)
    logic.network.set(start.online)
    // the window's questions, one after the other; the start goes first
    val questions = Channel<Question>(Channel.UNLIMITED)
    logic.scope.launch {
        val world = told?.let { TestWorld(logic, it, File(dir, "test-world.json").takeIf { "disk" in args }, pipe::send) }
        var states: States? = null
        try {
            if (world != null) {
                logic.startTest()
                world.open()
                States(logic, pipe::send).once()
            } else {
                states = begin(logic, pipe)
            }
        } catch (e: Throwable) {
            // an Error too: a native library that isn't there or can't be loaded
            System.err.println("the start failed: ${e.javaClass.simpleName}${e.cause?.let { ", ${it.javaClass.simpleName}" }.orEmpty()}")
            pipe.flush(500)
            exitProcess(FAILED)
        }
        pipe.send(Ready)
        if (world != null) {
            for (question in questions) world.answer(question)
        } else {
            launch { logic.loop.run() }
            val answers = Answers(logic, pipe::send) { states?.now() }
            for (question in questions) answers.answer(question)
        }
    }
    while (true) {
        when (val m = pipe.next()) {
            null -> end(logic, pipe, null, 1_500)

            // it goes past everything that waits: the rules wait for it
            is RangSo -> logic.rang(m)

            is Quit -> end(logic, pipe, m.q, 1_500)

            is Ends -> end(logic, pipe, m.q, 700)

            is Question -> questions.trySend(m)

            is Start -> Unit

            is NotDone -> System.err.println("the window couldn't take ${m.q}: ${m.why.take(20)}")

            // the phone nearby: this side of it isn't written yet, and `radio` is never asked for
            is Nearby, is Frame, is Wrote -> Unit
        }
    }
}

/** Everything is saved with each input: only the one under way is waited for, and a token of CareLink's that is being renewed. */
private fun end(
    logic: Logic,
    pipe: Pipe,
    q: Int?,
    ms: Long,
): Nothing {
    runBlocking {
        withTimeoutOrNull(ms) {
            launch(start = CoroutineStart.UNDISPATCHED) { logic.miniMed.ends() }
            logic.alerts.refreshUi()
        }
    }
    q?.let { pipe.send(Ok(it)) }
    pipe.flush(100)
    exitProcess(0)
}

/** The start's own work, each piece of it telling that it goes on; then every state once. */
internal suspend fun begin(
    logic: Logic,
    pipe: Pipe,
): States {
    var told = 0L

    fun step(what: String) {
        val now = System.nanoTime()
        if (told != 0L && now - told < 1_000_000_000) return
        told = now
        pipe.send(Beat(starting = what))
    }
    logic.start(::step)
    logic.presenter.clearWhatEnded()
    logic.scope.launch { Damages(logic.data.corruption, pipe::send).tell() }
    val states = States(logic, pipe::send)
    logic.tells = states::now
    states.once()
    val readings = ReadingsOut(logic.readings, logic.rawReadings, logic.moment.clock, pipe::send)
    logic.sentHistory = { if (logic.histories.value.let { it != null && it == logic.sentOf.value }) readings.sentHistory else -1 }
    readings.first { step("readings") }
    logic.sentOf.value = logic.histories.value
    states.follow(logic.scope)
    logic.follow()
    logic.scope.launch { readings.follow(logic.hub.state.map { it.recent }, logic.trends, logic.data.historyBroughtBack, logic.histories, logic.sentOf) }
    return states
}
