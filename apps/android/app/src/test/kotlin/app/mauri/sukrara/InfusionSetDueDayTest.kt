// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.RefillFirst
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.feature.settings.sets.InfusionSetUi
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.feature.treatments.TreatmentLog
import app.mauri.sukrara.feature.treatments.TreatmentSync
import app.mauri.sukrara.feature.treatments.TreatmentWriter
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import app.mauri.sukrara.monitor.pumpcare.SetCareActions
import app.mauri.sukrara.monitor.pumpcare.SetCareInputs
import app.mauri.sukrara.monitor.pumpcare.SetCareMemory
import app.mauri.sukrara.monitor.pumpcare.SetCareNotifier
import app.mauri.sukrara.monitor.pumpcare.SetCarePresenter
import app.mauri.sukrara.monitor.pumpcare.SetCareSettings
import app.mauri.sukrara.monitor.pumpcare.SetNotice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The set she wears is due on one day (#315), whatever happens to her list meanwhile: the page, the card, the reminder and
 * a follower's card say the same one.
 */
class InfusionSetDueDayTest {
    private val clock = FakeClock(Instant.parse("2026-12-14T20:00:00Z"), ZoneOffset.UTC)
    private val settings = InMemorySettingsRepository()
    private val log = InMemoryTreatmentsRepository()
    private val pump = MutableStateFlow(PumpState(status = status()))
    private val blue = MySet("own-1a2b3c4d", 4, "The blue one", "grip")
    private var alarm: Long? = null

    private fun status() = PumpStatus(t = clock.now().epochSecond, model = "minimed_780g")

    private fun config(sets: app.mauri.sukrara.core.model.pump.SetConfig) = GraphConfig(pump = PumpLook(sets = sets))

    private fun TestScope.bridge(): InfusionSetBridge {
        val sync =
            object : TreatmentSync {
                override val writer = MutableStateFlow<TreatmentWriter?>(TreatmentWriter("wearer", throughOutbox = false))

                override suspend fun publish(record: TreatmentRecord) = Unit
            }
        val graph = MySetsSetting.flow(settings).map(::config)
        val care =
            SetCare(
                TreatmentLog(log, sync, clock),
                pump,
                graph.map { it.utc() },
                flowOf(true),
                log.since(Instant.EPOCH),
                backgroundScope,
                clock,
            ) { true }
        return InfusionSetBridge(clock, pump, log, graph, care, settings, flowOf(true), flowOf(true), flowOf(null), { _, _ -> })
            .also { runCurrent() }
    }

    private fun GraphConfig.utc(): PumpParams = pumpParams().copy(zone = ZoneOffset.UTC)

    private suspend fun entries(): List<Treatment> = log.since(Instant.EPOCH).first()

    /** The day the reminder of the due evening is set for, as a phone that just heard all this plans it. */
    private suspend fun reminderDay(site: PumpPart?): LocalDate? {
        val silent =
            object : SetCarePresenter {
                override fun remind(
                    start: Long,
                    type: String?,
                    pod: Boolean,
                    left: Int,
                    name: String?,
                ) = Unit

                override fun askSet() = Unit

                override fun askRefill(
                    refill: Long,
                    first: RefillFirst,
                    choose: Boolean,
                ) = Unit

                override fun askClock(apartS: Long) = Unit

                override fun cancel(notice: SetNotice) = Unit
            }
        val writes =
            object : SetCareActions {
                override suspend fun changed(at: Long?) = false

                override suspend fun turnOff() = Unit

                override suspend fun clockOff() = Unit
            }
        val notifier =
            SetCareNotifier(InMemoryStateStore(SetCareMemory()), silent, AlertAlarm { alarm = it }, clock, writes) { SetCareSettings() }
        notifier.update(SetCareInputs(wearer = true, site = site), SetCareSettings())
        return alarm?.let { Instant.ofEpochSecond(it).atZone(ZoneOffset.UTC).toLocalDate() }
    }

    /** The due day each place counts to; every one must be [expected]. */
    private suspend fun dueEverywhere(expected: String) {
        val now = clock.now().epochSecond
        val params = config(MySetsSetting.flow(settings).first()).utc()
        val sites = PumpCard.siteEntries(entries())

        fun day(part: PumpPart?) =
            part?.lifeDays?.let { LocalDate.ofEpochDay(PumpDays.due(part.start, it, params.dayStartMin, ZoneOffset.UTC)) }

        fun badge(
            state: PumpState,
            params: PumpParams,
        ) = PumpCard
            .parts(state, now, params, sites = sites)
            .firstOrNull { it.kind == PartKind.Site }
            ?.days
            ?.let {
                clock
                    .now()
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()
                    .plusDays(it.toLong())
            }
        val page = InfusionSetUi(now = clock.now(), pump = pump.value, treatments = entries(), params = params).worn
        // a follower's phone: the pump as it is told, the same entries, no list of hers
        val follower =
            params.copy(
                sets =
                    app.mauri.sukrara.core.model.pump
                        .SetConfig(),
            )
        val told = PumpCard.told(pump.value, now, params, sites)
        val want = LocalDate.parse(expected)
        assertEquals("the page", want, day(page))
        assertEquals("the card", want, badge(pump.value, params))
        assertEquals("the reminder", want, reminderDay(PumpCard.site(pump.value, now, params, sites)))
        assertEquals("a follower's card", want, badge(told, follower))
        assertEquals("a follower's page", want, day(PumpCard.site(told, now, follower, sites)))
    }

    @Test fun aCustomSetLastsWhatSheSaid() =
        runTest {
            val page = bridge()
            page.put(blue)
            runCurrent()
            page.changed(null, blue.id)
            dueEverywhere("2026-12-18")
        }

    @Test fun itsDaysChangedWhileSheWearsIt() =
        runTest {
            val page = bridge()
            page.put(MySet("minimed-extended", 7))
            runCurrent()
            page.changed(null, null)
            dueEverywhere("2026-12-21")
            clock.instant = clock.instant.plusSeconds(86_400)
            page.put(MySet("minimed-extended", 5))
            runCurrent()
            dueEverywhere("2026-12-19")
        }

    @Test fun takenOffHerListWhileSheWearsIt() =
        runTest {
            val page = bridge()
            page.put(blue)
            page.put(MySet("minimed-extended", 7))
            runCurrent()
            page.changed(null, blue.id)
            page.remove(blue.id)
            runCurrent()
            dueEverywhere("2026-12-18")
            // back on it, still the same day
            page.undoRemove()
            runCurrent()
            dueEverywhere("2026-12-18")
        }

    /** The pump said she changed it, not which one: the same three on a set nobody logged. */
    @Test fun theSameForAChangeOnlyThePumpReported() =
        runTest {
            val page = bridge()
            pump.value = pump.value.copy(parts = listOf(PumpPart(PartKind.Site, start = clock.now().epochSecond - 60, by = PartBy.Pump)))
            page.put(blue)
            runCurrent()
            dueEverywhere("2026-12-18")
            page.put(blue.copy(days = 5))
            runCurrent()
            dueEverywhere("2026-12-19")
            page.put(MySet("minimed-extended", 7))
            page.remove(blue.id)
            runCurrent()
            dueEverywhere("2026-12-19")
        }

    /** Logged before the update, with the type names of then: its days go on, and so do the next change's. */
    @Test fun whatAnEarlierVersionLoggedKeepsItsDays() =
        runTest {
            val page = bridge()
            settings.set(MySetsSetting.Setting, "set3,extended")
            page.changed(null, null).let { checkNotNull(it) }.let {
                log.upsertIfNewer(
                    TreatmentRecord(
                        it.copy(
                            site =
                                app.mauri.sukrara.core.model
                                    .SiteSet("extended", 7),
                            modifiedAt = it.modifiedAt.plusSeconds(1),
                        ),
                        creator = "wearer",
                        author = "wearer",
                    ),
                )
            }
            runCurrent()
            dueEverywhere("2026-12-21")
            clock.instant = clock.instant.plusSeconds(2 * 86_400)
            page.changed(null, null)
            runCurrent()
            dueEverywhere("2026-12-23")
        }
}
