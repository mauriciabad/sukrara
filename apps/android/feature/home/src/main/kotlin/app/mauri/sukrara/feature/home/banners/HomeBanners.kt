// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.banners

import androidx.annotation.StringRes
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.BlockedFeature
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.LinkPath
import app.mauri.sukrara.core.model.MaintenanceWindow
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.MoveRules
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.feature.home.MiniMedHome
import app.mauri.sukrara.feature.home.PhoneAppProblem
import app.mauri.sukrara.feature.home.SensorApp
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.SlotKind
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * The home screen's one non-glucose banner, in priority order (the enum order): banners never stack between the person
 * and their glucose. [safety] banners can't be dismissed: they go away only when the problem is fixed.
 */
enum class BannerKind(val safety: Boolean) {
    /** Android stopped monitoring: readings and alerts are paused even while the last value still shows. */
    MonitoringStopped(safety = true),

    /**
     * After a change of whose glucose the person's before can't be deleted ([HomeEnvironment.changeUnfinished], #402): until it is,
     * followers and uploads get nothing, and someone may be counting on them. It says more than [NotSaving], which a full phone shows
     * too, with the same way out. It goes by itself once the history is gone (it is tried again every couple of minutes).
     */
    EarlierHistory(safety = true),

    /**
     * Nothing new is being saved ([HomeEnvironment.unsaved], #315): the phone's storage is full, or it fails. Readings and
     * alarms go on from memory; what isn't saved is gone at the next restart. *Free up space* opens Android's page; it
     * goes by itself once Sukrara can save again (it tries every few seconds, and what waited is saved then). Above the
     * alert checklist: it is new, and freeing space also mends the alert steps a full phone fails.
     */
    NotSaving(safety = true),

    /** Something alerts need is missing (notifications, exact alarm, …): alerts may not ring. */
    AlertsUnreliable(safety = true),

    /** A stored file was damaged and set aside: data loss is never silent (its exit: review and acknowledge). */
    DataProblem(safety = true),

    /**
     * Sukrara crashed and works again ([HomeEnvironment.crash], #312): there were minutes without readings or alerts, and
     * a report helps to mend it. Once per kind of crash: closing it or *Report problem* ends it for that kind (the crash
     * can still be reported from Help and feedback). Below every safety notice, above the rest: it is news of today.
     */
    StoppedOnce(safety = false),

    /**
     * Nobody said which pump is used while this phone shows signs of one ([HomeEnvironment.choosePump]): an earlier version's
     * switch, an account, sets, set changes. What Sukrara reads or counts for a pump is missing until then, so it stands above
     * every tip; *Choose pump* opens the list (*No pump* is an answer too). It can't be closed: it ends with the answer.
     */
    ChoosePump(safety = false),

    /**
     * Pen reading is On and/or *Open Sukrara when you scan a sensor* is on, but Android blocks Sukrara's tag intents:
     * every such tap does nothing. One banner names what is blocked ([BlockedTaps]). *Allow* opens Android's screen,
     * *Turn off* turns the blocked features off; it goes by itself once allowed (checked on every resume).
     */
    TapsBlocked(safety = false),

    /**
     * A feature that is on and in use but Android blocks it ([HomeEnvironment.blocked], docs/40): Bluetooth sharing
     * while someone follows, Bluetooth following, Health Connect, the home Wi-Fi API. It names the first one; *Allow*
     * asks Android, *Turn off* turns the feature off; one without a switch ([BlockedFeature.canTurnOff] false) is
     * closed instead, for that feature only (its page keeps the fix). It goes by itself once allowed.
     */
    FeatureBlocked(safety = false),

    /**
     * The Libre app stopped sending the glucose to LibreLinkUp (the source) right after one of Sukrara's LibreView
     * sign-ins beside it ([HomeEnvironment.libreAppStopped], docs/45): Sukrara stopped sending to LibreView. *Fix* opens
     * the LibreView page (what to do in the Libre app, then *Send again*); closing it hides this stop only.
     */
    LibreAppStopped(safety = false),

