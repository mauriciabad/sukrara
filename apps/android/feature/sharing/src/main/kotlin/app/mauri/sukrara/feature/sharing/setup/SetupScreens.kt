// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.PenCatalog
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.UNTESTED_PEN_MODELS
import app.mauri.sukrara.core.model.UnlockedSound
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.alerts.AlertSourcesChoice
import app.mauri.sukrara.designsystem.alerts.PumpApps
import app.mauri.sukrara.designsystem.alerts.rememberPumpApp
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.motion.LocalPageBack
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.PageBackHandler
import app.mauri.sukrara.designsystem.motion.ScreenHost
import app.mauri.sukrara.designsystem.motion.ScreenMotion
import app.mauri.sukrara.designsystem.notification.GlucoseNotificationChoice
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.root.AccessStepBanner
import app.mauri.sukrara.designsystem.root.accessStep
import app.mauri.sukrara.designsystem.rows.DndChoice
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.rows.UnlockedSoundAnswer
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.designsystem.rows.groupCard
import app.mauri.sukrara.designsystem.rows.groupsBackground
import app.mauri.sukrara.designsystem.rows.nameRes
import app.mauri.sukrara.designsystem.rows.whyRes
import app.mauri.sukrara.designsystem.source.DirectReadExplainer
import app.mauri.sukrara.feature.sharing.LeaveAnswers
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.UntoldLeaveNotice
import app.mauri.sukrara.feature.sharing.restore.IdentityStep
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.ble.AndroidNearbyCentral
import app.mauri.sukrara.share.ble.AndroidNearbyServer
import app.mauri.sukrara.share.follower.NearbyOffer
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The first-run setup (brief 24, binding order), in two parts (#181): the essentials (welcome → whose glucose → source
 * → permissions → sensor → alert thresholds), then *The essentials are done* with what is left, then the optional steps (keep Sukrara
 * up to date (the GitHub version) → your followers → insulin pens → bring your history back) now or later from
 * Settings › *Finish setup*. Each step says "Step N of M" (or "Optional step N of M") to TalkBack, has Back (except the first; there Back leaves, and home's "Finish setup" banner resumes the walk)
 * and Skip / Later where skipping is safe; skipped steps go to the home "Finish setup" card.
 * [onOpenSensorSetup] opens the new-sensor flow; [thresholdRows] are Settings' threshold rows (the alert step
 * shows the same rows as Settings › Review alert thresholds); [onExportHistory] opens the CSV export on everything
 * this phone keeps (the delete-history dialog's *Export CSV first*); [sendTestAlert] posts Settings' real test alert (the
 * permissions step's *Send a test alert*; null = no alert is on); [onDone] goes home.
 */
@Composable
fun SetupScreen(
    viewModel: SetupViewModel,
    onOpenSensorSetup: () -> Unit,
    thresholdRows: ThresholdRows,
    onExportHistory: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    sendTestAlert: (() -> Unit)? = null,
    /** Import history (`:integrations`), opened by the history step's *Bring it back* once the step is recorded. */
    onOpenHistoryImport: () -> Unit = {},
    /** *LibreLinkUp* picked while a Libre 3 is read here: *Move to the Libre app* (#272). */
    onMoveToLibreApp: () -> Unit = {},
    /** The Garmin step's update notice's *Update*: the watch app's Connect IQ listing, or Sukrara's own update. */
    onUpdateGarmin: (app: String, newer: Boolean) -> Unit = { _, _ -> },
    /** *Update Sukrara* (an invite of a newer version): the GitHub version's About, or the Play listing. */
    onUpdateSukrara: () -> Unit = {},
    /** CareLink's sign-in for MiniMed (`:integrations`' rows, joined by the app). */
    careLink: @Composable (CareLinkPlace) -> Unit = {},
    /** The infusion sets to pick from (Settings' own list, joined by the app). */
    setChoices: @Composable () -> Unit = {},
    /**
     * A pump with a page of its own (what to allow or sign in to) was picked: true = opened. [visit]: from Settings, where
     * that page stores it; in the walk it opens over the source step, which is next.
     */
    onOpenPump: (pump: PumpSystem?, visit: Boolean) -> Boolean = { _, _ -> false },
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val search by viewModel.nearbySearch.collectAsStateWithLifecycle()
    val site by viewModel.site.collectAsStateWithLifecycle()
    val llu by viewModel.llu.collectAsStateWithLifecycle()
    val dexcom by viewModel.dexcom.collectAsStateWithLifecycle()
    val dexcomApp by viewModel.dexcomApp.collectAsStateWithLifecycle()
    val miniMed by viewModel.miniMed.collectAsStateWithLifecycle()
    val garminApps by viewModel.garminApps.collectAsStateWithLifecycle()
    val garminUpdate by viewModel.garminUpdate.collectAsStateWithLifecycle()
    val direct by viewModel.direct.collectAsStateWithLifecycle()
    val sensor by viewModel.sensor.collectAsStateWithLifecycle()
    val u =
        ui
            ?.copy(
                nearby = search,
                site = site,
                llu = llu,
                dexcom = dexcom,
                dexcomApp = dexcomApp,
                miniMed = miniMed,
                garminApps = garminApps,
                garminUpdate = garminUpdate,
                direct = direct,
                sensor = sensor,
            )?.let(viewModel::placed)
            ?: return
    val haptics = rememberHaptics()
    // nothing left to show (the view model decides: the walk's end, the last Finish-setup step, the one step answered)
    if (u.step == null) {
        val currentOnDone by rememberUpdatedState(onDone)
        LaunchedEffect(Unit) {
            haptics.confirm()
            currentOnDone()
        }
        return
    }
    // LibreLinkUp while a Libre 3 is read here: the way back's page, not a switch (#272)
    val moveBack by viewModel.moveBack.collectAsStateWithLifecycle()
    val currentMoveBack by rememberUpdatedState(onMoveToLibreApp)
    LaunchedEffect(moveBack) {
        if (moveBack) {
            viewModel.moveBackShown()
            currentMoveBack()
        }
    }
    PageBackHandler(closes = u.backLeaves) { viewModel.back(onDone) }
    val actions =
        viewModel.actions(
            onOpenSensorSetup,
            thresholdRows,
            onExportHistory,
            onDone,
            onOpenHistoryImport,
            onUpdateGarmin,
            onUpdateSukrara,
        ) { p ->
            val alone = ui?.visit == true
            onOpenPump(p, alone).also { if (it && !alone) viewModel.choosePump(p) }
        }
    SetupContent(u, actions.copy(sendTestAlert = sendTestAlert, careLink = careLink, setChoices = setChoices), modifier)
}

/**
 * The alert thresholds' rows for [AlertSettings] (one row per reviewed kind, each opening the number dialog) and the
 * edit callback. The app passes Settings' `AlertThresholdRows`: features don't depend on each other.
 */
typealias ThresholdRows = @Composable (settings: AlertSettings, onThreshold: (AlertKind, Double) -> Unit) -> Unit

/** What the step screens can do; a plain holder so screenshot tests render every step without a view model. */
data class SetupActions(
    val back: () -> Unit = {},
    val continueWelcome: () -> Unit = {},
    /** *Continue* on the person step: whose glucose is picked, the source step follows. */
    val choosePerson: (Person) -> Unit = {},
    /** *Continue* on the source step: stored, or its confirmation shows first ([SetupUi.sourceChange]). */
    val reviewSource: (SourceSpec) -> Unit = {},
    /** One of your MiniMed's rows: *MiniMed CareLink* (true, CareLink alone) or *MiniMed Mobile + CareLink*. */
    val reviewMiniMed: (Boolean) -> Unit = {},
    /** Cancel on the source's confirmation: nothing changes. */
    val cancelSource: () -> Unit = {},
    /** *Compare with LibreLinkUp* under the picker: *Read your sensor directly?* opens. */
    val compareDirect: () -> Unit = {},
    /** *Read it directly* / *Use LibreLinkUp* on *Read your sensor directly?*, or the sheet dismissed (nothing changes). */
    val readDirectly: () -> Unit = {},
    val keepLlu: () -> Unit = {},
    val dismissDirect: () -> Unit = {},
    /** *Export CSV first* in the delete-history dialog: the CSV export on everything, the dialog stays. */
    val exportHistory: () -> Unit = {},
    val chooseSource: (SourceSpec) -> Unit = {},
    /** *Someone else* on *Same person?* ([SourceChange.whose]): what goes is said first. */
    val anotherSomeone: () -> Unit = {},
    /** *Stop following* on *Keep following?*: the leave questions show (one person, one link). */
    val stopFollowingFirst: () -> Unit = {},
    /** *Stop following* on the leave questions: the link is left with these answers, then the picked source is stored. */
    val leaveAndChoose: (LeaveAnswers) -> Unit = {},
    /** *Join*: look up the invite ([opened] = a link opened on this phone, looked up by itself). */
    val lookUp: (link: String, opened: Boolean) -> Unit = { _, _ -> },
    /** *Follow* on the invite shown, as the typed name. */
    val join: (name: String) -> Unit = {},
    /** *Cancel* on the invite shown (nothing was sent). */
    val cancelInvite: () -> Unit = {},
    val clearJoinError: () -> Unit = {},
    /** *Find phones nearby* on / *Stop looking*. */
    val findNearby: (Boolean) -> Unit = {},
    val joinNearby: (NearbyOffer, name: String) -> Unit = { _, _ -> },
    /** The *Pair nearby* codes on both phones: the same, or different (the join ends). */
    val confirmNearby: (same: Boolean) -> Unit = {},
    /** Bluetooth turned on / Nearby devices allowed: look again. */
    val refreshNearby: () -> Unit = {},
    val completeJoin: () -> Unit = {},
    val completePermissions: () -> Unit = {},
    /** *Turn on* / *Keep it on* on the updates step. */
    val turnOnUpdates: () -> Unit = {},
    /** *Not now* / *Turn off* on the updates step. */
    val updatesNotNow: () -> Unit = {},
    val fix: (AlertRequirement) -> Unit = {},
    val answerUnlocked: (UnlockedSound) -> Unit = {},
    /** The unlocked-sound test ([app.mauri.sukrara.core.model.AlertReadinessSource.testUnlockedSound]). */
    val testUnlocked: () -> Boolean = { false },
    /** Let Sukrara through Do Not Disturb, or not ([app.mauri.sukrara.core.model.AlertReadinessSource.letThroughDnd]). */
    val letThroughDnd: (Boolean) -> Unit = {},
    /** The real test alert ([SetupScreen]'s `sendTestAlert`); null = no alert is on, nothing to test. */
    val sendTestAlert: (() -> Unit)? = null,
    val openSensorSetup: () -> Unit = {},
    val completeSensor: () -> Unit = {},
    /** *Continue* on a connected online source's step ([SetupMachine.completeConnect]). */
    val completeConnect: () -> Unit = {},
    /** *Connect* on the online source's step (address, token or API secret). */
    val connectSite: (address: String, credential: String) -> Unit = { _, _ -> },
    val clearSiteResult: () -> Unit = {},
    /** *Same person* / *Someone else* on another site ([SiteWhose]), and *Cancel* (the site read stays). */
    val answerSite: (same: Boolean) -> Unit = {},
    val cancelSiteAnswer: () -> Unit = {},
    /** *Continue* on the history step while your CareLink or your own site brings the 90 days back by itself (#299). */
    val historyComing: () -> Unit = {},
    /** LibreLinkUp's step: *Sign in*, *Sign in as …* (LibreView's account), *Try again*, whose glucose. */
    val connectLlu: (email: String, password: String) -> Unit = { _, _ -> },
    val connectLluLibreView: () -> Unit = {},
    val recheckLlu: () -> Unit = {},
    val chooseLlu: (String) -> Unit = {},
    /** *Cancel* on another person a sign-in found: the person read stays. */
    val keepLluPerson: () -> Unit = {},
    val clearLluResult: () -> Unit = {},
    /** Dexcom Share's step: *Sign in*; on an account without glucose *Try again*, *Use it anyway*, *Change account*. */
    val connectDexcom: (country: DexcomCountry, name: String, password: String) -> Unit = { _, _, _ -> },
    val recheckDexcom: () -> Unit = {},
    val useDexcomAnyway: () -> Unit = {},
    val changeDexcom: () -> Unit = {},
    /** *Same person* / *Someone else* on another account ([DexcomWhose]), and *Cancel* (the account read stays). */
    val answerDexcom: (same: Boolean) -> Unit = {},
    val cancelDexcomAnswer: () -> Unit = {},
    val clearDexcomResult: () -> Unit = {},
    /**
     * *Read the Dexcom app*: keep the listener bound while shown, look again, *Check again*, which app, its screens, and
     * *Continue* (it is read from now on).
     */
    val dexcomAppHold: () -> AutoCloseable = { AutoCloseable {} },
    val dexcomAppRefresh: () -> Unit = {},
    val dexcomAppCheckAgain: () -> Unit = {},
    val dexcomAppChoose: (pkg: String) -> Unit = {},
    val dexcomAppOpen: (DexcomAppScreen) -> Unit = {},
    val useDexcomApp: () -> Unit = {},
    /** *Read MiniMed Mobile*: keep the listener bound while shown, look again, *Check again*, its screens, the unit. */
    val miniMedHold: () -> AutoCloseable = { AutoCloseable {} },
    val miniMedRefresh: () -> Unit = {},
    val miniMedCheckAgain: () -> Unit = {},
    val miniMedOpen: (MiniMedScreen) -> Unit = {},
    val miniMedAnswerUnit: (Boolean) -> Unit = {},
    /** CareLink's sign-in in [CareLinkPlace] (the app's `:integrations` rows; none in tests). */
    val careLink: @Composable (CareLinkPlace) -> Unit = {},
    /** The infusion sets to pick from (the app's, Settings' own list; none in tests). */
    val setChoices: @Composable () -> Unit = {},
    val completeSets: () -> Unit = {},
    val thresholdRows: ThresholdRows = { _, _ -> },
    val editThreshold: (AlertKind, Double) -> Unit = { _, _ -> },
    val confirmAlerts: () -> Unit = {},
    val startFresh: (Profile) -> Unit = {},
    val completeIdentity: () -> Unit = {},
    val retryConflict: () -> Unit = {},
    val restore: (String, String?) -> Unit = { _, _ -> },
    val clearRestoreError: () -> Unit = {},
    val skip: (SetupStep) -> Unit = {},
    /** *Set up the rest* on Ready. */
    val setUpRest: () -> Unit = {},
    /** A tap in the pump list (null = *No pump*). */
    val pickPump: (PumpSystem?) -> Unit = {},
    /** A tick on *Where should your alerts ring?* on the alert step (saved at once). */
    val setRing: (app.mauri.sukrara.alerts.AlertRinger, Boolean) -> Unit = { _, _ -> },
    /** *Read my pens* / *I don't use a smart pen* on the pens step. */
    val readPens: () -> Unit = {},
    val completePens: () -> Unit = {},
    /** *Bring it back* on the history step: Import history. */
    val openHistoryImport: () -> Unit = {},
    /** *Yes, it's rooted* / *Check again* on the root step: ask for root. */
    val checkRoot: () -> Unit = {},
    /** *No* on the root step (final), or *Continue* once Sukrara has root. */
    val completeRoot: () -> Unit = {},
    /** The LSPosed module's fixes on the glucose notification step's card. */
    val requestScope: () -> Unit = {},
    val restartSystemUi: () -> Unit = {},
    val chooseNotification: (NotificationStyle) -> Unit = {},
    /** The glucose notification step shows (with root: the status bar text is picked once). */
    val notificationShown: () -> Unit = {},
    val completeNotification: () -> Unit = {},
    /** The Garmin step's switch (stored at once) and its *Continue*. */
    val setGarmin: (Boolean) -> Unit = {},
    val completeGarmin: () -> Unit = {},
    /** The Garmin step's update notice's *Update* (the app's key, newer than this phone's Sukrara). */
    val updateGarmin: (String, Boolean) -> Unit = { _, _ -> },
    /** *Update* for an invite of a newer version (docs/48): this copy's update. */
    val updateSukrara: () -> Unit = {},
)

@Composable
private fun SetupViewModel.actions(
    onOpenSensorSetup: () -> Unit,
    thresholdRows: ThresholdRows,
    onExportHistory: () -> Unit,
    onDone: () -> Unit,
    onOpenHistoryImport: () -> Unit,
    onUpdateGarmin: (String, Boolean) -> Unit,
    onUpdateSukrara: () -> Unit,
    onOpenPump: (PumpSystem?) -> Boolean,
): SetupActions {
    val context = LocalContext.current
    return remember(this) {
        SetupActions(
            back = { back(onDone) },
            continueWelcome = ::continueWelcome,
            choosePerson = ::choosePerson,
            reviewSource = ::reviewSource,
            reviewMiniMed = ::reviewMiniMed,
            cancelSource = ::cancelSource,
            compareDirect = ::compareDirect,
            readDirectly = ::readDirectly,
            keepLlu = ::keepLlu,
            dismissDirect = ::dismissDirect,
            exportHistory = onExportHistory,
            chooseSource = ::chooseSource,
            anotherSomeone = ::anotherSomeone,
            stopFollowingFirst = ::stopFollowingFirst,
            leaveAndChoose = ::leaveAndChoose,
            lookUp = ::lookUp,
            join = ::join,
            cancelInvite = ::cancelInvite,
            clearJoinError = ::clearJoinError,
            findNearby = ::findNearby,
            joinNearby = ::joinNearby,
            confirmNearby = ::confirmNearby,
            refreshNearby = ::refreshNearby,
            completeJoin = ::completeJoin,
            completePermissions = ::completePermissions,
            turnOnUpdates = ::turnOnUpdates,
            updatesNotNow = ::updatesNotNow,
            fix = { r -> readinessFix(r) },
            answerUnlocked = { readinessAnswerUnlocked(it) },
            testUnlocked = ::readinessTestUnlocked,
            letThroughDnd = ::readinessLetThroughDnd,
            openSensorSetup = onOpenSensorSetup,
            completeSensor = ::completeSensor,
            completeConnect = ::completeConnect,
            connectSite = ::connectSite,
            clearSiteResult = ::clearSiteResult,
            answerSite = ::answerSite,
            cancelSiteAnswer = ::cancelSiteAnswer,
            historyComing = ::historyComing,
            connectLlu = ::connectLlu,
            connectLluLibreView = ::connectLluLibreView,
            recheckLlu = ::recheckLlu,
            chooseLlu = ::chooseLlu,
            keepLluPerson = ::keepLluPerson,
            clearLluResult = ::clearLluResult,
            connectDexcom = ::connectDexcom,
            recheckDexcom = ::recheckDexcom,
            useDexcomAnyway = ::useDexcomAnyway,
            changeDexcom = ::changeDexcom,
            answerDexcom = ::answerDexcom,
            cancelDexcomAnswer = ::cancelDexcomAnswer,
            clearDexcomResult = ::clearDexcomResult,
            dexcomAppHold = ::dexcomAppHold,
            dexcomAppRefresh = ::dexcomAppRefresh,
            dexcomAppCheckAgain = ::dexcomAppCheckAgain,
            dexcomAppChoose = ::dexcomAppChoose,
            dexcomAppOpen = ::dexcomAppOpen,
            useDexcomApp = ::useDexcomApp,
            miniMedHold = ::miniMedHold,
            miniMedRefresh = ::miniMedRefresh,
            miniMedCheckAgain = ::miniMedCheckAgain,
            miniMedOpen = ::miniMedOpen,
            miniMedAnswerUnit = ::miniMedAnswerUnit,
            thresholdRows = thresholdRows,
            editThreshold = ::editThreshold,
            confirmAlerts = ::confirmAlerts,
            startFresh = ::startFresh,
            completeIdentity = ::completeIdentity,
            retryConflict = ::retryConflict,
            restore = ::restore,
            clearRestoreError = ::clearRestoreError,
            skip = ::skip,
            setUpRest = ::setUpRest,
            readPens = ::readPens,
            completePens = ::completePens,
            completeSets = ::completeSets,
            // in the walk a pump's own page opens over the next step: it is chosen either way
            pickPump = { p -> if (!onOpenPump(p)) choosePump(p) },
            setRing = ::setRing,
            openHistoryImport = { openHistoryImport(onOpenHistoryImport) },
            checkRoot = ::checkRoot,
            completeRoot = ::completeRoot,
            requestScope = ::requestScope,
            restartSystemUi = ::restartSystemUi,
            chooseNotification = ::chooseNotification,
            notificationShown = ::notificationShown,
            completeNotification = ::completeNotification,
            setGarmin = ::setGarmin,
            completeGarmin = ::completeGarmin,
            updateGarmin = onUpdateGarmin,
            updateSukrara = onUpdateSukrara,
        )
    }
}

/** One setup screen for [u] (also what the screenshot tests render). */
@Composable
fun SetupContent(
    u: SetupUi,
    actions: SetupActions,
    modifier: Modifier = Modifier,
) {
    val step = u.step ?: return
    // opened from Settings, its steps are pages: one it went on to is over the one before, moving and going back as any
    if (u.visit) {
        ScreenHost(u.under + step, { it }, { ScreenMotion.Page }, { actions.back() }, modifier) {
            // a step that leaves keeps what it showed: Back already dropped the source it was connecting
            val last = remember { arrayOf(u) }
            if (it == step) last[0] = u
            when (it) {
                SetupStep.Pump -> ChoosePumpPage(last[0], actions)
                SetupStep.Source -> ChooseSourcePage(last[0], actions)
                else -> SetupSteps(last[0], it, actions)
            }
        }
    } else {
        SetupSteps(u, step, actions, modifier)
    }
}

/** Setup's steps on their own ground: the walk (with its counter), or [step] alone. */
@Composable
private fun SetupSteps(
    u: SetupUi,
    step: SetupStep,
    actions: SetupActions,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.groupsBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (u.canBack || u.single) {
                    IconButton(onClick = LocalPageBack.current ?: actions.back) {
                        Icon(painterResource(R.drawable.sharing_ic_back), contentDescription = stringResource(R.string.sh_setup_back))
                    }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
                if (u.count > 0) {
                    Text(
                        stringResource(if (step.extra) R.string.sh_setup_extra_of else R.string.sh_setup_step_of, u.index, u.count),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            // shared axis X: forward slides in from the end, Back from the start (reduced motion: a fade)
            val slide = with(LocalDensity.current) { Motion.SHARED_AXIS_SLIDE.roundToPx() }
            val finishing = u.single && !u.visit
            AnimatedContent(
                step,
                transitionSpec = {
                    Motion.sharedAxisX(!SetupMachine.goesBack(initialState, targetState, finishing), slide, reduced)
                },
                label = "setup-step",
            ) { s ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // PROTOCOL-v2 "Leave": the follow this phone left hasn't reached the wearer yet (offline); it goes by
                    // itself once a relay or their phone takes it
                    u.untold?.let { UntoldLeaveNotice(it) }
                    // this phone monitored and doesn't now: said until a source is chosen
                    if (u.sourceLost) {
                        NoticeCard(
                            stringResource(R.string.sh_setup_lost_text),
                            title = stringResource(R.string.sh_setup_lost_title),
                            tone = NoticeTone.Error,
                        )
                    }
                    when (s) {
                        SetupStep.Welcome -> {
                            WelcomeStep(actions)
                        }

                        SetupStep.Person -> {
                            PersonStep(u, actions)
                        }

                        SetupStep.Source -> {
                            SourceStep(u, actions)
                        }

                        SetupStep.Join -> {
                            JoinStep(u, actions)
                        }

                        SetupStep.Permissions -> {
                            PermissionsStep(u, actions)
                        }

                        SetupStep.Sets -> {
                            SetsStep(u, actions)
                        }

                        SetupStep.Updates -> {
                            UpdatesStep(u, actions)
                        }

                        SetupStep.Root -> {
                            RootStep(u, actions)
                        }

                        SetupStep.Notification -> {
                            NotificationStep(u, actions)
                        }

                        SetupStep.Sensor -> {
                            // a source waiting to connect shows its own Connect step (#267)
                            when ((u.connecting ?: u.facts.spec ?: u.facts.running)?.kind) {
                                SourceKind.PhoneApp -> JugglucoStep(u, actions)
                                SourceKind.Nightscout -> SiteStep(u, actions)
                                SourceKind.LibreLinkUp -> LluStep(u, actions)
                                SourceKind.DexcomApp -> DexcomAppStep(u, actions)
                                SourceKind.DexcomShare -> DexcomStep(u, actions)
                                SourceKind.MiniMed -> MiniMedStep(u, actions)
                                else -> SensorStep(u, actions)
                            }
                        }

                        SetupStep.Alerts -> {
                            AlertConfirmStep(u, actions)
                        }

                        SetupStep.Ready -> {
                            ReadyStep(u, actions)
                        }

                        SetupStep.Identity -> {
                            IdentityStep(u, actions)
                        }

                        SetupStep.Pens -> {
                            PensStep(u, actions)
                        }

                        SetupStep.Pump -> {
                            PumpStep(u, actions)
                        }

                        SetupStep.Garmin -> {
                            GarminStep(u, actions)
                        }

                        SetupStep.History -> {
                            HistoryStep(u, actions)
                        }
                    }
                    Spacer(Modifier.size(24.dp))
                }
            }
        }
    }
}

/**
 * A step's title (a heading for TalkBack) and its plain-words explanation. A step that connects another app or service
 * (Juggluco, a Nightscout site, LibreLinkUp, another Sukrara to follow) puts its [service]'s icon before the title, as
 * the Mac's setup does.
 */
@Composable
internal fun ColumnScope.StepHeader(
    title: String,
    body: String?,
    service: Service? = null,
) {
    if (service == null) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ServiceIcon(service)
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
    }
    if (body != null) Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The step's main action, then quieter ones (Skip / Later last). */
@Composable
internal fun StepButtons(
    primary: String?,
    onPrimary: () -> Unit,
    greyed: Greyed? = null,
    secondary: List<Pair<String, () -> Unit>> = emptyList(),
) {
    // the keyboard goes with the tap: it covered what the step answers (*Dexcom refused it…*)
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (primary !=
            null
        ) {
            Greyable(greyed) { usable ->
                Button(
                    onClick = {
                        focus.clearFocus()
                        onPrimary()
                    },
                    enabled = usable,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(primary) }
            }
        }
        for ((label, action) in secondary) {
            TextButton(onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label) }
        }
    }
}

