// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.medtrum.EasyView
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** An EasyView of this machine: any email signs in with [password] and follows [people]. The shapes are contracts/sources/medtrum's. */
class FakeEasyView : AutoCloseable {
    /** [units]: their active insulin; null = no pump. */
    data class Followed(
        val uid: Int,
        val name: String,
        val units: Double?,
    )

    @Volatile var people = listOf(ANNA, LUCIA)

    @Volatile var password = PASSWORD

    /** The session it takes; another number ends every one it gave. */
    @Volatile var session = 1

    /** How long it takes to answer (ms). */
    @Volatile var slow = 0L

    /** It hangs up without an answer. */
    @Volatile var silent = false

    /** What it answers every call with; 0 = as it should. */
    @Volatile var code = 0
    val logins = AtomicInteger()

    /** How often it was asked for the people. */
    val asked = AtomicInteger()

    private val threads = Executors.newCachedThreadPool { r -> Thread(r).also { it.isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = threads
        server.createContext("/") { x ->
            val form = x.requestBody.readBytes().decodeToString().split('&')
            val login = x.requestURI.path == EasyView.LOGIN
            (if (login) logins else asked).incrementAndGet()
            Thread.sleep(slow)
            if (silent) {
                x.close()
                return@createContext
            }
            val ok = if (login) "password=$password" in form else x.requestHeaders.getFirst("Cookie") == "session=$session"
            if (login && ok) x.responseHeaders.add("Set-Cookie", "session=$session; Path=/; HttpOnly")
            val body = (if (!ok) """{"res":"ERR","msg":"made up"}""" else if (login) """{"res":"OK","uid":80001,"usertype":"M"}""" else list()).encodeToByteArray()
            x.responseHeaders.add("Content-Type", "application/json")
            x.sendResponseHeaders(if (code != 0) code else 200, body.size.toLong())
            x.responseBody.use { it.write(body) }
        }
        server.start()
    }

    private fun list(): String {
        val now = System.currentTimeMillis() / 1000
        return people.joinToString(",", """{"res":"OK","monitorlist":[""", "]}") { p ->
            val pump = p.units?.let { ""","pump_status":{"updateTime":$now,"status":32,"iob":$it,"remainingDose":67.8,"remainingTime":930,"serial":100000001}""" }
            """{"uid":${p.uid},"real_name":"${p.name}","username":"made-up@example.com"${pump.orEmpty()}}"""
        }
    }

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }

    companion object {
        const val PASSWORD = "made-up-password"

        /** She has no pump. */
        val ANNA = Followed(70001, "Anna", null)
        val LUCIA = Followed(70002, "Lucía", 2.5)
        val MARC = Followed(70003, "Marc", 1.25)
    }
}
