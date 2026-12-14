// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.sensor.SensorInfo
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetSocketAddress
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Collections

class JugglucoSourceTest {
    private val zone = ZoneId.of("Europe/Madrid")

    /** Juggluco's sgv.json `sensor_status` (watchserver.cpp firstdata) → the sensor's start; end = start + 15 days. */
    @Test
    fun sensorStatus() {
        val json =
            """[{"_id":"3MH00ABCDE#1234","device":"Juggluco","date":1760776800000,"sgv":120,"sensor_status":"09-10-26 08:05 (9d 3h)"}]"""
        val start = ZonedDateTime.of(2026, 10, 9, 8, 5, 0, 0, zone).toEpochSecond()
        val info = JugglucoSource.parseSensorStatus(json, zone)!!
        assertEquals("3MH00ABCDE", info.serial)
        assertEquals(start, info.startEpoch)
        assertEquals(start + 15 * 86_400L, info.endEpoch)
        assertNull(JugglucoSource.parseSensorStatus("""[{"_id":"x#1","sgv":120}]""", zone))
        assertNull(JugglucoSource.parseSensorStatus("""[{"sensor_status":"yesterday-ish"}]""", zone))
        assertNull(JugglucoSource.parseSensorStatus("[]", zone))
    }

    @Test
    fun entries() {
        val body = """[{"date":1760776800000,"sgv":120,"delta":5.0,"direction":"FortyFiveUp","device":"Juggluco"},
            {"date":1760776740000,"sgv":118,"delta":null,"direction":"","device":"Juggluco"}]"""
        assertEquals(
            listOf(
                Reading(Instant.ofEpochSecond(1760776800), 120, 1.0, SourceId.Juggluco),
                Reading(Instant.ofEpochSecond(1760776740), 118, null, SourceId.Juggluco),
            ),
            JugglucoSource.parseEntries(body),
        )
    }

    /** Our own values served back on Juggluco's port would be stale data shown as fresh: refused. */
    @Test
    fun refusesItsOwnEntries() {
        assertThrows(IllegalStateException::class.java) {
            JugglucoSource.parseEntries("""[{"date":1,"sgv":120,"device":"Sukrara"}]""")
        }
    }

    @Test
    fun liveEvent() {
        val live =
            JugglucoSource.parseLive(
                """{"timestamp":1760776860,"sensorId":7,"recordId":17243,"glucoseMgDl":121,"rateMgDlPerMinute":null}""",
            )!!
        assertEquals(Reading(Instant.ofEpochSecond(1760776860), 121, null, SourceId.Juggluco), live.reading)
        assertEquals(7, live.sensorId)
        assertEquals(17243, live.lifeCount)
        assertEquals(-1, JugglucoSource.parseLive("""{"timestamp":1,"glucoseMgDl":121}""")!!.lifeCount)
        assertNull(JugglucoSource.parseLive("not json"))
    }

    /** Juggluco's `_id` is `SERIAL#lifeCount`: the sensor and its own minute, what LibreView's records are made of. */
    @Test
    fun historyNamesTheSensorAndItsLifeCount() {
        val body = """[{"_id":"3MH01GFXNU8#17243","date":1760776800000,"sgv":146,"delta":-1.9,"direction":"Flat"},
            {"_id":"3MH01GFXNU8#x","date":1760776740000,"sgv":147},{"date":1760776680000,"sgv":148}]"""
        val (readings, named) = JugglucoSource.parseHistory(body)
        assertEquals(3, readings.size)
        assertEquals(listOf(JugglucoEntry(readings[0], "3MH01GFXNU8", 17243)), named)
    }