/** A confirmation that says what a choice means before it happens (P10). */
@Composable
internal fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberHaptics()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                haptics.confirm()
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sh_setup_cancel)) } },
    )
}

@Composable
private fun ColumnScope.WelcomeStep(actions: SetupActions) {
    StepHeader(stringResource(R.string.sh_setup_welcome_title), stringResource(R.string.sh_setup_welcome_body))
    Text(stringResource(R.string.sh_setup_welcome_steps), style = MaterialTheme.typography.bodyLarge)
    // the reminder Play's health-app policy asks for (the same sentence as Settings › About, and the Mac's welcome)
    Text(
        stringResource(R.string.sh_setup_not_medical),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    StepButtons(stringResource(R.string.sh_setup_start), actions.continueWelcome)
}

/**
 * One step of a numbered checklist: its number, or a tick once [done] (null = the app can't tell, the number stays).
 * TalkBack reads the number (or "Done"), the text and [content] (a field, a checkbox) as one item.
 */
@Composable
internal fun NumberedItem(
    number: Int,
    text: String,
    done: Boolean? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(28.dp).background(
                if (done == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (done == true) {
                Icon(
                    painterResource(R.drawable.sharing_ic_check),
                    contentDescription = stringResource(R.string.sh_setup_check_ok),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 3.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            content()
        }
    }
}

@Composable
private fun ColumnScope.PermissionsStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepHeader(stringResource(R.string.sh_setup_permissions_title), stringResource(R.string.sh_setup_permissions_body))
    // runtime permissions are asked in context, the first time; after a "don't ask again" the settings page opens
    val asked = remember { mutableStateOf(setOf<AlertRequirement>()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    // Bluetooth is the sensor's: only while Sukrara reads your sensor (or before a source is known). Sharing over Bluetooth
    // asks for it itself when it is turned on; MiniMed, Juggluco and the online sources need none
    val spec = u.facts.spec ?: u.facts.running
    val items = AlertRequirement.entries.filter { it.inSetup && (it != AlertRequirement.Bluetooth || spec == null || spec.readsSensor) }
    for (r in items) {
        val ok = r !in u.readiness.missing
        if (r == AlertRequirement.SoundWhenUnlocked) {
            // Android hides this setting from apps: the person sends a test alert and says what it did (no Allow to tap)
            ChecklistRow(r, ok, onFix = null) {
                UnlockedSoundAnswer(
                    u.readiness.unlockedSound,
                    u.readiness.soundTest,
                    actions.testUnlocked,
                    { actions.fix(r) },
                    actions.answerUnlocked,
                )
            }
            continue
        }
        if (r == AlertRequirement.DoNotDisturb) {
            // a choice, not a fault: no tick and no Allow, the statement and its one button
            ChecklistRow(r, ok = true, onFix = null, choice = true) { DndChoice(u.readiness.dnd, actions.letThroughDnd) }
            continue
        }
        ChecklistRow(r, ok, onFix = {
            val permissions = runtimePermissions(r)
            if (permissions != null && r !in asked.value) {
                asked.value += r
                launcher.launch(permissions)
            } else {
                actions.fix(r)
            }
        })
    }
    // a stream's Bluetooth path, the internet's backup: asked here with the rest (docs/40), never needed to go on
    if (spec?.stream == true) NearbyFollowRow()
    actions.sendTestAlert?.let { TestAlertCard(it) }
    val allOk = items.none { it in u.readiness.missing }
    StepButtons(
        stringResource(if (allOk) R.string.sh_setup_continue else R.string.sh_setup_permissions_continue_anyway),
        actions.completePermissions,
        secondary = if (allOk) emptyList() else listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Permissions) }),
    )
}

/**
 * *Nearby devices* on a follower's phone: readings over Bluetooth when the wearer's internet is down. *Allow* asks the
 * system dialog the first time, then opens the app's settings page; it rereads on the way back.
 */
@Composable
private fun NearbyFollowRow() {
    val context = LocalContext.current
    val permissions = AndroidNearbyCentral.PERMISSIONS

    fun granted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    var ok by remember { mutableStateOf(granted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        ok = granted()
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ok = granted() }
    ChecklistRow(
        stringResource(DsR.string.ds_blocked_nearby_follow),
        stringResource(DsR.string.ds_blocked_nearby_follow_why),
        ok,
        onFix = {
            if (!asked) {
                asked = true
                ask.launch(permissions.toTypedArray())
            } else {
                context.startSafely(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }
        },
    )
}

@Composable
private fun ChecklistRow(
    r: AlertRequirement,
    ok: Boolean,
    onFix: (() -> Unit)?,
    /** A choice, not a requirement ([AlertRequirement.DoNotDisturb]): a neutral icon instead of the tick / to-do. */
    choice: Boolean = false,
    below: @Composable () -> Unit = {},
) = ChecklistRow(stringResource(r.nameRes()), stringResource(r.whyRes()), ok, onFix, choice, below)

@Composable
private fun ChecklistRow(
    title: String,
    why: String,
    ok: Boolean,
    onFix: (() -> Unit)?,
    choice: Boolean = false,
    below: @Composable () -> Unit = {},
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.groupCard),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (choice) {
                Icon(
                    painterResource(DsR.drawable.ds_ic_bedtime),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Icon(
                    painterResource(if (ok) R.drawable.sharing_ic_check else R.drawable.sharing_ic_todo),
                    contentDescription = stringResource(if (ok) R.string.sh_setup_check_ok else R.string.sh_setup_check_missing),
                    tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!ok && onFix != null) {
                OutlinedButton(
                    onClick = onFix,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.sh_setup_allow)) }
            }
        }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { below() }
    }
}

