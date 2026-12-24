// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.HeldLow
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.NotMonitoringReason
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomRepeats
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.feature.home.banners.BlockedTaps
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.SensorRenew
import java.time.Duration
import java.time.Instant

/**
 * Why the home screen has no value to show, and what the person can do about it. Never a bare "---": every reason has
 * a title, an explanation and (when something can be done) an [action]. The first matching rule wins, in the order
 * of [of]: things the person must fix before things that are just slow.
 */
sealed interface NoDataReason {
    val action: HomeAction?

    /**
     * True = there is nothing for the card to draw yet (never a reading, or no way to read one), so the reason takes the
     * card's place. Otherwise the card stays (its chart keeps the last trajectory; the renderer draws "No reading
     * since", the warm-up or "Sensor ended") and the reason sits under it, compact.
     */
    val fullPage: Boolean get() = false

    /** First-run setup hasn't chosen a role yet. */
    data object SetupIncomplete : NoDataReason {
        override val action = HomeAction.OpenSetup
        override val fullPage = true
    }

    /**
     * A role is set but no reading has come yet ("Not monitoring: no sensor yet"), or the wearer forgot the sensor
     * ([history]: older readings stay on the card's chart). No "no data" alarm is armed in this state, so the wording
     * is never an alarm's.
     */
    data class NoSensorYet(
        val follower: Boolean,
        val history: Boolean = false,
    ) : NoDataReason {
        override val action = if (follower) HomeAction.OpenSetup else HomeAction.PairSensor
        override val fullPage = !history
    }

    data object CoreMissing : NoDataReason {
        override val action: HomeAction? = null
        override val fullPage = true
    }

    data object BluetoothOff : NoDataReason {
        override val action = HomeAction.EnableBluetooth
    }

    /**
     * *Your sensor is in two apps* (docs/44 "The way back"): another app on this phone connects to it too, or took it
     * over, so nobody gets readings. Shown even while the last value shows: none comes until the person chooses the app
     * that keeps it: *Keep it in Sukrara* (the sheet: force-stop the other app, scan) or move it there ([conflict]
     * names it when known).
     */
    data class UsedByAnotherApp(val conflict: SensorConflict? = null) : NoDataReason {
        override val action = HomeAction.KeepSensorHere
    }

    /**
     * *Move to the Libre app* left midway ([MoveProgress.midway]: *Continue moving* / *Take it back*), or done without
     * LibreLinkUp (*The Libre app has your sensor*: *See it here too* / *Take it back*). No no-data alarm is armed while
     * Sukrara gave the sensor back.
     */
    data class GaveBack(val progress: MoveProgress) : NoDataReason {
        override val action = if (progress.midway) HomeAction.ContinueMoving else HomeAction.SeeGlucoseHere
    }

    /** The saved pairing can't be used: scan the sensor with the phone (NFC) again; the sensor keeps running. */
    data object ScanNeeded : NoDataReason {
        override val action = HomeAction.PairSensor
    }

    /** A sensor found by a scan refused the pairing (wrong id, PIN not entered): pair it again. */
    data object PairAgain : NoDataReason {
        override val action = HomeAction.PairSensor
    }

    /** Android refused to start monitoring in the background. */
    data object MonitoringStopped : NoDataReason {
        override val action = HomeAction.ResumeMonitoring
    }

    /**
     * The sensor ended: a new one is paired here, or ([renew]) started in the app that reads it for this source (MiniMed
     * Mobile, the Libre app, Juggluco, a site's uploader): the button opens that app when it is on this phone ([app]),
     * else Settings › Source, never *Pair new sensor*; a site's
     * sensor opens Settings › Sensor, where its new start is set when the site doesn't say it (docs/44 decision 10).
     */
    data class SensorEnded(
        val renew: SensorRenew = SensorRenew.HERE,
        /**
         * #268: the Libre app's sensor ended and reading the sensor in Sukrara may be offered ([MoveRules]): the new one
         * can start in Sukrara too, a quiet *Start it in Sukrara* beside the way to the Libre app.
         */
        val move: Boolean = false,
        /** The app the new one is started in, when it is on this phone: its button opens it (#315). */
        val app: SensorApp? = null,
    ) : NoDataReason {
        override val action =
            when {
                renew == SensorRenew.HERE -> HomeAction.PairSensor
                renew == SensorRenew.ITS_APP -> HomeAction.OpenSensor
                app != null -> HomeAction.OpenSensorApp
                else -> HomeAction.OpenSource
            }
    }

