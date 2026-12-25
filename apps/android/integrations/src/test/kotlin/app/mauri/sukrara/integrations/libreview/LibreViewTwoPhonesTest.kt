// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.libreview

import app.mauri.sukrara.core.data.libreview.LibreViewLogin
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.integrations.CurrentSensor
import app.mauri.sukrara.integrations.librelinkup.LluUploader
import app.mauri.sukrara.integrations.net.Http
import app.mauri.sukrara.integrations.net.HttpAnswer
import app.mauri.sukrara.integrations.net.HttpAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * What a doctor sees when one Libre 3 goes from phone to phone ([LvOwn]): each 5 minutes once, none twice, and none missing
 * that isn't offered.
 * Against a made-up LibreView in memory, which keeps a row per device and record number as docs/04 and docs/45 found.
 */
class LibreViewTwoPhonesTest {
    private val clock = FakeClock(Instant.parse("2026-12-01T08:00:00Z"), ZoneOffset.UTC)
    private val start = clock.now().epochSecond - 3 * DAY * 60
    private val doctor = MadeUpLibreView()
    private val phones = mutableListOf<Phone>()
    private val android = Phone()
    private val other = Phone()

    @Test
    fun `the sensor comes back from another phone - scanned, then taken over`() =
        runBlocking {
            thereAndAway()
            android.scan()
            pass(20, android)
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(60, android)
            assertWhole(android.firstScan, but = lost)
        }

    @Test
    fun `the sensor comes back from another phone - taken over, then scanned`() =
        runBlocking {
            thereAndAway()
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(10)
            android.scan()
            pass(60, android)
            // the other phone had one more to send when it lost the account, at most
            val last = missing(android.firstScan) - lost
            assertTrue("$last", last.size <= 1)
            assertWhole(android.firstScan, but = lost + last)
        }

    /** One account's phones both keep working keys: the old one reads on by itself once the new one is gone (docs/44). */
    @Test
    fun `the sensor comes back from another phone without a scan, and the app restarts before LibreView says so`() =
        runBlocking {
            thereAndAway()
            doctor.isThere = false
            pass(30, android)
            android.restart()
            pass(5, android)
            doctor.isThere = true
            pass(30, android)
            assertTrue(
                android.store.data
                    .first()
                    .otherDevice,
            )
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(60, android)
            // read before the restart: the other phone could have been on the sensor since. It is offered
            val before = missing(android.firstScan) - lost
            assertTrue("$before", before.size in 5..7)
            assertWhole(android.firstScan, but = lost + before)
            assertNotNull(android.earlier())
        }

    /** One phone uploads and gets from the sensor's memory what the other one read meanwhile. */
    @Test
    fun `both phones had the same hours - the one that takes over doesn't send them again`() =
        runBlocking {
            thereAndAway()
            pass(4 * 60, android)
            pass(60, other)
            pass(60)
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(60, android)
            assertEquals(emptyMap<Long, Int>(), twice())
            assertNotNull(android.earlier())
        }