/**
 * *Send a test alert*: the real alert notification, marked as a test (Settings' own, nothing else changes), so the
 * person hears now that it gets through, also with Do Not Disturb on. After a tap it says where to look (TalkBack hears
 * it: a polite live region); it can be sent again.
 */
@Composable
private fun TestAlertCard(send: () -> Unit) {
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    var sent by rememberSaveable { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.groupCard),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(DsR.drawable.ds_ic_science),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.sh_setup_test_title), style = MaterialTheme.typography.titleSmall)
                AnimatedContent(sent, transitionSpec = { Motion.fadeThrough(reduced) }, label = "test-alert") { done ->
                    Text(
                        stringResource(if (done) R.string.sh_setup_test_sent else R.string.sh_setup_test_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    haptics.confirm()
                    send()
                    sent = true
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("setup-test-alert"),
            ) { Text(stringResource(R.string.sh_setup_test_send)) }
        }
    }
}

/**
 * The runtime permissions the system dialog can grant for [r] (asked in context the first time), or null. Nearby devices
 * on the wearer's phone is the sensor's connecting and scanning and Bluetooth sharing's advertising (on by default):
 * one dialog for all three, so the first follower gets readings nearby without another question (docs/40: Android
 * grants only what is asked, the group's dialog covers none of the others).
 */
