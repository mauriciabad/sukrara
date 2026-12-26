// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.readings.ClockedReadings
import app.mauri.sukrara.core.data.readings.EarlierClock
import app.mauri.sukrara.core.data.readings.EarlierReadings
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.model.HeardClock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.model.TrendUse
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** #355: the phone's clock set back leaves out the readings from before it, and loses, moves and doubles none. */
class ClockedReadingsTest {
    private val nine = Instant.parse("2026-01-15T09:00:00Z")
    private val clock = FakeClock(nine)
    private var up: Long? = 5_000_000
    private val stored = InMemoryReadingsRepository()
    private val saved = InMemoryStateStore(EarlierReadings())
    private var readings = process()

    /** A process of the app: what it knows is what was saved. */
    private fun process(): ClockedReadings {
        val earlier = EarlierClock(saved, clock, { up })
        stored.earlier = earlier::leavesOut
        return ClockedReadings(stored, earlier, clock)
    }

    /** [minutes] really go by. */
    private fun pass(minutes: Long) {
        clock.advance(Duration.ofMinutes(minutes))
        up = up?.plus(minutes * 60_000)
    }

    private fun setBack(by: Duration) = clock.advance(by.negated())

    private suspend fun reads(
        mgdl: Int,
        source: SourceId = SourceId.Libre3,
    ) = readings.upsert(listOf(Reading(clock.now(), mgdl, null, source)))

    /** A reading a minute for [minutes], the last one now. */
    private suspend fun readsFor(
        minutes: Int,
        mgdl: Int,
        source: SourceId = SourceId.Libre3,
    ) = repeat(minutes) {
        pass(1)
        reads(mgdl, source)
    }

    private suspend fun latest() = readings.latest().first()?.mgdl

    private suspend fun shown() = readings.window(Instant.EPOCH).first()

    @Test
    fun `the study's table, 110 at 10 00, the clock back an hour, 62 at 9 06`() =
        runTest {
            pass(60)
            reads(110)
            pass(1)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            assertNull("the 110 is an hour ahead now", latest())
            pass(5)
            reads(62)
            assertEquals(62, latest())
            assertEquals(listOf(62), shown().map { it.mgdl })
            assertEquals("both are stored", listOf(62, 110), stored.all.map { it.mgdl })
        }

    /** Readings at the hour's every minute from before: none passes for new when the clock gets there again. */
    @Test
    fun `in the hour that comes again every new reading is the newest, and each time has one reading`() =
        runTest {
            readsFor(60, 200)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            repeat(150) { i ->
                clock.advance(Duration.ofSeconds(1)) // another second of the minute than before
                readsFor(1, 80 + i % 7)
                clock.advance(Duration.ofSeconds(-1))
                assertEquals("minute $i", 80 + i % 7, latest())
                val now = shown().filter { it.t.isAfter(nine) }
                assertTrue("minute $i: ${now.map { it.mgdl }}", now.none { it.mgdl == 200 })
            }
            assertEquals("nothing deleted", 60, stored.all.count { it.mgdl == 200 })
            assertEquals(shown(), readings.range(Instant.EPOCH, clock.now() + Duration.ofDays(1)))
        }

    @Test
    fun `noticed only with the first new reading, when the system said nothing`() =
        runTest {
            readsFor(60, 200)
            setBack(Duration.ofHours(1))
            pass(6)
            reads(62)
            assertEquals(62, latest())
            assertEquals(listOf(62), shown().map { it.mgdl })
        }

    /** The minutes before the new time look as if just taken; they come back once they can't be taken for that. */
    @Test
    fun `the last minutes before the new time are back 40 minutes later`() =
        runTest {
            readsFor(120, 200)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            assertEquals("9:01 to 9:19, over 40 min old even by their own time", 19, shown().size)
            readsFor(39, 100)
            assertEquals(19, shown().count { it.mgdl == 200 })
            readsFor(2, 100)
            assertEquals(60, shown().count { it.mgdl == 200 })
            assertEquals(41, shown().count { it.mgdl == 100 })
        }