    /**
     * The LibreView upload is on but the wearer's glucose hasn't reached LibreView for hours ([HomeEnvironment.clinicBehind]):
     * their clinic sees a gap. *Fix* opens the LibreView page (it says why and has the way out); closing it hides this
     * stall only (a new one shows again). It goes by itself once glucose goes up.
     */
    ClinicUploadBehind(safety = false),

    /**
     * Sukrara's System UI module is enabled but System UI doesn't run it yet (or runs an older build): *Restart System
     * UI* (root) loads it. Closing it hides it for this state and this build of the app; a new build asks again.
     */
    RestartSystemUi(safety = false),

    /**
     * One of Sukrara's apps on a watch reads another version of the watch payload ([HomeEnvironment.garminUpdate],
     * docs/48 "When versions differ"): the designsystem's update notice, the Garmin page's own, with *Update* to the
     * older side's update. It can't be closed: it ends by itself at the watch's first report of the same version.
     */
    GarminUpdate(safety = false),

    /**
     * The wearer's followers (or someone joining) have a newer Sukrara ([HomeEnvironment.sharingUpdate], docs/48): the
     * designsystem's update notice, Settings › Sharing's own, with *Update*. It can't be closed: it ends by itself at
     * those followers' first readable message.
     */
    SharingUpdate(safety = false),

    /** First-run setup isn't finished: the next step. "Later" hides it for [SETUP_LATER]. */
    FinishSetup(safety = false),

    /**
     * A pump is linked after setup and she hasn't said where her alarms ring ([HomeEnvironment.alertSourcesAsk],
     * contracts/alerts/SPEC.md §2 "Alert sources"): *Choose* opens Settings › Alerts › Alert sources; it goes for good
     * once she answers there or closes it (Undo, Settings › *Show closed tips*). Right after setup: until she chooses,
     * up to three things ring for one low.
     */
    AlertSources(safety = false),

    /**
     * The GitHub version's daily update check is off and was never answered (it is opt-in): *Turn on* / *Not now*,
     * equal. Above the other tips: an old version can stop sharing, and one tap answers it for good.
     */
    TurnOnUpdates(safety = false),

    /**
     * One of Sukrara's apps is on a watch but *Send to Sukrara on your watch* is off ([HomeEnvironment.garminOff]): the
     * watch shows nothing from this phone. *Turn on* turns sending on (the tip goes with it); closing it is remembered
     * per app, so it comes back only when another of Sukrara's apps turns up on a watch.
     */
    GarminOff(safety = false),

    /**
     * Glucose from before a moment waits in this phone, not in LibreView from here, until the person says *Send earlier glucose*
     * ([HomeEnvironment.earlierWaits], docs/45 "One sensor, two phones"): another app or phone may have sent it. Said once, or a
     * gap in the doctor's history would pass for all well; *Review* opens the LibreView page, where it stays, and ends the tip,
     * as closing does. Only glucose that came to wait later is said again. It waits while an alert is under way, and
     * stands below what asks about alerts.
     */
    EarlierGlucoseWaits(safety = false),

    /**
     * The card's main metric lacks the readings it needs (a new person's first days: the 7-day metric needs 42 h) while
     * the source's own history is elsewhere to bring back ([HomeEnvironment.historyPlace]): *Bring back 90 days from
     * CareLink* (LibreView, Nightscout). *Bring back* starts that import (CareLink, Nightscout) or opens Import history
     * on its steps (LibreView's file), and the tip goes for good; close (Undo, Settings › *Show closed tips*). It goes by
     * itself once the metric has its data, and waits while an alert is under way. Above the other tips: it is only
     * worth anything in the first days.
     */
    BringBackHistory(safety = false),

    /**
     * #303: the card guide (Settings › Graph and metrics), once the app has been on this phone a day ([GUIDE_AFTER], from
     * [HomeEnvironment.installedAt]): a day of the card's marks seen, setup's own tips first (Finish setup ranks above).
     * *See examples* opens it and the tip goes for good; close (Undo, Settings › *Show closed tips*). It waits while an
     * alert is under way. Above the backup, widget and clinic tips: reading the card is what every person needs.
     */
    LearnTheCard(safety = false),
    NotBackedUp(safety = false),
    AddWidget(safety = false),
    ShareWithClinic(safety = false),