private fun runtimePermissions(r: AlertRequirement): Array<String>? =
    when (r) {
        AlertRequirement.Notifications -> arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)
        AlertRequirement.Bluetooth -> (AndroidNearbyCentral.PERMISSIONS + AndroidNearbyServer.PERMISSIONS).distinct().toTypedArray()
        else -> null
    }

@Composable
private fun ColumnScope.SensorStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepHeader(stringResource(R.string.sh_setup_sensor_title), stringResource(R.string.sh_setup_sensor_body))
    // the Libre 3 app on this phone (or a LibreLinkUp account with its Libre 3): why reading it here is better, and
    // safe to try, before the first tap
    if (u.direct.worth && !u.facts.ownSensorLive) DirectReadExplainer(libreAppPackage = u.direct.libreApp)
    if (u.facts.ownSensorLive) {
        NoticeCard(stringResource(R.string.sh_setup_sensor_live), icon = DsR.drawable.ds_ic_check_circle)
        StepButtons(stringResource(R.string.sh_setup_continue), actions.completeSensor)
    } else {
        NoticeCard(stringResource(R.string.sh_setup_sensor_not_monitoring))
        StepButtons(
            stringResource(R.string.sh_setup_sensor_open),
            actions.openSensorSetup,
            secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) }),
        )
    }
}

