// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentQuiet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The settings' example mutes as long as the person's own rules say (#342): it always said 2 h for rapid insulin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleQuietTest {
    private fun example(quiet: TreatmentQuiet) =
        ExampleCard.model(ExampleCard.Card(pump = false, ExampleCard.Moment.MARKS), Scenes.words(), quiet)

    private fun CardModel.muted(kind: TreatmentKind): Long? {
        val t = treatments.single { it.kind == kind }
        return muteRule?.muteUntil(t)?.minus(t.at.epochSecond)
    }

    @Test
    fun `each treatment mutes as long as the person set`() {
        val m = example(TreatmentQuiet(rapidS = 90 * 60L, carbsS = 20 * 60L))
        assertEquals(90 * 60L, m.muted(TreatmentKind.RapidInsulin))
        assertEquals(20 * 60L, m.muted(TreatmentKind.Carbs))
        assertNull(m.muted(TreatmentKind.LongInsulin))
    }

    @Test
    fun `a rule that's off mutes nothing in the example either`() {
        val m = example(TreatmentQuiet(rapidS = null, carbsS = 15 * 60L))
        assertNull(m.muted(TreatmentKind.RapidInsulin))
        assertNull(example(TreatmentQuiet()).muteRule)
    }
}