    /**
     * Your MiniMed read from CareLink alone (*MiniMed CareLink*) while MiniMed Mobile is on this phone
     * ([HomeEnvironment.miniMedMobileUnread], docs/51): *Set up* reads its notification too (*MiniMed Mobile + CareLink*,
     * the CareLink sign-in kept; its step allows the access); close (Undo, Settings › *Show closed tips*). The same
     * choice stays on Settings › Source (*Read MiniMed Mobile's notification*) and in the picker.
     */
    ReadMiniMedMobile(safety = false),

    /**
     * #268: your glucose from LibreLinkUp, uploaded by the Libre 3 app, steadily for days ([MoveRules.tipDue]): *Read
     * your sensor in Sukrara*, *Move to Sukrara* (the new-sensor flow's takeover gate; *Cancel* there keeps the tip) or
     * close (Undo, Settings › *Show closed tips*). It never stands before one that fixes something.
     */
    MoveToSukrara(safety = false),

    /**
     * #366: a car was connected with Android Auto once, none is now and *Glucose in the car* is off ([carTipDue]): *Set up*
     * opens Settings › Android Auto and the tip goes for good; close (Undo, Settings › *Show closed tips*). Never for who had
     * it on and turned it off ([HomeEnvironment.CAR_USED]). It waits while an alert is under way. The lowest tip: it offers
     * something nice to have, never while driving.
     */
    AndroidAuto(safety = false),
}

/** Home may offer the glucose in the car: this phone has been in one with Android Auto, isn't now, and it isn't [on]. */
fun carTipDue(
    car: CarState,
    on: Boolean,
): Boolean = car.installed && car.everConnected && !car.connected && !on