/**
 * *Bring your history back*: the new app starts empty; Import history brings the last 90 days back from where they
 * already are, never twice. Offered once: *Bring it back* (done) or *Start empty* (skipped); both are final.
 */
@Composable
private fun ColumnScope.HistoryStep(
    u: SetupUi,
    actions: SetupActions,
) {
    // source-aware (docs/44): LibreLinkUp brought the last 12 h; LibreView (where the Libre app uploads) has the rest
    if ((u.facts.spec ?: u.facts.running)?.kind == SourceKind.LibreLinkUp) {
        StepHeader(stringResource(R.string.sh_setup_history_title), stringResource(R.string.sh_setup_history_llu_body))
        NoticeCard(stringResource(R.string.sh_setup_history_note))
        StepButtons(
            stringResource(R.string.sh_setup_history_llu_open),
            actions.openHistoryImport,
            secondary = listOf(stringResource(R.string.sh_setup_history_skip) to { actions.skip(SetupStep.History) }),
        )
        return
    }
    // MiniMed: CareLink (where MiniMed Mobile uploads) has the last 90 days, as its Data export (docs/52)
    if ((u.facts.spec ?: u.facts.running)?.kind == SourceKind.MiniMed) {
        // your own CareLink signed in: they come back by themselves (#299), nothing to choose
        if (u.miniMed.careLinkHistory) {
            StepHeader(stringResource(R.string.sh_setup_history_coming_title), stringResource(R.string.sh_setup_history_minimed_coming))
            StepButtons(stringResource(R.string.sh_setup_continue), actions.historyComing)
            return
        }
        val body =
            if (u.miniMed.careLinkConnected) R.string.sh_setup_history_minimed_carelink_body else R.string.sh_setup_history_minimed_body
        StepHeader(stringResource(R.string.sh_setup_history_title), stringResource(body))
        NoticeCard(stringResource(R.string.sh_setup_history_note))
        StepButtons(
            stringResource(R.string.sh_setup_history_minimed_open),
            actions.openHistoryImport,
            secondary = listOf(stringResource(R.string.sh_setup_history_skip) to { actions.skip(SetupStep.History) }),
        )
        return
    }
    // Juggluco on this phone keeps every sensor's: it comes back by itself (#299), nothing to choose
    if ((u.facts.spec ?: u.facts.running)?.kind == SourceKind.PhoneApp) {
        StepHeader(stringResource(R.string.sh_setup_history_coming_title), stringResource(R.string.sh_setup_history_juggluco_coming))
        StepButtons(stringResource(R.string.sh_setup_continue), actions.historyComing)
        return
    }
    // Dexcom Share gave its last 24 hours, all it has: the rest is in Tidepool or a file. An account used without glucose
    // (*Use it anyway*) gave nothing
    if ((u.facts.spec ?: u.facts.running)?.kind == SourceKind.DexcomShare) {
        val came = u.dexcom.connection.newest != null
        val body = if (came) R.string.sh_setup_history_dexcom_body else R.string.sh_setup_history_dexcom_none
        StepHeader(stringResource(R.string.sh_setup_history_title), stringResource(body))
        NoticeCard(stringResource(R.string.sh_setup_history_note))
        StepButtons(
            stringResource(R.string.sh_setup_history_open),
            actions.openHistoryImport,
            secondary = listOf(stringResource(R.string.sh_setup_history_skip) to { actions.skip(SetupStep.History) }),
        )
        return
    }
    // your own site keeps the history: it comes back by itself (#299), nothing to choose
    if ((u.facts.spec ?: u.facts.running)?.online == true) {
        StepHeader(stringResource(R.string.sh_setup_history_coming_title), stringResource(R.string.sh_setup_history_site_coming))
        StepButtons(stringResource(R.string.sh_setup_continue), actions.historyComing)
        return
    }
    StepHeader(stringResource(R.string.sh_setup_history_title), stringResource(R.string.sh_setup_history_body))
    NoticeCard(stringResource(R.string.sh_setup_history_note))
    StepButtons(
        stringResource(R.string.sh_setup_history_open),
        actions.openHistoryImport,
        secondary = listOf(stringResource(R.string.sh_setup_history_skip) to { actions.skip(SetupStep.History) }),
    )
}