    @Test
    fun `a phone that was away or off for most of a day sends what the sensor kept for it`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            pass(20 * 60)
            android.restart()
            pass(60, android)
            assertWhole(android.firstScan)
        }

    @Test
    fun `the same phone scans its sensor again, or after it was forgotten - nothing is lost`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            pass(10 * 60)
            android.scan()
            pass(60, android)
            assertWhole(android.firstScan)
        }

    @Test
    fun `another device that signed in and never read the sensor costs nothing of what this phone read`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            doctor.takenBy("another")
            pass(600, android)
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(60, android)
            assertWhole(android.firstScan)
        }

    @Test
    fun `what waits for the person's word is still offered after restarts and after the next sensor`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            doctor.takenBy("another")
            pass(600, android)
            android.restart()
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(60, android)
            val waits = missing(android.firstScan)
            assertTrue("${waits.size}", waits.size in 118..124)
            android.restart()
            val from = checkNotNull(android.earlier()).epochSecond
            // the first of them: measured just before the upload was switched on
            assertTrue(from in android.firstScan - LvOwn.TOLD_S..android.firstScan)
            // the next sensor begins, and only then the person says yes
            val last = clock.now().epochSecond
            android.nextSensor()
            pass(30)
            android.restart()
            assertEquals(from, android.earlier()?.epochSecond)
            android.uploader.sendEarlier()
            pass(30)
            assertEquals(emptyMap<Long, Int>(), twice())
            assertEquals(emptySet<Long>(), missing(android.firstScan).filterTo(HashSet()) { start + 60 * (it + 1) < last - 26 * 60 })
            assertNull(android.earlier())
        }

    /** The pairing stays while LibreLinkUp is the source: its scan is from days before. */
    @Test
    fun `back from the Libre app without a new scan, nothing it had goes up`() =
        runBlocking {
            android.login.save("me@example.com", "secret")
            android.scan()
            pass(300, android)
            android.role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            android.officialApp.value = LluUploader(40068, null, null)
            doctor.takenBy("the Libre app")
            repeat(300) {
                pass(1)
                doctor.rows += ("the Libre app" to told())
            }
            android.store.update { it.copy(handOver = true) }
            android.role.value = SourceSpec.YourSensor
            pass(60, android)
            assertWhole(clock.now().epochSecond - 360 * 60)
        }

    @Test
    fun `a batch that comes before the kept history was read doesn't take its place`() =
        runBlocking {
            android.on()
            android.scan()
            pass(60, android)
            doctor.isThere = false
            pass(30 * 60, android)
            android.restart(load = false)
            pass(5, android)
            doctor.isThere = true
            pass(30, android)
            assertWhole(android.firstScan)
        }

    @Test
    fun `a phone whose clock was hours ahead at the scan still sends all it reads`() =
        runBlocking {
            android.on()
            android.scan(clockAhead = Duration.ofHours(5))
            pass(100, android)
            doctor.takenBy("another")
            pass(60, android)
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(30, android)
            assertWhole(android.firstScan)
        }

    @Test
    fun `a sensor another app read and sent, as a device of its own - only what it can't have had goes up`() =
        runBlocking {
            android.on()
            repeat(300) {
                pass(1)
                doctor.rows += ("an app of its own" to told())
            }
            android.scan()
            pass(60, android)
            assertWhole(clock.now().epochSecond - 360 * 60)
        }

    /** #271: the hand-over from the Libre app, LibreLinkUp the source until the scan. */
    @Test
    fun `the sensor taken from the Libre app leaves no quarter of an hour out`() =
        runBlocking {
            android.login.save("me@example.com", "secret")
            android.role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            android.officialApp.value = LluUploader(40068, null, null)
            doctor.takenBy("the Libre app")
            repeat(300) {
                pass(1)
                doctor.rows += ("the Libre app" to told())
            }
            android.store.update { it.copy(handOver = true) }
            android.role.value = SourceSpec.YourSensor
            android.scan()
            pass(60, android)
            assertWhole(clock.now().epochSecond - 360 * 60)
        }

    @Test
    fun `the same account signed out and in again loses nothing`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            android.login.signOut()
            android.uploader.followLogin(android.login.current())
            pass(300, android)
            android.restart()
            android.login.save("me@example.com", "secret")
            android.uploader.followLogin(android.login.current())
            pass(60, android)
            assertWhole(android.firstScan)
        }

    @Test
    fun `what another phone may have sent goes only when asked for, and that word doesn't hold for the next time`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            // another phone has the sensor for 5 hours and isn't on LibreView until the end
            pass(300)
            doctor.takenBy("another")
            pass(30, android)
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(30, android)
            assertTrue("${missing(android.firstScan).size}", missing(android.firstScan).size in 57..61)
            assertNotNull(android.earlier())
            android.uploader.sendEarlier()
            pass(30, android)
            assertWhole(android.firstScan)
            // what is left is from before this phone's first scan
            assertTrue(checkNotNull(android.earlier()).epochSecond < android.firstScan - LvOwn.TOLD_S)

            other.on()
            other.scan()
            pass(300, other)
            lost = missing(android.firstScan)
            assertTrue("$lost", lost.size in 3..5)
            pass(30, android)
            assertEquals(LvTakeOver.Done, android.uploader.takeOver())
            pass(30, android)
            assertWhole(android.firstScan, but = lost)
            assertNotNull(android.earlier())
        }

    /** A new install is a new device, and what the one before had left to send is only in the sensor: the person may ask for it. */
    @Test
    fun `installed again, nothing is twice and what is missing is offered`() =
        runBlocking {
            android.on()
            android.scan()
            pass(300, android)
            phones -= android
            pass(60)
            val again = Phone()
            again.on()
            again.scan()
            pass(60, again)
            assertEquals(emptyMap<Long, Int>(), twice())
            assertTrue(missing(android.firstScan).size in 10..16)
            assertNotNull(again.earlier())
        }

    /** Measured in the quarter of an hour before the other phone's upload was switched on: it sends from that moment on. */
    private var lost = emptySet<Long>()

    /** The sensor on this phone for ten hours, then on another for two days, which takes the upload over too. */
    private suspend fun thereAndAway() {
        android.on()
        android.scan()
        pass(600, android)
        other.on()
        other.scan()
        pass(2 * DAY, other)
        lost = missing(android.firstScan)
        assertTrue("$lost", lost.size in 3..5)
        assertWhole(android.firstScan, but = lost)
    }

    // MARK: the sensor, the phones, the doctor

    /** Minutes go by, the sensor read by [by] or by nobody; an upload of every phone's is tried. */
    private suspend fun pass(
        minutes: Int,
        by: Phone? = null,
    ) = repeat(minutes) {
        clock.advance(Duration.ofMinutes(1))
        phones.forEach { if (it === by) it.minute() else it.isConnected = false }
        phones.forEach { it.uploader.upload() }
    }

    private fun minuteNow() = ((clock.now().epochSecond - start) / 60 - 1).toInt()

    private fun told() = LibreViewPayload.histor(SERIAL) or ((minuteNow() - 16) / 5 * 5).toLong()

    private fun five(minute: Int) = LvGlucose(minute, 100 + minute % 50, start + 60L * (minute + 1))

    /** How often each 5-minute value measured since [from] is there, but for the newest two: they are on their way. */
    private fun rows(from: Long): Map<Long, Int> {
        val times = doctor.rows.groupingBy { it.second }.eachCount()
        val first = ((from - start) / 60 + 3) / 5 * 5
        return (first..(minuteNow() - 16) / 5 * 5 - 10L step 5).associateWith { times[LibreViewPayload.histor(SERIAL) or it] ?: 0 }
    }

    private fun missing(from: Long) = rows(from).filterValues { it == 0 }.keys

    private fun twice() = rows(start).filterValues { it > 1 }

    private fun assertWhole(
        from: Long,
        but: Set<Long> = emptySet(),
    ) {
        assertEquals("twice", emptyMap<Long, Int>(), twice())
        assertEquals("missing", but, missing(from))
    }

    /** A phone of the person's with Sukrara, its upload and the sensor's Bluetooth. */
    private inner class Phone {
        private val settings = InMemorySettingsRepository()
        private val secure = InMemorySecureStore()
        private val unsent = InMemoryStateStore(LvUnsent())
        private val sensor = MutableStateFlow<CurrentSensor?>(null)
        val store = InMemoryStateStore(LvState())
        val login = LibreViewLogin(secure)
        val role = MutableStateFlow<SourceSpec?>(SourceSpec.YourSensor)
        val officialApp = MutableStateFlow<LluUploader?>(null)
        var isConnected = false
        var firstScan = 0L
        var uploader = make()

        init {
            phones += this
        }

        private fun make() =
            LibreViewUploader(
                settings,
                secure,
                store,
                unsent,
                InMemoryTreatmentsRepository(),
                emptyFlow(),
                sensor,
                login,
                role,
                LibreViewClient(doctor),
                clock,
                Dispatchers.Unconfined,
                officialApp = officialApp,
            )

        suspend fun on() {
            login.save("me@example.com", "secret")
            uploader.change { it.copy(on = true) }
            uploader.upload()
            if (store.data.first().otherDevice) assertEquals(LvTakeOver.Done, uploader.takeOver())
        }

        fun scan(clockAhead: Duration = Duration.ZERO) {
            val now = clock.now()
            if (firstScan == 0L) firstScan = now.epochSecond
            isConnected = false
            sensor.value =
                CurrentSensor(SERIAL, Instant.ofEpochSecond(start), now + Duration.ofDays(9), wearMin = 20_160, scanned = now + clockAhead)
        }

        /** `Libre3Driver`: the last day of the sensor's memory at a new connection, then a live value a minute with the newest kept one. */
        suspend fun minute() {
            val newest = (minuteNow() - 16) / 5 * 5
            if (!isConnected) uploader.hear(LvReadings(SERIAL, null, (maxOf(5, newest - DAY)..newest step 5).map(::five)))
            isConnected = true
            uploader.hear(LvReadings(SERIAL, LvGlucose(minuteNow(), 120, clock.now().epochSecond), listOf(five(newest))))
        }

        suspend fun restart(load: Boolean = true) {
            uploader = make()
            if (load) uploader.load()
            isConnected = false
        }

        /** Another sensor, far from any phone's Bluetooth but for its first batch. */
        suspend fun nextSensor() {
            sensor.value =
                CurrentSensor("0PHV0Y5AC", clock.now(), clock.now() + Duration.ofDays(14), wearMin = 20_160, scanned = clock.now())
            uploader.hear(LvReadings("0PHV0Y5AC", LvGlucose(0, 120, clock.now().epochSecond), emptyList()))
        }

        suspend fun earlier() = uploader.page.first().earlierFrom
    }

    private class MadeUpLibreView : Http {
        var isThere = true

        /** Device and record number: a row each. */
        val rows = LinkedHashSet<Pair<String, Long>>()
        private var active: String? = null
        private var token = ""
        private var signIns = 0

        fun takenBy(device: String) {
            active = device
            token = "theirs"
        }

        override suspend fun ask(ask: HttpAsk): HttpAnswer {
            if (!isThere) throw IOException()
            val o = ask.body?.let { Json.parseToJsonElement(it).jsonObject }
            return HttpAnswer(
                200,
                when {
                    ask.url == LibreViewClient.ASSETS -> """{"Configuration":"https://made.up/config"}"""
                    ask.url.endsWith("/config") -> """{"newYuUrl":"https://made.up/lv","newYuApiKey":"key"}"""
                    ask.url.endsWith("/getauthentication") -> signIn(o!!)
                    o!!.text("UserToken") != token -> """{"status":20,"reason":"wrongDeviceInToken"}"""
                    ask.url.endsWith("/measurements") -> keep(o)
                    else -> """{"status":0}"""
                },
            )
        }

        private fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content

        private fun signIn(o: JsonObject): String {
            val device = o.text("DeviceId")
            if (o.text("SetDevice") == "false" && active != null &&
                active != device
            ) {
                return """{"status":20,"reason":"wrongDeviceForUser"}"""
            }
            active = device
            token = "t${++signIns}"
            return """{"status":0,"result":{"UserToken":"$token","AccountId":"a","DateOfBirth":"1","FirstName":"A","LastName":"B"}}"""
        }

        private fun keep(o: JsonObject): String {
            val log =
                o
                    .getValue("DeviceData")
                    .jsonObject
                    .getValue("measurementLog")
                    .jsonObject
            log.getValue("scheduledContinuousGlucoseEntries").jsonArray.forEach {
                rows += active!! to
                    it.jsonObject
                        .getValue("recordNumber")
                        .jsonPrimitive.long
            }
            return """{"status":0}"""
        }
    }

    private companion object {
        const val SERIAL = "0PHV0Y5AN"
        const val DAY = 24 * 60
    }
}