/** What the banners depend on besides the alert checklist; null = not known on this build yet (never shown). */
data class HomeEnvironment(
    /** The next unfinished first-run setup step's name, or null when setup is done. */
    val nextSetupStep: String? = null,
    /** Why Juggluco on this phone sends nothing (not installed: re-read on every resume); null = nothing known. */
    val phoneApp: PhoneAppProblem? = null,
    /** MiniMed's notification channel while MiniMed is the source (home's no-data reason, docs/51), null = not it. */
    val miniMed: MiniMedHome? = null,
    /** The app on this phone that starts the source's new sensor, null = none (*Sensor ended*). */
    val sensorApp: SensorApp? = null,
    /** Your MiniMed is read from CareLink alone while MiniMed Mobile is on this phone (its notification isn't read). */
    val miniMedMobileUnread: Boolean = false,
    val backedUp: Boolean? = null,
    val widgetPlaced: Boolean? = null,
    /** The launcher can place the widget from the app; false = the banner says how to add it by hand (no button). */
    val widgetPinnable: Boolean = true,
    val clinicUploadSet: Boolean? = null,
    /** The daily update check is off; null = this build has no updater (Google Play) or it isn't known yet. */
    val updateChecksOff: Boolean? = null,
    /** What Android blocks of the taps that are on (pen reading On, *Open Sukrara when you scan a sensor*). */
    val tapsBlocked: BlockedTaps = BlockedTaps(),
    /** The features Android blocks, in [BlockedFeature] order ([app.mauri.sukrara.core.model.FeatureChecksSource]). */
    val blocked: List<BlockedFeature> = emptyList(),
    /** The System UI module needs a restart ([ModuleState.Restart] / [ModuleState.Update]); null = it doesn't. */
    val systemUiRestart: ModuleState? = null,
    /** This app's build (its version code): a closed restart card comes back with a new build. */
    val build: Long = 0,
    /** Since when the clinic upload lacks the wearer's glucose while it has stalled (LibreView); null = it hasn't. */
    val clinicBehind: Instant? = null,
    /** Until when there is glucose that goes to LibreView only when asked for; null = none. */
    val earlierWaits: Instant? = null,
    /** A follower's phone: how the wearer's readings come now (Bluetooth nearby, the internet, neither). */
    val followPath: LinkPath? = null,
    /** When the sign-in was after which the Libre app stopped uploading (the LibreView upload stopped); null = it didn't. */
    val libreAppStopped: Instant? = null,
    /** The next LibreView maintenance window of the LibreLinkUp source's region (home says it from 12 h before). */
    val maintenanceAhead: MaintenanceWindow? = null,
    /** Reading the sensor in Sukrara may be offered ([app.mauri.sukrara.core.model.MoveRules]). */
    val moveOffered: Boolean = false,
    /** LibreLinkUp delivered steadily over the last days ([app.mauri.sukrara.core.model.MoveRules.covered]). */
    val moveCovered: Boolean = false,
    /** Another app on this phone has the sensor too (*Your sensor is in two apps*), null = none. */
    val conflict: SensorConflict? = null,
    /** The way back to the Libre app (*Continue moving*, the gave-back state), null = none. */
    val moveBack: MoveProgress? = null,
    /** Sukrara's apps on a watch while sending to it is off; null = none known, or sending is on. */
    val garminOff: GarminTip? = null,
    /** One of Sukrara's apps on a watch reads another payload version; null = every one reads this phone's. */
    val garminUpdate: GarminUpdateTip? = null,
    /** This phone's Sukrara is older than its followers'; null = it isn't. */
    val sharingUpdate: SharingUpdateTip? = null,
    /** The sensor countdowns a swipe hid (#226): home's *Show countdown* while the one it would show is hidden. */
    val hiddenCountdowns: HiddenCountdowns = HiddenCountdowns(),
    /** Where the source's own history can be brought back from (your glucose only); null = nowhere this source has. */
    val historyPlace: HistoryPlace? = null,
    /** A pump is linked to your own glucose and *Alert sources* isn't answered (SPEC §2): home asks once. */
    val alertSourcesAsk: Boolean = false,
    /** Signs of a pump on this phone and no pump chosen; null = answered, its data shows, or nothing says there is one. */
    val choosePump: PumpTip? = null,
    /** What keeps Sukrara from saving on this phone now; null = everything is saved. */
    val unsaved: StorageTrouble? = null,
    /** The history of the person before a change of whose glucose couldn't be deleted yet: nothing is shared or uploaded. */
    val changeUnfinished: Boolean = false,
    /** The last crash, if it was lately and Sukrara works again; null = none. */
    val crash: CrashNews? = null,
    /** When Sukrara was first installed on this phone (the guide tip waits [GUIDE_AFTER]); null = not known. */
    val installedAt: Instant? = null,
    /** The glucose in the car may be offered ([carTipDue]). */
    val carTip: Boolean = false,
) {
    /** What a closed crash card is remembered under: that kind of crash. */
    val crashKey: String? get() = crash?.let { "${BannerKind.StoppedOnce.name}:${it.kind}" }

    /** The Garmin tip while one of the apps found isn't closed ([GarminTip.keys]). */
    fun garminShown(memory: BannerMemory): GarminTip? = garminOff?.takeIf { t -> t.keys.any { !memory.dismissedKey(it) } }

    /** What a closed Libre-app-stopped banner is remembered under: that stop (its sign-in). */
    val stoppedKey: String? get() = libreAppStopped?.let { "${BannerKind.LibreAppStopped.name}:${it.epochSecond}" }

    /** What a closed stalled-upload banner is remembered under: that stall (its start). */
    val behindKey: String? get() = clinicBehind?.let { "${BannerKind.ClinicUploadBehind.name}:${it.epochSecond}" }

    /** What a said *Earlier glucose waits* is remembered under: its end. */
    val waitsKey: String? get() = earlierWaits?.let { "${BannerKind.EarlierGlucoseWaits.name}:${it.epochSecond}" }

    /** It wasn't said yet: what was already waiting then, and ends no later, isn't news. */
    fun waitsShown(memory: BannerMemory): Boolean =
        earlierWaits != null && memory.lastKeyed(BannerKind.EarlierGlucoseWaits) < earlierWaits.epochSecond

    /** What a closed restart card is remembered under: the module's state and the build. */
    val restartKey: String? get() = systemUiRestart?.let { "${BannerKind.RestartSystemUi.name}:$it:$build" }

    /** The blocked feature the banner names: the first not closed (only one without a switch can be closed). */
    fun blockedShown(memory: BannerMemory): BlockedFeature? = blocked.firstOrNull { it.canTurnOff || !memory.dismissedKey(blockedKey(it)) }

    companion object {
        /** What a closed blocked-feature banner is remembered under: the feature. */
        fun blockedKey(feature: BlockedFeature): String = "${BannerKind.FeatureBlocked.name}:${feature.name}"

        /** *Glucose in the car* was on once: who turns it off knows it. Not a closed tip, so it isn't counted as one. */
        const val CAR_USED = "CarUsed"
    }
}