    /**
     * The phone's clock is behind the readings by [ahead], so the new ones are dropped (#50): they'd look fresh for too
     * long. Set the date and time right (automatic); the next reading clears it.
     */
    data class ClockBehind(val ahead: Duration) : NoDataReason {
        override val action = HomeAction.OpenDateSettings
    }

    data class WarmingUp(val readyAt: Instant) : NoDataReason {
        override val action: HomeAction? = null
    }

    /** The wearer removed this follower. */
    data object LinkRevoked : NoDataReason {
        override val action = HomeAction.OpenSetup
    }

    /**
     * Follower: the wearer's readings are of another version (THE VERSION RULE, docs/48): [update] names the app to
     * update, this one (*Update*: Sukrara's own update) or the wearer's [wearer] (nothing to tap here). Shown even while
     * the last value shows: every new reading is being dropped.
     */
    data class UpdateToFollow(
        val update: LinkUpdate,
        val wearer: String?,
    ) : NoDataReason {
        override val action: HomeAction? = HomeAction.UpdateSukrara.takeIf { update == LinkUpdate.ThisApp }
    }

    /**
     * Follower: nothing heard from the wearer's phone since [since] (null = never): neither a reading nor its source
     * status (#265) within `2 × every + 120` s. Only then "their phone may be off, offline or out of battery".
     */
    data class WearerSilent(val since: Instant?) : NoDataReason {
        override val action: HomeAction? = null
    }

    /**
     * Follower: the wearer's phone is heard ([heardAt], its newest reading or source status) and says how its source is
     * doing ([source], #265): the reason blames the source (*No readings from LibreLinkUp*), or, with the source fine,
     * says the readings aren't arriving here. Nothing to tap: the fix is on the wearer's phone.
     */
    data class WearerSourceQuiet(
        val source: WearerSource,
        val heardAt: Instant,
    ) : NoDataReason {
        override val action: HomeAction? = null
    }

    /**
     * An online source brings nothing and says why ([problem]: signed out, unreachable, offline, nothing new, asked to
     * wait): Settings › Source has the site, its state and the way out (docs/44 "Living with two apps").
     */
    data class SourceTrouble(
        val problem: SourceProblem,
        /** The newest reading (of Dexcom Share: its own newest), null = none. */
        val since: Instant?,
        /** Which online source (its words: a site's uploader, or the Libre app behind LibreLinkUp). */
        val kind: SourceKind = SourceKind.Nightscout,
        /** LibreView's maintenance end, when Abbott's status page says it ([SourceProblem.Maintenance]). */
        val until: Instant? = null,
        /**
         * LibreView's maintenance: *Read the sensor in Sukrara* may be offered as a quiet second way out ([MoveRules]:
         * your glucose, a tested family, no loop or pump app holding the CGM).
         */
        val move: Boolean = false,
    ) : NoDataReason {
        override val action = HomeAction.OpenSource

        /** An expected wait (LibreView's maintenance): the way out is quiet, never in an error's look. */
        val waitOnly: Boolean get() = problem == SourceProblem.Maintenance
    }

    /**
     * An online source ([kind]) with nobody signed in, or no site connected: nothing is read and no alarm is armed. Its account is
     * what is missing, never a sensor to pair here. [history]: older readings stay on the card's chart.
     */
    data class NotConnected(
        val kind: SourceKind,
        val history: Boolean,
    ) : NoDataReason {
        override val action = HomeAction.OpenSource
        override val fullPage = !history
    }