/**
 * *Keep Sukrara up to date* (the GitHub version): what the daily check does, where updates come from and why it
 * matters, then two equal choices (F-Droid's rule: declining is no harder than accepting). Reached again with Back, it
 * shows the current answer: *Keep it on* / *Turn off*.
 */
@Composable
private fun ColumnScope.UpdatesStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val on = u.facts.updates == UpdateChoice.On
    val haptics = rememberHaptics()
    StepCircle(DsR.drawable.ds_ic_update)
    StepHeader(stringResource(R.string.sh_setup_updates_title), stringResource(R.string.sh_setup_updates_body))
    UpdatesPoint(DsR.drawable.ds_ic_schedule, stringResource(R.string.sh_setup_updates_daily))
    UpdatesPoint(DsR.drawable.ds_ic_notifications, stringResource(R.string.sh_setup_updates_choice))
    UpdatesPoint(DsR.drawable.ds_ic_public, stringResource(R.string.sh_setup_updates_source))
    // off by default (opt-in); reached again with Back once on, it says so
    Text(
        stringResource(if (on) R.string.sh_setup_updates_on else R.string.sh_setup_updates_later),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    // equal weight: the same button, the same width, side by side
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Greyable(greyedWhile(u.busy), Modifier.weight(1f)) { usable ->
            FilledTonalButton(
                onClick = {
                    haptics.toggle(true)
                    actions.turnOnUpdates()
                },
                enabled = usable,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(if (on) R.string.sh_setup_updates_keep else R.string.sh_setup_updates_turn_on)) }
        }
        Greyable(greyedWhile(u.busy), Modifier.weight(1f)) { usable ->
            FilledTonalButton(
                onClick = {
                    haptics.toggle(false)
                    actions.updatesNotNow()
                },
                enabled = usable,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(if (on) R.string.sh_setup_updates_turn_off else R.string.sh_setup_updates_not_now)) }
        }
    }
}

