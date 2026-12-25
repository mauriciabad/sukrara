// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.minutes

/**
 * Live readings while a site's old history comes back (#404), on virtual time: the pause between two pages, the wait for the
 * next reading and the clock all go by the test's scheduler, so half an hour of read-back takes no real waiting.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NightscoutReadBackTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    /** One question for entries: when (s since the start), and until when a read-back's page reaches (null = a live read). */
    private class Asked(
        val atS: Long,
        val host: String,
        val pageUntilMs: Long?,
    )

    /** A phone and its person's site: a reading a minute, [pages] of 1,000 of them older than the live day. */
    private class Phone(
        private val scope: TestScope,
        pages: Int,
        private val own: Boolean = true,
    ) {
        private val start = Instant.parse("2026-11-18T12:00:00Z")
        val clock =
            object : Clock {
                override fun now(): Instant = start.plusMillis(scope.currentTime)

                override val zone: ZoneId = ZoneOffset.UTC
            }
        private val first = start.toEpochMilli() - (DAY_MIN + pages * 1000L - 1) * MINUTE

        /** A low from this minute on (since the start), as long as it says. */
        var low: LongRange = LongRange.EMPTY

        /** What the live reads and the pages of a read-back are answered with. */
        var liveStatus = 200
        var pageStatus = 200

        val asked = ArrayList<Asked>()
        var treatmentsAsked = 0
        val live get() = asked.filter { it.pageUntilMs == null }.map { it.atS }
        val back get() = asked.filter { it.pageUntilMs != null }

        /** What the hub got, and when (s since the start) it first had the low. */
        val got = ArrayList<Reading>()
        var lowHeardS: Long? = null

        val state = InMemoryStateStore(NsSourceState())
        val config =
            object : NsSourceConfig {
                val flow = MutableStateFlow(NsSourceSettings())
                override val data: Flow<NsSourceSettings> = flow

                override suspend fun set(settings: NsSourceSettings) {
                    flow.value = settings
                }
            }
        private val io = StandardTestDispatcher(scope.testScheduler)
        private val http = OkHttpClient.Builder().addInterceptor { answer(it.request()) }.build()
        val account = NightscoutAccount(InMemorySecureStore(), http, clock, io)
        lateinit var source: NightscoutSource
        private var app: Job? = null

        suspend fun fill() = state.data.first().fill

        suspend fun connect() {
            assertTrue(account.connect(SITE, TOKEN).second is NsConnectResult.Connected)
            config.set(NsSourceSettings(url = SITE))
            asked.clear()
            open()
        }

        fun open() {
            source =
                NightscoutSource(
                    config,
                    account,
                    state,
                    InMemoryTreatmentsRepository(),
                    { null },
                    NetworkState.Always,
                    http,
                    clock,
                    io,
                    log = { SentLog.line(it) },
                    own = flowOf(own),
                    // every day is held: no missing days are asked for after everything came back
                    slots = { from, to -> (from.epochSecond / 3600..to.epochSecond / 3600).associateWith { 12 } },
                )
            app =
                scope.backgroundScope.launch(io) {
                    source.readings.collect { batch ->
                        got += batch
                        if (batch.any { it.mgdl == LOW && it.t >= start }) lowHeardS = lowHeardS ?: (scope.currentTime / 1000)
                    }
                }
            scope.runCurrent()
        }

        fun close() {
            app?.cancel()
            scope.runCurrent()
        }

        fun later(seconds: Long) {
            scope.advanceTimeBy(seconds * 1000)
            scope.runCurrent()
        }

        private fun answer(r: Request): Response {
            fun q(k: String) = r.url.queryParameter(k)
            val path = r.url.encodedPath
            if (path.startsWith("/api/v2/authorization/request/")) {
                return reply(r, """{"token":"jwt-1","exp":${clock.now().epochSecond + 86_400}}""")
            }
            if (path == "/api/v1/treatments.json") {
                if (q("find[created_at][\$gte]") != null) treatmentsAsked++
                return reply(r, "[]")
            }
            if (path != "/api/v1/entries/sgv.json") return reply(r, "", 404)
            val from = q("find[date][\$gte]")?.toLong() ?: 0
            val until = q("find[date][\$lt]")?.toLong()
            // everything the site has: only a read-back asks that
            val page = until != null && from == NightscoutSource.EVERYTHING_S * 1000
            asked += Asked(scope.currentTime / 1000, r.url.host, until.takeIf { page })
            val status = if (page) pageStatus else liveStatus
            if (status != 200) return reply(r, "", status)
            val newest = ((until ?: (clock.now().toEpochMilli() + 1)) - 1) / MINUTE * MINUTE
            val count = minOf((newest - maxOf(from, first)).floorDiv(MINUTE) + 1, q("count")!!.toLong()).coerceAtLeast(0)
            val docs =
                (0 until count).joinToString(",", "[", "]") { i ->
                    val t = newest - i * MINUTE
                    // an old page: its two ends are glucose, so years of it are read in no time
                    if (page && i != 0L && i != count - 1) CAL else """{"type":"sgv","sgv":${mgdl(t)},"date":$t}"""
                }
            return reply(r, docs)
        }

        private fun mgdl(t: Long) = if ((t - start.toEpochMilli()) / MINUTE in low && t >= start.toEpochMilli()) LOW else 120

        private fun reply(
            r: Request,
            body: String,
            code: Int = 200,
        ) = Response
            .Builder()
            .request(r)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("")
            .body(body.toResponseBody())
            .build()

        /** No page twice, none left out, a second at least between two: each goes on where the one before ended. */
        fun assertOnePageAfterTheOther(pages: List<Asked> = back) {
            for ((a, b) in pages.zipWithNext()) {
                assertEquals("a page skipped or asked twice", a.pageUntilMs!! - 1000 * MINUTE, b.pageUntilMs)
                assertTrue("two pages within a second", b.atS > a.atS)
            }
        }

        fun assertAllCame() = assertEquals("the site's first reading", first, got.minOf { it.t }.toEpochMilli())
    }

    private fun phone(
        pages: Int,
        own: Boolean = true,
        test: suspend Phone.() -> Unit,
    ) = runTest(timeout = 5.minutes) {
        val phone = Phone(this, pages, own)
        phone.connect()
        phone.test()
        phone.close()
    }

    @Test
    fun `a low while three years come back is heard as soon as without a read-back`() {
        lateinit var without: List<Long>
        var alone: Long? = null
        var treatments = 0
        phone(pages = 1600, own = false) {
            low = 13L..40L
            later(HOUR)
            assertTrue(back.isEmpty())
            without = live
            alone = lowHeardS
            treatments = treatmentsAsked
        }
        phone(pages = 1600) {
            low = 13L..40L
            later(HOUR)
            assertNotNull("never heard", lowHeardS)
            assertTrue("a low of minute 13 heard ${lowHeardS!! / 60} min after the start, ${alone!! / 60} without", lowHeardS == alone)
            assertEquals("the live reads", without, live)
            assertEquals("the treatments go with them", treatments, treatmentsAsked)
            assertEquals(1600, back.size)
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole)
            assertNull(source.view.first().pulling)
        }
    }

    @Test
    fun `a stop in the middle ends it at once, and the person's ask goes on where it was`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            val before = back.size
            assertTrue("$before", before in 60..399)
            source.stopPull()
            later(2)
            assertTrue(fill().off)
            assertNull(source.view.first().pulling)
            val stopped = back.size
            assertTrue(stopped - before <= 1)
            later(HOUR)
            assertEquals("nothing by itself", stopped, back.size)
            assertTrue("the live reads go on", live.last() > HOUR)
            source.pullHistory()
            later(10 * MINUTE_S)
            // the place kept is a page behind what the hub got: that page again, nothing else
            assertEquals(back[stopped - 1].pageUntilMs, back[stopped].pageUntilMs)
            assertOnePageAfterTheOther(back.drop(stopped))
            assertAllCame()
            assertTrue(fill().whole && !fill().off)
        }

    @Test
    fun `a stop is heard while the site doesn't answer`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            liveStatus = 500
            later(3 * MINUTE_S)
            source.stopPull()
            later(2)
            assertTrue(fill().off)
            assertNull(source.view.first().pulling)
        }

    @Test
    fun `a live read that fails holds the read-back, which goes on where it was`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            liveStatus = 429
            later(5 * MINUTE_S)
            val held = back.size
            later(4 * MINUTE_S)
            assertEquals("no page while the site asks to wait", held, back.size)
            liveStatus = 200
            later(20 * MINUTE_S)
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `a page that fails leaves the live reads alone, and an hour later it goes on where it was`() {
        lateinit var without: List<Long>
        phone(pages = 400, own = false) {
            later(2 * HOUR)
            without = live
        }
        for (status in listOf(500, 429)) {
            phone(pages = 400) {
                later(3 * MINUTE_S)
                pageStatus = status
                later(MINUTE_S)
                val failed = back.size
                assertEquals(1, fill().failures)
                assertTrue(!fill().off && fill().wholeTo > 0)
                pageStatus = 200
                later(50 * MINUTE_S)
                assertEquals("$status: not before an hour", failed, back.size)
                later(66 * MINUTE_S)
                assertEquals("$status: the live reads", without, live)
                assertEquals(back[failed - 2].pageUntilMs, back[failed].pageUntilMs)
                assertOnePageAfterTheOther(back.drop(failed))
                assertAllCame()
                assertTrue(fill().whole)
            }
        }
    }

    @Test
    fun `the app ended in the middle, it goes on where it was once 30 minutes have passed`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            close()
            val before = back.size
            open()
            later(20 * MINUTE_S)
            assertEquals(before, back.size)
            later(25 * MINUTE_S)
            assertEquals(back[before - 1].pageUntilMs, back[before].pageUntilMs)
            assertOnePageAfterTheOther(back.drop(before))
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `another site chosen in the middle, nothing more of the earlier one, and its own history comes back`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            assertTrue(account.connect(OTHER, TOKEN, savedRoot = SITE).second is NsConnectResult.Connected)
            asked.clear()
            got.clear()
            config.set(NsSourceSettings(url = OTHER))
            account.settled()
            later(20 * MINUTE_S)
            assertTrue(asked.none { "https://${it.host}" == SITE })
            assertTrue("${back.size}", back.size in 400..401)
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `the person's history deleted in the middle, the same site brings everything back from the start`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            val before = back.size
            val newest = back.first().pageUntilMs!!
            source.leavePerson()
            later(20 * MINUTE_S)
            val again = back.drop(before)
            assertTrue("from the live day on again", again.first().pageUntilMs!! >= newest)
            assertAllCame()
            assertTrue(fill().whole)
        }

    private companion object {
        const val SITE = "https://first.test"
        const val OTHER = "https://other.test"
        const val TOKEN = "reader-0123456789abcdef"
        const val MINUTE = 60_000L
        const val MINUTE_S = 60L
        const val HOUR = 3600L
        const val DAY_MIN = 24 * 60L
        const val LOW = 52
        const val CAL = """{"type":"cal"}"""
    }
}
