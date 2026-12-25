// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.ScenarioWays
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.TreeMap

/**
 * Every shared timeline on a phone that follows with *Their settings*, through the alert runtime (#399): whatever Android does to its
 * process, the wearer's alerts ring as often, and what stands on their notifications is the same: which alert, its glucose and how
 * old that looks. Only one whose glucose is over 15 minutes old is gone after a start.
 */
class FollowerRestartTimelinesTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    /** When Android ends the process: never, right after everything that comes in, or it only starts for each thing. */
    private enum class Life { STAYS, RESTARTS, STARTS_FOR_EACH }

    private class Phone(
        settings: AlertSettings,
        start: Long,
        private val life: Life,
        /** The person swipes every other alert away as it rings. */
        private val swipes: Boolean,
    ) {
        private val rig = AlertRig(FakeClock(Instant.ofEpochSecond(start)))
        private val shade = ReadPresenter(rig.presenter)
        private var runtime = rig.runtime(presenter = shade)
        private val since = rig.clock.now()
        private var newest: AlertReading? = null
        private var heard = 0

        /** What the notifications of the wearer's alerts say, from when on. */
        val stands = TreeMap<Long, String>()
        val next: Long? get() = rig.alarm.at

        init {
            runBlocking {
                rig.store.setSettings(settings.copy(source = AlertSource.WEARER))
                feed()
            }
        }

        /** The wearer's rings: when, which, and for what glucose. */
        val rang get() = rig.presenter.posts.filter { !it.silent && it.kind != AlertKind.NO_DATA }

        private suspend fun feed() {
            val latest = newest?.let { Reading(Instant.ofEpochSecond(it.t), it.mgdl, null, SourceId.Relay) }
            runtime.onState(rig.followerState(latest).copy(monitoringStartedAt = since))
        }

        private suspend fun starts() {
            runtime = rig.runtime(presenter = shade)
            runtime.start()
        }

        fun hears(input: AlertInput, t: Long) =
            runBlocking {
                rig.clock.instant = Instant.ofEpochSecond(t)
                rig.elapsed = t
                if (life == Life.STARTS_FOR_EACH) starts()
                when (input) {
                    AlertInput.Tick -> {
                        rig.alarm.at = null
                        runtime.tick()
                    }

                    is AlertInput.Reading -> {
                        if (newest.let { it == null || input.reading.t >= it.t }) newest = input.reading
                        feed()
                    }

                    is AlertInput.Settings -> {
                        val s = input.settings.copy(source = AlertSource.WEARER)
                        rig.store.setSettings(s)
                        runtime.process(AlertInput.Settings(s))
                    }

                    // the hub's readings here have no trend, and neither has the alert's own
                    is AlertInput.Remote -> {
                        runtime.process(AlertInput.Remote(input.event.copy(r = null)))
                    }

                    // what the hub would say of the sensor and the source: this phone's own No data only
                    is AlertInput.Sensor, is AlertInput.Source -> {
                        Unit
                    }

                    else -> {
                        runtime.process(input)
                    }
                }
                if (swipes && rang.size > heard && rang.size % 2 == 0) swipe()
                heard = rang.size
                if (life == Life.RESTARTS) {
                    starts()
                    feed()
                }
                // the note of a Mute goes at its end by itself, as Android has its time
                stands[t] = listOf(AlertGroup.LEVEL, AlertGroup.RATE).mapNotNull(shade::says).filter { "muted" !in it }.joinToString(", ")
            }

        private suspend fun swipe() {
            val last = rang.last()
            rig.presenter.gone += last.kind.group
            if (life == Life.STARTS_FOR_EACH) runtime = rig.runtime(presenter = shade)
            runtime.swiped(last.kind.wire, last.id)
            runtime.acknowledge(last.kind.wire, swipe = true)
            runtime.dismissed(last.kind.wire, last.id)
        }
    }

    private fun compare(life: Life, swipes: Boolean = false) {
        val wrong = mutableListOf<String>()
        var stood = 0
        for (sc in AlertScenarios.load()) {
            val (settings, heard) = ScenarioWays.heardBy(AlertRole.FOLLOWER_MIRROR, sc)
            val start = heard.first().first

            fun lived(life: Life) =
                Phone(settings, start, life, swipes).also { phone -> ScenarioWays.play(heard, { phone.next }, phone::hears) }
            val whole = lived(Life.STAYS)
            val dying = lived(life)
            stood += whole.stands.values.count { it.isNotEmpty() }

            fun Phone.rings() = rang.map { "${(it.now - start) / 60.0} ${it.kind.wire} ${it.mgdl}" }
            if (whole.rings() != dying.rings()) wrong += "${sc.file}, ${sc.title}: rang ${whole.rings()}, but ${dying.rings()}"

            // a value that comes right after a ring waits until it has sounded, which a new process doesn't know
            fun Phone.at(t: Long) = stands.floorEntry(t + AlertLiveValue.AFTER_RING_S)

            fun expected(t: Long) = if (ScenarioWays.tooOld(heard, dying.at(t).key)) "" else whole.at(t).value
            (whole.stands.keys + dying.stands.keys).sorted().find { expected(it) != dying.at(it).value }?.let {
                wrong += "${sc.file}, ${sc.title}, minute ${(it - start) / 60.0}: says ${expected(it)}, but ${dying.at(it).value}"
            }
        }
        assertEquals("$life\n" + wrong.take(20).joinToString("\n"), 0, wrong.size)
        assertTrue("alerts of hers were up: $stood", stood > 1000)
    }

    @Test fun `ended after everything that comes in`() = compare(Life.RESTARTS)

    @Test fun `started for each thing that comes in`() = compare(Life.STARTS_FOR_EACH)

    @Test fun `ended after everything, with every other alert swiped away`() = compare(Life.RESTARTS, swipes = true)

    @Test fun `started for each thing, with every other alert swiped away`() = compare(Life.STARTS_FOR_EACH, swipes = true)
}
