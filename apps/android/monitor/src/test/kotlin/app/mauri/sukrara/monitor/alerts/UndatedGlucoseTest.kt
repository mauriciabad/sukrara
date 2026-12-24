// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.HeldLow
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Undated
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.WearerSource
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The Dexcom app's notification from the hub's state to the alerts (docs/56, contracts/alerts SPEC §1 "The same number" and
 * "A number of unknown age"): what the runtime gives the rules and when. The rules are the scenarios' (`dexcomapp.txt`).
 */
class UndatedGlucoseTest {
    private val rig = AlertRig()
    private val start = rig.clock.now()

    private fun at(min: Int): Instant = start.plusSeconds(min * 60L)

    private fun dexcom(
        mgdl: Int,
        readMin: Int,
        undated: Undated?,
    ): GlucoseState =
        GlucoseState.Initial.copy(
            spec = SourceSpec(Person.Yours, SourceKind.DexcomApp),
            latest = Reading(at(readMin), mgdl, 0.0, SourceId.DexcomApp),
            monitoringStartedAt = start,
            undated = undated,
        )

    /** The same number since minute 0, the app's last post at [postMin]. */
    private fun same(postMin: Int) = Undated(readingAt = start, sameUntil = at(postMin).plusSeconds(720))

    private suspend fun AlertRuntime.at(
        min: Int,
        state: GlucoseState? = null,
    ) {
        rig.clock.instant = this@UndatedGlucoseTest.at(min)
        if (state != null) onState(state) else tick()
    }

    private suspend fun AlertRuntime.sameUpTo(min: Int) {
        at(0, dexcom(112, 0, Undated(readingAt = start)))
        for (m in 7..min step 4) at(m, dexcom(112, 0, same(m)))
    }

    private val noData get() = rig.presenter.posts.filter { it.kind == AlertKind.NO_DATA }