    @Test
    fun `no trend between a reading from before and a new one`() =
        runTest {
            val trends = TrendReadings(readings, flowOf(TrendUse(TrendSetting.DEFAULT)))
            readsFor(120, 200)
            setBack(Duration.ofHours(1))
            trends.clockChanged()
            readsFor(1, 100)
            assertNull(trends.latest().first()!!.trend)
            readsFor(5, 100)
            assertEquals(
                0.0,
                trends
                    .latest()
                    .first()!!
                    .trend!!
                    .rate,
                1e-9,
            )
        }

    /** The clock right, set back by mistake for 20 minutes, then right again. */
    @Test
    fun `put forward again, the readings whose time didn't come again are back`() =
        runTest {
            readsFor(60, 200)
            val back = Duration.ofMinutes(60).minusSeconds(1)
            setBack(back)
            readings.clockChanged()
            readsFor(20, 100)
            setBack(back.negated())
            readings.clockChanged()
            pass(1)
            reads(150)
            assertEquals(150, latest())
            readsFor(20, 150)
            val old = shown().filter { it.mgdl == 200 }.map { Duration.between(nine, it.t).toMinutes() }
            // those within 10 minutes of the last one read again stay left out
            assertEquals((31L..60L).toList(), old)
            assertEquals("all are stored", 60 + 20 + 21, stored.all.size)
        }

    @Test
    fun `the app closed and opened in the hour that comes again`() =
        runTest {
            readsFor(60, 200)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            readsFor(30, 100)
            readings = process()
            up = null
            assertEquals(100, latest())
            assertEquals(30, shown().size)
            pass(1)
            reads(62)
            assertEquals(62, latest())
        }

    @Test
    fun `the clock set back while the app wasn't running`() =
        runTest {
            readsFor(60, 200)
            readings = process()
            up = 1_000
            setBack(Duration.ofHours(1))
            pass(3)
            assertNull("an hour-old reading never passes for now's", latest())
            reads(62)
            assertEquals(62, latest())
        }

    /** MiniMed posts every 5 minutes: one value within 2.5 minutes is one reading, unless another clock said it. */
    @Test
    fun `a new reading like one from before at nearly its time isn't taken for its copy`() =
        runTest {
            repeat(12) {
                pass(5)
                reads(62, SourceId.MiniMed)
            }
            setBack(Duration.ofMinutes(59))
            readings.clockChanged()
            pass(5)
            reads(62, SourceId.MiniMed)
            assertEquals(clock.now(), readings.latest().first()!!.t)
        }

    /** An hour later MiniMed's 5-minute grid falls on the very times of the hour before. */
    @Test
    fun `a new reading at the time of one from before counts with the same value too`() =
        runTest {
            repeat(12) {
                pass(5)
                reads(62, SourceId.MiniMed)
            }
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            repeat(12) {
                pass(5)
                val taken = clock.now()
                clock.advance(Duration.ofSeconds(140)) // the notification's delay at its longest
                readings.upsert(listOf(Reading(taken, 62, null, SourceId.MiniMed)))
                clock.advance(Duration.ofSeconds(-140))
                assertEquals(taken, readings.latest().first()?.t)
                assertEquals(it + 1, shown().size)
            }
        }

    /** #357: a SmartGuide's or an Aidex X's readings lie on the minutes of its count, some seconds from when they come. */
    @Test
    fun `a new reading of a sensor that counts minutes counts at the time and with the value of one from before`() =
        runTest {
            for (source in listOf(SourceId.SmartGuide, SourceId.AidexX)) {
                for (lateS in listOf(90L, 45L, -30L)) {
                    readings.deleteAll()
                    readsFor(60, 62, source)
                    setBack(Duration.ofHours(1))
                    readings.clockChanged()
                    clock.advance(Duration.ofSeconds(lateS))
                    up = up?.plus(lateS * 1_000)
                    repeat(5) {
                        pass(1)
                        val taken = clock.now() - Duration.ofSeconds(lateS)
                        readings.upsert(listOf(Reading(taken, 62, null, source)))
                        assertEquals("${source.id}, $lateS s", taken, readings.latest().first()?.t)
                    }
                }
            }
        }