/** Home's *Choose your pump*: the [pump] an earlier version read (offered first in the list), null = which one isn't known. */
data class PumpTip(
    val pump: PumpSystem? = null,
)

/** The last crash for home's card: when it was, since when Sukrara works again, and its [kind] (the same fault twice). */
data class CrashNews(
    val at: Instant,
    val since: Instant,
    val kind: String,
)

/**
 * Where your glucose's history is kept for the source in use, what home's [BannerKind.BringBackHistory] brings back from
 * (setup's *Bring your history back* names the same places): MiniMed's CareLink (its report API, or its file), LibreView
 * where the Libre app uploads (LibreLinkUp; its file), your own Nightscout site (read back by the source).
 */
enum class HistoryPlace(
    /** The service's name in a sentence (a brand: the same in every language). */
    val service: String,
) {
    CareLink("CareLink"),
    LibreView("LibreView"),
    Nightscout("Nightscout"),
}

/**
 * What the Garmin tip names: the first [watch] with one of Sukrara's apps, the [apps] found there and elsewhere (their
 * registry keys: `aura`, `app`, `field`), and [name] = that app's name inside a sentence ("the Sukrara Aura watch
 * face") when only one is found (null = several).
 */
data class GarminTip(
    val watch: String,
    val apps: List<String>,
    @param:StringRes val name: Int?,
) {
    /** What a close remembers: each app found, so another one turning up shows the tip again. */
    val keys: List<String> get() = apps.map { "${BannerKind.GarminOff.name}:$it" }
}

/**
 * What home's update banner names ([BannerKind.GarminUpdate]): the app [name] (its registry [app] key: `aura`, `app`,
 * `field`) on [watch], and [newer] = it is newer than this phone's Sukrara (update Sukrara), else update it.
 */
data class GarminUpdateTip(
    val watch: String,
    val app: String,
    @param:StringRes val name: Int,
    val newer: Boolean,
)

/** What home's sharing update banner names ([BannerKind.SharingUpdate]): the newer followers, or someone joining. */
data class SharingUpdateTip(
    val newer: List<String>,
    val invitee: Boolean,
)

/**
 * The NFC taps Android blocks while they are on: [pen] = pen reading On (never in *Ask*: the banner would nag people
 * without pens), [sensor] = *Open Sukrara when you scan a sensor* on.
 */
data class BlockedTaps(
    val pen: Boolean = false,
    val sensor: Boolean = false,
) {
    val any: Boolean get() = pen || sensor
}

