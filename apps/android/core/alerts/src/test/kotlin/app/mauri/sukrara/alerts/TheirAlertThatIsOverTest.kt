// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * How long an alert of the wearer's lasts on a phone that follows (SPEC §4, #395): what the shared timelines (`missed.txt`) can't say, as
 * they have one clock and one set of rules for both phones.
 */
class TheirAlertThatIsOverTest {
    private val t0 = 1_760_650_020L

    private fun phone(s: AlertSettings = AlertSettings()) =
        AlertMachine(AlertRole.FOLLOWER_MIRROR, s, newId = { "own" }, zone = { ZoneOffset.UTC }).also { it.start(null, null, null, t0, t0) }

    private fun theirs(
        k: AlertKind,
        at: Long,
        id: String = "a",
        state: AlertEvent.State = AlertEvent.State.FIRE,
        sgv: Int = 60,
        th: Double = 70.0,
    ) = AlertInput.Remote(AlertEvent(id = id, k = k, state = state, at = at, t = at, sgv = sgv, th = th, n = 1))

    private fun AlertMachine.hears(input: AlertInput, minute: Int): List<AlertEffect> = (t0 + minute * 60L).let { handle(input, it, it) }

    private fun AlertMachine.reads(mgdl: Int, minute: Int, held: Double? = null) =
        hears(AlertInput.Reading(AlertReading(t0 + minute * 60L, mgdl, held = held)), minute)

    /** What rings of hers, and with what glucose; never this phone's own No data. */
    private fun List<AlertEffect>.rings() =
        filterIsInstance<AlertEffect.Fire>()
            .filter { !it.silent && it.firing.kind != AlertKind.NO_DATA }
            .map { "${it.firing.kind.wire} ${it.firing.reading?.mgdl}" }

    private fun List<AlertEffect>.gone() = filterIsInstance<AlertEffect.Clear>().filter { it.kind != AlertKind.NO_DATA }.map { it.id }

    /** Her low, held back by a *Mute all* until minute 60; the last glucose here is [mgdl], read at [minute]. What its end rings. */
    private fun endOfMuteAll(mgdl: Int?, minute: Int = 59, th: Double = 70.0): List<String> {
        val phone = phone()
        phone.hears(theirs(AlertKind.LOW, t0, th = th), 0)
        phone.hears(AlertInput.MuteAll(t0 + 3600), 0)
        val before = mgdl?.let { phone.reads(it, minute).rings() }.orEmpty()
        return before + phone.hears(AlertInput.Tick, 60).rings()
    }

    @Test fun theGlucoseSaysWhatTheEndOfAMuteAllRings() {
        for (over in listOf(70, 74, 118)) assertEquals("$over", emptyList<String>(), endOfMuteAll(over))
        assertEquals(listOf("low 69"), endOfMuteAll(69))
        // it got worse, and nobody heard
        assertEquals(listOf("very_low 50"), endOfMuteAll(50))
        assertEquals(listOf("very_low 39"), endOfMuteAll(39))
        // at most 15 minutes old, or nobody knows
        assertEquals(listOf("low 69"), endOfMuteAll(69, minute = 45))
        assertEquals(emptyList<String>(), endOfMuteAll(69, minute = 44))
        assertEquals(emptyList<String>(), endOfMuteAll(null))
    }

    /** Her low threshold was put at 80 a moment ago, and this phone still has 70: her alert's own threshold counts too. */
    @Test fun aThresholdStillOnItsWayLosesNothing() {
        assertEquals(listOf("low 75"), endOfMuteAll(75, th = 80.0))
        assertEquals(emptyList<String>(), endOfMuteAll(80, th = 80.0))
    }

    /** An alert whose event has no threshold is over by the rules here, a high as well. */
    @Test fun anAlertWithoutItsThresholdEndsToo() {
        for ((kind, over) in listOf(AlertKind.HIGH to 120, AlertKind.LOW to 120)) {
            val phone = phone()
            val said = theirs(kind, t0, sgv = if (kind == AlertKind.HIGH) 200 else 60)
            phone.hears(AlertInput.Remote(said.event.copy(th = null)), 0)
            assertEquals("$kind", listOf("a"), phone.reads(over, 5).gone())
        }
    }