    /** The first history reaches back to the current sensor's start (Sukrara may come mid-sensor); later ones to the newest reading. */
    @Test
    fun theFirstHistoryIsTheSensorsWholeLife() {
        val now = 1_794_745_716L
        val start = now - 12 * 86_400L
        assertEquals(
            "/api/v1/entries.json?count=${12 * 1440 + 60}&interval=0&find[date][\$gte]=${start * 1000}",
            JugglucoSource.historyPath(true, start, now),
        )
        assertEquals("/api/v1/entries.json?count=180&interval=0", JugglucoSource.historyPath(false, start, now))
        assertEquals("/api/v1/entries.json?count=1600&interval=0", JugglucoSource.historyPath(true, null, now))
        // a start too long ago (or ahead) isn't a sensor's life
        assertEquals("/api/v1/entries.json?count=1600&interval=0", JugglucoSource.historyPath(true, now - 20 * 86_400L, now))
        // a reconnect after hours without Juggluco reads everything since the newest reading, at most a sensor's life
        assertEquals("/api/v1/entries.json?count=180&interval=0", JugglucoSource.historyPath(false, start, now, now - 120))
        assertEquals("/api/v1/entries.json?count=310&interval=0", JugglucoSource.historyPath(false, start, now, now - 5 * 3600))
        assertEquals("/api/v1/entries.json?count=23040&interval=0", JugglucoSource.historyPath(false, start, now, now - 40 * 86_400L))
    }

    /** A fake Juggluco on loopback: history, then the SSE stream feeds readings in order. */
    @Test
    fun historyThenLiveFromALocalServer() =
        runBlocking {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

            fun respond(path: String, type: String, body: String) =
                server.createContext(path) { ex ->
                    val out = body.encodeToByteArray()
                    ex.responseHeaders.add("Content-Type", type)
                    ex.sendResponseHeaders(200, out.size.toLong())
                    ex.responseBody.use { it.write(out) }
                }
            respond(
                "/api/v1/entries.json",
                "application/json",
                """[{"date":1760776800000,"sgv":120,"delta":0,"direction":"Flat","device":"Juggluco"}]""",
            )
            respond("/sgv.json", "application/json", """[{"_id":"3MH00ABCDE#1","sgv":120,"sensor_status":"09-10-26 08:05 (9d 3h)"}]""")
            respond(
                "/x/live",
                "text/event-stream",
                "event: glucose\ndata: {\"timestamp\":1760776860,\"glucoseMgDl\":121,\"rateMgDlPerMinute\":0.5,\"sensorId\":1}\n\n" +
                    "event: other\ndata: {\"timestamp\":1,\"glucoseMgDl\":999}\n\n",
            )
            server.start()
            val readings = Collections.synchronizedList(ArrayList<Reading>())
            val statuses = Collections.synchronizedList(ArrayList<JugglucoStatus>())
            val gotLive = CompletableDeferred<Unit>()
            var sensor: SensorInfo? = null
            val sink =
                object : JugglucoSink {
                    override fun onReadings(readings: List<Reading>, live: Boolean) {
                        readings.forEach { readingsAdd(it) }
                    }

                    fun readingsAdd(r: Reading) {
                        readings += r
                        if (r.mgdl == 121) gotLive.complete(Unit)
                    }

                    override fun onStatus(status: JugglucoStatus) {
                        statuses += status
                    }

                    override fun onSensor(info: SensorInfo) {
                        sensor = info
                    }
                }
            val source = JugglucoSource(OkHttpClient(), "http://127.0.0.1:${server.address.port}") { zone }
            val job = launch(Dispatchers.IO) { source.run(sink) }
            try {
                withTimeout(10_000) { gotLive.await() }
            } finally {
                job.cancel()
                source.cancelCall()
                server.stop(0)
            }
            assertEquals(listOf(120, 121), readings.take(2).map { it.mgdl })
            assertEquals(0.5, readings[1].sensorRate)
            assertEquals("3MH00ABCDE", sensor?.serial)
            assertEquals(listOf(JugglucoStatus.FetchingHistory, JugglucoStatus.Live), statuses.take(2))
        }