    @Test
    fun `the same number is a silent notice at 21 min and rings at 46`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(19)
            runtime.at(20)
            assertEquals(emptyList<FakePresenter.Post>(), noData)
            runtime.at(21)
            assertEquals(listOf(true), noData.map { it.silent })
            assertFalse("a notice isn't an alert going off", AlertKind.NO_DATA.wire in rig.published.firingKinds)
            for (m in 23..43 step 4) runtime.at(m, dexcom(112, 0, same(m)))
            assertEquals(1, noData.size)
            runtime.at(46)
            assertEquals(listOf(true, false), noData.map { it.silent })
            assertTrue(AlertKind.NO_DATA.wire in rig.published.firingKinds)
        }

    @Test
    fun `a new language says the notice again, without sound`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(19)
            runtime.at(21)
            runtime.retell()
            assertEquals(listOf(true, true), noData.map { it.silent })
        }

    @Test
    fun `the notice's end is no line in the history, the alarm's is`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(19)
            runtime.at(21)
            runtime.at(22, dexcom(110, 22, Undated(readingAt = at(22))))
            assertEquals(emptyList<String>(), rig.published.lately.map { it.type.name })
        }

    @Test
    fun `the new reading on its way takes nothing back and nothing rings before it`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(27)
            // the source has its new reading, the hub's window hasn't
            runtime.at(30, dexcom(112, 0, Undated(readingAt = at(30))))
            assertTrue(noData.all { it.silent })
            runtime.at(30, dexcom(118, 30, Undated(readingAt = at(30))))
            assertEquals(null, rig.presenter.slots[AlertGroup.NO_DATA])
            assertTrue(noData.all { it.silent })
        }

    @Test
    fun `the app says why there is no glucose - no data rings at once`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(27)
            runtime.at(28, dexcom(112, 0, Undated(readingAt = start)))
            assertEquals(false, noData.last().silent)
        }

    @Test
    fun `a source just starting hasn't said yet - what was known before the restart stays`() =
        runTest {
            val first = rig.runtime()
            first.sameUpTo(19)
            val second = rig.runtime()
            second.at(21, dexcom(112, 0, undated = null))
            assertEquals(listOf(true), noData.map { it.silent })
            // it never says anything again: the old belief ends by itself
            second.at(32)
            assertEquals(false, noData.last().silent)
        }

    @Test
    fun `another source for the same person ends the wait`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(19)
            val share = dexcom(112, 0, null).copy(spec = SourceSpec(Person.Yours, SourceKind.DexcomShare))
            runtime.at(20, share)
            assertEquals(listOf(false), noData.map { it.silent })
        }

    @Test
    fun `a swiped notice doesn't hide the next one`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(19)
            runtime.at(21)
            rig.presenter.gone += AlertGroup.NO_DATA
            runtime.dismissed(AlertKind.NO_DATA.wire, noData.last().id)
            runtime.at(22, dexcom(110, 22, Undated(readingAt = at(22))))
            val again = Undated(readingAt = at(22), sameUntil = at(50))
            runtime.at(40, dexcom(110, 22, again))
            runtime.at(43)
            assertEquals(2, noData.size)
        }

    @Test
    fun `a low of unknown age rings once, and is a reading's alert as soon as one comes`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, dexcom(84, 0, Undated(readingAt = start)))
            val held = UndatedNumber(at(2), 52)
            val shows = dexcom(84, 0, Undated(readingAt = start, held = listOf(held), shows = held))
            runtime.at(2, shows)
            runtime.at(3, shows.copy(name = "again"))
            val rings = { rig.presenter.posts.filter { it.kind == AlertKind.VERY_LOW && !it.silent } }
            assertEquals(listOf(52), rings().map { it.mgdl })
            runtime.at(5, dexcom(52, 5, Undated(readingAt = at(5))))
            assertEquals(
                "the words change, the value doesn't",
                52,
                rig.presenter.posts
                    .last()
                    .mgdl,
            )
            assertTrue(
                rig.presenter.posts
                    .last()
                    .silent,
            )
        }

    /** #361 for a number that isn't a reading: what the rules decided sounds, also when the service stops in that second. */
    @Test
    fun `a held low rings although its check is cut off`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, dexcom(84, 0, Undated(readingAt = start)))
            val held = UndatedNumber(at(2), 52)
            rig.presenter.turn = 1_000
            assertNull(
                "the time was over",
                withTimeoutOrNull(100) { runtime.at(2, dexcom(84, 0, Undated(readingAt = start, held = listOf(held), shows = held))) },
            )
            assertEquals(listOf(52), lows.map { it.mgdl })
        }

    private val lows get() = rig.presenter.posts.filter { it.kind == AlertKind.VERY_LOW && !it.silent }

    /** The review: LOW for 40 min rings as long as the Dexcom app shows it, and home says since when, with a Mute. */
    @Test
    fun `a LOW that lasts goes on ringing and is said on home, until the app shows something else`() =
        runTest {
            val runtime = rig.runtime()

            fun low(post: Int) = dexcom(39, 0, Undated(readingAt = start, sameUntil = null, stillUntil = at(post).plusSeconds(720)))
            runtime.at(0, dexcom(39, 0, Undated(readingAt = start)))
            for (m in 5..40 step 5) {
                runtime.at(m, low(m))
                runtime.at(m)
            }
            assertEquals(9, lows.size)
            assertEquals(HeldLow("very_low", UndatedNumber(start, 39), muteMin = 30, still = true), rig.published.heldLow)
            assertEquals("No data beside it", 1, noData.count { !it.silent })
            runtime.at(41, dexcom(39, 0, Undated(readingAt = start)))
            assertEquals(null, rig.presenter.slots[AlertGroup.LEVEL])
            assertEquals(null, rig.published.heldLow)
        }

    /** The walk: once muted, home went back to *age unknown* and dropped the low. */
    @Test
    fun `a muted low is said on home all the same, since the same time`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, dexcom(39, 0, Undated(readingAt = start)))
            runtime.at(20, dexcom(39, 0, Undated(readingAt = start, stillUntil = at(32))))
            runtime.mute("very_low", 30)
            assertFalse(AlertKind.VERY_LOW.wire in rig.published.firingKinds)
            val quiet = HeldLow("very_low", UndatedNumber(start, 39), muteMin = 30, still = true, quiet = true)
            assertEquals(quiet, rig.published.heldLow)
            runtime.at(21, dexcom(39, 0, Undated(readingAt = start)))
            assertEquals(null, rig.published.heldLow)
        }

    /** The rules may start in its middle (a change that failed): they are given a held number that is over 15 min old. */
    @Test
    fun `rules that start while a held low lasts ring for it at once`() =
        runTest {
            val held = UndatedNumber(at(2), 52)
            val shows =
                Undated(readingAt = start, sameUntil = null, stillUntil = at(40).plusSeconds(720), held = listOf(held), shows = held)
            val runtime = rig.runtime()
            runtime.at(40, dexcom(84, 0, shows))
            assertEquals(listOf(52), lows.map { it.mgdl })
            assertTrue(rig.published.heldLow!!.still)
        }

    @Test
    fun `a follower with its own rules goes on by the phone's status, and stops 12 min after the last one`() =
        runTest {
            val runtime = rig.runtime()
            runtime.onSettings(AlertSettings(source = AlertSource.OWN))

            fun low(st: String, said: Int) = follower(0, st, said).let { it.copy(latest = it.latest!!.copy(mgdl = 39)) }
            runtime.at(0, low("live", 0))
            for (m in 6..26 step 5) runtime.at(m, low("dexcomOld", m))
            for (m in 27..37) runtime.at(m)
            assertTrue(AlertKind.VERY_LOW.wire in rig.published.firingKinds)
            assertTrue(noData.any { !it.silent })
            runtime.at(38)
            assertFalse(AlertKind.VERY_LOW.wire in rig.published.firingKinds)
        }

    /** #372: Android dropped its sound and Sukrara couldn't play it. Its number is old by its nature, and it is still news. */
    @Test
    fun `a LOW that lasts and that nobody heard rings again a minute later`() =
        runTest {
            val phone = Deaf(rig.presenter)
            val runtime = rig.runtime(presenter = phone)
            runtime.at(0, dexcom(39, 0, Undated(readingAt = start)))
            runtime.at(20, dexcom(39, 0, Undated(readingAt = start, stillUntil = at(32))))
            phone.hears = false
            runtime.at(25)
            assertEquals("the phone wakes for it", at(26).epochSecond, rig.alarm.at)
            val rings = lows.size
            runtime.at(26)
            assertEquals(rings + 1, lows.size)
            phone.hears = true
            runtime.at(27)
            assertEquals("heard this time", rings + 2, lows.size)
            runtime.at(28)
            assertEquals(rings + 2, lows.size)
        }

    /** What the alarm's page over the lock screen goes by (#368). */
    @Test
    fun `the notice is no alert on the alarm's page, and a held low is never told as over`() =
        runTest {
            val runtime = rig.runtime()
            runtime.sameUpTo(19)
            runtime.at(21)
            assertEquals(listOf(true), noData.map { it.silent })
            assertTrue(
                runtime.up.value.alerts
                    .isEmpty(),
            )
            // 100 a minute ago, and the app shows a 52 nobody can date
            val held = UndatedNumber(at(31), 52)
            runtime.at(30, dexcom(100, 30, Undated(readingAt = at(30))))
            assertTrue(runtime.up.value.calm)
            runtime.at(31, dexcom(100, 30, Undated(readingAt = at(30), held = listOf(held), shows = held)))
            val firing =
                runtime.up.value.alerts
                    .single()
                    .firing
            assertEquals(AlertKind.VERY_LOW to true, firing.kind to firing.unsure)
            runtime.mute("very_low", 30)
            assertFalse("muted, and still as low as it was", runtime.up.value.calm)
        }

    /** Its no data rang and nobody heard it; then the number is known to repeat, which has no sound. */
    @Test
    fun `the silent notice never takes on the ring of a no data that nobody heard`() =
        runTest {
            val phone = Deaf(rig.presenter).apply { hears = false }
            val runtime = rig.runtime(presenter = phone)
            runtime.at(0, dexcom(112, 0, Undated(readingAt = start)))
            runtime.at(20)
            assertEquals(false, noData.last().silent)
            val rang = noData.count { !it.silent }
            runtime.at(21, dexcom(118, 21, Undated(readingAt = at(21))))
            phone.hears = true
            for (m in 28..40 step 4) runtime.at(m, dexcom(118, 21, Undated(readingAt = at(21), sameUntil = at(m).plusSeconds(720))))
            runtime.at(42)
            assertTrue(noData.last().silent)
            assertEquals(rang, noData.count { !it.silent })
        }

    /** A phone whose rings nobody hears while [hears] is false. */
    private class Deaf(
        private val shade: FakePresenter,
    ) : AlertPresenter by shade {
        var hears = true

        override suspend fun prove(due: List<DueRing>) = due.map { Rang(if (hears) Rang.By.ANDROID else Rang.By.NOBODY, "said") }
    }

    /** The two feeds reach the runtime apart: a number of the source before never rings for the one that starts now. */
    @Test
    fun `what one source said never goes into another one's alerts`() =
        runTest {
            val runtime = rig.runtime()
            val low = UndatedNumber(at(1), 52)
            val before = dexcom(112, 0, Undated(held = listOf(low), shows = low)).copy(latest = null)
            rig.clock.instant = at(2)
            runtime.onState(dexcom(112, 0, Undated()).copy(latest = null, monitoringStartedAt = at(2)))
            runtime.onUndated(UndatedFeed.of(before)!!)
            // also when the source before had started in the same second (#354)
            runtime.onUndated(UndatedFeed.of(before.copy(monitoringStartedAt = at(2).plusMillis(400)))!!)
            assertTrue(rig.presenter.posts.none { it.kind == AlertKind.VERY_LOW })
            // its own does
            runtime.onUndated(UndatedFeed.of(before.copy(monitoringStartedAt = at(2)))!!)
            assertEquals(
                listOf(52),
                rig.presenter.posts
                    .filter { it.kind == AlertKind.VERY_LOW }
                    .map { it.mgdl },
            )
        }

    /** The hub may say the source's start after its first number: the rules forget what they held then, so they get it again. */
    @Test
    fun `a held low goes on when the start of its source comes after it`() =
        runTest {
            val runtime = rig.runtime()
            val low = UndatedNumber(at(1), 52)
            val state = dexcom(112, 0, Undated(held = listOf(low), shows = low)).copy(latest = null)
            runtime.at(1, state)
            runtime.at(2, state.copy(monitoringStartedAt = at(2)))
            assertTrue(AlertKind.VERY_LOW.wire in rig.published.firingKinds)
            assertEquals("one ring", 1, rig.presenter.posts.count { it.kind == AlertKind.VERY_LOW && !it.silent })
            runtime.at(6)
            assertEquals("and its repeat", 2, rig.presenter.posts.count { it.kind == AlertKind.VERY_LOW && !it.silent })
        }

    private fun follower(
        readMin: Int,
        st: String,
        saidMin: Int,
    ): GlucoseState =
        rig
            .followerState(Reading(at(readMin), 112, 0.0, SourceId.Relay))
            .copy(monitoringStartedAt = start, link = LinkState("Ana", at(saidMin), active = true, source = said(st, saidMin)))

    private fun said(
        st: String,
        min: Int,
    ) = WearerSource("dexcomApp", st, at = at(min))

    @Test
    fun `a follower believes the status for 12 min, and live gives its reading a minute`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, follower(0, "live", 0))
            for (m in 6..21 step 5) runtime.at(m, follower(0, WearerSource.SAME_NUMBER, m))
            runtime.at(22)
            assertEquals(listOf(true), noData.map { it.silent })
            // its number changed, the reading isn't here yet
            runtime.at(26, follower(0, "live", 26))
            assertEquals(1, noData.size)
            runtime.at(27)
            assertEquals("nothing came", false, noData.last().silent)
        }

    @Test
    fun `without another word the belief ends 12 min after the last status`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, follower(0, "live", 0))
            for (m in 6..21 step 5) runtime.at(m, follower(0, WearerSource.SAME_NUMBER, m))
            runtime.at(32)
            assertEquals(listOf(true), noData.map { it.silent })
            runtime.at(33)
            assertEquals(false, noData.last().silent)
        }

    @Test
    fun `a follower's no data rings at once when their app stops showing it`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, follower(0, "live", 0))
            for (m in 6..21 step 5) runtime.at(m, follower(0, WearerSource.SAME_NUMBER, m))
            runtime.at(23, follower(0, "dexcomQuiet", 23))
            assertEquals(false, noData.last().silent)
        }

    @Test
    fun `a wearer's clock ahead never stretches the wait`() =
        runTest {
            val runtime = rig.runtime()
            runtime.at(0, follower(0, "live", 0))
            runtime.at(19, follower(0, WearerSource.SAME_NUMBER, 40))
            runtime.at(31)
            assertEquals(false, noData.last().silent)
        }

    /** An import is never the source speaking (SPEC §1 "Imported readings"): it ends neither the wait nor a low that lasts. */
    @Test
    fun `history imported while the number repeats changes nothing of it`() =
        runTest {
            val runtime = rig.runtime()
            val imported = Reading(at(12), 130, null, SourceId.Imported.first())

            fun GlucoseState.importing() = copy(latest = imported, recent = listOf(latest!!, imported))
            runtime.sameUpTo(11)
            for (m in 15..43 step 4) {
                runtime.at(m, dexcom(112, 0, same(m)).importing())
                runtime.at(m)
            }
            assertEquals("the notice, no ring", listOf(true), noData.map { it.silent })
            runtime.at(46)
            assertEquals(false, noData.last().silent)
        }
}
