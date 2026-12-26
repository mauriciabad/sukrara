// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * An alert that this phone can't sound (#372): connected to Android Auto with Do Not Disturb that lets it through but no alarms, or at
 * alarm volume 0, only its vibration comes out. It isn't tried every minute for hours, and its notification is up, so the watch says it.
 */
class AlertOnlyVibratesTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now()

    /** What comes of each ring. */
    private var rang = ONLY_VIBRATED

    /** What Android refuses to show: the alert itself, and what stands in for it. */
    private var refuses = emptySet<String>()

    private fun refused(what: String) = if (what in refuses) throw SecurityException("refused") else Unit

    private val phone =
        object : AlertPresenter by rig.presenter {
            override fun show(
                firing: Firing,
                settings: AlertSettings,
                silent: Boolean,
                who: String?,
                relaxedMin: Int,
                now: Long,
            ) {
                refused("alert")
                rig.presenter.show(firing, settings, silent, who, relaxedMin, now)
            }

            override fun showPlain(
                firing: Firing,
                settings: AlertSettings,
                silent: Boolean,
                who: String?,
            ) = refused("stand-in")

            override fun showProblem(
                group: AlertGroup,
                kind: AlertKind,
                silent: Boolean,
            ) = refused("stand-in")

            override suspend fun prove(due: List<DueRing>) = due.map { rang }
        }

    /** A low that repeats every 10 min, with a reading a minute for [min] minutes; [each] of them. The minutes in which it rang. */
    private suspend fun lowFor(
        min: Int,
        runtime: () -> AlertRuntime,
        each: (Int) -> Unit = {},
    ): List<Long> {
        val settings = AlertSettings()
        rig.store.setSettings(settings.withRule(AlertKind.LOW, settings.rule(AlertKind.LOW).copy(on = true, repeatMin = 10)))
        for (i in 0..min) {
            rig.clock.instant = t0.plusSeconds(i * 60L)
            each(i)
            runtime().onState(rig.wearerState(rig.reading(60)).copy(monitoringStartedAt = t0))
        }
        return rig.presenter.posts
            .filter { !it.silent }
            .map { (it.now - t0.epochSecond) / 60 }
    }

    @Test fun `it is tried three times, and then at its own repeat`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            assertEquals(listOf<Long>(0, 1, 2, 10, 11, 12, 20), lowFor(20, { runtime }))
        }

    @Test fun `each new process goes on counting`() =
        runTest {
            assertEquals(listOf<Long>(0, 1, 2), lowFor(9, { rig.runtime(presenter = phone) }))
        }

    @Test fun `the car is left in between, and the next try is heard`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            val rings = lowFor(9, { runtime }) { if (it == 1) rang = Rang(Rang.By.ANDROID, "rang") }
            assertEquals(listOf<Long>(0, 1), rings)
        }

    @Test fun `a player that failed is tried every minute`() =
        runTest {
            rang = Rang(Rang.By.NOBODY, "couldn't sound, tries again")
            val runtime = rig.runtime(presenter = phone)
            assertEquals((0L..9L).toList(), lowFor(9, { runtime }))
        }

    @Test fun `the watch says it all the while, until the phone is unlocked`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            lowFor(5, { runtime })
            val said = rig.publishes.dropWhile { it.firingKinds.isEmpty() }.map { it.wristKinds }
            assertEquals("never gone in between", setOf(setOf("low")), said.toSet())
            runtime.unlocked()
            assertEquals(emptySet<String>(), rig.published.wristKinds)
        }

    /** #377: the phone couldn't sound the last of the three tries either, so the repeat is as new on the wrist as each of them. */
    @Test fun `the watch says it anew at each try, and at each repeat too`() =
        runTest {
            val again = mutableListOf<Int>()

            /** The minutes in which the watch said it anew, by what it was told before each of them. */
            fun anew() = again.zipWithNext().mapIndexedNotNull { min, (before, after) -> min.takeIf { after > before } }
            val runtime = rig.runtime(presenter = phone)
            lowFor(23, { runtime }) { again += rig.published.wristAgain["low"] ?: 0 }
            assertEquals(listOf(1, 2, 10, 11, 12, 20, 21, 22), anew())
        }

    @Test fun `the watch says a repeat anew in a new process too`() =
        runTest {
            lowFor(10, { rig.runtime(presenter = phone) })
            assertEquals(mapOf("low" to 1), rig.published.wristAgain)
        }

    @Test fun `the repeat of an alert that was heard at last is none of the watch's`() =
        runTest {
            val runtime = rig.runtime(presenter = phone)
            val rings = lowFor(10, { runtime }) { if (it == 1) rang = Rang(Rang.By.ANDROID, "rang") }
            assertEquals(listOf<Long>(0, 1, 10), rings)
            assertEquals("the second try alone", mapOf("low" to 1), rig.published.wristAgain)
        }

    @Test fun `what this phone couldn't show isn't on the watch, and what stands in for it is`() =
        runTest {
            rang = Rang(Rang.By.NOBODY, "couldn't be shown")
            refuses = setOf("alert", "stand-in")
            val runtime = rig.runtime(presenter = phone)
            val low = rig.wearerState(rig.reading(60))
            runtime.onState(low)
            assertEquals(setOf("low"), rig.published.firingKinds)
            assertEquals(emptySet<String>(), rig.published.wristKinds)
            refuses = setOf("alert")
            rig.clock.instant = t0.plusSeconds(60)
            runtime.tick()
            assertEquals(setOf("low"), rig.published.wristKinds)
        }

    private companion object {
        val ONLY_VIBRATED = Rang(Rang.By.NOBODY, "only vibrated", vibrated = true)
    }
}
