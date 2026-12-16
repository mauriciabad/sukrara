// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SiteLook
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/** The site badge counts from her *Set changed* entries too (S3; contracts/pump/cases/sets.json `site`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpSiteTest {
    private val t = 1_800_000_000L
    private val params = PumpParams(dayStartMin = 0, zone = ZoneOffset.UTC)

    private fun state(vararg parts: PumpPart) =
        PumpState(status = PumpStatus(t, model = "minimed_780g", insulin = PumpInsulin(112.0, t = t)), parts = parts.toList())

    private fun site(
        at: Long,
        type: String?,
        days: Int?,
        deleted: Boolean = false,
    ) = Treatment(
        "6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab",
        TreatmentKind.SiteChange,
        0.0,
        Instant.ofEpochSecond(at),
        modifiedAt = Instant.ofEpochSecond(at),
        deleted = deleted,
        origin = TreatmentOrigin.Phone,
        site = SiteSet(type, days),
    )

    private fun siteDays(
        s: PumpState,
        treatments: List<Treatment>,
    ) = PumpCard
        .parts(s, t, params, sites = PumpCard.siteEntries(treatments))
        .first { it.kind == PartKind.Site }
        .days

    @Test fun `Changed now resets a late set`() {
        val late = state(PumpPart(PartKind.Site, SiteLook.Set, "minimed-extended", 7, t - 9 * 86_400L, PartBy.Pump))
        assertEquals(-2, siteDays(late, emptyList()))
        assertEquals(3, siteDays(late, listOf(site(t - 60, "minimed-mio-advance", 3))))
        // undone: the pump's set again
        assertEquals(-2, siteDays(late, listOf(site(t - 60, "minimed-mio-advance", 3, deleted = true))))
    }

    @Test fun `a pump that sends no set counts from the entry alone`() {
        assertEquals(7, siteDays(state(), listOf(site(t - 60, "minimed-extended", null))))
    }

    @Test fun `a reservoir change keeps the set's clock`() {
        val s =
            state(
                PumpPart(PartKind.Site, SiteLook.Set, "minimed-mio-advance", 3, t - 2 * 86_400L, PartBy.Pump),
                PumpPart(PartKind.Insulin, start = t - 600, by = PartBy.Pump),
            )
        assertEquals(1, siteDays(s, emptyList()))
    }

    /** A set only the pump reported has the wearer's own type and days on a follower's card too, which has no list of hers. */
    @Test fun `a follower counts to the same day`() {
        val reported = state(PumpPart(PartKind.Site, start = t - 2 * 86_400L, by = PartBy.Pump))
        val hers = params.copy(sets = SetConfig(listOf(MySet("own-1a2b3c4d", 4, "The blue one", "pod"))))
        assertEquals(2, PumpCard.parts(reported, t, hers).first { it.kind == PartKind.Site }.days)
        val told = PumpCard.told(reported, t, hers, emptyList())
        val there = PumpCard.parts(told, t, params).first { it.kind == PartKind.Site }
        assertEquals(2 to SiteLook.Pod, there.days to there.look)
        // without the wearer's list it wouldn't know
        assertEquals(null, PumpCard.parts(reported, t, params).firstOrNull { it.kind == PartKind.Site })
    }

    @Test fun `site entries are never drawn as marks`() {
        val m = CardModel(emptyList(), listOf(site(t - 60, "minimed-mio-advance", 3)), t, Scenes.words())
        assertEquals(emptyList<Treatment>(), m.marks)
    }
}