/**
 * Between the parts (#181): the essentials are behind (any left for later named, home's banner brings them back), the
 * optional steps still open are listed with their icons,
 * *Set up the rest* walks them now and *Later* goes home (Settings › *Finish setup* keeps them).
 */
@Composable
private fun ColumnScope.ReadyStep(
    u: SetupUi,
    actions: SetupActions,
) {
    // never "done" over an essential left for later: it is named, with where it comes back
    val context = LocalContext.current
    val pending = SetupMachine.finishItems(u.record, u.facts)
    StepCircle(if (pending.isEmpty()) DsR.drawable.ds_ic_check_circle else DsR.drawable.ds_ic_schedule)
    StepHeader(
        stringResource(if (pending.isEmpty()) R.string.sh_setup_ready_title else R.string.sh_setup_ready_title_pending),
        stringResource(R.string.sh_setup_ready_body),
    )
    if (pending.isNotEmpty()) {
        NoticeCard(stringResource(R.string.sh_setup_ready_pending, pending.joinToString(" · ") { it.label(context) }))
    }
    for (extra in u.extras) UpdatesPoint(extra.icon, stringResource(extra.title))
    StepButtons(
        stringResource(R.string.sh_setup_ready_rest),
        actions.setUpRest,
        greyed = greyedWhile(u.busy),
        secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Ready) }),
    )
}

/**
 * *Insulin pens* (optional; wearer with NFC): what a smart pen does here, *Read my pens* (reading on; reached again it
 * says pens are read, with *Continue*), *I don't use a smart pen* (final: a pen tap still asks) or *Later*.
 */
@Composable
private fun ColumnScope.PensStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepCircle(DsR.drawable.ds_ic_dia_pen)
    StepHeader(stringResource(R.string.sh_setup_pens_title), stringResource(R.string.sh_setup_pens_body))
    // the pens Sukrara reads: a picture of each model with its name (not rows: there is nothing to choose here)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (pen in PenCatalog.PENS.distinctBy { it.model }) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                LookImage(pen.look.drawable, 96.dp)
                Text(pen.name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                if (pen.model in UNTESTED_PEN_MODELS) {
                    Text(
                        stringResource(R.string.sh_setup_pens_untested),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
    if (u.facts.pens == true) {
        NoticeCard(stringResource(R.string.sh_setup_pens_done), icon = DsR.drawable.ds_ic_check_circle)
        StepButtons(stringResource(R.string.sh_setup_continue), actions.completePens, greyed = greyedWhile(u.busy))
    } else {
        StepButtons(
            stringResource(R.string.sh_setup_pens_on),
            actions.readPens,
            greyed = greyedWhile(u.busy),
            secondary =
                listOf(
                    stringResource(R.string.sh_setup_pens_none) to actions.completePens,
                    stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Pens) },
                ),
        )
    }
}

