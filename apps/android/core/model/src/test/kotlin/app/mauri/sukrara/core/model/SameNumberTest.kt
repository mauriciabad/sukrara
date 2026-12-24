// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Whose word says that a number that repeats can be a steady glucose, and until when ([GlucoseState.sameNumber]). */
class SameNumberTest {
    private val t = Instant.ofEpochSecond(1_760_000_000)

    private fun reading(
        at: Instant,
        source: SourceId = SourceId.DexcomApp,
    ) = Reading(at, 112, 0.0, source)

    private fun own(
        latest: Reading?,
        undated: Undated?,
        kind: SourceKind = SourceKind.DexcomApp,
    ) = GlucoseState.Initial.copy(spec = SourceSpec(Person.Yours, kind), latest = latest, undated = undated)

    @Test
    fun `the source's own word about the newest reading`() {
        val same = Undated(readingAt = t, sameUntil = t.plusSeconds(1000))
        assertEquals(SameNumber.Until(t.plusSeconds(1000)), own(reading(t), same).sameNumber())
        assertTrue(own(reading(t), same).showsSameNumber(t.plusSeconds(999)))
        assertFalse(own(reading(t), same).showsSameNumber(t.plusSeconds(1000)))
        assertEquals(SameNumber.No, own(reading(t), Undated(readingAt = t)).sameNumber())
        assertEquals("not said yet", SameNumber.Unknown, own(reading(t), null).sameNumber())
        assertEquals("its reading isn't stored yet", SameNumber.ReadingDue, own(reading(t.minusSeconds(300)), same).sameNumber())
        assertEquals("a newer one from elsewhere", SameNumber.No, own(reading(t.plusSeconds(60)), same).sameNumber())
        assertEquals("a first number waits", SameNumber.No, own(null, Undated()).sameNumber())
        val old = Undated(readingAt = t, stillUntil = t.plusSeconds(1000))
        assertEquals("LOW, or a slanted arrow", SameNumber.Old(t.plusSeconds(1000)), own(reading(t), old).sameNumber())
        assertFalse("no card says it can be steady", own(reading(t), old).showsSameNumber(t.plusSeconds(1)))
        val shows = UndatedNumber(t.plusSeconds(60), 52)
        val unsure = old.copy(held = listOf(shows), shows = shows)
        assertEquals("one of unknown age", SameNumber.Held(t.plusSeconds(1000)), own(reading(t), unsure).sameNumber())
        assertEquals("with no reading ever", SameNumber.Held(t.plusSeconds(1000)), own(null, unsure.copy(readingAt = null)).sameNumber())
        assertEquals("a newer reading from elsewhere", SameNumber.No, own(reading(t.plusSeconds(90)), unsure).sameNumber())
        val again = unsure.copy(readingAt = null)
        val ahead = reading(t.plusSeconds(1800))
        assertEquals("the clock was set back: its own of before", SameNumber.Held(t.plusSeconds(1000)), own(ahead, again).sameNumber())
        assertEquals(SameNumber.No, own(reading(t.plusSeconds(90), SourceId.Libre3), again).sameNumber())
        val imported = reading(t.plusSeconds(300), SourceId.Imported.first())
        val state = own(imported, same).copy(recent = listOf(reading(t), imported))
        assertEquals("an import says nothing of it", SameNumber.Until(t.plusSeconds(1000)), state.sameNumber())
        assertFalse("but it is what the card shows", state.showsSameNumber(t.plusSeconds(400)))
        assertEquals("another source's leftover", SameNumber.No, own(reading(t), same, SourceKind.DexcomShare).sameNumber())
    }

    @Test
    fun `a followed phone's word lasts 12 min and ends with a newer reading`() {
        fun followed(
            st: String,
            latest: Reading? = reading(t, SourceId.Relay),
        ) = GlucoseState.Initial.copy(
            spec = SourceSpec.TheirSukrara,
            latest = latest,
            link = LinkState("Ana", t, active = true, source = WearerSource("dexcomApp", st, at = t.plusSeconds(400))),
        )
        assertEquals(SameNumber.Until(t.plusSeconds(1120)), followed("dexcomSame").sameNumber())
        assertEquals(SameNumber.Old(t.plusSeconds(1120)), followed("dexcomOld").sameNumber())
        assertEquals(SameNumber.Held(t.plusSeconds(1120)), followed("dexcomUnsure").sameNumber())
        assertEquals(SameNumber.No, followed("dexcomOld", reading(t.plusSeconds(500), SourceId.Relay)).sameNumber())
        assertEquals(SameNumber.No, followed("dexcomSame", reading(t.plusSeconds(500), SourceId.Relay)).sameNumber())
        assertEquals("its reading may be on its way", SameNumber.ReadingDue, followed("live").sameNumber())
        assertEquals("it is here", SameNumber.No, followed("live", reading(t.plusSeconds(401), SourceId.Relay)).sameNumber())
        assertEquals(SameNumber.No, followed("dexcomQuiet").sameNumber())
        assertEquals("nothing heard yet", SameNumber.Unknown, followed("live").copy(link = null).sameNumber())
    }
}