    @Test
    fun `a source sending its old readings again brings none back, a new one in the same second counts`() =
        runTest {
            readsFor(60, 200)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            readings.upsert(stored.all.filter { it.t <= clock.now() + Duration.ofMinutes(5) })
            assertNull(latest())
            readsFor(1, 62) // the second of the 200 at 9:01
            assertEquals(62, latest())
        }

    @Test
    fun `readings that bring their own times are left alone`() =
        runTest {
            for (source in listOf(SourceId.LibreLinkUp, SourceId.Nightscout, SourceId.Relay, SourceId.CareLink)) {
                stored.deleteAll()
                // 5 minutes apart: one value of CareLink's closer than that is one reading (ReadingRank)
                repeat(3) {
                    pass(5)
                    reads(120, source)
                }
                assertEquals(source.id, 3, shown().size)
                setBack(Duration.ofHours(1))
                readings.clockChanged()
                assertEquals(source.id, 3, shown().size)
                setBack(Duration.ofHours(-1))
                readings.clockChanged()
            }
        }

    /** CareLink fills the gaps of MiniMed Mobile's notification: what it filled before the change goes with it. */
    @Test
    fun `CareLink's readings beside the notification's are left out with them`() =
        runTest {
            repeat(12) { i ->
                pass(5)
                // 62 at 9:40 by CareLink, in the notification's gap
                if (i == 7) reads(62, SourceId.CareLink) else reads(200, SourceId.MiniMed)
            }
            val back = Duration.ofMinutes(30)
            setBack(back) // 9:30
            readings.clockChanged()
            assertNull("9:40 is ahead of the clock", latest())
            setBack(Duration.ofMinutes(-13)) // 9:43 on the clock: the 62 would look 3 minutes old
            assertNull(latest())
            reads(120, SourceId.MiniMed)
            assertEquals(120, latest())
            assertEquals("nothing is deleted", 1, stored.all.count { it.mgdl == 62 })
        }

    @Test
    fun `CareLink's reading of the minutes before the new time is left out too`() =
        runTest {
            readsFor(1, 200, SourceId.MiniMed)
            pass(54)
            reads(62, SourceId.CareLink) // 9:55
            pass(65)
            reads(200, SourceId.MiniMed) // 11:00
            setBack(Duration.ofHours(1)) // 10:00
            readings.clockChanged()
            assertEquals("the 62 isn't 5 minutes old", listOf(200), shown().map { it.mgdl })
        }

    @Test
    fun `set back by years, CareLink's readings beside the notification's aren't the newest`() =
        runTest {
            reads(200, SourceId.MiniMed)
            pass(6)
            reads(62, SourceId.CareLink)
            clock.instant = Instant.parse("2020-01-01T00:00:00Z")
            readings.clockChanged()
            assertTrue(shown().isEmpty())
            reads(120, SourceId.MiniMed)
            assertEquals(120, latest())
        }

    /** A phone that starts at a date years ago until the network says the time. */
    @Test
    fun `set back by years, nothing is lost once the clock is right`() =
        runTest {
            readsFor(60, 200)
            val right = clock.now()
            clock.instant = Instant.parse("2020-01-01T00:00:00Z")
            readings.clockChanged()
            assertNull(latest())
            reads(62)
            assertEquals(62, latest())
            clock.instant = right + Duration.ofMinutes(2)
            readings.clockChanged()
            assertEquals(200, latest())
            assertEquals(61, shown().size)
        }

    @Test
    fun `set back by a few minutes, only the last ones go`() =
        runTest {
            readsFor(60, 200)
            setBack(Duration.ofMinutes(3))
            readings.clockChanged()
            assertEquals("the 3 ahead, and the 2 that look as new as the last one is", 55, shown().size)
            readsFor(1, 62)
            assertEquals(62, latest())
        }

    @Test
    fun `a network time correction changes nothing`() =
        runTest {
            readsFor(10, 200)
            setBack(Duration.ofSeconds(40))
            readings.clockChanged()
            assertEquals(10, shown().size)
            assertEquals(EarlierReadings(), saved.data.first())
        }