    /** What waits for a glucose waits over a restart too, and rings once. */
    @Test fun whatWaitsIsKept() {
        val before = phone()
        before.hears(theirs(AlertKind.LOW, t0), 0)
        before.hears(AlertInput.MuteAll(t0 + 3600), 0)
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(before.snapshot()))
        val phone = AlertMachine(AlertRole.FOLLOWER_MIRROR, AlertSettings(), newId = { "own" }, zone = { ZoneOffset.UTC })
        val at = t0 + 90 * 60
        assertEquals(emptyList<String>(), phone.start(saved, null, null, at, at).rings())
        assertEquals(listOf("low 64"), phone.reads(64, 91).rings())
        assertEquals(emptyList<String>(), phone.reads(63, 92).rings())
    }

    /** Her clock was set back 5 minutes: a glucose from before is newer by its time than the alert that came after it. */
    @Test fun aGlucoseFromBeforeTheAlertNeverEndsIt() {
        val phone = phone()
        phone.reads(110, 10)
        val did = phone.handle(theirs(AlertKind.LOW, t0 + 6 * 60), t0 + 11 * 60, t0 + 11 * 60)
        assertEquals(listOf("low 60"), did.rings())
        assertEquals(emptyList<String>(), did.gone())
        assertEquals(emptyList<String>(), phone.hears(AlertInput.Tick, 11).gone())
        assertEquals(listOf("a"), phone.reads(110, 12).gone())
    }

    /** This phone's clock is set back an hour with her low up: the glucose that comes after ends it all the same. */
    @Test fun theGlucoseCountsAfterThisPhonesClockWentBack() {
        val phone = phone()
        phone.hears(theirs(AlertKind.LOW, t0), 0)
        phone.handle(AlertInput.Tick, t0 + 60 - 3600, t0 + 60)
        val now = t0 + 120 - 3600
        assertEquals(listOf("a"), phone.handle(AlertInput.Reading(AlertReading(now, 110)), now, t0 + 120).gone())
    }

    /** Her clock is 8 hours ahead, so her alert is dated after every reading here: it goes with the glucose all the same. */
    @Test fun anAlertFromTheFutureEndsToo() {
        val phone = phone()
        phone.handle(theirs(AlertKind.LOW, t0 + 8 * 3600), t0, t0)
        assertEquals(listOf("a"), phone.reads(110, 5).gone())
    }

    /** Without a held trend a reading can't say whether a fall goes on (SPEC §1): the alert stays, and the end of a Mute waits. */
    @Test fun aFallEndsWithATrendThatSaysSo() {
        val falling = AlertSettings().rule(AlertKind.FALLING_FAST).copy(on = true, threshold = 2.0)
        val s = AlertSettings().withRule(AlertKind.FALLING_FAST, falling)
        val up = phone(s)
        up.hears(theirs(AlertKind.FALLING_FAST, t0, sgv = 150, th = 2.0), 0)
        assertEquals(emptyList<String>(), up.reads(140, 20).gone())
        assertEquals(emptyList<String>(), up.reads(130, 21, held = -2.5).gone())
        assertEquals(listOf("a"), up.reads(129, 22, held = -1.0).gone())

        val muted = phone(s)
        muted.hears(theirs(AlertKind.FALLING_FAST, t0, sgv = 150, th = 2.0), 0)
        muted.hears(AlertInput.MuteAll(t0 + 1800), 0)
        assertEquals(emptyList<String>(), muted.reads(120, 30).rings())
        assertEquals(emptyList<String>(), muted.reads(119, 31, held = -0.2).rings())
        assertEquals("it is over: another fall is another alert", emptyList<String>(), muted.reads(116, 32, held = -3.0).rings())
    }

    /** Also when a reading came just now that can't say: a LO has no trend, and is the message itself. */
    @Test fun aFallBesideALoDoesNotRing() {
        val s = AlertSettings().withRule(AlertKind.FALLING_FAST, AlertSettings().rule(AlertKind.FALLING_FAST).copy(on = true))
        val phone = phone(s)
        phone.hears(theirs(AlertKind.FALLING_FAST, t0, sgv = 90, th = 2.0), 0)
        phone.hears(AlertInput.MuteAll(t0 + 600), 0)
        phone.reads(39, 8)
        assertEquals(emptyList<String>(), phone.hears(AlertInput.Tick, 10).rings())
    }

    /** Her low is up and its end was missed; her high comes, with the highs muted here: the low goes all the same, before a reading. */
    @Test fun herHighEndsTheLowThatIsUp() {
        val phone = phone()
        phone.hears(theirs(AlertKind.LOW, t0), 0)
        phone.hears(AlertInput.Mute(AlertKind.HIGH, 120), 1)
        val did = phone.hears(theirs(AlertKind.HIGH, t0 + 40 * 60, id = "h", sgv = 200, th = 180.0), 40)
        assertEquals(emptyList<String>(), did.rings())
        assertEquals(listOf("a"), did.gone())
        assertTrue(phone.wearerMirror!!.up.isEmpty())
    }

    /** What a start took away is there again without sound, unless a Mute came between; then it rings like the rest, or not at all. */
    @Test fun whatAStartTookAwayComesBack() {
        fun started(before: AlertMachine.() -> Unit = {}): AlertMachine {
            val phone = phone()
            phone.hears(theirs(AlertKind.LOW, t0), 0)
            val saved = AlertStateCodec.decode(AlertStateCodec.encode(phone.snapshot()))
            val at = t0 + 20 * 60
            val again = AlertMachine(AlertRole.FOLLOWER_MIRROR, AlertSettings(), newId = { "own" }, zone = { ZoneOffset.UTC })
            assertEquals(listOf("a"), again.start(saved, null, null, at, at).gone())
            again.before()
            return again
        }

        fun List<AlertEffect>.silent() =
            filterIsInstance<AlertEffect.Fire>().filter { it.silent }.map { "${it.firing.id} ${it.firing.reading?.mgdl}" }
        val back = started().reads(58, 30)
        assertEquals(listOf("a 58") to emptyList<String>(), back.silent() to back.rings())
        val over = started()
        over.reads(110, 30)
        assertEquals("over is over", emptyList<String>(), over.reads(58, 31).silent())
        val muted = started { hears(AlertInput.Mute(AlertKind.LOW, 60), 25) }.reads(58, 30)
        assertEquals(emptyList<String>() to emptyList<String>(), muted.silent() to muted.rings())
        val all = started { hears(AlertInput.MuteAll(t0 + 28 * 60), 25) }.reads(58, 30)
        assertEquals(emptyList<String>() to listOf("low 58"), all.silent() to all.rings())
    }

    /** Insulin that she logged after the high keeps it from ringing here, until a minute after its hour: her phone rings then. */
    @Test fun aDoseHoldsTheRingBack() {
        val phone = phone()
        phone.hears(theirs(AlertKind.HIGH, t0, sgv = 240, th = 180.0), 0)
        phone.hears(AlertInput.MuteAll(t0 + 1800), 0)
        phone.hears(AlertInput.Treatments(Doses(rapid = listOf(t0 + 600))), 20)
        for (minute in listOf(30, 69, 70)) assertEquals("$minute", emptyList<String>(), phone.reads(240, minute).rings())
        assertEquals(listOf("high 240"), phone.reads(240, 71).rings())
    }

    /** Alerts off here: her very low that nobody answered doesn't come through either, and is still hers when they are on again. */
    @Test fun nothingComesThroughWithAlertsOff() {
        val phone = phone()
        phone.hears(AlertInput.Settings(AlertSettings(on = false)), 0)
        val veryLow = theirs(AlertKind.VERY_LOW, t0 + 60, id = "v", sgv = 50, th = 55.0)
        val unanswered = AlertInput.Remote(veryLow.event.copy(esc = 5))
        assertEquals(emptyList<String>(), phone.hears(unanswered, 1).rings())
        assertTrue(phone.wearerMirror!!.up.isEmpty())
        assertEquals(listOf("very_low 50"), phone.hears(AlertInput.Settings(AlertSettings()), 2).rings())
    }

    /** A side that is still muted when *Mute all* ends keeps quiet, and its own end leaves the ring to her next alert, as before. */
    @Test fun aSidesOwnMuteOutlastsMuteAll() {
        val phone = phone()
        phone.hears(theirs(AlertKind.LOW, t0), 0)
        phone.hears(AlertInput.Mute(AlertKind.LOW, 30), 0)
        phone.hears(AlertInput.MuteAll(t0 + 600), 0)
        assertEquals(emptyList<String>(), phone.reads(62, 10).rings())
        assertEquals(emptyList<String>(), phone.reads(62, 30).rings())
        assertEquals(listOf("low 61"), phone.hears(theirs(AlertKind.LOW, t0 + 35 * 60, id = "b", sgv = 61), 35).rings())
    }
}
