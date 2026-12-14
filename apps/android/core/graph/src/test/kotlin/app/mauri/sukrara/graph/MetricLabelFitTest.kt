// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.graph.stats.TirRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Every label the Live Update can put over a metric, in every language the app speaks, fits a third of the card
 * ([Slots.fits]): written to fit, never cut by System UI (*Subiendo ráp…* was, round 6 of #36). A new language or a
 * new word that doesn't fit fails here, not on someone's lock screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MetricLabelFitTest {
    private val locales = listOf(Locale.ENGLISH, Locale.forLanguageTag("es"))

    private fun assertFits(
        locale: Locale,
        label: String,
    ) = assertTrue("$locale: \"$label\" is ${TextModel.width(label, 1f)} em, more than ${Slots.LABEL_EM}", Slots.fits(label))

    @Test fun `the trend as a label, every arrow`() {
        for (locale in locales) {
            val w = Scenes.words(locale)
            listOf(null, -3, -2, -1, 0, 1, 2, 3).forEach { assertFits(locale, w.trendLabel(it)) }
        }
        assertEquals("Bajada rápida", Scenes.words(Locale.forLanguageTag("es")).trendLabel(-2))
    }

    @Test fun `every metric, every period`() {
        val windows = listOf(43_200L, 86_400L, 259_200L, 604_800L, 1_209_600L, 2_592_000L, 7_776_000L)
        for (locale in locales) {
            for (window in windows) {
                val specs =
                    listOf(RingSpec(window), RingSpec(window, range = TirRange.TIGHT)) +
                        SlotKind.entries.filter { it != SlotKind.TIR }.map { RingSpec(window, kind = it) }
                for (spec in specs) {
                    GlucoseCard
                        .slotTexts(
                            Scenes.model(Scenes.day(125, swing = 30), Scenes.words(locale)),
                            notificationCardStyle(GraphConfig(slots = listOf(spec))),
                            1,
                        ).forEach { (_, label) -> assertFits(locale, label) }
                }
            }
        }
    }

    @Test fun `the last treatment, large amounts and a note, alone and with carbs`() {
        val rapid = Scenes.treatment("r", TreatmentKind.RapidInsulin, 12.5, 12 * 60)
        val long = Scenes.treatment("l", TreatmentKind.LongInsulin, 28.5, 12 * 60)
        val carbs = Scenes.treatment("c", TreatmentKind.Carbs, 120.0, 10 * 60)
        val note = Scenes.treatment("n", TreatmentKind.Note, 0.0, 10 * 60).copy(note = "Pasta con tomate y queso")
        for (locale in locales) {
            for (trs in listOf(listOf(rapid), listOf(long), listOf(carbs), listOf(note), listOf(rapid, carbs))) {
                GlucoseCard
                    .slotTexts(
                        Scenes.model(Scenes.day(125, swing = 30), Scenes.words(locale), treatments = trs),
                        notificationCardStyle(GraphConfig()),
                        2,
                    ).forEach { (_, label) -> assertFits(locale, label) }
            }
        }
    }

    /**
     * A pump's metrics (docs/50 "Live Update"): the insulin's labels (its rate, a bolus's count, old and lost data) and
     * every state's phrase, with an end and without, under every mode word her system may send, in both languages.
     */
    @Test fun `every pump label - the insulin's and every state's, ending and open`() {
        val now = Scenes.NOW
        val modes =
            listOf(null, "Boost", "Pre-Meal", "Temp Target", "Activity", "Exercise", "Ease-off", "Sleep", "A very long name of hers")
        for (locale in locales) {
            val w = Scenes.words(locale)

            fun glance(p: PumpCard) = GlucoseCard.pumpGlance(p, now, w, app.mauri.sukrara.core.model.GlucoseUnit.MGDL)!!
            val base = PumpCard(t = now - 60, iob = 12.6, rate = 12.55, stale = 600, lost = 3600)
            val labels =
                listOf(
                    glance(base).label,
                    glance(base.copy(rate = null)).label,
                    glance(base.copy(flow = app.mauri.sukrara.core.model.pump.PumpFlow.Paused)).label,
                    glance(base.copy(t = now - 59 * 60)).label,
                    glance(base.copy(t = now - 2 * 3600)).label,
                    glance(base.copy(bolus = PumpCard.Bolus(4.0, 6.5))).label,
                    glance(base.copy(bolus = PumpCard.Bolus(12.5, 25.0))).label,
                    w.string(app.mauri.sukrara.core.graph.R.string.live_pump),
                ).toMutableList()
            for (kind in app.mauri.sukrara.core.model.pump.OverrideKind.entries) {
                for (name in modes) {
                    for (end in listOf(now + 1800, null)) {
                        val p =
                            base.copy(
                                states = listOf(PumpCard.State(kind, now - 1800, end, name, 150.0, 70.0)),
                                bolus = PumpCard.Bolus(1.0, 2.0),
                                extended = PumpCard.Extended(now + 1800, 7200, 3.0),
                            )
                        glance(p).state?.let { labels += it.label }
                    }
                }
            }
            labels.forEach { assertFits(locale, it) }
        }
    }
}
