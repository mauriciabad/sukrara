// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.net.InetSocketAddress
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList

/** Everything Juggluco holds, brought back once (#299), against a fake Juggluco on loopback serving 60 days. */
class JugglucoHistoryTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val now = Instant.parse("2026-12-14T12:00:00Z")
    private val clock = FakeClock(now, ZoneOffset.UTC)
    private val store = InMemoryStateStore(FillMemory())
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    /** Juggluco's first reading: a read-back of everything ends there. */
    private val first = now - Duration.ofDays(60)

    /** Each page asked: its query, raw (Juggluco's own form: brackets and the dollar sign as they are). */
    private val asked = CopyOnWriteArrayList<String>()
    private val stored = Collections.synchronizedList(ArrayList<Reading>())

    @Volatile private var failing = false

    @Volatile private var onPage: () -> Unit = {}

    @Before
    fun setUp() {
        // every 5 minutes from `first`, newest first below `$lt` (whole seconds, left out), `count` at most
        server.createContext("/api/v1/entries.json") { ex ->
            val q = ex.requestURI.rawQuery
            asked += q
            onPage()
            if (failing) {
                ex.sendResponseHeaders(500, -1)
                ex.close()
                return@createContext
            }

            fun param(k: String) = q.substringAfter("$k=", "").substringBefore('&').toLong()
            val count = param("count")
            val lt = param("find[date][\$lt]") / 1000
            val out = ArrayList<String>()
            var t = (lt - 1) / 300 * 300
            while (t >= first.epochSecond && out.size < count) {
                out += """{"date":${t * 1000},"sgv":120,"delta":0,"direction":"Flat","device":"Juggluco"}"""
                t -= 300
            }
            val body = out.joinToString(",", "[", "]").encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun tearDown() = server.stop(0)

    private fun source() = JugglucoSource(OkHttpClient(), "http://127.0.0.1:${server.address.port}") { ZoneOffset.UTC }

    private fun history() = JugglucoHistory(store, clock, pagePause = Duration.ZERO, log = { SentLog.line(it) })

    private fun ltOf(q: String) = q.substringAfter("find[date][\$lt]=").toLong()

    /** Runs [h] as the source does, connected: its job. */
    private fun kotlinx.coroutines.CoroutineScope.start(h: JugglucoHistory): Job {
        val s = source()
        val job =
            launch(Dispatchers.IO) {
                try {
                    h.run(s) { stored += it }
                } finally {
                    s.cancelCall()
                }
            }
        h.connected(true)
        return job
    }

    @Test
    fun `everything Juggluco has comes back once, newest first, a page behind, then nothing more`() =
        runBlocking {
            val h = history()
            val job = start(h)
            val m = withTimeout(10_000) { store.data.first { it.whole } }
            assertEquals(0L, m.wholeTo)
            assertEquals("juggluco", m.account)
            // from where the live day starts, 5,000 readings 270 s apart a page, each page below the last, to the first
            assertEquals(
                "count=5000&interval=270&find[date][\$lt]=${(now - Duration.ofDays(1)).toEpochMilli()}",
                asked.first(),
            )
            assertEquals(4, asked.size)
            assertEquals(asked.map(::ltOf).sortedDescending(), asked.map(::ltOf))
            assertEquals(59 * 288, stored.size)
            assertTrue(stored.any { it.t == first })
            assertEquals(FillStatus.Fills, h.view.first().fill)
            // connected again later: nothing asked
            clock.instant = now + Duration.ofHours(2)
            h.connected(true)
            delay(500)
            assertEquals(4, asked.size)
            job.cancel()
        }

    @Test
    fun `cut short by the app ending, it goes on where it got to 30 minutes after its start`() =
        runBlocking {
            lateinit var job: Job
            onPage = { if (asked.size == 3) job.cancel() }
            job = start(history())
            job.join()
            onPage = {}
            val cut = store.data.first()
            // the third page was handed on maybe not stored yet: the place kept is where it starts
            assertEquals(ltOf(asked[2]), cut.wholeTo * 1000)
            assertTrue(!cut.whole && !cut.off && cut.failures == 0)
            val again = history()
            clock.instant = now + Duration.ofMinutes(10)
            val job2 = start(again)
            delay(500)
            assertEquals(3, asked.size)
            clock.instant = now + Duration.ofMinutes(31)
            again.connected(true)
            withTimeout(10_000) { store.data.first { it.whole } }
            assertEquals(ltOf(asked[2]), ltOf(asked[3]))
            job2.cancel()
        }

    @Test
    fun `a stop sticks until the person continues it, from where it stopped`() =
        runBlocking {
            val h = history()
            onPage = { if (asked.size == 2) h.stop() }
            val job = start(h)
            withTimeout(10_000) { store.data.first { it.off } }
            onPage = {}
            assertEquals(2, asked.size)
            assertEquals(FillStatus.Stopped, withTimeout(10_000) { h.view.first { it.fill == FillStatus.Stopped } }.fill)
            clock.instant = now + Duration.ofDays(1)
            h.connected(true)
            delay(500)
            assertEquals(2, asked.size)
            h.pull()
            withTimeout(10_000) { store.data.first { it.whole && !it.off } }
            assertEquals(ltOf(asked[1]), ltOf(asked[2]))
            job.cancel()
        }

    @Test
    fun `Juggluco not answering backs off an hour and the next try goes on where it got to`() =
        runBlocking {
            val h = history()
            onPage = { if (asked.size == 2) failing = true }
            val job = start(h)
            val m = withTimeout(10_000) { store.data.first { it.failures == 1 } }
            assertEquals(FillStatus.Retrying, h.view.first().fill)
            failing = false
            onPage = {}
            clock.instant = now + Duration.ofMinutes(59)
            h.connected(true)
            delay(500)
            assertEquals(2, asked.size)
            clock.instant = now + Duration.ofMinutes(60)
            h.connected(true)
            withTimeout(10_000) { store.data.first { it.whole } }
            assertEquals(m.wholeTo * 1000, ltOf(asked[2]))
            job.cancel()
        }
}
