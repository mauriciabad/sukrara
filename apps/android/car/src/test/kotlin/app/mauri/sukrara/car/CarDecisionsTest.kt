// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every decision about the card in the car, pure (docs/58 "What our session says", "Two screens, two pictures"). */
class CarDecisionsTest {
    private val playing = Play(PlaybackState.STATE_PLAYING, 1_000, 1f, 5_000, Play.FORWARDED)
    private val paused = playing.copy(state = PlaybackState.STATE_PAUSED, speed = 0f)
    private val music = Music("A", "com.music.a", Song("Song", "Artist", null, 200_000, null), playing)
    private val glucose = Faces(Face.Glucose, Face.Plain)
    private val nowhere = Faces(Face.Plain, Face.Plain)
    private val all =
        CarInputs(on = true, connected = true, monitoring = true, access = true, ownCard = true, music = music, faces = glucose)

    @Test fun `music that can be seen gets the card, without it Sukrara's own`() {
        assertEquals(CarCard.OnMusic(music), CarCard.of(all))
        val still = music.copy(play = paused)
        assertEquals("paused music keeps it", CarCard.OnMusic(still), CarCard.of(all.copy(music = still)))
        assertEquals(CarCard.Own, CarCard.of(all.copy(music = null)))
        assertEquals("what was seen before the access went", CarCard.Own, CarCard.of(all.copy(access = false)))
        assertEquals(CarCard.None, CarCard.of(all.copy(music = null, ownCard = false)))
        assertEquals(CarCard.None, CarCard.of(all.copy(access = false, ownCard = false)))
    }

    @Test fun `nothing at all while it is off, no car is there or nothing is monitored`() {
        for (i in listOf(all, all.copy(music = null), all.copy(checking = true))) {
            assertEquals(CarCard.None, CarCard.of(i.copy(on = false)))
            assertEquals(CarCard.None, CarCard.of(i.copy(connected = false)))
            assertEquals(CarCard.None, CarCard.of(i.copy(monitoring = false)))
        }
    }

    @Test fun `no card where no glucose may stand, but for the parked check's letter`() {
        assertEquals(CarCard.None, CarCard.of(all.copy(faces = nowhere)))
        assertEquals(CarCard.None, CarCard.of(all.copy(faces = nowhere, music = null)))
        assertEquals(CarCard.OnMusic(music), CarCard.of(all.copy(faces = nowhere, checking = true)))
    }

    @Test fun `every state is passed on as it is, from another playing app paused first`() {
        assertEquals(listOf(playing), PlayPosts.after(null, null, "A", playing))
        assertEquals(listOf(paused), PlayPosts.after(playing, "A", "A", paused))
        assertEquals(listOf(playing), PlayPosts.after(paused, "A", "A", playing))
        assertEquals("the same app goes on", listOf(playing), PlayPosts.after(playing, "A", "A", playing))
        val b = playing.copy(positionMs = 0)
        assertEquals(listOf(b.copy(state = PlaybackState.STATE_PAUSED, speed = 0f), b), PlayPosts.after(playing, "A", "B", b))
        assertEquals("it stood still: it starts anyway", listOf(b), PlayPosts.after(paused, "A", "B", b))
    }