/** When each banner was dismissed (epoch ms); stored in the typed state file "home-banners". */
@Serializable
data class BannerMemory(
    val dismissedAtMs: Map<String, Long> = emptyMap(),
) {
    /** A card remembered under its own [key] (the restart card: state + build) was closed. */
    fun dismissedKey(key: String): Boolean = key in dismissedAtMs

    /** The moment in the key [kind] was closed under last (epoch s; 0 = none). */
    fun lastKeyed(kind: BannerKind): Long =
        dismissedAtMs.keys.filter { it.startsWith(kind.name + ":") }.maxOfOrNull { it.substringAfter(':').toLongOrNull() ?: 0 } ?: 0

    fun dismissKey(
        key: String,
        now: Instant,
    ): BannerMemory {
        // one remembered restart card at a time: older builds' keys are dropped
        val prefix = key.substringBefore(':') + ":"
        return copy(dismissedAtMs = dismissedAtMs.filterKeys { !it.startsWith(prefix) } + (key to now.toEpochMilli()))
    }

    /** Closes a card remembered under several keys at once (the Garmin tip: each app it named), keeping older ones. */
    fun dismissKeys(
        keys: Collection<String>,
        now: Instant,
    ): BannerMemory = copy(dismissedAtMs = dismissedAtMs + keys.associateWith { now.toEpochMilli() })

    fun dismissed(
        kind: BannerKind,
        now: Instant,
    ): Boolean {
        val at = dismissedAtMs[kind.name] ?: return false
        return kind != BannerKind.FinishSetup || now.toEpochMilli() - at < SETUP_LATER.toMillis()
    }

    fun dismiss(
        kind: BannerKind,
        now: Instant,
    ): BannerMemory {
        require(!kind.safety) { "$kind can't be dismissed" }
        return copy(dismissedAtMs = dismissedAtMs + (kind.name to now.toEpochMilli()))
    }

    /** Undo: [kind] can show again (the restart card's state + build keys too). */
    fun restore(kind: BannerKind): BannerMemory = copy(dismissedAtMs = dismissedAtMs.filterKeys { !it.isKey(kind) })

    /**
     * How many tips are closed for good (Settings › *Show closed tips*): kinds this build still has, not Finish
     * setup's "Later" (it comes back by itself) nor a crash (news, not a tip).
     */
    val closed: Int
        get() =
            BannerKind.entries.count { k ->
                k != BannerKind.FinishSetup && k != BannerKind.StoppedOnce && dismissedAtMs.keys.any { it.isKey(k) }
            }

    /** [kind]'s own key, or one of its keyed variants ("RestartSystemUi:Restart:42"). */
    private fun String.isKey(kind: BannerKind) = this == kind.name || startsWith(kind.name + ":")

    /**
     * Settings › *Show closed tips*: every closed tip can show again (each still only when it applies); Finish setup's
     * "Later" keeps its day.
     */
    fun restoreAll(): BannerMemory =
        BannerMemory(dismissedAtMs.filterKeys { it == BannerKind.FinishSetup.name || it.isKey(BannerKind.StoppedOnce) })
}

/** Banners whose closing (if any) is remembered by their own key, never by the kind ([HomeEnvironment]). */
private val KEYED =
    setOf(
        BannerKind.StoppedOnce,
        BannerKind.ChoosePump,
        BannerKind.TapsBlocked,
        BannerKind.FeatureBlocked,
        BannerKind.LibreAppStopped,
        BannerKind.ClinicUploadBehind,
        BannerKind.RestartSystemUi,
        BannerKind.GarminOff,
        BannerKind.GarminUpdate,
        BannerKind.SharingUpdate,
        BannerKind.EarlierGlucoseWaits,
    )

/** The card's main metric as the renderer decides whether to draw it (`GlucoseMetrics.SLOT_MIN_COVERAGE`). */
object MainMetric {
    /**
     * The first metric that is on lacks the readings to show: [history] (oldest first) and the [older] stored days
     * before it cover under 25 % of its window before [now], counted as the card counts it (time, so a 5-minute source
     * counts like a 1-minute one). False when no metric shows.
     */
    fun short(
        history: List<Reading>,
        config: GraphConfig,
        now: Instant,
        older: List<GlucosePoint> = emptyList(),
    ): Boolean {
        if (config.appMetrics == 0) return false
        val spec = config.metrics(sendsIob = false).firstOrNull { it.kind != SlotKind.IOB } ?: return false
        val to = now.epochSecond
        val from = to - spec.windowS
        val start = history.firstOrNull()?.t?.epochSecond ?: Long.MAX_VALUE
        val points = older.filter { it.t in from until start } + history.filter { it.t.epochSecond >= from }.map { it.toPoint() }
        return GlucoseMetrics.of(points, from, to, Bands()).tir.coverage < GlucoseMetrics.SLOT_MIN_COVERAGE
    }
}

/** "Later" on Finish setup: it comes back after a day until setup is done. */
val SETUP_LATER: Duration = Duration.ofHours(24)

