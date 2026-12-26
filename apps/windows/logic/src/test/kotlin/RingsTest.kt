// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.SourceAsked
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What becomes of a ring that nobody hears on this PC, or only later, and of what was due while it slept. */
class RingsTest {
    private val rig = AlertRig()
    private val t0 = rig.clock.now().epochSecond

    /** When each ring with a sound was sent (min), and the last one. */
    private val tries = mutableListOf<Long>()
    private lateinit var last: Ring
    private lateinit var presenter: WindowPresenter

    /** Why nobody hears a ring now; null = it sounds. */
    private var silent: String? = null

    /** A high that rings every [repeat] min (0 = once), over a window that answers each ring as [silent] says. */
    private suspend fun aHigh(why: String, repeat: Int = 0): AlertRuntime {
        silent = why
        lateinit var runtime: AlertRuntime
        presenter =
            WindowPresenter(
                { m ->
                    if (m is Ring && m.q != null) {
                        tries += (rig.clock.now().epochSecond - t0) / 60
                        last = m
                        presenter.rang(RangSo(m.q, m.id, if (silent == null) Heard.SUKRARA else Heard.NOBODY, silent))
                    }
                },
                { null },
                { rig.clock.now().epochSecond },
            ) { ring, heard, how -> runBlocking { if (heard) runtime.heardLate(ring, how) else runtime.lostTurn(ring, how) } }
        val s = AlertSettings()
        rig.store.setSettings(s.withRule(AlertKind.HIGH, s.rule(AlertKind.HIGH).copy(repeatMin = repeat)))
        runtime = rig.runtime(presenter = presenter)
        runtime.onState(rig.wearerState(latest = null))
        runtime.readAt(0)
        return runtime
    }

    private suspend fun AlertRuntime.readAt(minute: Long) {
        rig.clock.instant = Instant.ofEpochSecond(t0 + minute * 60)
        process(AlertInput.Reading(AlertReading(t0 + minute * 60, 220)))
    }

    /** Muted, without speakers or with its notifications off, a try would be one more banner: one is all, until the PC sounds again. */
    @Test fun aMutedPcSaysAHighOnceAndRingsOnceItSounds() =
        runBlocking {
            val runtime = aHigh("muted")
            for (m in 1L..40) {
                runtime.readAt(m)
                runtime.process(AlertInput.Tick)
            }
            assertEquals(listOf(0L), tries)
            silent = null
            presenter.audible()
            runtime.process(AlertInput.Tick)
            assertEquals(listOf(0L, 40L), tries)
            for (m in 41L..60) runtime.readAt(m)
            assertEquals(listOf(0L, 40L), tries)
        }

    /** Its own repeats come as everywhere else, each with one banner; and one that is over by then doesn't ring. */
    @Test fun aMutedPcKeepsTheRepeats() =
        runBlocking {
            val runtime = aHigh("no_device", repeat = 20)
            for (m in 1L..50) runtime.readAt(m)
            assertEquals(listOf(0L, 20L, 40L), tries)
            rig.clock.instant = Instant.ofEpochSecond(t0 + 51 * 60)
            runtime.process(AlertInput.Reading(AlertReading(t0 + 51 * 60, 110)))
            silent = null
            presenter.audible()
            runtime.process(AlertInput.Tick)
            assertEquals(listOf(0L, 20L, 40L), tries)
        }

    /** What went wrong may go right again: it is tried as long as the alert is news. */
    @Test fun aFaultIsTriedOn() =
        runBlocking {
            val runtime = aHigh("error")
            for (m in 1L..20) runtime.readAt(m)
            assertEquals((0L..20).toList(), tries)
        }

    /** The speakers started later than the rules wait: the window says so with the same question, and it doesn't ring again. */
    @Test fun heardLaterIsHeard() =
        runBlocking {
            val runtime = aHigh("error")
            runtime.readAt(1)
            assertEquals(listOf(0L, 1L), tries)
            // of the ring before that one: nothing changes
            presenter.rang(RangSo(last.q!! - 1, last.id, Heard.SUKRARA))
            runtime.readAt(2)
            assertEquals(listOf(0L, 1L, 2L), tries)
            presenter.rang(RangSo(last.q!!, last.id, Heard.SUKRARA))
            for (m in 3L..10) runtime.readAt(m)
            assertEquals(listOf(0L, 1L, 2L), tries)
            // and it wasn't: the speakers went before its turn
            presenter.rang(RangSo(last.q!!, last.id, Heard.NOBODY, "no_device"))
            runtime.readAt(11)
            assertEquals(listOf(0L, 1L, 2L), tries)
            // there are some again
            presenter.audible()
            runtime.readAt(12)
            assertEquals(listOf(0L, 1L, 2L, 12L), tries)
        }

    /** Awake again, whatever reaches the rules first: no data waits its 2 minutes for the source, and comes then. */
    @Test fun whateverComesFirstAfterASleep() =
        runBlocking {
            val firsts =
                listOf<suspend AlertRuntime.() -> Unit>(
                    { onDoses(Doses()) },
                    { onWearerSettings(null) },
                    { onSettings(AlertSettings()) },
                    { process(AlertInput.Tick) },
                )
            for ((i, first) in firsts.withIndex()) {
                val rig = AlertRig()
                val began = rig.clock.now()
                var slept = 0L
                val runtime = rig.runtime(asked = SourceAsked({ slept.also { slept = 0 } }, flowOf(null)))
                runtime.onState(rig.wearerState(latest = rig.reading(120)))

                fun rings() = rig.presenter.posts.count { it.kind == AlertKind.NO_DATA && !it.silent }
                slept = 8 * 3_600L
                rig.clock.instant = began.plusSeconds(slept)
                runtime.first()
                assertEquals("input $i rings as it wakes", 0, rings())
                rig.clock.instant = rig.clock.instant.plusSeconds(150)
                runtime.process(AlertInput.Tick)
                assertTrue("after input $i it never rings", rings() == 1)
            }
        }
}
