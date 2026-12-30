// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [AlertMachine] beyond the scenarios: persistence, the service-dead no-data path, follower mirroring, effect order. */
class AlertMachineTest {
    private val t0 = 1_760_000_040L
    private var ids = 0

    private fun machine(role: AlertRole = AlertRole.WEARER, s: AlertSettings = AlertSettings()) =
        AlertMachine(role, s, newId = { "id${ids++}" })

    private fun List<AlertEffect>.fires() = filterIsInstance<AlertEffect.Fire>().map { it.firing.kind }

    /** #39: the escalation's wire form (`esc` on a very low's fire, `answered`) survives encode / decode. */
    @Test fun escalationEventsRoundTrip() {
        val f = Firing(AlertKind.VERY_LOW, "a1", 2, AlertReading(t0, 52), 55.0, t0)
        val fire = AlertEvent.fire(f).copy(esc = 5)
        assertEquals(fire, AlertEvent.decode(AlertEvent.encode(fire)))
        assertTrue(fire.toFiring(escalated = true).escalated)
        assertTrue(!fire.toFiring(escalated = false).escalated)
        assertTrue(!AlertEvent.fire(f).toFiring(escalated = true).escalated)
        val answered = AlertEvent.answered(AlertKind.VERY_LOW, "a1", t0 + 60)
        assertEquals(answered, AlertEvent.decode(AlertEvent.encode(answered)))
    }