    /**
     * Juggluco on this phone is the source and nothing comes from it: [problem] says why when it is known (not
     * installed, its web server doesn't answer, it refuses the API secret), else it has simply sent nothing new since
     * [since]. Never the sensor's "keep the phone near the sensor": Sukrara doesn't talk to the sensor here. Settings ›
     * Source has *Open Juggluco*, the secret and the way to another source.
     */
    data class PhoneAppSilent(
        val problem: PhoneAppProblem?,
        val since: Instant?,
    ) : NoDataReason {
        override val action = HomeAction.OpenSource
    }

    /**
     * MiniMed Mobile's notification is the source and it brings nothing (docs/51 "States and exits"): [miniMed] says why
     * (Sukrara can't read notifications, MiniMed missing, not posting, the pump out of range, MiniMed's own message, its
     * update Sukrara can't read), each with its way out: *Allow*, *Open MiniMed Mobile* (and *Its notifications*), Settings
     * › Source (*Send report*, another source); the pump out of range and MiniMed's messages clear by themselves.
     */
    data class MiniMedSilent(
        val miniMed: MiniMedHome,
    ) : NoDataReason {
        override val action: HomeAction? =
            when (miniMed.channel) {
                MiniMedChannelState.AccessNeeded -> HomeAction.MiniMedAccess

                MiniMedChannelState.NotPosting -> HomeAction.OpenMiniMed

                MiniMedChannelState.AppMissing, MiniMedChannelState.AppChanged, MiniMedChannelState.NotRecognised -> HomeAction.OpenSource

                MiniMedChannelState.PumpOutOfRange, MiniMedChannelState.WarmingUp, MiniMedChannelState.NoReading,
                MiniMedChannelState.Live,
                -> null
            }
    }

    /**
     * The Dexcom app's notification on this phone is the source (docs/56 "States and exits") and it can't bring a reading
     * now, or shows a number Sukrara can't date ([dexcom]): each with its way out. A number that repeats and one of unknown
     * age are said under the last value too: the next one may take minutes, and the Dexcom app is where to look.
     */
    data class DexcomQuiet(
        val dexcom: DexcomHome,
        /** The card still shows the last value. */
        val valueShown: Boolean = false,
    ) : NoDataReason {
        override val action: HomeAction? =
            when (dexcom.health) {
                DexcomHealth.AccessNeeded -> HomeAction.DexcomAccess

                DexcomHealth.AppMissing, DexcomHealth.AppChanged, DexcomHealth.NotRecognised -> HomeAction.OpenSource

                DexcomHealth.QuickGlanceOff, DexcomHealth.NotPosting, DexcomHealth.SensorEnded, DexcomHealth.NoReading,
                DexcomHealth.Unchanged,
                -> HomeAction.OpenDexcom

                DexcomHealth.Waiting -> HomeAction.OpenDexcom.takeIf { dexcom.shows != null }

                DexcomHealth.WarmingUp, DexcomHealth.Live -> null
            }
    }

    /**
     * A low nobody can date, or an old one that app still shows, is up ([low], alerts SPEC §1): what to do, and its *Mute*. The
     * card shows the last reading, or none any more, and its advice is that one's, so this says it, on the wearer's phone and on
     * a follower's ([theirs]).
     */
    data class PossibleLow(
        val low: HeldLow,
        val theirs: Boolean,
        /** The Dexcom app's name, on its own phone. */
        val app: String? = null,
    ) : NoDataReason {
        /** With its alert quiet already, only where to look: the Dexcom app on this phone. */
        override val action: HomeAction? =
            if (low.quiet) HomeAction.OpenDexcom.takeIf { !theirs } else HomeAction.MuteLow(low.kind, low.muteMin)
    }

    /** Wearer: monitoring runs but the sensor sent nothing for 20 min (the card's "no readings" step). */
    data class NoReadings(val since: Instant?) : NoDataReason {
        override val action = HomeAction.OpenSensor
    }