    /**
     * The first history asks Juggluco for the sensor's life with the query as Juggluco reads it: brackets and the dollar
     * sign as they are (its parser takes the `find` date filter literally; only a few %-escapes are decoded).
     */
    @Test
    fun theSensorsLifeIsAskedForInJugglucosOwnQuery() =
        runBlocking {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val asked = CompletableDeferred<String>()
            val now = 1_794_745_716L
            val status = ZonedDateTime.ofInstant(Instant.ofEpochSecond(now - 2 * 86_400L), zone)
            val st =
                "%02d-%02d-%02d %02d:%02d (2d 0h)".format(
                    status.dayOfMonth,
                    status.monthValue,
                    status.year % 100,
                    status.hour,
                    status.minute,
                )
            server.createContext("/") { ex ->
                if (ex.requestURI.path == "/api/v1/entries.json") asked.complete(ex.requestURI.rawQuery)
                val body = if (ex.requestURI.path == "/sgv.json") """[{"_id":"3MH01GFXNU8#1","sgv":1,"sensor_status":"$st"}]""" else "[]"
                val out = body.encodeToByteArray()
                ex.sendResponseHeaders(200, out.size.toLong())
                ex.responseBody.use { it.write(out) }
            }
            server.start()
            val sink =
                object : JugglucoSink {
                    override fun onReadings(readings: List<Reading>, live: Boolean) = Unit

                    override fun onStatus(status: JugglucoStatus) = Unit

                    override fun onSensor(info: SensorInfo) = Unit
                }
            val source = JugglucoSource(OkHttpClient(), "http://127.0.0.1:${server.address.port}", now = { now }) { zone }
            val job = launch(Dispatchers.IO) { source.run(sink) }
            try {
                val query = withTimeout(10_000) { asked.await() }
                val start = (now - 2 * 86_400L) / 60 * 60
                assertEquals("count=${(now - start) / 60 + 60}&interval=0&find[date][\$gte]=${start * 1000}", query)
            } finally {
                job.cancel()
                source.cancelCall()
                server.stop(0)
            }
        }

    /** With an API secret every request carries `api-secret: sha1hex(secret)`; Juggluco's 401 is a visible refusal. */
    @Test
    fun theApiSecretIsSentAndARefusalSaysSo() =
        runBlocking {
            val expected = JugglucoSecret.header("my juggluco secret")
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val seen = Collections.synchronizedList(ArrayList<String?>())
            server.createContext("/") { ex ->
                val sent = ex.requestHeaders.getFirst("api-secret")
                seen += sent
                val out = "[]".encodeToByteArray()
                ex.sendResponseHeaders(if (sent == expected) 200 else 401, out.size.toLong())
                ex.responseBody.use { it.write(out) }
            }
            server.start()
            val statuses = Collections.synchronizedList(ArrayList<JugglucoStatus>())
            val refused = CompletableDeferred<Unit>()
            val sink =
                object : JugglucoSink {
                    override fun onReadings(readings: List<Reading>, live: Boolean) = Unit

                    override fun onStatus(status: JugglucoStatus) {
                        statuses += status
                        if (status == JugglucoStatus.Refused) refused.complete(Unit)
                    }

                    override fun onSensor(info: SensorInfo) = Unit
                }
            val source = JugglucoSource(OkHttpClient(), "http://127.0.0.1:${server.address.port}", secret = { "a wrong one" }) { zone }
            val job = launch(Dispatchers.IO) { source.run(sink) }
            try {
                withTimeout(10_000) { refused.await() }
            } finally {
                job.cancel()
                source.cancelCall()
                server.stop(0)
            }
            assertEquals(JugglucoSecret.header("a wrong one"), seen.first())
            assertEquals(listOf(JugglucoStatus.FetchingHistory, JugglucoStatus.Refused), statuses.take(2))
        }

    @Test
    fun theHeaderIsTheSecretsSha1InLowercaseHex() {
        assertEquals("a94a8fe5ccb19ba61c4c0873d391e987982fbbd3", JugglucoSecret.header("test"))
    }

    @Test
    fun theSecretIsKeptInTheSecureStoreAndBlankRemovesIt() =
        runBlocking {
            val s = JugglucoSecret(InMemorySecureStore())
            assertNull(s.read())
            s.save("  abc  ")
            assertEquals("abc", s.read())
            assertEquals(true, s.isSet.first())
            s.save(" ")
            assertNull(s.read())
            assertEquals(false, s.isSet.first())
        }
}