    /** Travel and daylight saving move the zone, never the instant. */
    @Test
    fun `another time zone and daylight saving change nothing`() =
        runTest {
            clock.zone = ZoneId.of("Europe/Madrid")
            clock.instant = Instant.parse("2026-10-25T00:30:00Z") // 2:30, and 2:30 again an hour later
            readsFor(120, 200)
            val before = shown()
            for (zone in listOf("America/New_York", "Asia/Tokyo", "Europe/Madrid")) {
                clock.zone = ZoneId.of(zone)
                readings.clockChanged()
                assertEquals(zone, before, shown())
            }
            assertEquals(120, before.size)
            assertEquals(EarlierReadings(), saved.data.first())
        }

    /** Readings that can't be read back never stop a new one from being taken in. */
    @Test
    fun `a storage that can't be read keeps no new reading out`() =
        runTest {
            var fails = false
            val failing =
                object : ReadingsRepository by stored {
                    override suspend fun range(
                        from: Instant,
                        to: Instant,
                    ): List<Reading> = if (fails) throw IOException("disk") else stored.range(from, to)
                }
            val earlier = EarlierClock(saved, clock, { up })
            stored.earlier = earlier::leavesOut
            readings = ClockedReadings(failing, earlier, clock)
            readsFor(60, 200)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            fails = true
            pass(5)
            // at a time of one left out, a few minutes late
            readings.upsert(listOf(Reading(clock.now() - Duration.ofMinutes(2), 62, null, SourceId.Libre3)))
            assertEquals(62, latest())
            fails = false
            readsFor(94, 100)
            fails = true
            readsFor(2, 62) // the clock is 40 minutes past the last one left out
            assertEquals(62, latest())
        }

    /** A source a little ahead of the phone's clock is taken in as it is (the hub's 5 minutes). */
    @Test
    fun `a source minutes ahead of the phone's clock isn't a clock set back`() =
        runTest {
            repeat(5) {
                pass(1)
                readings.upsert(listOf(Reading(clock.now() + Duration.ofMinutes(4), 100 + it, null, SourceId.Juggluco)))
                assertEquals(100 + it, latest())
            }
            assertEquals(5, shown().size)
        }

    @Test
    fun `another person's glucose starts with nothing left out`() =
        runTest {
            readsFor(60, 200)
            setBack(Duration.ofHours(1))
            readings.clockChanged()
            readings.deleteAll()
            assertEquals(EarlierReadings(), saved.data.first())
        }

    /**
     * Another person's phone was 12 minutes ahead, believed, and this phone's clock proves right (#396): the readings that only that word
     * had let in are left out, after a start of the app too. Nothing is deleted, and neither the history nor what another source gave goes.
     */
    @Test
    fun `what the wearer's phone had dated ahead is left out, and nothing else`() =
        runTest {
            val time = HeardClock(clock) { up }

            fun started() =
                EarlierClock(saved, time, { up }).let {
                    stored.earlier = it::leavesOut
                    ClockedReadings(stored, it, time)
                }
            var theirs = started()

            suspend fun hears(
                mgdl: Int,
                ahead: Long = 0,
            ) {
                pass(1)
                val at = clock.now() + Duration.ofMinutes(ahead)
                time.heard(at, live = true)
                theirs.upsert(listOf(Reading(at, mgdl, null, SourceId.Relay)))
            }
            // imported for later than now, whatever it is: not ours to judge
            stored.upsert(listOf(Reading(nine.minusSeconds(86_400), 90, null, SourceId.Relay)))
            stored.upsert(listOf(Reading(nine + Duration.ofMinutes(16), 95, null, SourceId.Nightscout)))
            hears(110)
            repeat(10) { hears(180, ahead = 12) }
            assertEquals(180, theirs.latest().first()?.mgdl)
            hears(62)
            assertEquals(nine + Duration.ofMinutes(12), time.now())

            suspend fun shown() = theirs.window(Instant.EPOCH).first().map { it.mgdl }
            assertEquals(listOf(90, 110, 62, 95), shown())
            assertEquals("nothing deleted", 10, stored.all.count { it.mgdl == 180 })
            theirs = started()
            assertEquals("started again", listOf(90, 110, 62, 95), shown())
            // the hour goes on past their times
            repeat(30) { hears(70) }
            assertEquals(0, shown().count { it == 180 })
        }
}