    companion object {
        /**
         * The reason for [state], or null when the card has a value to show. The card's own decision [look]
         * ([homeLook]) decides "no value": a reason is only given when it hides the number (≥ 20 min or none), or when a
         * state makes any number wrong (setup, ended, warming up), so the panel and the card never disagree.
         */
        fun of(
            state: GlucoseState,
            look: GlucoseLook,
            /**
             * The moment home is drawn for, the one [look] was decided at ([HomeUiState.now]). It has no default: a reason that
             * reads the phone's clock itself speaks of another moment than the lines around it (*Sensor ended* right above
             * *Sensor ends in 6 days*).
             */
            now: Instant,
            /** Why Juggluco on this phone sends nothing, when it is the source and that is known. */
            phoneApp: PhoneAppProblem? = null,
            /**
             * Reading the sensor in Sukrara may be offered ([MoveRules], the app's): LibreView maintenance's second way
             * out, and the Libre app's sensor's end.
             */
            moveOffered: Boolean = false,
            /** Another app on this phone has the sensor too (*Your sensor is in two apps*), null = none. */
            conflict: SensorConflict? = null,
            /** The way back to the Libre app, null = none. */
            moveBack: MoveProgress? = null,
            /** MiniMed's notification channel, when MiniMed is the source (docs/51). */
            miniMed: MiniMedHome? = null,
            /** The app this source's new sensor is started in, when it is on this phone. */
            sensorApp: SensorApp? = null,
            /** How reading the Dexcom app's notification is going, when it is the source (docs/56). */
            dexcom: DexcomHome? = null,
        ): NoDataReason? {
            val follower = state.spec?.stream == true
            val latest = state.latest
            val valueShown = look.shown
            val sensor = state.sensor
            val ready = (sensor as? SensorState.WarmingUp)?.readyAt
            val needed = (sensor as? SensorState.ActionNeeded)?.action?.reason()
            val clock = state.clockBehind
            val heldLow = state.alerts.heldLow
            val quiet = dexcom?.takeIf { state.spec?.kind == SourceKind.DexcomApp && state.service !is ServiceState.Stopped }
            val problem = (state.source as? SourceStatus.Interrupted)?.problem
            val signedOut = state.spec?.kind == SourceKind.DexcomShare && problem == SourceProblem.SignedOut

            // nobody signed in, no site connected: nothing comes until the person does it
            val notConnected =
                state.spec
                    ?.takeIf { it.online && state.notMonitoring == NotMonitoringReason.NoSensorYet && problem == null }
                    ?.let { NotConnected(it.kind, history = latest != null) }

            // the words speak of the source's own last reading: one kept from another source isn't that
            val since = state.lastOfSource?.t

            fun trouble(why: SourceProblem): SourceTrouble {
                val maintenance = why == SourceProblem.Maintenance
                return SourceTrouble(
                    why,
                    since,
                    state.spec?.kind ?: SourceKind.Nightscout,
                    until = (state.source as? SourceStatus.Interrupted)?.until.takeIf { maintenance },
                    move = maintenance && moveOffered,
                )
            }

            return when {
                // the way back: midway even while LibreLinkUp shows a value (its steps are still open); given back without it,
                // nothing comes here
                moveBack != null && !follower && (moveBack.midway || (!valueShown && !moveBack.viaLlu)) -> {
                    GaveBack(moveBack)
                }

                // two apps on one sensor: no reading comes until the person chooses, even while the last one shows
                !follower && sensor == SensorState.ActionNeeded(SensorAction.TakeOver) && state.service !is ServiceState.Stopped -> {
                    UsedByAnotherApp(conflict)
                }

                state.notMonitoring == NotMonitoringReason.SetupIncomplete -> {
                    SetupIncomplete
                }

                // only while the stream is the source: another source's values never hide behind an ended follow
                follower && state.link?.revoked == true -> {
                    LinkRevoked
                }

                state.sensor == SensorState.CoreMissing -> {
                    CoreMissing
                }

                // a low that is news whatever the card shows, and whatever is known of the sensor (its start can be typed in)
                heldLow != null -> {
                    PossibleLow(heldLow, theirs = state.spec?.kind != SourceKind.DexcomApp, app = dexcom?.app)
                }

                // as the card above it says it, also before the hub does (#362)
                state.sensorAt(now) == SensorState.Ended -> {
                    val renew = SensorRenew.of(state.spec)
                    SensorEnded(renew, move = moveOffered && renew == SensorRenew.LIBRE_APP, app = sensorApp)
                }

                // even while the last value shows: every new reading is being dropped, and its age reads wrong
                clock != null -> {
                    ClockBehind(clock.ahead)
                }

                // the same: the wearer's new readings can't be read until one of the apps updates
                follower && state.link?.update != null -> {
                    UpdateToFollow(state.link!!.update!!, state.link?.wearerName)
                }

                // one whose end the source doesn't know has its own reason below ([MiniMedSilent]): there is no time to say
                ready != null && look.state == GlucoseLook.State.WARMING_UP -> {
                    WarmingUp(ready)
                }

                // the same: no reading of Dexcom Share comes until the person signs in again
                signedOut -> {
                    trouble(SourceProblem.SignedOut)
                }

                // the same number, or one of unknown age: said under the last value too
                quiet != null && quiet.undated -> {
                    DexcomQuiet(quiet, valueShown)
                }

                // signed out by hand: said at once too, the last value staying on the card
                valueShown -> {
                    notConnected
                }

                // Juggluco on this phone: its reason and way out, never the sensor's (Sukrara doesn't read one here)
                state.spec?.kind == SourceKind.PhoneApp && state.service !is ServiceState.Stopped -> {
                    PhoneAppSilent(phoneApp, since)
                }

                // MiniMed Mobile on this phone: its notification's reason and way out, never the sensor's (the pump reads it)
                state.spec?.kind == SourceKind.MiniMed && state.service !is ServiceState.Stopped &&
                    miniMed != null && miniMed.channel != MiniMedChannelState.Live -> {
                    MiniMedSilent(miniMed)
                }

                // the Dexcom app on this phone: its notification's reason and way out, never the sensor's
                quiet != null && quiet.health != DexcomHealth.Live -> {
                    DexcomQuiet(quiet)
                }

                notConnected != null -> {
                    notConnected
                }

                // the sensor was forgotten: nothing reconnects, so never "it reconnects on its own"
                latest != null && !follower && state.notMonitoring == NotMonitoringReason.NoSensorYet -> {
                    NoSensorYet(false, history = true)
                }

                state.service is ServiceState.Stopped -> {
                    MonitoringStopped
                }

                state.sensor == SensorState.BluetoothOff && !follower -> {
                    BluetoothOff
                }

                // an online account that never had a reading: its own reason, no sensor is paired here
                latest == null && state.spec?.online == true && problem != null -> {
                    trouble(problem)
                }

                latest == null && state.notMonitoring == NotMonitoringReason.NoSensorYet -> {
                    NoSensorYet(follower)
                }

                // nothing comes until the person acts: say what to do, never "it reconnects on its own"
                !follower && needed != null -> {
                    needed
                }

                // their phone is heard: blame its source, never "their phone may be off" (#265)
                follower -> {
                    val link = state.link
                    val source = link?.source
                    val heard = link?.lastHeardAt
                    if (source != null && heard != null &&
                        link.connected(now)
                    ) {
                        WearerSourceQuiet(source, heard)
                    } else {
                        WearerSilent(heard ?: since)
                    }
                }

                // an online source knows why nothing comes: say it, with the way to fix it
                problem != null -> {
                    trouble(problem)
                }

                // an online source without a known problem: its page, not the sensor's
                state.spec?.online == true -> {
                    SourceTrouble(SourceProblem.NoNewReadings, since, state.spec?.kind ?: SourceKind.Nightscout)
                }

                else -> {
                    NoReadings((state.source as? SourceStatus.Interrupted)?.since ?: since)
                }
            }
        }
    }
}

