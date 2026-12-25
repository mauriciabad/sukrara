// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.SleepingPhone
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.EventListener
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
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes

/**
 * Live readings while a site's old history comes back (#404), on virtual time: the pause between two pages, a page's slow answer,
 * the wait for the next reading and the clock all go by the test's scheduler, so half an hour of read-back takes no real waiting.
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
        val count: Int,
    )

    /**
     * OkHttp's threads, on the test's time: a call made beside the live reads (a page's) is answered [takesMs] after it was made,
     * one that was cancelled at once.
     */
    private class OnTestTime(
        private val scope: TestScope,
        private val on: CoroutineDispatcher,
        private val takesMs: (Request) -> Long,
    ) : AbstractExecutorService() {
        /** The last call made: the one [execute] gets, in the same step. */
        lateinit var made: Call

        override fun execute(command: Runnable) {
            val call = made
            scope.backgroundScope.launch(on) {
                val until = scope.currentTime + takesMs(call.request())
                while (scope.currentTime < until && !call.isCanceled()) delay(minOf(until - scope.currentTime, 1_000))
                command.run()
            }
        }

        override fun shutdown() = Unit

        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(
            timeout: Long,
            unit: TimeUnit,
        ) = true
    }

    /**
     * A phone and its person's site (another person's at [OTHER]): a reading a minute, [pages] of 1,000 of them older than the live
     * day. [sleeping]: the phone can be put to sleep, and then [scope]'s time is only its time awake.
     */
    private class Phone(
        private val scope: TestScope,
        pages: Int,
        private val own: Boolean = true,
        /** Every document of an old page is glucose, else only its two ends are, so years of it are read in no time. */
        private val full: Boolean = false,
        private val sleeping: SleepingPhone? = null,
    ) {
        private val start = START
        val clock: Clock =
            sleeping?.clock ?: object : Clock {
                override fun now(): Instant = start.plusMillis(scope.currentTime)

                override val zone: ZoneId = ZoneOffset.UTC
            }
        private val nowS get() = Duration.between(start, clock.now()).seconds
        val first = start.toEpochMilli() - (DAY_MIN + pages * 1000L - 1) * MINUTE

        /** A low from this minute on (since the start), as long as it says. */
        var low: LongRange = LongRange.EMPTY

        /** The documents of these times (epoch ms) have [holeSgv] as their `sgv`: a sensor's error code, or no number. */
        var hole: LongRange = LongRange.EMPTY
        var holeSgv = "10"

        /** What the live reads and the pages of a read-back are answered with. */
        var liveStatus = 200
        var pageStatus = 200

        /** The pages (the first one asked is 1) that fail, each once. */
        val failing = HashSet<Int>()

        /** How long a page of 1,000 readings takes to arrive (s), a smaller one less by as much. */
        var pageS = 0L

        val asked = ArrayList<Asked>()
        var treatmentsAsked = 0
        val live get() = asked.filter { it.pageUntilMs == null }.map { it.atS }
        val back get() = asked.filter { it.pageUntilMs != null }

        /** What the hub stored, how long it takes for a batch (s), and when (s since the start) it first had the low. */
        val got = ArrayList<Reading>()
        var storingS = 0L
        var lowHeardS: Long? = null

        /** The phone's disk is full: the hub goes on without what it refused. */
        var diskFull = false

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
        private val threads = OnTestTime(scope, io) { r -> if (isPage(r)) pageS * r.count() else 0 }
        private val http =
            OkHttpClient
                .Builder()
                .dispatcher(Dispatcher(threads))
                .eventListener(
                    object : EventListener() {
                        override fun callStart(call: Call) {
                            threads.made = call
                            ask(call.request())
                        }
                    },
                ).addInterceptor { answer(it.request()) }
                .build()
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
                    wakes = sleeping?.wakes ?: Wakes.none { clock.now().toEpochMilli() },
                    stores = { !diskFull },
                )
            app =
                scope.backgroundScope.launch(io) {
                    source.readings.collect { batch ->
                        delay(storingS * 1000)
                        if (diskFull) return@collect
                        got += batch
                        if (batch.any { it.mgdl == LOW && it.t >= start }) lowHeardS = lowHeardS ?: nowS
                    }
                }
            scope.runCurrent()
        }

        fun close() {
            app?.cancel()
            scope.runCurrent()
        }

        fun later(seconds: Long) {
            if (sleeping != null) return sleeping.awake(seconds.toInt())
            scope.advanceTimeBy(seconds * 1000)
            scope.runCurrent()
        }

        /** What is under way now goes on, and no time passes. */
        fun atOnce() = scope.runCurrent()

        private fun Request.count() = url.queryParameter("count")!!.toInt()

        /** Everything the site has: only a read-back asks that. */
        private fun isPage(r: Request) =
            r.url.queryParameter("find[date][\$lt]") != null &&
                r.url.queryParameter("find[date][\$gte]") == (NightscoutSource.EVERYTHING_S * 1000).toString()

        /** A question as it is asked: its answer may come much later, or never. */
        private fun ask(r: Request) {
            if (r.url.encodedPath != "/api/v1/entries/sgv.json") return
            val until = r.url.queryParameter("find[date][\$lt]")?.toLong()
            asked += Asked(nowS, r.url.host, until.takeIf { isPage(r) }, r.count())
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
            val page = isPage(r)
            if (page && failing.remove(back.size)) return reply(r, "", 503)
            val status = if (page) pageStatus else liveStatus
            if (status != 200) return reply(r, "", status)
            val newest = ((until ?: (clock.now().toEpochMilli() + 1)) - 1) / MINUTE * MINUTE
            val count = minOf((newest - maxOf(from, first)).floorDiv(MINUTE) + 1, q("count")!!.toLong()).coerceAtLeast(0)
            val docs =
                (0 until count).joinToString(",", "[", "]") { i ->
                    val t = newest - i * MINUTE
                    val sgv = if (t in hole) holeSgv else "${mgdl(r, t)}"
                    if (page && !full && i != 0L && i != count - 1) CAL else """{"type":"sgv","sgv":$sgv,"date":$t}"""
                }
            return reply(r, docs)
        }

        private fun mgdl(
            r: Request,
            t: Long,
        ) = when {
            (t - start.toEpochMilli()) / MINUTE in low && t >= start.toEpochMilli() -> LOW
            "https://${r.url.host}" == OTHER -> OTHERS
            else -> YOURS
        }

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

        /**
         * None left out, a second at least between two: each goes on where the one before ended. Only one that a live read cut short is
         * asked again.
         */
        fun assertOnePageAfterTheOther(pages: List<Asked> = back) {
            val live = live
            for ((a, b) in pages.zipWithNext()) {
                val cut = a.pageUntilMs == b.pageUntilMs && live.any { it in a.atS..b.atS }
                if (!cut) assertEquals("a page skipped or asked twice", a.pageUntilMs!! - a.count * MINUTE, b.pageUntilMs)
                assertTrue("two pages within a second", b.atS > a.atS)
            }
        }

        /** Back to the site's first reading; with every document of it glucose ([full]), none is missing on the way. */
        fun assertAllCame() {
            val all = got.map { it.t.toEpochMilli() }.distinct().sorted()
            assertEquals("the site's first reading", first, all.first())
            if (full) assertTrue("a hole", all.zipWithNext().all { (a, b) -> b - a == MINUTE })
        }
    }

    private fun phone(
        pages: Int,
        own: Boolean = true,
        full: Boolean = false,
        test: suspend Phone.() -> Unit,
    ) = runTest(timeout = 5.minutes) {
        val phone = Phone(this, pages, own, full)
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
            // and those that were on their way as a live read was due
            assertTrue("${back.size} pages", back.size in 1600..1700)
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole)
            assertNull(source.view.first().pulling)
        }
    }

    @Test
    fun `a page slower than the wait holds up no live read, and everything still comes`() {
        lateinit var without: List<Long>
        var alone: Long? = null
        phone(pages = 2, own = false) {
            low = 13L..600L
            later(HOUR)
            without = live
            alone = lowHeardS
        }
        for (seconds in listOf(100L, 3600L)) {
            phone(pages = 2, full = true) {
                low = 13L..600L
                pageS = seconds
                later(HOUR)
                assertEquals("$seconds: the live reads", without, live)
                assertEquals("$seconds: the low", alone, lowHeardS)
                assertEquals("$seconds: a page cut short isn't a failure", 0, fill().failures)
                var hours = 0
                while (!fill().whole && hours++ < 80) later(HOUR)
                assertTrue("$seconds: never at its end", fill().whole)
                assertAllCame()
            }
        }
    }

    /**
     * Old Dexcom histories hold a sensor's error codes in a row, some sites documents without a number. A slow site is read in small
     * pages, and one that holds nothing else is neither the site's end nor a failure.
     */
    @Test
    fun `a small page without glucose leads further back`() {
        for (sgv in listOf("10", "null")) {
            phone(pages = 1, full = true) {
                hole = first + 300 * MINUTE..first + 400 * MINUTE
                holeSgv = sgv
                pageS = 3600
                var hours = 0
                while (!fill().whole && hours++ < 80) later(HOUR)
                assertTrue("$sgv: never at its end", fill().whole)
                assertEquals("$sgv: a failure", 0, fill().failures)
                val all = got.map { it.t.toEpochMilli() }.distinct().sorted()
                assertEquals("$sgv: what is before the hole never came", first, all.first())
                assertEquals(listOf(102L), all.zipWithNext { a, b -> (b - a) / MINUTE }.filter { it > 1 })
            }
        }
    }

    @Test
    fun `asleep, no alarm waits for a page on its way`() {
        val reads =
            listOf(false, true).map { own ->
                lateinit var live: List<Long>
                runTest(timeout = 5.minutes) {
                    val sleeping = SleepingPhone(this, FakeClock(START, ZoneOffset.UTC))
                    val phone = Phone(this, pages = 400, own = own, sleeping = sleeping)
                    phone.connect()
                    phone.later(20)
                    // the connection dies as the phone falls asleep: the page's answer never comes
                    phone.pageS = 100 * HOUR
                    val awake = phone.back.size
                    sleeping.sleep(2 * HOUR)
                    assertEquals("a page was on its way", own, phone.back.size > awake)
                    assertEquals(0, phone.fill().failures)
                    live = phone.live
                    phone.close()
                }
                live
            }
        assertTrue("${reads[0]}", reads[0].size > 20)
        assertEquals("the live reads", reads[0], reads[1])
    }

    @Test
    fun `a kick leaves the page on its way and asks for the glucose at once`() =
        phone(pages = 100) {
            later(20)
            pageS = HOUR
            later(5)
            val (before, pages) = live.size to back.size
            source.kick()
            atOnce()
            assertEquals(before + 1, live.size)
            pageS = 0
            later(10 * MINUTE_S)
            assertEquals("that page again", back[pages - 1].pageUntilMs, back[pages].pageUntilMs)
            assertOnePageAfterTheOther(back.drop(pages))
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `a failure is forgotten once it got further`() =
        phone(pages = 200) {
            failing += listOf(40, 90, 150)
            later(4 * HOUR)
            assertTrue("$failing", failing.isEmpty())
            assertTrue(fill().whole)
            assertAllCame()
        }

    @Test
    fun `what the full phone refused is asked for again, in the middle and at the last page`() =
        phone(pages = 60, full = true) {
            later(20)
            diskFull = true
            later(10)
            diskFull = false
            assertEquals(1, fill().failures)
            // the refused page was asked twice: one more is left now
            var seconds = 0
            while (back.size < 60 && seconds++ < 2 * HOUR) later(1)
            diskFull = true
            later(10)
            diskFull = false
            assertTrue("the last page was refused", !fill().whole)
            later(5 * HOUR)
            assertTrue(fill().whole)
            assertAllCame()
        }

    @Test
    fun `its place is never ahead of what the hub has stored, nor its end`() =
        phone(pages = 12) {
            storingS = 5
            val day = START.epochSecond - DAY_MIN * MINUTE_S
            var seconds = 0
            while (!fill().whole && seconds++ < HOUR) {
                later(1)
                val to = fill().wholeTo
                if (to in 1 until day) assertTrue("ahead", got.minOf { it.t }.epochSecond <= to)
            }
            assertTrue(fill().whole)
            assertAllCame()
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
            assertEquals(before, stopped)
            later(HOUR)
            assertEquals("nothing by itself", stopped, back.size)
            assertTrue("the live reads go on", live.last() > HOUR)
            source.pullHistory()
            later(10 * MINUTE_S)
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole && !fill().off)
        }

    @Test
    fun `a stop while a page is on its way ends it at once`() =
        phone(pages = 100) {
            later(20)
            pageS = HOUR
            liveStatus = 500
            later(5)
            val asked = back.size
            source.stopPull()
            atOnce()
            assertTrue(fill().off)
            assertNull(source.view.first().pulling)
            pageS = 0
            liveStatus = 200
            later(HOUR)
            assertEquals(asked, back.size)
            source.pullHistory()
            later(10 * MINUTE_S)
            assertAllCame()
            assertTrue(fill().whole)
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
            liveStatus = 500
            later(5 * MINUTE_S)
            val held = back.size
            later(4 * MINUTE_S)
            assertEquals("no page while the site fails", held, back.size)
            liveStatus = 200
            later(20 * MINUTE_S)
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `too many requests, said to a live read, hold the read-back for an hour`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            liveStatus = 429
            later(MINUTE_S)
            liveStatus = 200
            val held = back.size
            later(50 * MINUTE_S)
            assertEquals("not before an hour", held, back.size)
            later(HOUR)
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
                assertEquals(back[failed - 1].pageUntilMs, back[failed].pageUntilMs)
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
            assertOnePageAfterTheOther()
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `another person's site chosen while a page is on its way, nothing more of the earlier one, and its own comes back`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            pageS = 2
            later(1)
            assertTrue(account.connect(OTHER, TOKEN, savedRoot = SITE).second is NsConnectResult.Connected)
            asked.clear()
            got.clear()
            config.set(NsSourceSettings(url = OTHER))
            account.settled()
            later(5)
            pageS = 0
            later(20 * MINUTE_S)
            assertTrue(asked.none { "https://${it.host}" == SITE })
            assertTrue("one of the earlier site's", got.isNotEmpty() && got.all { it.mgdl == OTHERS })
            assertAllCame()
            assertTrue(fill().whole)
        }

    @Test
    fun `the person's history deleted in the middle, the same site brings everything back from the start`() =
        phone(pages = 400) {
            later(3 * MINUTE_S)
            pageS = HOUR
            later(5)
            val before = back.size
            val newest = back.first().pageUntilMs!!
            source.leavePerson()
            atOnce()
            assertNull(source.view.first().pulling)
            pageS = 0
            later(20 * MINUTE_S)
            val again = back.drop(before)
            assertTrue("from the live day on again", again.first().pageUntilMs!! >= newest)
            assertAllCame()
            assertTrue(fill().whole)
        }

    private companion object {
        val START: Instant = Instant.parse("2026-11-18T12:00:00Z")
        const val SITE = "https://first.test"
        const val OTHER = "https://other.test"
        const val TOKEN = "reader-0123456789abcdef"
        const val MINUTE = 60_000L
        const val MINUTE_S = 60L
        const val HOUR = 3600L
        const val DAY_MIN = 24 * 60L
        const val LOW = 52
        const val YOURS = 120
        const val OTHERS = 91
        const val CAL = """{"type":"cal"}"""
    }
}
