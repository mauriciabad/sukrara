// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.ClockBehind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.HeldLow
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.NotMonitoringReason
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.StopReason
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.feature.home.Samples.NOW
import app.mauri.sukrara.feature.home.Samples.from
import app.mauri.sukrara.graph.GlucoseLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class NoDataReasonTest {
    private fun reason(
        state: GlucoseState,
        now: java.time.Instant = NOW,
    ) = NoDataReason.of(state, homeLook(state, now, GlucoseUnit.MGDL), now)

    @Test fun `a fresh value has no reason`() = assertNull(reason(Samples.wearer()))

    @Test fun `a stale value under 20 min is still shown (struck), no reason`() = assertNull(reason(Samples.wearer(ageMin = 6)))

    @Test fun `no role yet asks to set up`() = assertEquals(NoDataReason.SetupIncomplete, reason(GlucoseState.Initial))

    @Test fun `before the first reading ever it is not monitoring, never a no-readings alarm state`() {
        val state = Samples.noSensorYet()
        assertEquals(NotMonitoringReason.NoSensorYet, state.notMonitoring) // the hub arms no data alarm in this state
        assertEquals(NoDataReason.NoSensorYet(follower = false), reason(state))
        assertEquals(HomeAction.PairSensor, reason(state)?.action)
    }

    @Test fun `a follower that never got a reading is asked to join`() {
        val r = reason(Samples.noSensorYet(SourceSpec.TheirSukrara))
        assertEquals(NoDataReason.NoSensorYet(follower = true), r)
        assertEquals(HomeAction.OpenSetup, r?.action)
    }

    @Test fun `a forgotten sensor is not monitoring, not a sensor that will reconnect`() {
        val state = Samples.wearer(ageMin = 25).copy(monitoringStartedAt = null)
        val r = reason(state)
        assertEquals(NoDataReason.NoSensorYet(follower = false, history = true), r)
        assertEquals(HomeAction.PairSensor, r?.action)
        assertFalse(r!!.fullPage) // the chart keeps the readings from before
    }

    @Test fun `an online account without a reading ever says its own reason, never to pair a sensor`() {
        val dexcom = SourceSpec(Person.Yours, SourceKind.DexcomShare)
        val state = Samples.noSensorYet(dexcom).copy(source = SourceStatus.Interrupted(NOW, SourceProblem.NoNewReadings))
        val r = reason(state)
        assertEquals(NoDataReason.SourceTrouble(SourceProblem.NoNewReadings, null, SourceKind.DexcomShare), r)
        assertEquals(HomeAction.OpenSource, r?.action)
    }

    @Test fun `Dexcom Share signed out says so at once, a server that is down only when the value goes`() {
        val fresh = dexcom()
        val at = fresh.latest!!.t

        fun with(p: SourceProblem) = reason(fresh.copy(source = SourceStatus.Interrupted(at, p)))
        assertEquals(NoDataReason.SourceTrouble(SourceProblem.SignedOut, at, SourceKind.DexcomShare), with(SourceProblem.SignedOut))
        assertNull(with(SourceProblem.Unreachable))
    }

    private fun dexcom(
        ageMin: Long = 1,
        source: SourceId = SourceId.DexcomShare,
    ) = Samples.wearer(ageMin = ageMin).let { s ->
        val readings = s.recent.map { it.copy(source = source) }
        s.copy(spec = SourceSpec(Person.Yours, SourceKind.DexcomShare), recent = readings, latest = readings.last())
    }

    @Test fun `Dexcom Share without glucose never calls another source's last reading its own`() {
        fun said(s: GlucoseState) = reason(s.copy(source = SourceStatus.Interrupted(NOW, SourceProblem.NoNewReadings)))
        val kept = dexcom(ageMin = 120, source = SourceId.Juggluco)
        assertEquals(NoDataReason.SourceTrouble(SourceProblem.NoNewReadings, null, SourceKind.DexcomShare), said(kept))
        // its own reading before the other source's newer ones is still its last
        val own = kept.recent.first().copy(source = SourceId.DexcomShare)
        assertEquals(own.t, (said(kept.copy(recent = listOf(own) + kept.recent.drop(1))) as NoDataReason.SourceTrouble).since)
        val late = dexcom(ageMin = 120)
        assertEquals(late.latest!!.t, (said(late) as NoDataReason.SourceTrouble).since)
    }

    @Test fun `no source's reason calls another source's last reading its own`() {
        fun said(spec: SourceSpec, state: GlucoseState) =
            when (val r = reason(state.copy(source = SourceStatus.Connecting))) {
                is NoDataReason.SourceTrouble -> r.since
                is NoDataReason.PhoneAppSilent -> r.since
                is NoDataReason.NoReadings -> r.since
                else -> error("${spec.kind}: $r")
            }
        val kinds = listOf(SourceKind.Sensor, SourceKind.PhoneApp, SourceKind.Nightscout, SourceKind.LibreLinkUp, SourceKind.DexcomShare)
        for (kind in kinds) {
            val spec = SourceSpec(Person.Yours, kind)
            val own = Samples.wearer(ageMin = 25).from(spec)
            assertEquals("$kind", own.latest!!.t, said(spec, own))
            val before = SourceSpec(Person.Yours, if (kind == SourceKind.Nightscout) SourceKind.LibreLinkUp else SourceKind.Nightscout)
            assertNull("$kind", said(spec, Samples.wearer(ageMin = 25).from(before).copy(spec = spec)))
        }
    }

    @Test fun `an online source with nobody signed in asks to sign in, never to pair a sensor`() {
        val online =
            listOf(
                SourceSpec(Person.Yours, SourceKind.DexcomShare),
                SourceSpec(Person.Theirs, SourceKind.DexcomShare),
                SourceSpec(Person.Yours, SourceKind.LibreLinkUp),
                SourceSpec(Person.Yours, SourceKind.Nightscout),
                SourceSpec(Person.Theirs, SourceKind.MiniMed),
            )
        for (spec in online) {
            val kept = Samples.wearer(ageMin = 25).from(spec).copy(monitoringStartedAt = null, source = SourceStatus.NotStarted)
            assertEquals("$spec", NoDataReason.NotConnected(spec.kind, history = true), reason(kept))
            assertEquals("$spec", HomeAction.OpenSource, reason(kept)?.action)
            // signed out a moment ago: the value still shows, and why nothing newer comes is said at once
            val shown = Samples.wearer(ageMin = 2).from(spec).copy(monitoringStartedAt = null, source = SourceStatus.NotStarted)
            assertEquals("$spec", NoDataReason.NotConnected(spec.kind, history = true), reason(shown))
            assertFalse("$spec", reason(shown)!!.fullPage)
            assertNull("$spec signed in", reason(Samples.wearer(ageMin = 2).from(spec)))
            val never = Samples.noSensorYet(spec)
            assertEquals("$spec", NoDataReason.NotConnected(spec.kind, history = false), reason(never))
            assertTrue("$spec", reason(never)!!.fullPage)
        }
        // read and refused: its own words
        val refused = dexcom().copy(source = SourceStatus.Interrupted(NOW, SourceProblem.SignedOut), monitoringStartedAt = null)
        assertEquals(SourceProblem.SignedOut, (reason(refused) as NoDataReason.SourceTrouble).problem)
    }

    @Test fun `25 min without readings names the last one`() {
        val state = Samples.wearer(ageMin = 25)
        assertEquals(NoDataReason.NoReadings(state.latest!!.t), reason(state))
    }

    @Test fun `Juggluco as the source says Juggluco's reason and opens Source, never the sensor's`() {
        val juggluco = SourceSpec(Person.Yours, SourceKind.PhoneApp)
        val state = Samples.wearer(ageMin = 25).from(juggluco)
        val look = homeLook(state, NOW, GlucoseUnit.MGDL)
        // not installed: says so, with Source (choose another, or install it)
        val missing = NoDataReason.of(state, look, NOW, PhoneAppProblem.Missing)
        assertEquals(NoDataReason.PhoneAppSilent(PhoneAppProblem.Missing, state.latest!!.t), missing)
        assertEquals(HomeAction.OpenSource, missing?.action)
        assertEquals(
            NoDataReason.PhoneAppSilent(PhoneAppProblem.Unreachable, state.latest!!.t),
            NoDataReason.of(state, look, NOW, PhoneAppProblem.Unreachable),
        )
        // nothing known: Juggluco sent nothing new
        assertEquals(NoDataReason.PhoneAppSilent(null, state.latest!!.t), reason(state))
        // never a reading yet, Juggluco missing: not "no sensor yet · Pair sensor"
        val never = Samples.noSensorYet(juggluco)
        assertEquals(
            NoDataReason.PhoneAppSilent(PhoneAppProblem.Missing, null),
            NoDataReason.of(never, homeLook(never, NOW, GlucoseUnit.MGDL), NOW, PhoneAppProblem.Missing),
        )
    }

    @Test fun `a follower that can't read the wearer's version names the app to update, the value still shown`() {
        val fresh = Samples.wearer(ageMin = 2).copy(spec = SourceSpec.TheirSukrara)
        val newer = reason(fresh.copy(link = LinkState("Ana", NOW, update = LinkUpdate.ThisApp)))
        assertEquals(NoDataReason.UpdateToFollow(LinkUpdate.ThisApp, "Ana"), newer)
        assertEquals(HomeAction.UpdateSukrara, newer?.action)
        val older = reason(fresh.copy(link = LinkState("Ana", NOW, update = LinkUpdate.Wearer)))
        assertEquals(NoDataReason.UpdateToFollow(LinkUpdate.Wearer, "Ana"), older)
        assertEquals(null, older?.action)
        // once the versions match: nothing while the value shows
        assertEquals(null, reason(fresh.copy(link = LinkState("Ana", NOW))))
    }

    @Test fun `follower silence names when the wearer was last heard`() {
        val heard = NOW.minus(Duration.ofMinutes(30))
        val state = Samples.wearer(ageMin = 30).copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", heard))
        assertEquals(NoDataReason.WearerSilent(heard), reason(state, NOW))
    }

    /**
     * #265: their phone is heard (a source status 4 min ago) while LibreLinkUp brings nothing: the reason blames the
     * source, never "their phone may be off"; 13 min without a word, it is their phone again.
     */
    @Test fun `a heard phone with a quiet source blames the source, a silent one the phone`() {
        val heard = NOW.minus(Duration.ofMinutes(4))
        val source = WearerSource("libreLinkUp", "noNewReadings", at = heard)
        val state =
            Samples
                .wearer(
                    ageMin = 30,
                ).copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", heard, active = true, source = source))
        val quiet = reason(state, NOW)
        assertEquals(NoDataReason.WearerSourceQuiet(source, heard), quiet)
        assertNull(quiet?.action) // the fix is on their phone
        // the same status, their phone not heard for 13 min: the phone
        assertEquals(NoDataReason.WearerSilent(heard), reason(state, NOW.plus(Duration.ofMinutes(9))))
        // a fresh value: no reason at all
        assertNull(reason(state.copy(latest = Samples.wearer(ageMin = 1).latest), NOW))
    }

    /** contracts/sources/status.json `reasons`: which reason each case gets (the words: WearerSourceTextTest). */
    @Test fun `status json reasons`() {
        val heard = NOW.minus(Duration.ofMinutes(3))
        StatusContract.reasons().forEach { c ->
            val source = c.src?.let { WearerSource(it, c.st!!, until = c.until?.let { NOW.plusSeconds(3600) }, at = heard) }
            val link =
                LinkState(
                    "Ana",
                    if (c.heard) (if (c.connected) heard else NOW.minus(Duration.ofMinutes(40))) else null,
                    active = true,
                    source = source,
                )
            val state = Samples.wearer(ageMin = 45).copy(spec = SourceSpec.TheirSukrara, link = link)
            val r = reason(state, NOW)
            val kind =
                when (r) {
                    is NoDataReason.WearerSilent -> "silent"
                    is NoDataReason.WearerSourceQuiet -> if (r.source.fine) "notArriving" else "source"
                    else -> "other: $r"
                }
            assertEquals(c.name, c.reason, kind)
        }
    }

    @Test fun `bluetooth off on a wearer with no value asks to turn it on`() {
        val r = reason(Samples.wearer(ageMin = 25, sensor = SensorState.BluetoothOff))
        assertEquals(NoDataReason.BluetoothOff, r)
        assertEquals(HomeAction.EnableBluetooth, r?.action)
    }

    @Test fun `a fresh value wins over bluetooth just turned off`() = assertNull(reason(Samples.wearer(sensor = SensorState.BluetoothOff)))

    @Test fun `a sensor in two apps asks which app keeps it`() {
        val r = reason(Samples.wearer(ageMin = 25, sensor = SensorState.ActionNeeded(SensorAction.TakeOver)))
        assertEquals(NoDataReason.UsedByAnotherApp(), r)
        assertEquals(HomeAction.KeepSensorHere, r?.action)
        assertFalse(r!!.fullPage) // the chart keeps the readings from before
    }

    @Test fun `two apps on one sensor show even while the last value still shows`() {
        val conflict = SensorConflict(OtherReader.LibreApp, refused = false, appPackage = "com.freestylelibre3.app.es")
        val state = Samples.wearer(ageMin = 3, sensor = SensorState.ActionNeeded(SensorAction.TakeOver))
        val r = NoDataReason.of(state, homeLook(state, NOW, GlucoseUnit.MGDL), NOW, conflict = conflict)
        assertEquals(NoDataReason.UsedByAnotherApp(conflict), r)
        assertEquals(R.string.reason_two_apps_move to HomeAction.MoveToLibreApp, secondAction(r!!))
    }

    @Test fun `the way back left midway shows its steps, given back without LibreLinkUp says so`() {
        val midway = MoveProgress(at = 1, address = "AA", viaLlu = true)
        val withValue = Samples.wearer(ageMin = 1)
        assertEquals(
            NoDataReason.GaveBack(midway),
            NoDataReason.of(withValue, homeLook(withValue, NOW, GlucoseUnit.MGDL), NOW, moveBack = midway),
        )
        assertEquals(HomeAction.ContinueMoving, NoDataReason.GaveBack(midway).action)
        val gave = MoveProgress(at = 1, done = true)
        val none = Samples.wearer(ageMin = 30)
        val r = NoDataReason.of(none, homeLook(none, NOW, GlucoseUnit.MGDL), NOW, moveBack = gave)
        assertEquals(NoDataReason.GaveBack(gave), r)
        assertEquals(HomeAction.SeeGlucoseHere, r?.action)
        assertEquals(R.string.reason_take_back to HomeAction.TakeSensorBack, secondAction(r!!))
        // done with LibreLinkUp: its glucose shows, nothing to say
        val viaLlu = gave.copy(viaLlu = true)
        assertNull(NoDataReason.of(withValue, homeLook(withValue, NOW, GlucoseUnit.MGDL), NOW, moveBack = viaLlu))
    }

    @Test fun `an unusable pairing asks for a scan of the sensor`() {
        val r = reason(Samples.wearer(ageMin = 25, sensor = SensorState.ActionNeeded(SensorAction.ScanSensor)))
        assertEquals(NoDataReason.ScanNeeded, r)
        assertEquals(HomeAction.PairSensor, r?.action)
    }

    @Test fun `a refused pairing of a scanned family asks to pair again, not to scan`() {
        val r = reason(Samples.wearer(ageMin = 25, sensor = SensorState.ActionNeeded(SensorAction.PairAgain)))
        assertEquals(NoDataReason.PairAgain, r)
        assertEquals(HomeAction.PairSensor, r?.action)
    }

    @Test fun `a fresh value wins over a sensor that needs a scan`() =
        assertNull(reason(Samples.wearer(sensor = SensorState.ActionNeeded(SensorAction.ScanSensor))))

    @Test fun `a stopped service comes before what the sensor needs`() {
        val taken = SensorState.ActionNeeded(SensorAction.TakeOver)
        val stopped = Samples.wearer(ageMin = 25, sensor = taken).copy(service = ServiceState.Stopped(StopReason.StartDenied))
        assertEquals(NoDataReason.MonitoringStopped, reason(stopped))
    }

    @Test fun `the permission and the sign-in keep the usual reason (their own places say them)`() {
        for (a in listOf(SensorAction.GrantBluetooth, SensorAction.SignInLibreView)) {
            val state = Samples.wearer(ageMin = 25, sensor = SensorState.ActionNeeded(a))
            assertEquals(a.name, NoDataReason.NoReadings(state.latest!!.t), reason(state))
        }
    }

    @Test fun `a phone clock behind the readings says so even while the last value shows`() {
        val ahead = Duration.ofMinutes(12)
        for (state in listOf(Samples.wearer(), Samples.wearer(ageMin = 25), Samples.wearer().copy(spec = SourceSpec.TheirSukrara))) {
            val r = reason(state.copy(clockBehind = ClockBehind(NOW + ahead, ahead)))
            assertEquals(NoDataReason.ClockBehind(ahead), r)
            assertEquals(HomeAction.OpenDateSettings, r?.action)
            assertFalse(r!!.fullPage)
        }
    }

    @Test fun `an ended sensor comes before the clock`() {
        val state = Samples.wearer(sensor = SensorState.Ended).copy(clockBehind = ClockBehind(NOW, Duration.ofMinutes(9)))
        assertEquals(NoDataReason.SensorEnded(), reason(state))
    }

    @Test fun `the Libre app's sensor ended offers to start the new one in Sukrara only where the move may be offered`() {
        val llu = Samples.wearer(sensor = SensorState.Ended).copy(spec = SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
        val look = homeLook(llu, NOW, GlucoseUnit.MGDL)
        assertTrue((NoDataReason.of(llu, look, NOW, moveOffered = true) as NoDataReason.SensorEnded).move)
        assertFalse((NoDataReason.of(llu, look, NOW) as NoDataReason.SensorEnded).move)
        // a sensor Sukrara reads: never (it's already here)
        val here = Samples.wearer(sensor = SensorState.Ended)
        assertFalse((NoDataReason.of(here, look, NOW, moveOffered = true) as NoDataReason.SensorEnded).move)
    }

    @Test fun `a sensor started in another app opens that app when it is on this phone, else Settings Source`() {
        val miniMed = Samples.wearer(sensor = SensorState.Ended).copy(spec = SourceSpec(Person.Yours, SourceKind.MiniMed))
        val look = homeLook(miniMed, NOW, GlucoseUnit.MGDL)
        val here = NoDataReason.of(miniMed, look, NOW, sensorApp = SensorApp.MiniMedMobile)
        assertEquals(HomeAction.OpenSensorApp, here?.action)
        // MiniMed Mobile on another phone (CareLink alone)
        assertEquals(HomeAction.OpenSource, NoDataReason.of(miniMed, look, NOW)?.action)
        // Sukrara's own sensor is paired here, whatever is installed
        val own = Samples.wearer(sensor = SensorState.Ended)
        assertEquals(HomeAction.PairSensor, NoDataReason.of(own, homeLook(own, NOW, GlucoseUnit.MGDL), NOW)?.action)
    }

    private val dexcomApp = SourceSpec(Person.Yours, SourceKind.DexcomApp)

    private fun dexcom(
        state: GlucoseState,
        health: DexcomHealth,
        shows: UndatedNumber? = null,
    ) = NoDataReason.of(
        state,
        homeLook(state, NOW, GlucoseUnit.MGDL),
        now = NOW,
        dexcom = DexcomHome(health, "Dexcom G7", "Quick Glance", state.latest?.t, shows),
    )

    /** The next one may take minutes, and the Dexcom app is where to look: said under the value too (docs/56). */
    @Test fun `a number that repeats in the Dexcom app is said under the last value, with the app one tap away`() {
        val shown = Samples.wearer(ageMin = 8).copy(spec = dexcomApp)
        assertNull(dexcom(Samples.wearer().copy(spec = dexcomApp), DexcomHealth.Live))
        val same = dexcom(shown, DexcomHealth.Unchanged) as NoDataReason.DexcomQuiet
        assertTrue(same.valueShown)
        assertEquals(HomeAction.OpenDexcom, same.action)
        // a number of unknown age; waiting for the first one has nothing to open
        assertEquals(HomeAction.OpenDexcom, dexcom(shown, DexcomHealth.Waiting, UndatedNumber(NOW, 142))?.action)
        assertNull(dexcom(shown, DexcomHealth.Waiting))
        // what stopped it is no news while the value shows, and the reason once it doesn't
        assertNull(dexcom(shown, DexcomHealth.QuickGlanceOff))
        val gone = Samples.wearer(ageMin = 25).copy(spec = dexcomApp)
        assertEquals(HomeAction.OpenDexcom, dexcom(gone, DexcomHealth.QuickGlanceOff)?.action)
        assertEquals(HomeAction.DexcomAccess, dexcom(gone, DexcomHealth.AccessNeeded)?.action)
        assertEquals(HomeAction.OpenSource, dexcom(gone, DexcomHealth.AppChanged)?.action)
        // another source: the Dexcom app on this phone has nothing to say
        assertNull(dexcom(Samples.wearer(), DexcomHealth.Unchanged))
    }

    /** The card shows the last reading and its advice, so the low nobody can date is said beside it, with its own Mute. */
    @Test fun `a possible low is said over a fine value, on both phones`() {
        val low = HeldLow("very_low", UndatedNumber(NOW, 52), muteMin = 30)
        val mine = Samples.wearer().copy(spec = dexcomApp, alerts = AlertUiState(heldLow = low))
        val said = dexcom(mine, DexcomHealth.Waiting, low.number)
        assertEquals(NoDataReason.PossibleLow(low, theirs = false, app = "Dexcom G7"), said)
        assertEquals(HomeAction.MuteLow("very_low", 30), said?.action)
        val theirs = Samples.wearer().copy(spec = SourceSpec.TheirSukrara, alerts = AlertUiState(heldLow = low))
        assertEquals(NoDataReason.PossibleLow(low, theirs = true), reason(theirs))
        // one it still shows after 40 min: the card has no value by then, and the low goes before *no reading*
        val still = low.copy(still = true)
        val lasting = Samples.wearer(ageMin = 40).copy(spec = dexcomApp, alerts = AlertUiState(heldLow = still))
        assertEquals(NoDataReason.PossibleLow(still, theirs = false, app = "Dexcom G7"), dexcom(lasting, DexcomHealth.Unchanged))
        // muted it is still said, with where to look
        val muted = mine.copy(alerts = AlertUiState(heldLow = low.copy(quiet = true)))
        assertEquals(HomeAction.OpenDexcom, dexcom(muted, DexcomHealth.Waiting, low.number)?.action)
        // nor behind a sensor's end somebody typed in
        val ended = lasting.copy(sensor = SensorState.Ended)
        assertEquals(NoDataReason.PossibleLow(still, theirs = false, app = "Dexcom G7"), dexcom(ended, DexcomHealth.Unchanged))
    }

    @Test fun `ended and warming up replace any number`() {
        assertEquals(NoDataReason.SensorEnded(), reason(Samples.wearer(sensor = SensorState.Ended)))
        // past its end and its readings stopped, which the hub may learn later (a phone that slept): the card says so already
        val stopped = Samples.wearer(ageMin = 25, sensor = SensorState.PastEnd(NOW.minus(Duration.ofMinutes(49))))
        assertEquals(NoDataReason.SensorEnded(), reason(stopped))
        val ready = NOW.plus(Duration.ofMinutes(40))
        assertEquals(NoDataReason.WarmingUp(ready), reason(Samples.wearer(ageMin = 25, sensor = SensorState.WarmingUp(ready))))
    }

    /** MiniMed's notification doesn't say until when: its own words, never "the first reading comes at about 14:02". */
    @Test fun `a warm-up without a known end gives no time`() {
        val state =
            Samples
                .wearer(ageMin = 5, sensor = SensorState.WarmingUp(readyAt = null, saidAt = NOW))
                .copy(spec = SourceSpec(Person.Yours, SourceKind.MiniMed))
        val look = homeLook(state, NOW, GlucoseUnit.MGDL)
        assertEquals("the old sensor's value doesn't show", GlucoseLook.State.WARMING_UP, look.state)
        val home = MiniMedHome(MiniMedChannelState.WarmingUp)
        assertEquals(NoDataReason.MiniMedSilent(home), NoDataReason.of(state, look, NOW, miniMed = home))
    }

    @Test fun `native core missing has no action but says why`() {
        val r = reason(Samples.wearer(sensor = SensorState.CoreMissing))
        assertEquals(NoDataReason.CoreMissing, r)
        assertNull(r?.action)
    }

    @Test fun `monitoring stopped by Android offers resume`() {
        val state = Samples.wearer(ageMin = 25).copy(service = ServiceState.Stopped(StopReason.StartDenied))
        assertEquals(NoDataReason.MonitoringStopped, reason(state))
    }

    @Test fun `a revoked follower is told so`() {
        val state = Samples.wearer().copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", NOW, revoked = true))
        assertEquals(NoDataReason.LinkRevoked, reason(state))
    }

    @Test fun `an ended follow never speaks over another source's values (Appendix G finding 15)`() {
        val ended = LinkState("Ana", NOW, revoked = true)
        val llu = Samples.wearer().copy(spec = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp), link = ended)
        assertNull(reason(llu))
        val nightscout = Samples.wearer(ageMin = 25).copy(spec = SourceSpec(Person.Yours, SourceKind.Nightscout), link = ended)
        assertFalse(reason(nightscout) == NoDataReason.LinkRevoked)
    }

    @Test fun `only nothing-to-draw reasons take the card's place, the rest sit under the card and its chart`() {
        assertTrue(reason(GlucoseState.Initial)!!.fullPage)
        assertTrue(reason(Samples.noSensorYet())!!.fullPage)
        assertTrue(reason(Samples.wearer(sensor = SensorState.CoreMissing))!!.fullPage)
        val underCard =
            listOf(
                Samples.wearer(ageMin = 25),
                Samples.wearer(sensor = SensorState.Ended),
                Samples.wearer(ageMin = 25, sensor = SensorState.WarmingUp(NOW.plus(Duration.ofMinutes(40)))),
                Samples
                    .wearer(
                        ageMin = 30,
                    ).copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", NOW.minus(Duration.ofMinutes(30)))),
                Samples.wearer(ageMin = 25).copy(service = ServiceState.Stopped(StopReason.StartDenied)),
            )
        for (state in underCard) assertFalse("$state", reason(state)!!.fullPage)
    }

    @Test fun `the damaged-data report names the store kind and error type only`() {
        val text = report(DataProblem(DamagedStore.Keys, "identity.owner", "AEADBadTagException", "identity.owner.bin.corrupt-1", NOW))
        assertTrue(text.contains("store: keys:identity.owner"))
        assertTrue(text.contains("reason: AEADBadTagException"))
    }
}