/**
 * MiniMed's notification channel as home words it (`:integrations` MiniMedSource's page): its [channel] state, when it
 * began ([since]), MiniMed's newest post ([lastPost]), MiniMed's own [message] (in the language [messageLang]) and
 * MiniMed Mobile's [version].
 */
data class MiniMedHome(
    val channel: MiniMedChannelState,
    val since: Instant? = null,
    val lastPost: Instant? = null,
    val message: String? = null,
    val messageKind: MiniMedMessageKind? = null,
    val version: String? = null,
    val messageLang: String? = null,
)

/**
 * How reading the Dexcom app's notification is going, as home words it (`:integrations` DexcomAppSource's page): its
 * [health], the app's name (*Dexcom G7*), its own name for the notification ([setting], *Quick Glance*), the last reading's
 * time ([since]), a number of unknown age it shows now ([shows]), what a number that repeats is ([repeats]), and the names of
 * the Dexcom apps here when the person has to say which one ([here]).
 */
data class DexcomHome(
    val health: DexcomHealth,
    val app: String? = null,
    val setting: String? = null,
    val since: Instant? = null,
    val shows: UndatedNumber? = null,
    val repeats: DexcomRepeats = DexcomRepeats(),
    val here: List<String> = emptyList(),
) {
    /** It shows a number, and nobody knows since when it is so. */
    val undated: Boolean
        get() = (health == DexcomHealth.Unchanged && since != null) || (health == DexcomHealth.Waiting && shows != null)
}