/**
 * *Which infusion sets do you use?* (#315; her own glucose, with a pump): Settings' own list, each tap on her list at once.
 * *Continue* needs one, *Later* is always there.
 */
@Composable
private fun ColumnScope.SetsStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepCircle(DsR.drawable.ds_ic_dia_set)
    StepHeader(stringResource(R.string.sh_setup_sets_title), stringResource(R.string.sh_setup_sets_body))
    // the list has the settings pages' own side margin: its rows keep their width
    WideList { actions.setChoices() }
    StepButtons(
        stringResource(R.string.sh_setup_continue),
        actions.completeSets,
        greyed = greyedWhile(u.busy) ?: greyedUnless(u.facts.sets, stringResource(DsR.string.ds_pick_one)),
        secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sets) }),
    )
}

/** A step's side margin, and how much of it a list leaves ([WideList]). */
internal val STEP_MARGIN = 24.dp
internal val LIST_MARGIN = 8.dp

/**
 * *Root* (docs/36 §11): is this phone rooted? Signs of root (LSPosed, a root manager) answer the question and ask for
 * root at once; otherwise *Yes, it's rooted* asks. Then the one missing step with its fix and *Check again* (the shared
 * card, as Settings › Glucose notification shows it), until Sukrara has root: *Continue*. *It isn't rooted* is final;
 * *Later* keeps it on *Finish setup*.
 */
@Composable
private fun ColumnScope.RootStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val root = u.root
    val access = root.access
    // signs of root: no question, the check runs by itself (once: the card then has Check again)
    val auto = access.rootSeen && access.root == RootAccess.Unknown && !access.asking && !root.busy
    LaunchedEffect(auto) { if (auto) actions.checkRoot() }
    val haptics = rememberHaptics()
    LaunchedEffect(access.granted) { if (access.granted) haptics.confirm() }
    StepCircle(DsR.drawable.ds_ic_lock_open)
    StepHeader(stringResource(R.string.sh_setup_root_title), stringResource(R.string.sh_setup_root_body))
    when {
        access.granted -> {
            NoticeCard(stringResource(R.string.sh_setup_root_granted), icon = DsR.drawable.ds_ic_check_circle)
            StepButtons(stringResource(R.string.sh_setup_continue), actions.completeRoot, greyed = greyedWhile(u.busy))
        }

        root.rooted -> {
            AccessStepBanner(
                accessStep(access, valueOn = true),
                access,
                root.busy,
                root.problem,
                actions.checkRoot,
                actions.requestScope,
                actions.restartSystemUi,
            )
            StepButtons(
                null,
                {},
                secondary =
                    listOf(
                        stringResource(R.string.sh_setup_root_no) to actions.completeRoot,
                        stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Root) },
                    ),
            )
        }

        else -> {
            StepButtons(
                stringResource(R.string.sh_setup_root_yes),
                actions.checkRoot,
                greyed = greyedWhile(u.busy),
                secondary =
                    listOf(
                        stringResource(R.string.sh_setup_root_no) to actions.completeRoot,
                        stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Root) },
                    ),
            )
        }
    }
}

/**
 * *Glucose notification* (docs/36 §11): THE choice, the same component as Settings › Glucose notification; with root
 * the status bar text is already picked. Under the status bar text, the module's missing step (the shared card).
 * *Continue* keeps the choice (stored as it is made); no *Later*: the chip is already an answer.
 */
@Composable
private fun ColumnScope.NotificationStep(
    u: SetupUi,
    actions: SetupActions,
) {
    LaunchedEffect(Unit) { actions.notificationShown() }
    val root = u.root
    StepCircle(DsR.drawable.ds_ic_status_bar_notification)
    StepHeader(stringResource(R.string.sh_setup_notification_title), stringResource(R.string.sh_setup_notification_body))
    GlucoseNotificationChoice(root.style, actions.chooseNotification)
    if (root.style == NotificationStyle.Text) {
        AccessStepBanner(
            accessStep(root.access, valueOn = true),
            root.access,
            root.busy,
            root.problem,
            actions.checkRoot,
            actions.requestScope,
            actions.restartSystemUi,
        )
    }
    StepButtons(
        stringResource(R.string.sh_setup_continue),
        actions.completeNotification,
        greyed = greyedWhile(u.busy),
    )
}

/** An optional step's icon in its row of Ready's list. */
private val SetupStep.icon: Int
    get() =
        when (this) {
            SetupStep.Sets -> DsR.drawable.ds_ic_dia_set
            SetupStep.Updates -> DsR.drawable.ds_ic_update
            SetupStep.Root -> DsR.drawable.ds_ic_lock_open
            SetupStep.Notification -> DsR.drawable.ds_ic_status_bar_notification
            SetupStep.Identity -> DsR.drawable.ds_ic_group
            SetupStep.Pens -> DsR.drawable.ds_ic_dia_pen
            SetupStep.Pump -> DsR.drawable.ds_ic_dia_pump
            SetupStep.Garmin -> DsR.drawable.ds_ic_watch
            SetupStep.History -> DsR.drawable.ds_ic_download
            else -> DsR.drawable.ds_ic_check
        }

/** A step's icon in a tonal circle, above its title. */
@Composable
internal fun StepCircle(icon: Int) {
    Box(
        Modifier.size(56.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(28.dp),
        )
    }
}

/** One line of what the daily check does: a quiet icon and the sentence (TalkBack reads the sentence). */
@Composable
private fun UpdatesPoint(
    icon: Int,
    text: String,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp).weight(1f))
    }
}

/** [openPage]: a page some phones lack. */
internal fun android.content.Context.startSafely(intent: Intent) {
    openPage(intent)
}