    /** #39: the wait counts on the timer, and the escalation goes out with the newest firing when no repeat is due. */
    @Test fun theEscalationIsScheduledAndSentOnTheTimer() {
        val m = machine(s = AlertSettings().withRule(AlertKind.VERY_LOW, KindRule(true, 55.0, 15, alarm = true)))
        m.start(null, null, null, t0)
        val first = m.handle(AlertInput.Reading(AlertReading(t0, 50)), t0)
        assertEquals(t0 + 5 * 60, (first.last() as AlertEffect.Schedule).at)
        val due = m.handle(AlertInput.Tick, t0 + 5 * 60)
        val sent = due.filterIsInstance<AlertEffect.Mirror>().single().event
        assertEquals(AlertKind.VERY_LOW, sent.k)
        assertEquals(5, sent.esc)
        assertTrue(due.any { it is AlertEffect.Escalated })
        val answered = m.handle(AlertInput.Acknowledge(AlertKind.VERY_LOW), t0 + 6 * 60)
        assertEquals(
            AlertEvent.State.ANSWERED,
            answered
                .filterIsInstance<AlertEffect.Mirror>()
                .single()
                .event.state,
        )
        // kept across a restart: no second escalation
        val again = machine()
        again.start(AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot())), null, null, t0 + 7 * 60)
        assertTrue(again.snapshot().escalation.answered)
    }

    /**
     * SPEC §2 "Alert sources": her answer is her own glucose's only. Her phone shows a low the pump rings without sound;
     * a follower on its own rules with the same stored answer (a parent's phone) rings it as the rules decide.
     */
    @Test fun alertSourcesApplyOnlyToHerOwnGlucose() {
        val s = AlertSettings(rings = setOf(AlertRinger.PUMP)).withRule(AlertKind.LOW, KindRule(true, 70.0, 15, alarm = true))
        val wearer = machine(AlertRole.WEARER, s)
        wearer.start(null, null, null, t0)
        val mine = wearer.handle(AlertInput.Reading(AlertReading(t0, 60)), t0).filterIsInstance<AlertEffect.Fire>().single()
        assertEquals(AlertKind.LOW, mine.firing.kind)
        assertTrue(mine.quiet)
        assertTrue(!wearer.settingsAt(t0).rule(AlertKind.LOW).alarm)

        val follower = machine(AlertRole.FOLLOWER_OWN, s)
        follower.start(null, null, null, t0)
        val theirs = follower.handle(AlertInput.Reading(AlertReading(t0, 60)), t0).filterIsInstance<AlertEffect.Fire>().single()
        assertEquals(AlertKind.LOW, theirs.firing.kind)
        assertTrue(!theirs.quiet)
        assertTrue(follower.settingsAt(t0).rule(AlertKind.LOW).alarm)
    }

    /** #6: mirroring ↔ own rules is the same person: Mute all and side mutes carry over; a wearer starts fresh. */
    @Test fun settingsFromKeepsTheMutesAWearerStartsFresh() {
        val mirror = machine(AlertRole.FOLLOWER_MIRROR)
        mirror.start(null, null, null, t0)
        mirror.handle(AlertInput.MuteAll(t0 + 3600), t0)
        mirror.handle(AlertInput.Mute(AlertKind.LOW, 60), t0)
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(mirror.snapshot()))

        val own = machine(AlertRole.FOLLOWER_OWN)
        own.start(saved, null, null, t0 + 60)
        assertEquals(t0 + 3600, own.uiState(t0 + 60).muteAllUntil)
        assertEquals(t0 + 3600, own.engine.snoozes(t0 + 60)[Side.LOW]?.until)

        val back = machine(AlertRole.FOLLOWER_MIRROR)
        back.start(AlertStateCodec.decode(AlertStateCodec.encode(own.snapshot())), null, null, t0 + 120)
        assertEquals(t0 + 3600, back.uiState(t0 + 120).muteAllUntil)
        assertEquals(t0 + 3600, back.wearerMirror!!.snoozes(t0 + 120)[Side.LOW]?.until)

        val wearer = machine(AlertRole.WEARER)
        wearer.start(AlertStateCodec.decode(AlertStateCodec.encode(own.snapshot())), null, null, t0 + 180)
        assertEquals(0L, wearer.uiState(t0 + 180).muteAllUntil)
    }

    @Test fun scheduleIsAlwaysTheLastEffect() {
        val m = machine()
        m.start(null, null, null, t0)
        val out = m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        assertTrue(out.last() is AlertEffect.Schedule)
        assertEquals(1, out.count { it is AlertEffect.Schedule })
        assertEquals(t0 + 5 * 60, (out.last() as AlertEffect.Schedule).at) // the low's repeat
    }

    /** The alarm receiver with the service dead: only the saved state and `now` → no data alerts on time. */
    @Test fun noDataFiresFromThePersistedStateAlone() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 120)), t0)
        val saved = AlertStateCodec.encode(m.snapshot())

        val receiver = machine()
        val due = t0 + 20 * 60
        val start = receiver.start(AlertStateCodec.decode(saved), null, null, due - 60)
        assertEquals(due, (start.last() as AlertEffect.Schedule).at)
        val out = receiver.handle(AlertInput.Tick, due)
        assertEquals(listOf(AlertKind.NO_DATA), out.fires())
        assertTrue(out.any { it is AlertEffect.Mirror && it.event.k == AlertKind.NO_DATA && it.event.state == AlertEvent.State.FIRE })
    }

    /** A restart never re-rings an ongoing alert, locally or to the followers (the shared run is saved too). */
    @Test fun restartResumesSilentlyAndDoesNotRepublish() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 200)), t0)
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot()))
        val again = machine()
        val start = again.start(saved, AlertReading(t0 + 60, 200), null, t0 + 60)
        assertEquals(listOf(AlertEffect.Fire::class), start.filterIsInstance<AlertEffect.Fire>().map { it::class })
        assertTrue(start.filterIsInstance<AlertEffect.Fire>().single().silent)
        val next = again.handle(AlertInput.Reading(AlertReading(t0 + 60, 200)), t0 + 60)
        assertTrue(next.none { it is AlertEffect.Fire || it is AlertEffect.Mirror })
    }

    @Test fun stateOfAnotherRoleOrCorruptIsDropped() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.MuteAll(Rules.NEVER), t0)
        val follower = machine(AlertRole.FOLLOWER_OWN)
        follower.start(m.snapshot(), null, null, t0)
        assertEquals(0, follower.engine.muteAllUntil)
        assertNull(AlertStateCodec.decode("{\"v\":1,\"role\":\"WEARER\",\"local\":{\"muteAllUntil\":\"x\"}}"))
        assertNull(AlertStateCodec.decode("{\"v\":99,\"role\":\"WEARER\"}"))
    }

    /** The wearer's own Mute quiets its notification only: the followers still get the rules' alerts. */
    @Test fun localActionsNeverReachTheFollowers() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        val muted = m.handle(AlertInput.Mute(AlertKind.LOW, 30), t0 + 60)
        assertTrue(muted.any { it is AlertEffect.Clear })
        assertTrue(muted.none { it is AlertEffect.Mirror })
        val repeat = m.handle(AlertInput.Reading(AlertReading(t0 + 300, 60)), t0 + 300)
        assertEquals(emptyList<AlertKind>(), repeat.fires())
        assertEquals(1, repeat.count { it is AlertEffect.Mirror && it.event.state == AlertEvent.State.FIRE })
    }

    @Test fun mirroringFollowerShowsTheWearersEventsAndChecksItsOwnNoData() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.start(null, null, null, t0)
        val fire = AlertEvent(id = "a", k = AlertKind.LOW, state = AlertEvent.State.FIRE, at = t0, t = t0, sgv = 65, th = 70.0, n = 1)
        assertEquals(listOf(AlertKind.LOW), f.handle(AlertInput.Remote(fire), t0).fires())
        // the same firing again (BLE + relays) and a stale one show nothing
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.Remote(fire), t0).fires())
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.Remote(fire.copy(id = "old", at = t0 - 11 * 60)), t0).fires())
        // its own reading of 65 never alerts here (the wearer decides), but no data is its own
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.Reading(AlertReading(t0, 65)), t0).fires())
        assertEquals(listOf(AlertKind.NO_DATA), f.handle(AlertInput.Tick, t0 + 20 * 60).fires())
        val clear = f.handle(AlertInput.Remote(fire.copy(state = AlertEvent.State.CLEAR, at = t0 + 20 * 60)), t0 + 20 * 60)
        assertTrue(clear.any { it == AlertEffect.Clear(AlertKind.LOW, "a") })
    }

    /** #195: the wearer publishes its silent show as `show`; a mirroring follower shows it without sound. */
    @Test fun aSilentShowGoesToTheFollowersAsShow() {
        val w = machine()
        w.start(null, null, null, t0)
        w.handle(AlertInput.Reading(AlertReading(t0, 65)), t0)
        w.handle(AlertInput.Reading(AlertReading(t0 + 60, 75)), t0 + 60)
        val again = w.handle(AlertInput.Reading(AlertReading(t0 + 120, 66)), t0 + 120)
        val shown = again.filterIsInstance<AlertEffect.Show>().single().firing
        assertEquals(AlertKind.LOW, shown.kind)
        val event = again.filterIsInstance<AlertEffect.Mirror>().single().event
        assertEquals(AlertEvent.State.SHOW, event.state)
        assertTrue(AlertEvent.encode(event).contains("\"state\":\"show\""))
        assertEquals(event, AlertEvent.decode(AlertEvent.encode(event)))

        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.start(null, null, null, t0)
        val got = f.handle(AlertInput.Remote(event), t0 + 120)
        assertEquals(
            event.id,
            got
                .filterIsInstance<AlertEffect.Show>()
                .single()
                .firing.id,
        )
        assertTrue("never a ring", got.none { it is AlertEffect.Fire })
        assertTrue(
            "the same show again (Bluetooth and relays) is shown once",
            f.handle(AlertInput.Remote(event), t0 + 121).none {
                it is AlertEffect.Show
            },
        )
        f.handle(AlertInput.Mute(AlertKind.LOW, 30), t0 + 130)
        val muted = f.handle(AlertInput.Remote(event.copy(id = "other", at = t0 + 140)), t0 + 140)
        assertTrue("a Mute on the follower keeps it away", muted.none { it is AlertEffect.Show })
    }

    /** #195: once no data holds, the level and rate alerts go (scenario notifications.txt). */
    @Test fun noDataClearsTheLevelAndRateAlerts() {
        val base = AlertSettings()
        val s =
            base
                .withRule(AlertKind.NO_DATA, base.rule(AlertKind.NO_DATA).copy(threshold = 10.0))
                .withRule(AlertKind.FALLING_FAST, base.rule(AlertKind.FALLING_FAST).copy(on = true))
        val m = machine(s = s)
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 65, -2.5, held = -2.5)), t0)
        val due = m.handle(AlertInput.Tick, t0 + 600)
        val cleared = due.filterIsInstance<AlertEffect.Clear>().map { it.kind }
        assertEquals(listOf(AlertKind.LOW, AlertKind.FALLING_FAST), cleared)
        assertEquals(listOf(AlertKind.NO_DATA), due.fires())
    }

    @Test fun eventsRoundTripTheWireShape() {
        val e = AlertEvent.fire(Firing(AlertKind.HIGH, "0123456789abcdef", 2, AlertReading(1760649990, 192, -0.4), 180.0, 1760650000, 1))
        val text = AlertEvent.encode(e)
        assertTrue(text, text.contains("\"k\":\"high\"") && text.contains("\"state\":\"fire\"") && text.contains("\"type\":\"alert\""))
        assertEquals(e, AlertEvent.decode(text))
        assertNull(AlertEvent.decode(text.replace("\"v\":${AlertEvent.VERSION}", "\"v\":${AlertEvent.VERSION + 1}")))
    }

    @Test fun alertsOffClearsEverything() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        val off = m.handle(AlertInput.Settings(AlertSettings(on = false)), t0 + 60)
        assertTrue(off.any { it is AlertEffect.Clear })
        assertNull((off.last() as AlertEffect.Schedule).at)
    }

    private fun AlertMachine.reads(vararg mgdl: Int): List<AlertEffect> {
        start(null, null, null, t0)
        return mgdl.toList().mapIndexed { i, v -> (t0 + i * 60).let { handle(AlertInput.Reading(AlertReading(it, v)), it) } }.last()
    }

    /** A machine after a reading a minute from [t0]. */
    private fun after(vararg mgdl: Int) = machine().apply { reads(*mgdl) }

    /** #388: a phone that mirrors the wearer's alerts and hears nothing more: its pill ends when the wearer's does, by itself. */
    @Test fun aMirroringFollowersFallingHighEndsWithTheReadings() {
        for (role in listOf(AlertRole.WEARER, AlertRole.FOLLOWER_MIRROR)) {
            val m = machine(role)
            val wake =
                m
                    .reads(240, 236, 232, 228, 224)
                    .filterIsInstance<AlertEffect.Schedule>()
                    .single()
                    .at!!
            assertEquals("$role", t0 + 240 + 151, wake)
            assertEquals("$role", AlertStatus.Paused(AlertKind.HIGH, t0 + 240 + 11 * 60), m.status(t0 + 240))
            m.handle(AlertInput.Tick, wake)
            assertEquals("$role", AlertStatus.Needed(AlertKind.HIGH), m.status(wake))
        }
    }

    /** #388: until the next reading the pill of a falling high stays put, also past its minutes: no insulin meanwhile. */
    @Test fun aFallingHighsPillWaitsForTheNextReading() {
        val m = after(189, 187, 185, 183, 181)
        val last = t0 + 240
        for (s in listOf(0L, 30L, 60L, 90L, 150L)) {
            m.handle(AlertInput.Tick, last + s)
            assertEquals("$s s later", AlertStatus.Paused(AlertKind.HIGH, last + 60), m.status(last + s))
        }
        // the readings stopped: the quiet ends, and the pill with it
        m.handle(AlertInput.Tick, last + 151)
        assertEquals(AlertStatus.Needed(AlertKind.HIGH), m.status(last + 151))
    }

    @Test fun alertMeAnywayLiftsAFallingHighsPillToo() {
        val m = after(200, 199, 198, 197, 196)
        assertEquals(listOf(AlertKind.HIGH), m.handle(AlertInput.Unmute(AlertKind.HIGH), t0 + 240).fires())
        assertEquals(AlertStatus.Needed(AlertKind.HIGH), m.status(t0 + 240))
    }

    @Test fun uiStateListsQuietSidesWithTheirExits() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        m.handle(AlertInput.Mute(AlertKind.LOW, 30), t0)
        m.handle(AlertInput.RemindLess(AlertKind.HIGH), t0)
        val ui = AlertUiState.of(m.engine, m.settings, m.doses, t0 + 60)
        assertEquals(QuietSide(AlertKind.LOW, true, QuietReason.NOTIFICATION, t0 + 30 * 60, 0, true), ui.quiet[0])
        assertEquals(QuietSide(AlertKind.HIGH, false, null, 0, 30, false), ui.quiet[1])
        assertEquals(
            AlertStatus.Paused(AlertKind.LOW, t0 + 30 * 60),
            AlertStatus.of(AlertReading(t0, 60), m.settings, m.doses, t0 + 60, ui),
        )
        val treated = AlertStatus.of(AlertReading(t0, 60), m.settings, Doses(carbs = listOf(t0)), t0 + 60, ui)
        assertEquals(AlertStatus.Taken(AlertKind.LOW, TreatmentKind.CARBS, t0, t0 + 15 * 60), treated)
    }

    /**
     * #181: a Mute and carbs together name the one whose end the line counts down to: "muted after carbs · 25 min
     * left" when the 25 min came from the Mute was the wrong reason.
     */
    @Test fun muteAndCarbsTogetherNameTheLongerOne() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        m.handle(AlertInput.Treatments(Doses(carbs = listOf(t0 + 60))), t0 + 60)
        // carbs quiet until t0 + 16 min; a 30 min Mute from t0 + 2 min ends later
        m.handle(AlertInput.Mute(AlertKind.LOW, 30), t0 + 120)
        val muted = AlertUiState.of(m.engine, m.settings, m.doses, t0 + 180).quiet.single()
        assertEquals(QuietReason.NOTIFICATION, muted.reason)
        assertEquals(t0 + 120 + 30 * 60, muted.until)
        // a 5 min Mute ends before the carbs' window: the carbs are what's quieting it
        m.handle(AlertInput.Mute(AlertKind.LOW, 5), t0 + 240)
        val carbs = AlertUiState.of(m.engine, m.settings, m.doses, t0 + 300).quiet.single()
        assertEquals(QuietReason.CARBS, carbs.reason)
        assertEquals(t0 + 60 + 15 * 60, carbs.until)
    }

    /** *Alert me anyway* lifts the treatment's quiet from the badge at once too: no *Taken* while the alert is up (#154). */
    @Test fun alertMeAnywayEndsTheBadgesQuiet() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 50)), t0)
        m.handle(AlertInput.Treatments(Doses(carbs = listOf(t0 + 60))), t0 + 60)
        assertEquals(AlertStatus.Taken(AlertKind.VERY_LOW, TreatmentKind.CARBS, t0 + 60, t0 + 60 + 15 * 60), m.status(t0 + 120))
        val lifted = m.handle(AlertInput.Unmute(AlertKind.VERY_LOW), t0 + 120)
        assertEquals(listOf(AlertKind.VERY_LOW), lifted.fires())
        assertEquals(mapOf(Side.LOW to t0 + 120), m.uiState(t0 + 180).lifted)
        assertEquals(AlertStatus.Needed(AlertKind.VERY_LOW), m.status(t0 + 180))
        // a treatment logged after it quiets again
        m.handle(AlertInput.Treatments(Doses(carbs = listOf(t0 + 60, t0 + 240))), t0 + 240)
        assertEquals(AlertStatus.Taken(AlertKind.VERY_LOW, TreatmentKind.CARBS, t0 + 240, t0 + 240 + 15 * 60), m.status(t0 + 300))
    }

    /** A restart after the no-data deadline alerts at once (nothing else would wake it: no readings come). */
    @Test fun restartAfterADeadlineAlertsAtOnce() {
        val m = machine()
        m.start(null, null, null, t0)
        m.handle(AlertInput.Reading(AlertReading(t0, 120)), t0)
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot()))
        val out = machine().start(saved, null, null, t0 + 25 * 60)
        assertEquals(listOf(AlertKind.NO_DATA), out.fires())
        assertTrue(out.last() is AlertEffect.Schedule)
    }

    /**
     * #416: the hub tells when the sensor was scanned again after every restart. Told again it is the same scan, also when the phone's
     * clock was set back since, which moved the time kept here: the *No data* that rang after it stays up and in its rhythm.
     */
    @Test fun aScanToldAgainAfterARestartIsKnown() {
        for (back in listOf(0L, 3600L)) {
            val m = machine()
            m.start(null, null, null, t0, t0)
            m.handle(AlertInput.Reading(AlertReading(t0, 120)), t0, t0)
            val scan = AlertInput.Source(t0 + 600, anew = true)
            m.handle(scan, t0 + 600, t0 + 600)
            assertEquals(listOf(AlertKind.NO_DATA), m.handle(AlertInput.Tick, t0 + 1800, t0 + 1800).fires())
            m.handle(AlertInput.Tick, t0 + 2400 - back, t0 + 2400)
            val again = machine()
            again.start(AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot())), null, null, t0 + 2460 - back, t0 + 2460)
            val told = again.handle(scan, t0 + 2460 - back, t0 + 2460)
            assertEquals("$back: it goes", emptyList<AlertEffect>(), told.filterIsInstance<AlertEffect.Clear>())
            assertEquals("$back: it counts from", t0 + 600 - back, again.engine.noDataSince())
            assertEquals(
                "$back",
                t0 + 1800 - back,
                again.engine
                    .episodes()[AlertGroup.NO_DATA]
                    ?.firedAt,
            )
        }
    }

    /** Only the start that counts now is known so: after another one, or none, the same scan told again is a start. */
    @Test fun aScanToldAgainAfterAnotherStartCounts() {
        for (other in listOf(null, t0 + 900)) {
            val m = machine()
            m.start(null, null, null, t0, t0)
            val scan = AlertInput.Source(t0 + 600, anew = true)
            m.handle(scan, t0 + 600, t0 + 600)
            m.handle(AlertInput.Source(other), t0 + 900, t0 + 900)
            m.handle(scan, t0 + 901, t0 + 901)
            assertEquals("$other", t0 + 600, m.engine.noDataSince())
        }
    }

    @Test fun followerWithAlertsOffShowsNothingAndClearsWhatShowed() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.start(null, null, null, t0)
        val fire = AlertEvent(id = "a", k = AlertKind.LOW, state = AlertEvent.State.FIRE, at = t0, t = t0, sgv = 65, th = 70.0, n = 1)
        f.handle(AlertInput.Remote(fire), t0)
        val off = f.handle(AlertInput.Settings(AlertSettings(on = false)), t0)
        assertTrue(off.contains(AlertEffect.Clear(AlertKind.LOW, "a")))
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.Remote(fire.copy(id = "b")), t0).fires())
    }

    @Test fun followerMuteShowsInUiStateAndZeroMinutesChangesNothing() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.start(null, null, null, t0)
        val fire = AlertEvent(id = "a", k = AlertKind.HIGH, state = AlertEvent.State.FIRE, at = t0, t = t0, sgv = 200, th = 180.0, n = 1)
        f.handle(AlertInput.Remote(fire), t0)
        assertTrue(f.handle(AlertInput.Mute(AlertKind.HIGH, 0), t0).none { it is AlertEffect.Clear })
        assertTrue(f.handle(AlertInput.Mute(AlertKind.HIGH, 30), t0).contains(AlertEffect.Clear(AlertKind.HIGH, "a")))
        assertEquals(QuietSide(AlertKind.HIGH, false, QuietReason.NOTIFICATION, t0 + 30 * 60, 0, true), f.uiState(t0).quiet.single())
        // the mirror's state survives a restart
        val again = machine(AlertRole.FOLLOWER_MIRROR)
        again.start(AlertStateCodec.decode(AlertStateCodec.encode(f.snapshot())), null, null, t0 + 60)
        assertEquals(
            t0 + 30 * 60,
            again
                .uiState(t0 + 60)
                .quiet
                .single()
                .until,
        )
    }
}