    @Test fun `loading and skipping count as playing, Sukrara's own card never`() {
        for (s in listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_SKIPPING_TO_NEXT)) {
            assertTrue(playing.copy(state = s).active)
        }
        for (s in listOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_PAUSED, PlaybackState.STATE_ERROR)) {
            assertFalse(playing.copy(state = s).active)
        }
        assertFalse(Play.OWN.active)
    }

    @Test fun `a player that ends is paused where it was`() {
        assertEquals(paused.copy(positionMs = 4_000, atMs = 8_000), playing.paused(8_000))
        assertEquals("one that stood still doesn't move", paused.copy(atMs = 8_000), paused.paused(8_000))
    }

    @Test fun `the music is the app that made the last sound, not whoever says playing`() {
        val music = Candidate("music", "com.music", active = true, hasTitle = true, local = true)
        val silent = Candidate("silent", "com.lyrics", active = true, hasTitle = true, local = true)
        val still = music.copy(active = false)
        assertEquals("a silent player that says playing", music, pick(listOf(silent, music), "music", null))
        assertEquals("the music paused by an alarm", still, pick(listOf(silent, still), "music", "music"))
        assertEquals("nobody made a sound: the one on the card", music, pick(listOf(silent, music), null, "music"))
        assertEquals("nor is one: whoever plays", silent, pick(listOf(still, silent), null, null))
        assertEquals("nobody plays: the last one", still, pick(listOf(still), null, null))
        assertNull(pick(emptyList(), "music", "music"))
    }

    @Test fun `a radio that plays on without a title keeps its card, one that stopped or was never on it doesn't`() {
        val radio = Candidate("radio", "com.radio", active = true, hasTitle = false, local = true)
        assertEquals(radio, pick(listOf(radio), "radio", "radio"))
        assertNull(pick(listOf(radio), "radio", null))
        assertNull(pick(listOf(radio.copy(active = false)), "radio", "radio"))
        val other = Candidate("other", "com.other", active = false, hasTitle = true, local = true)
        assertEquals("another that has the keys", other, pick(listOf(radio, other), "other", "radio"))
    }

    @Test fun `a player without a title or one that casts to a speaker is no music for the car`() {
        val casts = Candidate("casts", "com.casts", active = true, hasTitle = true, local = false)
        val nameless = Candidate("nameless", "com.nameless", active = true, hasTitle = false, local = true)
        assertNull(pick(listOf(casts, nameless), "casts", null))
        val music = Candidate("music", "com.music", active = false, hasTitle = true, local = true)
        assertEquals(music, pick(listOf(casts, nameless, music), "casts", null))
    }

    private fun pick(
        all: List<Candidate>,
        keys: Any?,
        shown: Any?,
    ) = MusicChoice.of(all, keys, shown)

    @Test fun `a value goes only where it can be taken back`() {
        fun faces(
            way: PictureWay,
            check: WheelCheck,
        ) = CarFaces.of(way, check).let { it.address to it.bitmap }
        val g = Face.Glucose
        val p = Face.Plain
        assertEquals(g to p, faces(PictureWay.Apart, WheelCheck.Unchecked))
        assertEquals(g to g, faces(PictureWay.Apart, WheelCheck.Works))
        assertEquals(g to p, faces(PictureWay.Apart, WheelCheck.Stays))
        assertEquals(g to p, faces(PictureWay.Apart, WheelCheck.NoCover))
        assertEquals(p to p, faces(PictureWay.Together, WheelCheck.Unchecked))
        assertEquals(g to g, faces(PictureWay.Together, WheelCheck.Works))
        assertEquals(p to p, faces(PictureWay.Together, WheelCheck.Stays))
        assertEquals(g to g, faces(PictureWay.Together, WheelCheck.NoCover))
    }

    /** Until the bench has shown that card and car take different pictures, no number stands in a car that wasn't checked. */
    @Test fun `what a release knows of Android Auto and the car is the strictest`() {
        assertEquals(CarFacts(PictureWay.Together, WheelCheck.Unchecked, null, AwayCard.Waits), CarFacts())
        assertEquals(nowhere, CarFacts().faces)
        assertFalse(CarFacts().shows)
    }

    @Test fun `a glucose that the car holds while it opens no newer one means another card is in front`() {
        val shows = HeldCover().posted("124", 0, playing = true).opened("124", 100, playing = true)
        assertNull("the newest is up", shows.behindMs)
        val next = shows.posted("120", 60_000, playing = true)
        assertFalse(next.away(69_999))
        assertTrue(next.away(70_000))
        assertTrue("and the driver chose it", next.whilePlaying)
        assertTrue("counted from the first it didn't open", next.posted("115", 69_000, playing = true).away(70_000))
        assertFalse("opened late: it is in front", next.opened("120", 69_000, playing = true).away(999_999))
        val older = next.posted("115", 61_000, playing = true).opened("120", 62_000, playing = true)
        assertFalse("it opens, one behind", older.away(71_999))
        assertTrue(older.away(72_000))
    }

    @Test fun `no number is old while nothing newer says so`() {
        assertFalse("a car that opens no cover holds none", HeldCover().posted("124", 0, true).posted("120", 1, true).away(999_999))
        val shows = HeldCover().posted("124", 0, playing = true).opened("124", 100, playing = true)
        assertFalse("only the song changed", shows.posted("124", 5_000, playing = true).away(999_999))
        val plain = shows.posted(null, 5_000, playing = true)
        assertTrue("another person's, which had to go", plain.away(15_000))
        assertFalse("a new song's own cover, then the same glucose again", plain.posted("124", 5_500, playing = true).away(999_999))
        assertFalse("the song's own cover is up", plain.opened(null, 5_100, playing = true).posted("120", 5_500, true).away(999_999))
    }

    @Test fun `music that starts doesn't wait for the ten seconds, and a call is no choice of the driver's`() {
        val shows = HeldCover().posted("124", 0, playing = true).opened("124", 100, playing = true)
        val alarm = shows.posted("62", 60_000, playing = true)
        assertFalse(alarm.away(62_999, starting = true))
        assertTrue(alarm.away(63_000, starting = true))
        val call = shows.posted("120", 60_000, playing = false)
        assertTrue(call.away(70_000))
        assertFalse(call.whilePlaying)
        assertFalse("as it was at the first", call.posted("119", 65_000, playing = true).whilePlaying)
    }

    @Test fun `a picture is too old half a minute after its own next step`() {
        assertFalse(PictureAge.overdue(null, 1_000))
        assertFalse(PictureAge.overdue(1_000, 1_000 + PictureAge.GRACE_S))
        assertTrue(PictureAge.overdue(1_000, 1_001 + PictureAge.GRACE_S))
    }
}