/** The app on this phone that starts the source's new sensor: *Sensor ended*'s button opens it. */
enum class SensorApp { MiniMedMobile, Libre, Dexcom, Juggluco }

/** Why Juggluco on this phone sends nothing (home's no-data reason). */
enum class PhoneAppProblem {
    /** Not installed on this phone (any more). */
    Missing,

    /** Its web server doesn't answer: Juggluco isn't running or the server is off. */
    Unreachable,

    /** It refuses Sukrara: the API secrets differ. */
    Refused,
}

/** The no-data reason for what the sensor needs, or null: the others have their own place (permission, sign-in). */
private fun SensorAction.reason(): NoDataReason? =
    when (this) {
        SensorAction.TakeOver -> NoDataReason.UsedByAnotherApp()
        SensorAction.ScanSensor -> NoDataReason.ScanNeeded
        SensorAction.PairAgain -> NoDataReason.PairAgain
        SensorAction.SignInLibreView, SensorAction.GrantBluetooth -> null
    }

/** Something the home screen asks the app to do (routed by `:app`; home never navigates by itself). */
sealed interface HomeAction {
    data object OpenSetup : HomeAction

    data object OpenSettings : HomeAction

    data object PairSensor : HomeAction

    data object OpenSensor : HomeAction

    /** Settings › Source (an online source's site, state and sign-in). */
    data object OpenSource : HomeAction

    data object EnableBluetooth : HomeAction

    /** *Keep it in Sukrara* (two apps on one sensor): Sukrara connects again and the sheet asks to stop the other app. */
    data object KeepSensorHere : HomeAction

    /** *Move to the Libre app*: its page (two apps on one sensor; *Continue moving*). */
    data object MoveToLibreApp : HomeAction

    /** *Continue moving*: the way back's page, its progress kept. */
    data object ContinueMoving : HomeAction

    /** *Take it back*: the takeover (the new-sensor flow). */
    data object TakeSensorBack : HomeAction

    /** *See it here too*: LibreLinkUp's Connect (the sensor given back to the Libre app). */
    data object SeeGlucoseHere : HomeAction

    /** Android's date and time settings (the phone's clock is behind). */
    data object OpenDateSettings : HomeAction

    /** Sukrara's notification access page (MiniMed's notification can't be read). */
    data object MiniMedAccess : HomeAction

    /**
     * *Set up* on home's MiniMed tip: your MiniMed reads MiniMed Mobile's notification too (CareLink kept), then its step
     * (access, the check).
     */
    data object ReadMiniMedMobile : HomeAction

    /** Home's *Choose your pump*: Settings › Source › *Choose pump*. */
    data object OpenChoosePump : HomeAction

    /** The Alert sources tip's *Choose*: Settings › Alerts › Alert sources (SPEC §2). */
    data object OpenAlertSources : HomeAction

    /**
     * *Bring back* on home's history tip: the import from [app.mauri.sukrara.feature.home.banners.HistoryPlace] starts
     * (CareLink, Nightscout) and its page opens (Import history; Settings › Source for Nightscout); LibreView's file opens
     * Import history on its steps.
     */
    data object BringBackHistory : HomeAction

    /** *Open MiniMed Mobile* (its status notification hasn't come). */
    data object OpenMiniMed : HomeAction