/** The card guide's tip waits this long after the install: a day of the card seen, the first setup's tips first. */
val GUIDE_AFTER: Duration = Duration.ofHours(24)

object HomeBanners {
    /**
     * The one banner to show, or null. [readiness] null = the checklist isn't known yet (no warning claimed either
     * way).
     */
    fun pick(
        readiness: AlertReadiness?,
        env: HomeEnvironment,
        monitoringStopped: Boolean,
        dataProblems: Int,
        memory: BannerMemory,
        now: Instant,
        /** An alert episode is under way (the move, history, guide and car tips wait). */
        alerting: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
        /** The card's main metric lacks the readings it needs ([MainMetric.short]). */
        metricShort: Boolean = false,
    ): BannerKind? =
        BannerKind.entries.firstOrNull { kind ->
            val wanted =
                when (kind) {
                    BannerKind.MonitoringStopped -> {
                        monitoringStopped
                    }

                    BannerKind.AlertsUnreliable -> {
                        readiness?.ready == false
                    }

                    BannerKind.EarlierHistory -> {
                        env.changeUnfinished
                    }

                    BannerKind.NotSaving -> {
                        env.unsaved != null
                    }

                    BannerKind.DataProblem -> {
                        dataProblems > 0
                    }

                    BannerKind.StoppedOnce -> {
                        env.crashKey?.let { !memory.dismissedKey(it) } == true
                    }

                    BannerKind.ChoosePump -> {
                        env.choosePump != null
                    }

                    BannerKind.TapsBlocked -> {
                        env.tapsBlocked.any
                    }

                    BannerKind.FeatureBlocked -> {
                        env.blockedShown(memory) != null
                    }

                    BannerKind.LibreAppStopped -> {
                        env.stoppedKey?.let { !memory.dismissedKey(it) } == true
                    }

                    BannerKind.ClinicUploadBehind -> {
                        env.behindKey?.let { !memory.dismissedKey(it) } == true
                    }

                    BannerKind.RestartSystemUi -> {
                        env.restartKey?.let { !memory.dismissedKey(it) } == true
                    }

                    BannerKind.GarminUpdate -> {
                        env.garminUpdate != null
                    }

                    BannerKind.SharingUpdate -> {
                        env.sharingUpdate != null
                    }

                    BannerKind.EarlierGlucoseWaits -> {
                        env.waitsShown(memory) && !alerting
                    }

                    BannerKind.FinishSetup -> {
                        env.nextSetupStep != null
                    }

                    BannerKind.AlertSources -> {
                        env.alertSourcesAsk
                    }

                    BannerKind.TurnOnUpdates -> {
                        env.updateChecksOff == true
                    }

                    BannerKind.GarminOff -> {
                        env.garminShown(memory) != null
                    }

                    BannerKind.BringBackHistory -> {
                        env.historyPlace != null && metricShort && !alerting
                    }

                    BannerKind.LearnTheCard -> {
                        env.installedAt?.let { !now.isBefore(it.plus(GUIDE_AFTER)) } == true && !alerting
                    }

                    BannerKind.NotBackedUp -> {
                        env.backedUp == false
                    }

                    BannerKind.AddWidget -> {
                        env.widgetPlaced == false
                    }

                    BannerKind.ShareWithClinic -> {
                        env.clinicUploadSet == false
                    }

                    BannerKind.ReadMiniMedMobile -> {
                        env.miniMedMobileUnread
                    }

                    BannerKind.MoveToSukrara -> {
                        val window = env.maintenanceAhead
                        MoveRules.tipDue(
                            offered = env.moveOffered,
                            covered = env.moveCovered,
                            now = now,
                            zone = zone,
                            alerting = alerting,
                            maintenance = window != null && (window.live || (!now.isBefore(window.start) && now.isBefore(window.end))),
                        )
                    }

                    BannerKind.AndroidAuto -> {
                        env.carTip && !memory.dismissedKey(HomeEnvironment.CAR_USED) && !alerting
                    }
                }
            wanted && (kind.safety || kind in KEYED || !memory.dismissed(kind, now))
        }
}