    /** Sukrara's notification access page (the Dexcom app's notification can't be read), or the steps to it. */
    data object DexcomAccess : HomeAction

    /** *Open Dexcom G7*: the Dexcom app Sukrara reads. */
    data object OpenDexcom : HomeAction

    /** *Its notifications*: that app's notification settings. */
    data object DexcomNotifications : HomeAction

    /** *Mute 30 min* on a low nobody can date: the side's Mute, as on its notification. Home does it itself. */
    data class MuteLow(
        val kind: String,
        val minutes: Int,
    ) : HomeAction

    /** *Sensor ended*: the app the new one is started in ([SensorApp]). */
    data object OpenSensorApp : HomeAction

    /** *Its notifications*: MiniMed Mobile's notification settings (its status notification may be off). */
    data object MiniMedNotifications : HomeAction

    data object ResumeMonitoring : HomeAction

    /** Android's *Free up space* (home's [app.mauri.sukrara.feature.home.banners.BannerKind.NotSaving]). */
    data object FreeUpSpace : HomeAction

    data object AddTreatment : HomeAction

    /** The card's *Eat carbs* / *Take insulin*: the same dialog, always on *Treatment*. */
    data object Treat : HomeAction

    /** The Pump page (S3): a tap on the card's active-insulin shape or the parts' badges. */
    data object OpenPump : HomeAction

    /** A row of the treatment list: the treatment dialog edits that entry (amount, time, note). */
    data class EditTreatment(
        val id: String,
    ) : HomeAction

    /** The Treatments page: the last 31 days of entries (the list's *See all*, #207). */
    data object OpenTreatments : HomeAction

    /** Settings › Alerts (the quiet sheet's way to the rules). */
    data object OpenAlertSettings : HomeAction

    /** Settings › Alerts › Night alerts (home's night line, #38). */
    data object OpenNightAlerts : HomeAction

    /** Settings › Alert reliability: an item the person answers there (*Sound while the phone is unlocked*). */
    data object OpenAlertReliability : HomeAction

    data object AddWidget : HomeAction

    /** Settings › Graph and metrics (the guide tip's *See examples*, #303). */
    data object OpenGuide : HomeAction

    /** *Report a problem* (#312): a failed alert step, and Sukrara's last crash. */
    data object ReportProblem : HomeAction

    data object ReportCrash : HomeAction

    data object OpenBackup : HomeAction

    /** "How you appear" (the wearer's profile row). */
    data object OpenProfile : HomeAction

    /** Share with someone (a new invite). */
    data object Share : HomeAction

    /** The LibreView upload's page (the clinic banner's *LibreView*, an entry's cloud mark). */
    data object OpenClinicUpload : HomeAction

    /** The Tidepool upload's page (the clinic banner's *Tidepool*). */
    data object OpenTidepool : HomeAction

    /** *Turn on* on the updates suggestion: the GitHub version's daily update check goes on. */
    data object TurnOnUpdates : HomeAction

    /** *Turn on* on the Garmin tip: *Send to Sukrara on your watch* goes on. */
    data object TurnOnGarmin : HomeAction

    /** Sukrara's own update (the GitHub version: About's updater; Google Play: its listing). */
    data object UpdateSukrara : HomeAction

    /** The update banner's *Update*: Sukrara's own update ([newer]), else [app]'s Connect IQ listing. */
    data class UpdateGarmin(
        val app: String,
        val newer: Boolean,
    ) : HomeAction

    /** NFC taps blocked by Android: its screen that allows them. */
    data object AllowTaps : HomeAction

    /**
     * NFC taps blocked by Android: turn off what is blocked ([taps]: pen reading, *Open Sukrara when you scan a
     * sensor*), the honest exit for someone who doesn't want taps.
     */
    data class TurnOffTaps(
        val taps: BlockedTaps,
    ) : HomeAction

    /** Sukrara's System UI module waits for a restart: restart System UI with root. */
    data object RestartSystemUi : HomeAction

    /** Settings › Insulin pens › this pen (*Pen read 2d ago* on the treatments' title). */
    data class OpenPen(
        val serial: String,
    ) : HomeAction
}
