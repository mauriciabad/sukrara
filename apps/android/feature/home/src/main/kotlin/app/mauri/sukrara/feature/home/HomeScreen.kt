// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.alerts.MuteLine
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.BlockedFeature
import app.mauri.sukrara.core.model.DndStatus
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.MaintenanceWindow
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.core.model.PenAnswer
import app.mauri.sukrara.core.model.PenEntryInfo
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.endsAt
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.designsystem.agoText
import app.mauri.sukrara.designsystem.alerts.MuteAllState
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.designsystem.alerts.QuietExits
import app.mauri.sukrara.designsystem.alerts.alertA11yActions
import app.mauri.sukrara.designsystem.alerts.rememberAlertWords
import app.mauri.sukrara.designsystem.avatar.AvatarImage
import app.mauri.sukrara.designsystem.banner.Banner
import app.mauri.sukrara.designsystem.banner.BannerChoice
import app.mauri.sukrara.designsystem.banner.BannerSlot
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.banner.UpdateNotice
import app.mauri.sukrara.designsystem.banner.sharingUpdateBanner
import app.mauri.sukrara.designsystem.banner.updateBanner
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.motion.Swap
import app.mauri.sukrara.designsystem.pen.PenEntrySheet
import app.mauri.sukrara.designsystem.pen.PenQuestionCard
import app.mauri.sukrara.designsystem.rows.rememberAllowFeature
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.designsystem.rows.textRes
import app.mauri.sukrara.designsystem.rows.titleRes
import app.mauri.sukrara.designsystem.sharing.FirstThatFits
import app.mauri.sukrara.designsystem.sharing.LinePart
import app.mauri.sukrara.designsystem.sharing.MarkedLine
import app.mauri.sukrara.designsystem.sharing.PathMark
import app.mauri.sukrara.designsystem.sharing.wearerSourceReason
import app.mauri.sukrara.designsystem.source.dexcomStateText
import app.mauri.sukrara.designsystem.source.maintenanceAheadText
import app.mauri.sukrara.designsystem.source.maintenanceTitle
import app.mauri.sukrara.designsystem.source.miniMedStateText
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.source.onlineHealthText
import app.mauri.sukrara.designsystem.source.undatedText
import app.mauri.sukrara.designsystem.state.StateKind
import app.mauri.sukrara.designsystem.state.StateScreen
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.HistoryPlace
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.SensorRenew
import app.mauri.sukrara.graph.StatusBadge
import app.mauri.sukrara.graph.TreatmentKindMark
import app.mauri.sukrara.graph.TreatmentMarks
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import app.mauri.sukrara.core.designsystem.R as DsR

/** The home screen: [onAction] routes what home asks for (setup, sensor, settings, add treatment, …) in `:app`. */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onAction: (HomeAction) -> Unit,
    onOpenDataProblems: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pen by viewModel.penSheet.collectAsStateWithLifecycle()
    val penNotice by viewModel.penNotice.collectAsStateWithLifecycle()
    val penQuestions by viewModel.penQuestions.collectAsStateWithLifecycle()
    val penRead by viewModel.penRead.collectAsStateWithLifecycle()
    val report by viewModel.report.collectAsStateWithLifecycle()
    val pump by viewModel.pump.collectAsStateWithLifecycle()
    val allowFeature = rememberAllowFeature(viewModel.featureChecks)
    HomeContent(
        state = state,
        pen = pen,
        penNotice = penNotice,
        penQuestions = penQuestions,
        penRead = penRead,
        report = report,
        pump = pump,
        callbacks =
            HomeCallbacks(
                onAction = onAction,
                onDismiss = viewModel::dismiss,
                onRestore = viewModel::restore,
                onFix = viewModel::fix,
                onHideQuietWarning = viewModel::hideQuietWarning,
                onShowCountdown = viewModel::showCountdown,
                onAllowFeature = allowFeature,
                onTurnOffFeature = viewModel::turnOff,
                onAlert = viewModel::alert,
                onDelete = viewModel::delete,
                onUndo = viewModel::undoDelete,
                onUndoGone = viewModel::undoShown,
                onRetry = viewModel::retry,
                onReportDays = viewModel::reportDays,
                onOpenDataProblems = onOpenDataProblems,
                pen =
                    PenCallbacks(
                        open = viewModel::openPen,
                        close = viewModel::closePen,
                        save = viewModel::correctPen,
                        delete = viewModel::deletePen,
                        undo = viewModel::undoPen,
                        shown = viewModel::penNoticeShown,
                        answer = viewModel::answerPen,
                        note = viewModel::notePen,
                        undoNote = viewModel::undoNote,
                    ),
            ),
        modifier = modifier,
    )
}

/** Everything the screen can ask for (one object so the stateless [HomeContent] stays testable). */
data class HomeCallbacks(
    val onAction: (HomeAction) -> Unit = {},
    val onDismiss: (BannerKind) -> Unit = {},
    /** Undo on the "Tip closed" snackbar. */
    val onRestore: (BannerKind) -> Unit = {},
    val onFix: (AlertRequirement) -> Unit = {},
    /** *Hide warning* on a silenced alert channel's banner (true), and its snackbar's *Undo* (false). */
    val onHideQuietWarning: (Boolean) -> Unit = {},
    /** *Show countdown* under the card (#226): the sensor countdown a swipe hid comes back. */
    val onShowCountdown: () -> Unit = {},
    /** A blocked feature's *Allow* (the permission dialog, then Android's screen) and *Turn off* (docs/40). */
    val onAllowFeature: (BlockedFeature) -> Unit = {},
    val onTurnOffFeature: (BlockedFeature) -> Unit = {},
    /** Mute alerts, Unmute, a side's Alert me anyway / Remind as usual / Change to (the alert runtime). */
    val onAlert: (HomeAlertAction) -> Unit = {},
    val onDelete: (Treatment) -> Unit = {},
    val onUndo: () -> Unit = {},
    val onUndoGone: () -> Unit = {},
    /** *Retry* on an entry nothing took (a writer's *Not sent*). */
    val onRetry: (Treatment) -> Unit = {},
    /** The glucose report's period picker. */
    val onReportDays: (Int) -> Unit = {},
    val onOpenDataProblems: () -> Unit = {},
    val pen: PenCallbacks = PenCallbacks(),
)

/**
 * A pen row's sheet: open it, close it, *Save* the doses' roles, *Delete*, the snackbar's *Undo* and its end; and the
 * question card's answers.
 */
data class PenCallbacks(
    val open: (Treatment) -> Unit = {},
    val close: () -> Unit = {},
    val save: (List<Boolean>) -> Unit = {},
    val delete: () -> Unit = {},
    val undo: (PenEntryInfo) -> Unit = {},
    val shown: (PenNotice) -> Unit = {},
    val answer: (PenQuestionInfo, PenAnswer) -> Unit = { _, _ -> },
    /** The sheet's *Save* with a changed note, and that snackbar's *Undo*. */
    val note: (String) -> Unit = {},
    val undoNote: (Treatment) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: HomeUiState,
    callbacks: HomeCallbacks,
    modifier: Modifier = Modifier,
    pen: PenSheet? = null,
    penNotice: PenNotice? = null,
    penQuestions: List<PenQuestionInfo> = emptyList(),
    penRead: PenRead? = null,
    report: HomeReport = HomeReport(),
    /** The pump hub's state: the panel's active-insulin shape (none attached = no pump). */
    pump: PumpState = PumpState(),
) {
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    TreatmentSnackbars(state, callbacks, penNotice, snackbar)
    val undoText = stringResource(R.string.home_undo)
    val follower = state.glucose.spec?.stream == true
    // Mute alerts' lengths: from the home control, its Change time, the quiet sheet and the card's TalkBack action
    var muteDialog by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val atTop by remember { derivedStateOf { scroll.value == 0 } }
    val scope = rememberCoroutineScope()
    val closedText = stringResource(R.string.home_tip_closed)
    val quietHiddenText = stringResource(R.string.home_quiet_hidden)
    val updatesOnText = stringResource(R.string.banner_updates_on)
    val garminOnText = stringResource(R.string.banner_garmin_on)
    val shownBanner =
        banner(
            state,
            callbacks,
            onDismiss = { kind ->
                haptics.confirm()
                // every close can be undone here; Settings › Show closed tips brings them back later
                scope.launch {
                    if (snackbar.showUndo(closedText, undoText)) {
                        haptics.confirm()
                        callbacks.onRestore(kind)
                    }
                }
            },
            onHideQuietWarning = {
                haptics.confirm()
                callbacks.onHideQuietWarning(true)
                // undone here, or later on Settings › Alert reliability (Show warning)
                scope.launch {
                    if (snackbar.showUndo(quietHiddenText, undoText)) {
                        haptics.confirm()
                        callbacks.onHideQuietWarning(false)
                    }
                }
            },
            onTurnOnUpdates = {
                haptics.toggle(true)
                callbacks.onAction(HomeAction.TurnOnUpdates)
                // the banner leaves: say what is on now and where it changes
                scope.launch { snackbar.showSnackbar(updatesOnText, withDismissAction = true, duration = SnackbarDuration.Short) }
            },
            onTurnOnGarmin = {
                haptics.toggle(true)
                callbacks.onAction(HomeAction.TurnOnGarmin)
                scope.launch { snackbar.showSnackbar(garminOnText, withDismissAction = true, duration = SnackbarDuration.Short) }
            },
        )
    // a safety banner sits right under the card (seen without scrolling); a tip goes below the glucose block
    val safetyBanner = shownBanner?.takeIf { it.tone == NoticeTone.Error }
    val infoBanner = shownBanner?.takeIf { it.tone != NoticeTone.Error }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            // the page scrolls under the bar (HomeColumn): see-through at the top, so the card's number can overflow
            // its top edge (the owner, 2026-11-15: "it should simply overflow"); the bar's own colour once anything
            // has scrolled under it
            val barColors = TopAppBarDefaults.topAppBarColors()
            TopAppBar(
                colors = if (atTop) barColors.copy(containerColor = Color.Transparent) else barColors,
                title = {
                    when {
                        follower -> FollowerHeader(state)
                        state.profile != null -> ProfileHeader(state.profile) { callbacks.onAction(HomeAction.OpenProfile) }
                        else -> Text(stringResource(R.string.home_title))
                    }
                },
                actions = {
                    if (!follower && state.profile != null) {
                        IconButton(onClick = { callbacks.onAction(HomeAction.Share) }) {
                            Icon(painterResource(R.drawable.home_ic_share), contentDescription = stringResource(R.string.home_share))
                        }
                    }
                    IconButton(onClick = { callbacks.onAction(HomeAction.OpenSettings) }) {
                        Icon(painterResource(R.drawable.home_ic_settings), contentDescription = stringResource(R.string.home_settings))
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.glucose.spec != null) {
                // icon-only while a warning shows or the page is scrolled, so it never covers what matters
                val expanded = safetyBanner == null && pressingLow(state) == null && atTop
                // the + says the verb (docs/SETTINGS.md §7); TalkBack the whole action
                val spoken = stringResource(R.string.home_add_treatment)
                ExtendedFloatingActionButton(
                    onClick = { callbacks.onAction(HomeAction.AddTreatment) },
                    expanded = expanded,
                    icon = { Icon(painterResource(R.drawable.home_ic_add), contentDescription = if (expanded) null else spoken) },
                    text = { Text(stringResource(R.string.home_treatment), Modifier.semantics { contentDescription = spoken }) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // every side but the top: the column starts under the top bar and pads its content instead, so nothing at the
        // top of the page (the card's number) is clipped at the bar's edge
        val direction = LocalLayoutDirection.current
        val top = padding.calculateTopPadding()
        BoxWithConstraints(
            Modifier
                .padding(
                    start = padding.calculateStartPadding(direction),
                    end = padding.calculateEndPadding(direction),
                    bottom = padding.calculateBottomPadding(),
                ).fillMaxSize(),
        ) {
            HomeColumn(state, callbacks, scroll, top, safetyBanner, infoBanner, maxHeight - top, penQuestions, penRead, report, pump) {
                muteDialog = true
            }
        }
    }
    pen?.let { p ->
        PenEntrySheet(
            p.entry,
            { ClockText.time(it) },
            onSave = if (p.editable) callbacks.pen.save else null,
            onDismiss = callbacks.pen.close,
            onDelete = if (p.deletable) callbacks.pen.delete else null,
            onNote = if (p.editable) callbacks.pen.note else null,
            noteMark = { TreatmentKindMark("note") },
        )
    }
    if (muteDialog) {
        MuteAllDialog(onClose = { muteDialog = false }) { callbacks.onAlert(HomeAlertAction.MuteAll(it)) }
    }
}

/**
 * The treatment lists' snackbars on [snackbar] (home and the Treatments page): *Treatment deleted* with *Undo* for as
 * long as it shows, and the pen sheet's results with their *Undo*.
 */
@Composable
internal fun TreatmentSnackbars(
    state: HomeUiState,
    callbacks: HomeCallbacks,
    penNotice: PenNotice?,
    snackbar: SnackbarHostState,
) {
    val haptics = rememberHaptics()
    // names what went ("Deleted: 4.5u rapid insulin"): a swipe can take the wrong row, the words say which
    val deletedText =
        state.undo?.let {
            stringResource(
                if (state.undoInClinic) R.string.home_treatment_deleted_clinic else R.string.home_treatment_deleted,
                treatmentLabel(it),
            )
        }
    val undoText = stringResource(R.string.home_undo)
    LaunchedEffect(state.undo) {
        val text = deletedText ?: return@LaunchedEffect
        if (snackbar.showUndo(text, undoText)) {
            haptics.confirm()
            callbacks.onUndo()
        } else {
            callbacks.onUndoGone()
        }
    }
    val penTexts =
        mapOf(
            PenNotice.Kind.Changed to stringResource(R.string.home_pen_changed),
            PenNotice.Kind.Removed to stringResource(R.string.home_pen_removed),
            PenNotice.Kind.ChangedSince to stringResource(R.string.home_pen_changed_since),
            PenNotice.Kind.UndoFailed to stringResource(R.string.home_pen_undo_failed),
            PenNotice.Kind.NoteChanged to stringResource(R.string.home_pen_changed),
            PenNotice.Kind.NotDeleted to stringResource(R.string.home_treatment_not_deleted),
            PenNotice.Kind.NotSaved to stringResource(R.string.home_treatment_not_saved),
            PenNotice.Kind.NotUndone to stringResource(R.string.home_treatment_not_undone),
        )
    LaunchedEffect(penNotice) {
        val notice = penNotice ?: return@LaunchedEffect
        val text = penTexts.getValue(notice.kind)
        val undone =
            if (notice.undo != null || notice.noteUndo != null) {
                snackbar.showUndo(text, undoText)
            } else {
                snackbar.showSnackbar(text, withDismissAction = true, duration = SnackbarDuration.Short)
                false
            }
        callbacks.pen.shown(notice)
        if (undone) {
            haptics.confirm()
            notice.undo?.let(callbacks.pen.undo)
            notice.noteUndo?.let(callbacks.pen.undoNote)
        }
    }
}

/**
 * Home's scrolling column, from under the top bar: its content starts [top] lower (the bar's height), so whatever
 * overflows the card's top edge (the number's tops) is still inside the column and shows through the bar. [viewport] =
 * its visible height under the bar (a safety banner under the card must fit in it).
 */
@Composable
private fun HomeColumn(
    state: HomeUiState,
    callbacks: HomeCallbacks,
    scroll: ScrollState,
    top: Dp,
    safetyBanner: Banner?,
    infoBanner: Banner?,
    viewport: Dp,
    penQuestions: List<PenQuestionInfo>,
    penRead: PenRead?,
    report: HomeReport,
    pump: PumpState,
    onMuteAll: () -> Unit,
) {
    val haptics = rememberHaptics()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(top = top),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // glucose first: the card (or, before any reading, why there is none) is always at the top
        GlucoseSection(state, callbacks, safetyBanner, viewport, onMuteAll, pump)
        // a pen dose waiting to be named sits right under the card (never above it: glucose stays first)
        PenQuestionCard(penQuestions, { ClockText.time(it) }, callbacks.pen.answer, Modifier.padding(horizontal = 16.dp))
        BannerSlot(infoBanner)
        MuteControl(state, callbacks.onAlert, onMuteAll)
        NightLine(state, callbacks.onAction)
        DndLine(state, callbacks.onAction)
        Treatments(
            state,
            { callbacks.onAction(HomeAction.OpenClinicUpload) },
            callbacks.pen.open,
            onEdit = { callbacks.onAction(HomeAction.EditTreatment(it.id)) },
            onRetry = {
                haptics.confirm()
                callbacks.onRetry(it)
            },
            penRead = penRead,
            openPenPage = { callbacks.onAction(HomeAction.OpenPen(it)) },
            openAll = { callbacks.onAction(HomeAction.OpenTreatments) },
        ) {
            haptics.confirm()
            callbacks.onDelete(it)
        }
        if (state.history.isNotEmpty()) ReportCard(report, callbacks.onReportDays, state.config.bands)
        // room for the floating button over the last row
        Spacer(Modifier.height(88.dp))
    }
}

/**
 * The wearer as followers see them: picture, name (or "Add your name"), how many follow and how many of their devices
 * are connected over Bluetooth now ([FollowersLine]). Tapping it opens How you appear; it never pushes the card down
 * (it is the top bar's title).
 */
@Composable
private fun ProfileHeader(
    profile: HomeProfile,
    onClick: () -> Unit,
) {
    val name = profile.name.ifBlank { null }
    Row(
        Modifier
            .clip(
                MaterialTheme.shapes.medium,
            ).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AvatarImage(profile.avatar, name.orEmpty(), size = 36.dp)
        Column {
            Text(
                name ?: stringResource(R.string.home_add_your_name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (name == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            FollowersLine(profile.followers, profile.nearby)
        }
    }
}

/**
 * *2 followers · ᛒ 1*: how many follow, then the Bluetooth mark with how many of their devices are connected nearby
 * (none: no mark). Always whole on one line: where the words don't fit (a large font, Spanish, a narrow window) the
 * people icon takes their place (*👥 2 · ᛒ 1*). TalkBack reads it in words.
 */
@Composable
private fun FollowersLine(
    followers: Int,
    nearby: Int,
) {
    val words = pluralStringResource(R.plurals.home_followers, followers, followers)
    val near =
        if (nearby > 0) {
            listOf(LinePart.Words(" · "), LinePart.Mark(PathMark.Nearby), LinePart.Words(" $nearby"))
        } else {
            emptyList()
        }
    val description =
        if (nearby > 0) "$words, " + pluralStringResource(R.plurals.home_followers_nearby, nearby, nearby) else words
    FirstThatFits(
        listOf(
            { MarkedLine(listOf(LinePart.Words(words)) + near, null, plainBluetooth = true) },
            {
                MarkedLine(
                    listOf(LinePart.Glyph(DsR.drawable.ds_ic_group), LinePart.Words(" $followers")) + near,
                    null,
                    plainBluetooth = true,
                )
            },
        ),
        Modifier.testTag(FOLLOWERS_LINE_TAG).clearAndSetSemantics { contentDescription = description },
    )
}

/** The wearer header's followers line (tests check it is whole at every font size). */
internal const val FOLLOWERS_LINE_TAG = "home-followers-line"

/**
 * Who is followed and how the link is, from the same decision as the card's reason: fresh = when last heard ("just
 * now", "2 minutes ago"); silent = since when nothing came, in the error colour; removed = no longer following.
 */
@Composable
private fun FollowerHeader(state: HomeUiState) {
    val link = state.glucose.link
    val name = link?.wearerName
    Column {
        Text(
            when {
                // removed: just the name, so the title never says "Following" over "No longer following"
                state.reason == NoDataReason.LinkRevoked -> name ?: stringResource(R.string.home_following_unnamed)

                name != null -> stringResource(R.string.home_following, name)

                else -> stringResource(R.string.home_following_unnamed)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val (line, trouble) =
            when (val reason = state.reason) {
                NoDataReason.LinkRevoked -> {
                    stringResource(R.string.home_link_revoked) to true
                }

                // either way this phone can't read them; the reason under the card names the app to update
                is NoDataReason.UpdateToFollow -> {
                    stringResource(R.string.home_link_update) to true
                }

                is NoDataReason.WearerSilent -> {
                    val since = reason.since
                    when {
                        since == null -> stringResource(R.string.home_link_never)
                        name == null -> stringResource(R.string.home_link_silent_unnamed, sinceTime(since, state.now))
                        else -> stringResource(R.string.home_link_silent, name, sinceTime(since, state.now))
                    } to true
                }

                else -> {
                    (
                        link?.lastHeardAt?.let { stringResource(R.string.home_link_heard, agoText(it, state.now)) }
                            ?: stringResource(R.string.home_link_never)
                    ) to
                        false
                }
            }
        val color = if (trouble) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        // how the readings come now (the Mac panel's Nearby / Internet / Offline), first so a long line never cuts it
        val path = state.followPath?.takeIf { state.reason != NoDataReason.LinkRevoked }?.let(PathMark::of)
        if (path == null) {
            Text(line, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else {
            MarkedLine(
                listOf(LinePart.Mark(path), LinePart.Words(" $line")),
                "${stringResource(path.words)}, $line",
                color = color,
                maxLines = 2,
                plainBluetooth = true,
            )
        }
    }
}

/**
 * The card, always (its chart keeps the last trajectory and the renderer draws the stale / warm-up / ended face), then
 * a safety banner, then the compact reason with its action. Only before there is anything to draw (not set up, no
 * sensor yet, no core) a full-width reason takes the card's place; that swap cross-fades (reduced motion: snaps).
 * While a safety banner shows, the card gives up height (down to [MIN_CARD_HEIGHT], easing) so the banner's action is
 * on screen without scrolling in [viewport], above the floating button, at any font size.
 */
@Composable
private fun GlucoseSection(
    state: HomeUiState,
    callbacks: HomeCallbacks,
    safetyBanner: Banner?,
    viewport: Dp,
    onMuteAll: () -> Unit,
    pump: PumpState,
) {
    val resources = LocalContext.current.resources
    val density = LocalDensity.current
    val reduced = LocalReducedMotion.current
    val canMute = state.glucose.spec != null
    // what sits between the card and the safety banner's bottom edge (the quiet chips and the banner), px
    var under by remember { mutableIntStateOf(0) }
    // (one without anything to tap is a plain reason below, as any)
    val possibleLow = pressingLow(state)
    val pressing = safetyBanner != null || possibleLow != null
    val fit =
        if (!pressing) {
            CARD_HEIGHT
        } else {
            // the banner ends above the floating button (bottom-end), so its actions at the end are never under it
            val room = if (state.glucose.spec != null) FAB_SPACE else SECTION_GAP
            (viewport - with(density) { under.toDp() } - room).coerceIn(MIN_CARD_HEIGHT, CARD_HEIGHT)
        }
    // a small screen at a large font: even the smallest card leaves the banner's end over the floating button, so its
    // buttons stop short of it (and wrap rather than slide under it)
    val bannerEnd = fit + with(density) { under.toDp() }
    val overFab = pressing && state.glucose.spec != null && bannerEnd > viewport - FAB_SPACE + 1.dp
    val actionsEnd = if (overFab) FAB_CLEARANCE else 0.dp
    val cardHeight by animateDpAsState(fit, Motion.defaultSpatial(reduced), label = "card height")
    Swap(state.reason?.takeIf { it.fullPage }) { fullPage ->
        if (fullPage != null) {
            Column {
                ReasonPage(fullPage, state.now) { callbacks.onAction(it) }
                // safety banners show in every state (e.g. alerts that may not ring before the first sensor)
                BannerSlot(safetyBanner)
            }
        } else {
            Column {
                // her boluses count in insulin's time left (her average daily dose); Settings › Pump decides how the rate
                // counts
                val card =
                    remember(pump, state.now, state.chartTreatments, state.config) {
                        PumpCard.forCard(pump, state.now.epochSecond, state.chartTreatments, state.config.pumpParams())
                    }
                val pill = pillAction(state, card)
                var sheet by remember { mutableStateOf<QuietTarget?>(null) }
                val a11y =
                    alertA11yActions(
                        state.glucose.alerts,
                        muted = state.mutedUntil != null,
                        onExit = { q, e -> callbacks.onAlert(HomeAlertAction.exit(q, e)) },
                        onUnmuteAll = { callbacks.onAlert(HomeAlertAction.UnmuteAll) },
                        onMuteAll = onMuteAll,
                    )
                PanelCard(
                    glucose = state.glucose,
                    pump = card,
                    history = state.history,
                    older = state.older,
                    treatments = state.chartTreatments,
                    now = state.now,
                    config = state.config,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    actions = if (canMute) a11y else emptyList(),
                    pill = pill,
                    pillWords = pillWords(state, card, resources),
                    onPump = { callbacks.onAction(HomeAction.OpenPump) },
                    onPill = { action ->
                        when (action) {
                            PillAction.Treat -> {
                                callbacks.onAction(HomeAction.Treat)
                            }

                            // a new sensor paired here, or started in the source's app: opened when it is on this
                            // phone, else Settings › Source says how
                            PillAction.ReplaceSensor -> {
                                callbacks.onAction(
                                    when {
                                        SensorRenew.of(state.glucose.spec) == SensorRenew.HERE -> HomeAction.PairSensor
                                        state.sensorApp != null -> HomeAction.OpenSensorApp
                                        else -> HomeAction.OpenSource
                                    },
                                )
                            }

                            is PillAction.Quiet, PillAction.MuteAll -> {
                                sheet = QuietTarget.of(action)
                            }

                            PillAction.None -> {
                                Unit
                            }
                        }
                    },
                    height = cardHeight,
                )
                Column(Modifier.onSizeChanged { under = it.height }) {
                    QuietChips(QuietTarget.chips(state.glucose.alerts, pill), state.now) { sheet = it }
                    // before any other warning: the value above is an older one, and this is what may be happening now
                    BannerSlot(possibleLow?.let { lowBanner(it, state.now, callbacks) }, actionsEndInset = actionsEnd)
                    BannerSlot(safetyBanner, actionsEndInset = actionsEnd)
                }
                sheet?.let { shown ->
                    QuietSheet(
                        target = shown,
                        alerts = state.glucose.alerts,
                        muted = state.mutedUntil != null,
                        now = state.now,
                        onDismiss = { sheet = null },
                        onAlert = callbacks.onAlert,
                        onChangeMute = onMuteAll,
                        onSettings = {
                            sheet = null
                            callbacks.onAction(HomeAction.OpenAlertSettings)
                        },
                    )
                }
                // Monitoring stopped already has its safety banner (banner 0): never say it twice
                val compact =
                    state.reason?.takeUnless {
                        it == possibleLow ||
                            (it == NoDataReason.MonitoringStopped && state.banner == BannerKind.MonitoringStopped)
                    }
                ReasonRow(compact, state.now) { callbacks.onAction(it) }
                UntestedSensorCard(state.untestedSensor)
                SensorLine(state, callbacks.onShowCountdown) { callbacks.onAction(HomeAction.PairSensor) }
                MaintenanceAheadLine(state.maintenanceAhead, state.now) { callbacks.onAction(HomeAction.OpenSource) }
            }
        }
    }
}

/**
 * A LibreView maintenance window ahead for LibreLinkUp's region (from 12 h before it begins, docs/45): one quiet line
 * under the card, never above the glucose; it leaves by itself when the window begins (home's reason says it then). A
 * tap opens Settings › Source, where the source can be changed.
 */
@Composable
private fun MaintenanceAheadLine(
    ahead: MaintenanceWindow?,
    now: Instant,
    onOpen: () -> Unit,
) {
    var shown by remember { mutableStateOf(ahead) }
    if (ahead != null) shown = ahead
    Reveal(ahead != null) {
        val w = shown ?: return@Reveal
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.reason_maintenance_action), onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("home-maintenance-ahead"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(DsR.drawable.ds_ic_schedule),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                maintenanceAheadText(w.start, now, clockTime(w.start), clockTime(w.end)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * When the sensor ends, or since when it is past its end while its readings still come (once they have stopped the card says
 * *Sensor ended*, and nothing here); in its last day (the wearer) *Pair new sensor* as a tonal button under it, so the new one can
 * be put on before the old one stops. In a new sensor's first hours ([EarlyReadings]) a note says its readings can be
 * less accurate until when, and what to do; it leaves by itself. A sensor countdown swiped away (#226: maybe by
 * mistake) is offered back here, where the person looks when they miss it: *Show countdown* beside the end's line, or
 * alone under the warm-up card; it leaves once the countdown is back.
 */
@Composable
private fun SensorLine(
    state: HomeUiState,
    onShowCountdown: () -> Unit,
    onPair: () -> Unit,
) {
    Reveal(state.hiddenCountdowns.warmup && state.look.state == GlucoseLook.State.WARMING_UP) {
        ShowCountdownButton(onShowCountdown, Modifier.padding(horizontal = 4.dp))
    }
    val ends = state.glucose.sensorAt(state.now).endsAt ?: return
    // in whole seconds, as the sensor's phase is decided: a sensor still running is never "past its end"
    val left = ends.epochSecond - state.now.epochSecond
    val early = EarlyReadings.until(state.glucose.sensor, state.now)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
        Reveal(early != null) {
            // keeps its last text while it slides away
            var shown by remember { mutableStateOf("") }
            if (early != null) shown = stringResource(R.string.home_sensor_early, clockTime(early))
            Text(
                shown,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp).testTag("home-sensor-early"),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (left > 0) {
                    // partial minutes up: never "in 0 min" while it still runs
                    stringResource(R.string.home_sensor_ends, spanText((left + 59) / 60))
                } else {
                    stringResource(R.string.home_sensor_past_end, spanText((-left / 60).coerceAtLeast(1)))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            AnimatedVisibility(state.hiddenCountdowns.end, enter = fadeIn(), exit = fadeOut()) {
                ShowCountdownButton(onShowCountdown)
            }
        }
        Reveal(lastDay(state)) {
            FilledTonalButton(onClick = onPair, modifier = Modifier.padding(top = 8.dp).fillMaxWidth()) {
                Text(stringResource(R.string.home_pair_new_sensor))
            }
        }
    }
}

/** *Show countdown* (#226): the timer icon and the words; a confirming haptic, then the countdown is back in the shade. */
@Composable
private fun ShowCountdownButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    TextButton(
        onClick = {
            haptics.confirm()
            onClick()
        },
        modifier = modifier.testTag("home-show-countdown"),
    ) {
        Icon(painterResource(DsR.drawable.ds_ic_timer), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.home_show_countdown))
    }
}

/** The low nobody can date that home says as a warning, right under the card; null = none. */
private fun pressingLow(state: HomeUiState) = (state.reason as? NoDataReason.PossibleLow)?.takeIf { it.action != null }

/** The wearer's sensor ends within a day: home offers *Pair new sensor*. */
internal fun lastDay(state: HomeUiState): Boolean {
    val ends = state.glucose.sensorAt(state.now).endsAt ?: return false
    return state.glucose.spec?.owner == true && Duration.between(state.now, ends) <= Duration.ofDays(1)
}

/**
 * What the pill the card draws does for [state] and its [pump] (only the wearer pairs a sensor; anyone with a role may add
 * a treatment); the pump's own pills do nothing here: what they ask for is done on the pump.
 */
internal fun pillAction(
    state: HomeUiState,
    pump: PumpCard?,
): PillAction {
    val sensor = sensorPill(state, pump)
    // the card draws *Replace sensor* there: only the wearer can act on it
    if (sensor && state.glucose.spec?.owner != true) return PillAction.None
    return PillAction.of(
        StatusBadge.shown(state.glucose.alerts.status, pump, state.now.epochSecond),
        state.now.epochSecond,
        canAdd = state.glucose.spec != null,
        ended = sensor,
        muteAll = state.mutedUntil != null,
    )
}

/**
 * The card draws the ended sensor's pill where the status pill goes ([StatusBadge.sensor]): *Replace sensor* past its
 * end and once it has ended, *Ended · Replace sensor* beside its last value, unless an alert's or the [pump]'s pill takes
 * the place.
 */
internal fun sensorPill(
    state: HomeUiState,
    pump: PumpCard?,
): Boolean =
    state.look.state == GlucoseLook.State.ENDED ||
        (state.look.sensorOver && !StatusBadge.shows(state.glucose.alerts.status, pump, state.now.epochSecond))

/** TalkBack's words for the pill: what it shows, as the card's sentence says it ([A11y.status]). */
internal fun pillWords(
    state: HomeUiState,
    pump: PumpCard?,
    resources: android.content.res.Resources,
): String {
    val words = CardWords.of(resources)
    if (sensorPill(state, pump)) return StatusBadge.sensor(state.look, words)?.text.orEmpty()
    val now = state.now.epochSecond
    val status = state.glucose.alerts.status
    return A11y.status(StatusBadge.shown(status, pump, now), now, words)
        ?: StatusBadge.card(status, pump, now, words)?.text.orEmpty()
}

/** Before there is anything to draw: the reason in the card's place, announced politely. */
@Composable
private fun ReasonPage(
    reason: NoDataReason,
    now: Instant,
    onAction: (HomeAction) -> Unit,
) {
    val text = reasonText(reason, now)
    StateScreen(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        kind = StateKind.NoData,
        title = text.first,
        // MiniMed's reasons keep to the row under the card (their spans aren't needed here)
        reason = text.second.toString(),
        action = reason.action?.let { actionLabel(reason) },
        onAction = { reason.action?.let(onAction) },
    )
}

/**
 * The reason under the card: title, one explanation, the action. No icon: the card above already draws
 * `sensors_off`, the warm-up ring or the flag. The one exception is another version ([NoDataReason.UpdateToFollow]):
 * the app's update notice ([UpdateNotice], the card the Garmin page, home's banner and the join step show), since the
 * card above keeps showing a value. Appears / leaves with the shared reveal motion; announced politely.
 */
@Composable
private fun ReasonRow(
    reason: NoDataReason?,
    now: Instant,
    onAction: (HomeAction) -> Unit,
) {
    // keep the last reason while it animates out
    var shown by remember { mutableStateOf(reason) }
    if (reason != null) shown = reason
    Reveal(reason != null) {
        val r = shown ?: return@Reveal
        val text = reasonText(r, now)
        if (r is NoDataReason.UpdateToFollow) {
            UpdateNotice(
                text.first,
                text.second.toString(),
                r.action?.let { action -> { onAction(action) } },
                Modifier.padding(NoticeDefaults.PageMargins).testTag(UPDATE_NOTICE_TAG),
            )
            return@Reveal
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(text.first, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                // spans kept: MiniMed's quoted words in MiniMed's language
                Text(
                    text.second as? AnnotatedString ?: AnnotatedString(text.second.toString()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val wait = (r as? NoDataReason.SourceTrouble)?.takeIf { it.waitOnly }
            if (wait != null) {
                // LibreView's maintenance: nothing to fix, so the ways out are quiet text buttons (wait, or another
                // source; reading the sensor here only where MoveRules allow it)
                Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (wait.move) {
                        TextButton({ onAction(HomeAction.PairSensor) }) { Text(stringResource(R.string.reason_maintenance_read_sensor)) }
                    }
                    TextButton({ onAction(HomeAction.OpenSource) }) { Text(actionLabel(r)) }
                }
            } else if ((r as? NoDataReason.SensorEnded)?.move == true) {
                // #268: the Libre app's sensor ended: the new one can start here too (the takeover gate asks first)
                Row(
                    Modifier.align(Alignment.End).padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton({ onAction(HomeAction.PairSensor) }) { Text(stringResource(R.string.reason_ended_start_here)) }
                    r.action?.let { action -> FilledTonalButton(onClick = { onAction(action) }) { Text(actionLabel(r)) } }
                }
            } else {
                Row(
                    Modifier.align(Alignment.End).padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // the second way out: the other app keeps the sensor, or the takeover
                    secondAction(r)?.let { (label, action) -> TextButton({ onAction(action) }) { Text(stringResource(label)) } }
                    r.action?.let { action -> FilledTonalButton(onClick = { onAction(action) }) { Text(actionLabel(r)) } }
                }
            }
        }
    }
}

/** The follower's update notice under the card (tests find it by this tag). */
internal const val UPDATE_NOTICE_TAG = "home-update-notice"

/** Title and explanation for [reason]. */
@Composable
private fun reasonText(
    reason: NoDataReason,
    now: Instant,
): Pair<String, CharSequence> =
    when (reason) {
        NoDataReason.SetupIncomplete -> {
            stringResource(R.string.reason_setup_title) to stringResource(R.string.reason_setup_body)
        }

        is NoDataReason.NoSensorYet -> {
            if (reason.follower) {
                stringResource(R.string.reason_no_wearer_title) to stringResource(R.string.reason_no_wearer_body)
            } else {
                stringResource(R.string.reason_no_sensor_title) to stringResource(R.string.reason_no_sensor_body)
            }
        }

        NoDataReason.CoreMissing -> {
            stringResource(R.string.reason_core_missing_title) to stringResource(R.string.reason_core_missing_body)
        }

        NoDataReason.BluetoothOff -> {
            stringResource(R.string.reason_bluetooth_title) to stringResource(R.string.reason_bluetooth_body)
        }

        NoDataReason.MonitoringStopped -> {
            stringResource(R.string.reason_stopped_title) to stringResource(R.string.reason_stopped_body)
        }

        is NoDataReason.UsedByAnotherApp -> {
            val who =
                stringResource(
                    when (reason.conflict?.other) {
                        OtherReader.LibreApp -> R.string.reason_two_apps_who_libre
                        OtherReader.Juggluco -> R.string.reason_two_apps_who_juggluco
                        else -> R.string.reason_two_apps_who_other
                    },
                )
            val body = if (reason.conflict?.refused == true) R.string.reason_two_apps_body_refused else R.string.reason_two_apps_body
            stringResource(R.string.reason_two_apps_title) to stringResource(body, who)
        }

        is NoDataReason.GaveBack -> {
            if (reason.progress.midway) {
                stringResource(R.string.reason_moving_title) to stringResource(R.string.reason_moving_body)
            } else {
                stringResource(R.string.reason_gave_back_title) to stringResource(R.string.reason_gave_back_body)
            }
        }

        NoDataReason.ScanNeeded -> {
            stringResource(R.string.reason_scan_title) to stringResource(R.string.reason_scan_body)
        }

        NoDataReason.PairAgain -> {
            stringResource(R.string.reason_pair_again_title) to stringResource(R.string.reason_pair_again_body)
        }

        is NoDataReason.SensorEnded -> {
            stringResource(R.string.reason_ended_title) to
                stringResource(
                    when (reason.renew) {
                        SensorRenew.HERE -> {
                            R.string.reason_ended_body
                        }

                        SensorRenew.LIBRE_APP -> {
                            if (reason.move) R.string.reason_ended_body_libre_move else R.string.reason_ended_body_libre
                        }

                        SensorRenew.DEXCOM_APP -> {
                            R.string.reason_ended_body_dexcom
                        }

                        SensorRenew.JUGGLUCO -> {
                            R.string.reason_ended_body_juggluco
                        }

                        SensorRenew.ITS_APP -> {
                            R.string.reason_ended_body_uploader
                        }

                        SensorRenew.PUMP -> {
                            R.string.reason_ended_body_pump
                        }
                    },
                )
        }

        is NoDataReason.ClockBehind -> {
            stringResource(R.string.reason_clock_title) to stringResource(R.string.reason_clock_body, spanText(reason.ahead.toMinutes()))
        }

        is NoDataReason.WarmingUp -> {
            stringResource(R.string.reason_warmup_title) to stringResource(R.string.reason_warmup_body, clockTime(reason.readyAt))
        }

        NoDataReason.LinkRevoked -> {
            stringResource(R.string.reason_revoked_title) to stringResource(R.string.reason_revoked_body)
        }

        is NoDataReason.UpdateToFollow -> {
            val name = reason.wearer
            when {
                reason.update == LinkUpdate.ThisApp && name != null -> {
                    stringResource(DsR.string.ds_update_sukrara) to stringResource(R.string.reason_update_body, name)
                }

                reason.update == LinkUpdate.ThisApp -> {
                    stringResource(DsR.string.ds_update_sukrara) to stringResource(R.string.reason_update_body_unnamed)
                }

                name != null -> {
                    stringResource(R.string.reason_update_wearer_title, name) to stringResource(R.string.reason_update_wearer_body)
                }

                else -> {
                    stringResource(R.string.reason_update_wearer_title_unnamed) to stringResource(R.string.reason_update_wearer_body)
                }
            }
        }

        is NoDataReason.WearerSourceQuiet -> {
            val r =
                wearerSourceReason(
                    reason.source,
                    sinceTime(reason.heardAt, now),
                    reason.source.until?.let(::clockTime),
                )
            r.title to r.body
        }

        is NoDataReason.WearerSilent -> {
            stringResource(R.string.reason_wearer_silent_title) to
                (
                    reason.since?.let { stringResource(R.string.reason_wearer_silent_body, agoText(it, now)) }
                        ?: stringResource(R.string.reason_wearer_silent_never)
                )
        }

        is NoDataReason.NotConnected -> {
            if (reason.kind == SourceKind.Nightscout) {
                stringResource(R.string.reason_no_site_title) to stringResource(R.string.reason_no_site_body)
            } else {
                val service =
                    when (reason.kind) {
                        SourceKind.DexcomShare -> "Dexcom Share"
                        SourceKind.MiniMed -> "CareLink"
                        else -> "LibreLinkUp"
                    }
                stringResource(R.string.reason_not_signed_in_title, service) to stringResource(R.string.reason_not_signed_in_body)
            }
        }

        // Dexcom Share: the words of Settings › Source
        is NoDataReason.SourceTrouble if reason.kind == SourceKind.DexcomShare -> {
            stringResource(R.string.reason_dexcom_title) to
                onlineHealthText(
                    OnlineHealth.entries.firstOrNull { it.problem == reason.problem } ?: OnlineHealth.NoNewReadings,
                    reason.since,
                    now,
                    "Dexcom Share",
                    SourceKind.DexcomShare,
                )
        }

        is NoDataReason.SourceTrouble -> {
            val llu = reason.kind == SourceKind.LibreLinkUp
            // LibreView's maintenance: what is happening and until when, never as an error (docs/45)
            val title =
                if (reason.waitOnly) {
                    maintenanceTitle(reason.until?.let(::clockTime))
                } else {
                    stringResource(if (llu) R.string.reason_llu_title else R.string.reason_site_title)
                }
            title to
                when (reason.problem) {
                    SourceProblem.SignedOut -> {
                        stringResource(if (llu) DsR.string.ds_online_llu_signed_out else DsR.string.ds_online_signed_out)
                    }

                    SourceProblem.Offline -> {
                        stringResource(DsR.string.ds_online_offline)
                    }

                    SourceProblem.Unreachable -> {
                        stringResource(if (llu) DsR.string.ds_online_llu_unreachable else R.string.reason_site_unreachable)
                    }

                    SourceProblem.RateLimited -> {
                        stringResource(if (llu) DsR.string.ds_online_llu_rate_limited else DsR.string.ds_online_rate_limited)
                    }

                    SourceProblem.NoNewReadings -> {
                        reason.since?.let {
                            stringResource(if (llu) DsR.string.ds_online_llu_no_new else DsR.string.ds_online_no_new, agoText(it, now))
                        } ?: stringResource(if (llu) DsR.string.ds_online_llu_no_glucose else DsR.string.ds_online_no_glucose)
                    }

                    SourceProblem.ActionNeeded -> {
                        stringResource(if (llu) DsR.string.ds_online_llu_terms else DsR.string.ds_online_carelink_whose)
                    }

                    SourceProblem.NotShared -> {
                        stringResource(DsR.string.ds_online_llu_not_shared)
                    }

                    SourceProblem.Stopped -> {
                        stringResource(DsR.string.ds_online_llu_stopped)
                    }

                    SourceProblem.Maintenance -> {
                        stringResource(R.string.reason_maintenance_body)
                    }

                    // MiniMed's notification channel: worded by MiniMedSilent with its times; these only before its page
                    SourceProblem.NotificationAccess -> {
                        stringResource(DsR.string.ds_minimed_access)
                    }

                    SourceProblem.PumpOutOfRange -> {
                        stringResource(DsR.string.ds_minimed_out_of_range)
                    }

                    SourceProblem.PumpAppQuiet -> {
                        stringResource(DsR.string.ds_minimed_quiet_never)
                    }

                    SourceProblem.PumpAppChanged -> {
                        stringResource(DsR.string.ds_minimed_not_recognised_now)
                    }

                    // the Dexcom app's notification: worded by DexcomQuiet; these only before its page
                    SourceProblem.DexcomAccess, SourceProblem.DexcomMissing, SourceProblem.DexcomQuiet,
                    SourceProblem.DexcomChanged, SourceProblem.DexcomSame, SourceProblem.DexcomOld, SourceProblem.DexcomUnsure,
                    -> {
                        stringResource(R.string.reason_no_readings_never)
                    }
                }
        }

        is NoDataReason.DexcomQuiet -> {
            val d = reason.dexcom
            stringResource(if (reason.valueShown) R.string.reason_dexcom_app_waits else R.string.reason_dexcom_app_title) to
                dexcomStateText(
                    d.health,
                    d.app,
                    d.setting,
                    since = d.since?.let(::clockTime),
                    shows = d.shows,
                    showsSince = d.shows?.takeIf { it.lasts(now) }?.let { clockTime(it.at) },
                    repeats = d.repeats,
                    here = d.here,
                ).orEmpty()
        }

        is NoDataReason.PossibleLow -> {
            val shows = undatedText(reason.low.number)
            val title = if (reason.low.kind == "very_low") R.string.reason_possible_very_low else R.string.reason_possible_low
            val since = clockTime(reason.low.number.at)
            stringResource(title) to
                when {
                    reason.low.still && reason.theirs -> {
                        stringResource(R.string.reason_possible_low_theirs_still, shows, since)
                    }

                    reason.low.still -> {
                        val app = reason.app ?: stringResource(DsR.string.ds_flow_dexcom_app)
                        stringResource(DsR.string.ds_dexcom_still, app, shows, since)
                    }

                    reason.theirs -> {
                        stringResource(R.string.reason_possible_low_theirs, shows)
                    }

                    else -> {
                        dexcomStateText(DexcomHealth.Waiting, reason.app, shows = reason.low.number, low = true).orEmpty()
                    }
                }
        }

        is NoDataReason.MiniMedSilent -> {
            val m = reason.miniMed
            stringResource(R.string.reason_minimed_title) to
                miniMedStateText(
                    m.channel,
                    since = m.since?.let(::clockTime),
                    lastPost = m.lastPost?.let(::clockTime),
                    message = m.message,
                    messageKind = m.messageKind,
                    messageLang = m.messageLang,
                    version = m.version,
                )
        }

        is NoDataReason.PhoneAppSilent -> {
            when (reason.problem) {
                PhoneAppProblem.Missing -> {
                    stringResource(R.string.reason_juggluco_missing_title) to stringResource(R.string.reason_juggluco_missing_body)
                }

                PhoneAppProblem.Unreachable -> {
                    stringResource(R.string.reason_juggluco_title) to stringResource(R.string.reason_juggluco_unreachable)
                }

                PhoneAppProblem.Refused -> {
                    stringResource(R.string.reason_juggluco_title) to stringResource(R.string.reason_juggluco_refused)
                }

                null -> {
                    stringResource(R.string.reason_juggluco_title) to
                        (
                            reason.since?.let { stringResource(R.string.reason_juggluco_silent_body, agoText(it, now)) }
                                ?: stringResource(R.string.reason_juggluco_silent_never)
                        )
                }
            }
        }

        is NoDataReason.NoReadings -> {
            stringResource(R.string.reason_no_readings_title) to
                (
                    reason.since?.let { stringResource(R.string.reason_no_readings_body, agoText(it, now)) }
                        ?: stringResource(R.string.reason_no_readings_never)
                )
        }
    }

/**
 * A reason's quiet second way out: the other app keeps the sensor (two apps on one sensor: the Libre app's page, or
 * Settings › Source for Juggluco and an unknown app), or *Take it back* (the way back to the Libre app).
 */
internal fun secondAction(reason: NoDataReason): Pair<Int, HomeAction>? =
    when (reason) {
        is NoDataReason.UsedByAnotherApp -> {
            when (reason.conflict?.other) {
                OtherReader.LibreApp -> R.string.reason_two_apps_move to HomeAction.MoveToLibreApp
                OtherReader.Juggluco -> R.string.reason_two_apps_juggluco to HomeAction.OpenSource
                else -> R.string.reason_two_apps_other to HomeAction.OpenSource
            }
        }

        is NoDataReason.GaveBack -> {
            R.string.reason_take_back to HomeAction.TakeSensorBack
        }

        // MiniMed isn't posting: its own notification settings (the status notification may be off)
        is NoDataReason.MiniMedSilent -> {
            (R.string.reason_minimed_notifications to HomeAction.MiniMedNotifications).takeIf {
                reason.miniMed.channel == MiniMedChannelState.NotPosting
            }
        }

        // Quick Glance is off, or nothing shows: that app's own notification settings
        is NoDataReason.DexcomQuiet -> {
            (DsR.string.ds_dexcom_notifications to HomeAction.DexcomNotifications).takeIf {
                reason.dexcom.health == DexcomHealth.QuickGlanceOff || reason.dexcom.health == DexcomHealth.NotPosting
            }
        }

        // the low is in the Dexcom app on this phone
        is NoDataReason.PossibleLow -> {
            (DsR.string.ds_dexcom_open_app to HomeAction.OpenDexcom).takeIf { !reason.theirs && !reason.low.quiet }
        }

        else -> {
            null
        }
    }

@Composable
private fun actionLabel(reason: NoDataReason): String {
    if (reason is NoDataReason.PossibleLow && reason.low.quiet) return stringResource(DsR.string.ds_dexcom_open_app)
    if (reason is NoDataReason.PossibleLow) {
        val words = CardWords.of(LocalResources.current).durations
        return stringResource(R.string.reason_possible_low_mute, Durations.text(reason.low.muteMin.toLong(), words))
    }
    return stringResource(
        when (reason) {
            NoDataReason.SetupIncomplete -> {
                R.string.reason_setup_action
            }

            is NoDataReason.NoSensorYet -> {
                if (reason.follower) R.string.reason_no_wearer_action else R.string.reason_no_sensor_action
            }

            NoDataReason.BluetoothOff -> {
                R.string.reason_bluetooth_action
            }

            NoDataReason.MonitoringStopped -> {
                R.string.reason_stopped_action
            }

            is NoDataReason.UsedByAnotherApp -> {
                R.string.reason_two_apps_keep
            }

            is NoDataReason.GaveBack -> {
                if (reason.progress.midway) R.string.reason_moving_action else R.string.reason_gave_back_see
            }

            NoDataReason.ScanNeeded -> {
                R.string.reason_scan_action
            }

            NoDataReason.PairAgain -> {
                R.string.reason_pair_again_action
            }

            is NoDataReason.ClockBehind -> {
                R.string.reason_clock_action
            }

            is NoDataReason.SensorEnded -> {
                when (reason.renew) {
                    SensorRenew.HERE -> {
                        R.string.reason_ended_action
                    }

                    SensorRenew.ITS_APP -> {
                        R.string.reason_sensor_action
                    }

                    else -> {
                        when (reason.app) {
                            SensorApp.MiniMedMobile -> R.string.reason_minimed_open
                            SensorApp.Libre -> R.string.reason_ended_open_libre
                            SensorApp.Dexcom -> R.string.reason_ended_open_dexcom
                            SensorApp.Juggluco -> R.string.reason_ended_open_juggluco
                            null -> R.string.reason_site_action
                        }
                    }
                }
            }

            NoDataReason.LinkRevoked -> {
                R.string.reason_revoked_action
            }

            is NoDataReason.NotConnected -> {
                if (reason.kind == SourceKind.Nightscout) R.string.reason_site_action else R.string.reason_sign_in_action
            }

            is NoDataReason.PhoneAppSilent -> {
                R.string.reason_site_action
            }

            is NoDataReason.MiniMedSilent -> {
                when (reason.miniMed.channel) {
                    MiniMedChannelState.AccessNeeded -> R.string.reason_minimed_allow
                    MiniMedChannelState.NotPosting -> R.string.reason_minimed_open
                    else -> R.string.reason_site_action
                }
            }

            is NoDataReason.DexcomQuiet -> {
                when (reason.action) {
                    HomeAction.DexcomAccess -> R.string.reason_minimed_allow
                    HomeAction.OpenDexcom -> DsR.string.ds_dexcom_open_app
                    else -> R.string.reason_site_action
                }
            }

            is NoDataReason.UpdateToFollow -> {
                DsR.string.ds_update
            }

            is NoDataReason.SourceTrouble -> {
                when (reason.problem) {
                    SourceProblem.SignedOut -> DsR.string.ds_online_sign_in
                    SourceProblem.Maintenance -> R.string.reason_maintenance_action
                    else -> R.string.reason_site_action
                }
            }

            else -> {
                R.string.reason_no_readings_action
            }
        },
    )
}

/** A low nobody can date, or an old one the Dexcom app still shows: said as a warning, with its *Mute* and where to look. */
@Composable
private fun lowBanner(
    low: NoDataReason.PossibleLow,
    now: Instant,
    callbacks: HomeCallbacks,
): Banner {
    val (title, text) = reasonText(low, now)
    return Banner(
        "possible-low",
        DsR.drawable.ds_ic_warning,
        title,
        text.toString(),
        actionLabel(low),
        {
            when (val action = low.action) {
                is HomeAction.MuteLow -> callbacks.onAlert(HomeAlertAction.MuteSide(action.kind, action.minutes))
                null -> Unit
                else -> callbacks.onAction(action)
            }
        },
        null,
        NoticeTone.Error,
        secondary = secondAction(low)?.let { (label, action) -> stringResource(label) to { callbacks.onAction(action) } },
    )
}

/** The one banner for [state] (or null), with its texts and exits. */
@Composable
private fun banner(
    state: HomeUiState,
    callbacks: HomeCallbacks,
    onDismiss: (BannerKind) -> Unit,
    /** *Hide warning* on a silenced alert channel (the screen confirms it: haptic and snackbar with Undo). */
    onHideQuietWarning: () -> Unit = {},
    /** *Turn on* on the updates suggestion (the screen confirms it: haptic and snackbar). */
    onTurnOnUpdates: () -> Unit = {},
    /** *Turn on* on the Garmin tip (the screen confirms it the same way). */
    onTurnOnGarmin: () -> Unit = {},
): Banner? {
    val kind = state.banner ?: return null
    val dismiss: (() -> Unit)? =
        if (kind.safety) {
            null
        } else {
            {
                callbacks.onDismiss(kind)
                onDismiss(kind)
            }
        }

    fun open(action: HomeAction): () -> Unit = { callbacks.onAction(action) }
    // safety: alerts or readings may not work; a warning: the person has to act (Android blocks something, LibreView
    // lacks glucose); the rest are tips
    val severity =
        when (kind) {
            BannerKind.ChoosePump,
            BannerKind.TapsBlocked,
            BannerKind.FeatureBlocked,
            BannerKind.LibreAppStopped,
            BannerKind.ClinicUploadBehind,
            BannerKind.GarminUpdate,
            BannerKind.SharingUpdate,
            -> NoticeTone.Warning

            else -> if (kind.safety) NoticeTone.Error else NoticeTone.Info
        }
    return when (kind) {
        BannerKind.MonitoringStopped -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_warning,
                stringResource(R.string.reason_stopped_title),
                stringResource(R.string.reason_stopped_body),
                stringResource(R.string.reason_stopped_action),
                open(HomeAction.ResumeMonitoring),
                null,
                severity,
            )
        }

        BannerKind.AlertsUnreliable -> {
            val problem = state.firstProblem ?: return null
            // a failed alert step has no Android screen to open: its way out is the report (it goes when the step works)
            val delivery = problem == AlertRequirement.AlertShown || problem == AlertRequirement.AlertDelivery
            Banner(
                kind.name,
                DsR.drawable.ds_ic_warning,
                stringResource(R.string.banner_alerts_title),
                requirementText(problem),
                stringResource(if (delivery) DsR.string.ds_report_problem_action else R.string.banner_alerts_action),
                when (problem) {
                    AlertRequirement.AlertShown, AlertRequirement.AlertDelivery -> open(HomeAction.ReportProblem)

                    // the person answers it on the reliability page (Android hides the setting from apps)
                    AlertRequirement.SoundWhenUnlocked -> open(HomeAction.OpenAlertReliability)

                    else -> ({ callbacks.onFix(problem) })
                },
                null,
                severity,
                // a silenced category may be on purpose (another device beside the person rings): hide it for that
                secondary =
                    if (problem == AlertRequirement.AlertChannel) {
                        stringResource(R.string.banner_alerts_hide) to onHideQuietWarning
                    } else {
                        null
                    },
            )
        }

        BannerKind.NotSaving -> {
            val full = state.unsaved != StorageTrouble.Failing
            Banner(
                kind.name,
                DsR.drawable.ds_ic_warning,
                stringResource(if (full) R.string.banner_full_title else R.string.banner_not_saving_title),
                stringResource(if (full) R.string.banner_full_text else R.string.banner_not_saving_text),
                stringResource(R.string.banner_full_action),
                open(HomeAction.FreeUpSpace),
                null,
                severity,
            )
        }

        BannerKind.DataProblem -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_error,
                stringResource(R.string.banner_data_title),
                pluralStringResource(R.plurals.banner_data_text, state.dataProblems.size, state.dataProblems.size),
                stringResource(R.string.banner_data_action),
                callbacks.onOpenDataProblems,
                null,
                severity,
            )
        }

        BannerKind.TapsBlocked -> {
            val taps = state.blockedTaps
            val haptics = rememberHaptics()
            val (title, text) =
                when {
                    taps.pen && taps.sensor -> R.string.banner_taps_both_title to R.string.banner_taps_both_text
                    taps.sensor -> R.string.banner_taps_sensor_title to R.string.banner_taps_sensor_text
                    else -> R.string.banner_taps_pen_title to R.string.banner_taps_pen_text
                }
            Banner(
                kind.name,
                DsR.drawable.ds_ic_warning,
                stringResource(title),
                stringResource(text),
                stringResource(R.string.banner_taps_allow),
                {
                    haptics.confirm()
                    callbacks.onAction(HomeAction.AllowTaps)
                },
                null,
                severity,
                secondary = stringResource(R.string.banner_taps_turn_off) to open(HomeAction.TurnOffTaps(taps)),
            )
        }

        // the taps banner's shape: Allow in front, Turn off beside it; a feature without a switch closes instead
        BannerKind.FeatureBlocked -> {
            val feature = state.blockedFeature ?: return null
            val haptics = rememberHaptics()
            Banner(
                "${kind.name}:${feature.name}",
                DsR.drawable.ds_ic_warning,
                stringResource(feature.titleRes()),
                stringResource(feature.textRes()),
                stringResource(DsR.string.ds_blocked_allow),
                {
                    haptics.confirm()
                    callbacks.onAllowFeature(feature)
                },
                dismiss.takeUnless { feature.canTurnOff },
                severity,
                secondary =
                    if (feature.canTurnOff) {
                        stringResource(DsR.string.ds_blocked_turn_off) to {
                            haptics.toggle(false)
                            callbacks.onTurnOffFeature(feature)
                        }
                    } else {
                        null
                    },
            )
        }

        // Sukrara's LibreView sign-in beside the Libre app stopped its upload: Fix opens the LibreView page (what to do)
        BannerKind.LibreAppStopped -> {
            val at = state.libreAppStopped ?: return null
            Banner(
                "${kind.name}:${at.epochSecond}",
                R.drawable.home_ic_cloud_off,
                stringResource(R.string.banner_libre_app_stopped_title),
                stringResource(R.string.banner_libre_app_stopped_text),
                stringResource(R.string.banner_alerts_action),
                open(HomeAction.OpenClinicUpload),
                dismiss,
                severity,
            )
        }

        // the treatment list's "upload stopped" cloud: Fix opens the LibreView page, which says why
        BannerKind.ClinicUploadBehind -> {
            val since = state.clinicBehind ?: return null
            Banner(
                "${kind.name}:${since.epochSecond}",
                R.drawable.home_ic_cloud_off,
                stringResource(R.string.banner_lv_behind_title),
                stringResource(R.string.banner_lv_behind_text, sinceTime(since, state.now)),
                stringResource(R.string.banner_alerts_action),
                open(HomeAction.OpenClinicUpload),
                dismiss,
                severity,
            )
        }

        BannerKind.RestartSystemUi -> {
            val updated = state.systemUiUpdated
            Banner(
                kind.name,
                DsR.drawable.ds_ic_info,
                stringResource(R.string.banner_systemui_title),
                stringResource(if (updated) R.string.banner_systemui_text_updated else R.string.banner_systemui_text),
                stringResource(R.string.banner_systemui_action),
                open(HomeAction.RestartSystemUi),
                dismiss,
                severity,
            )
        }

        BannerKind.FinishSetup -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_info,
                stringResource(R.string.banner_setup_title),
                stringResource(R.string.banner_setup_text, state.nextSetupStep.orEmpty()),
                stringResource(R.string.banner_setup_action),
                open(HomeAction.OpenSetup),
                dismiss,
                severity,
            )
        }

        // opt-in (F-Droid's rule): two equal pills; Not now closes it like any tip (Undo, Show closed tips)
        BannerKind.TurnOnUpdates -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_update,
                stringResource(R.string.banner_updates_title),
                stringResource(R.string.banner_updates_text),
                null,
                {},
                null,
                severity,
                choices =
                    listOf(
                        BannerChoice(stringResource(R.string.banner_updates_turn_on), null, onTurnOnUpdates),
                        BannerChoice(stringResource(R.string.banner_updates_not_now), null, dismiss ?: {}),
                    ),
            )
        }

        // the designsystem's update notice, the Garmin page's own copy; no close: it ends by itself
        BannerKind.GarminUpdate -> {
            val tip = state.garminUpdate ?: return null
            updateBanner(stringResource(tip.name), tip.watch, tip.newer) {
                callbacks.onAction(HomeAction.UpdateGarmin(tip.app, tip.newer))
            }
        }

        // Settings › Sharing's own notice; no close: it ends by itself
        BannerKind.SharingUpdate -> {
            val tip = state.sharingUpdate ?: return null
            sharingUpdateBanner(tip.newer, tip.invitee) { callbacks.onAction(HomeAction.UpdateSukrara) }
        }

        // one tap turns sending on (the tip leaves, the snackbar says where it changes); the close is remembered per app
        BannerKind.GarminOff -> {
            val tip = state.garminTip ?: return null
            Banner(
                kind.name,
                DsR.drawable.ds_ic_watch,
                stringResource(R.string.banner_garmin_title),
                tip.name?.let { stringResource(R.string.banner_garmin_text_one, stringResource(it), tip.watch) }
                    ?: stringResource(R.string.banner_garmin_text_many, tip.watch),
                stringResource(R.string.banner_garmin_turn_on),
                onTurnOnGarmin,
                dismiss,
                severity,
            )
        }

        // the main metric lacks readings and the source's history is elsewhere: *Bring back* starts it (or opens its
        // steps) and the tip goes for good; close remembers it the same way (Undo)
        BannerKind.BringBackHistory -> {
            val place = state.historyPlace ?: return null
            Banner(
                kind.name,
                DsR.drawable.ds_ic_download,
                if (place == HistoryPlace.CareLink) {
                    stringResource(R.string.banner_history_title_carelink)
                } else {
                    stringResource(R.string.banner_history_title, place.service)
                },
                stringResource(R.string.banner_history_text, place.service),
                stringResource(R.string.banner_history_action),
                {
                    callbacks.onDismiss(kind)
                    callbacks.onAction(HomeAction.BringBackHistory)
                },
                dismiss,
                severity,
            )
        }

        // #303: the card guide, a day after the install; *See examples* opens it and the tip goes for good
        BannerKind.StoppedOnce -> {
            val crash = state.crash ?: return null
            Banner(
                kind.name,
                DsR.drawable.ds_ic_bug_report,
                stringResource(R.string.banner_crash_title, ClockText.time(crash.at.epochSecond)),
                stringResource(R.string.banner_crash_text, ClockText.time(crash.since.epochSecond)),
                stringResource(DsR.string.ds_report_problem_action),
                {
                    callbacks.onDismiss(kind)
                    callbacks.onAction(HomeAction.ReportCrash)
                },
                dismiss,
                severity,
            )
        }

        BannerKind.LearnTheCard -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_menu_book,
                stringResource(DsR.string.ds_guide_title),
                stringResource(DsR.string.ds_guide_tip),
                stringResource(R.string.banner_guide_action),
                {
                    callbacks.onDismiss(kind)
                    callbacks.onAction(HomeAction.OpenGuide)
                },
                dismiss,
                severity,
            )
        }

        BannerKind.NotBackedUp -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_info,
                stringResource(R.string.banner_backup_title),
                stringResource(R.string.banner_backup_text),
                stringResource(R.string.banner_backup_action),
                open(HomeAction.OpenBackup),
                dismiss,
                severity,
            )
        }

        // the launcher can't place it from the app: where to find it by hand (Close is the way out)
        BannerKind.AddWidget -> {
            val pinnable = state.widgetPinnable
            Banner(
                kind.name,
                DsR.drawable.ds_ic_info,
                stringResource(R.string.banner_widget_title),
                stringResource(if (pinnable) R.string.banner_widget_text else R.string.banner_widget_manual),
                if (pinnable) stringResource(R.string.banner_widget_action) else null,
                open(HomeAction.AddWidget),
                dismiss,
                severity,
            )
        }

        // no close: it ends once a pump, or *No pump*, is chosen
        BannerKind.ChoosePump -> {
            val pump = state.choosePump?.pump
            Banner(
                kind.name,
                DsR.drawable.ds_ic_dia_pump,
                stringResource(R.string.banner_pump_title),
                if (pump == null) {
                    stringResource(R.string.banner_pump_text)
                } else {
                    stringResource(R.string.banner_pump_text_read, stringResource(pump.nameRes))
                },
                stringResource(DsR.string.ds_choose_pump),
                open(HomeAction.OpenChoosePump),
                null,
                severity,
            )
        }

        // a pump linked after setup, Alert sources not answered: *Choose* opens its page (SPEC §2)
        BannerKind.AlertSources -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_dia_pump,
                stringResource(R.string.banner_rings_title),
                stringResource(R.string.banner_rings_text),
                stringResource(R.string.banner_rings_action),
                open(HomeAction.OpenAlertSources),
                dismiss,
                severity,
            )
        }

        // CareLink alone while MiniMed Mobile is here: *Set up* reads its notification too (the step allows the access)
        BannerKind.ReadMiniMedMobile -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_notifications,
                stringResource(R.string.banner_minimed_title),
                stringResource(R.string.banner_minimed_text),
                stringResource(R.string.banner_minimed_action),
                open(HomeAction.ReadMiniMedMobile),
                dismiss,
                severity,
            )
        }

        // #268: the lowest tip; *Move to Sukrara* opens the new-sensor flow, whose takeover gate asks first
        BannerKind.MoveToSukrara -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_dia_sensor,
                stringResource(R.string.banner_move_title),
                stringResource(R.string.banner_move_text),
                stringResource(R.string.banner_move_action),
                open(HomeAction.PairSensor),
                dismiss,
                severity,
            )
        }

        // either service is the clinic's copy: one pill each, with the service's own icon
        BannerKind.ShareWithClinic -> {
            Banner(
                kind.name,
                DsR.drawable.ds_ic_cloud_upload,
                stringResource(R.string.banner_clinic_title),
                stringResource(R.string.banner_clinic_text),
                null,
                {},
                dismiss,
                severity,
                choices =
                    listOf(
                        BannerChoice(
                            stringResource(R.string.banner_clinic_libreview),
                            Service.LibreView,
                            open(HomeAction.OpenClinicUpload),
                        ),
                        BannerChoice(
                            stringResource(R.string.banner_clinic_tidepool),
                            Service.Tidepool,
                            open(HomeAction.OpenTidepool),
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun requirementText(requirement: AlertRequirement): String =
    stringResource(
        when (requirement) {
            AlertRequirement.AlertShown -> R.string.req_shown

            AlertRequirement.AlertDelivery -> R.string.req_delivery

            AlertRequirement.Notifications -> R.string.req_notifications

            AlertRequirement.FullScreenIntent -> R.string.req_full_screen

            AlertRequirement.ExactAlarm -> R.string.req_exact_alarm

            AlertRequirement.BatteryExemption -> R.string.req_battery

            AlertRequirement.AlertChannel -> R.string.req_channel

            // never missing (a choice, not a fault); DndLine says when a mode holds alerts back
            AlertRequirement.DoNotDisturb -> DsR.string.ds_dnd_respected

            AlertRequirement.SoundWhenUnlocked -> R.string.req_unlocked

            AlertRequirement.Bluetooth -> R.string.req_bluetooth
        },
    )

/**
 * Home's *Mute alerts* control (anyone with a role: alerts ring on this phone): an outlined *Mute alerts* button that
 * opens the lengths ([onChange]) while alerts ring; while Mute alerts is on, its state counting down with *Unmute* and
 * *Change time* ([MuteAllState]), in the neutral secondary colours, never red.
 */
@Composable
private fun MuteControl(
    state: HomeUiState,
    onAlert: (HomeAlertAction) -> Unit,
    onChange: () -> Unit,
) {
    if (state.glucose.spec == null) return
    Swap(state.mutedUntil != null, modifier = Modifier.padding(horizontal = 16.dp)) { muted ->
        if (muted) {
            MuteAllState(state.glucose.alerts, state.now, onUnmute = { onAlert(HomeAlertAction.UnmuteAll) }, onChange = onChange)
        } else {
            OutlinedButton(onClick = onChange, modifier = Modifier.fillMaxWidth().testTag("mute-alerts")) {
                Icon(
                    painterResource(DsR.drawable.ds_ic_notifications_off),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp).size(18.dp),
                )
                Text(stringResource(R.string.home_mute_alerts))
            }
        }
    }
}

/**
 * While a Do Not Disturb mode keeps some or all alerts from making a sound (#184): "Do Not Disturb is on: alerts make no
 * sound" under the card, in the neutral colours (the person's mode, not a fault), with *Change*, which opens Settings ›
 * Alert reliability (its *Do Not Disturb* item lets Sukrara through, or not). It goes when the mode ends or lets the
 * alerts through. TalkBack reads the line, then *Change* as its button.
 */
@Composable
private fun DndLine(
    state: HomeUiState,
    onAction: (HomeAction) -> Unit,
) {
    val held =
        state.readiness
            ?.dnd
            ?.heldNow
            ?.takeIf { state.glucose.spec != null && it != DndStatus.Held.None }
    // the last line shown stays while it hides (a plain holder: no state written during composition)
    val last = remember { arrayOf(DndStatus.Held.All) }
    if (held != null) last[0] = held
    val shown = last[0]
    Reveal(held != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("dnd-held"), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(DsR.drawable.ds_ic_notifications_off),
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp).size(18.dp),
            )
            Text(
                stringResource(if (shown == DndStatus.Held.Some) R.string.home_dnd_held_some else R.string.home_dnd_held_all),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            val label = stringResource(R.string.home_dnd_change_label)
            TextButton(
                onClick = { onAction(HomeAction.OpenAlertReliability) },
                modifier = Modifier.semantics { contentDescription = label },
            ) { Text(stringResource(R.string.home_dnd_change)) }
        }
    }
}

/**
 * While the night alerts apply (#38): "Night alerts until 7:00" under the card with *Change*, which opens Settings ›
 * Alerts › Night alerts (its switch and hours are the ways to change or leave it). Nothing in the day.
 */
@Composable
private fun NightLine(
    state: HomeUiState,
    onAction: (HomeAction) -> Unit,
) {
    val until =
        state.glucose.alerts.nightUntil
            ?.takeIf { state.glucose.spec != null }
    Reveal(until != null) {
        val words = rememberAlertWords()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("night-alerts"), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(DsR.drawable.ds_ic_bedtime),
                contentDescription = null,
                modifier = Modifier.padding(end = 8.dp).size(18.dp),
            )
            Text(
                until?.let { u -> MuteText.night(u.epochSecond, words) { clockTime(Instant.ofEpochSecond(it)) } }.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onAction(HomeAction.OpenNightAlerts) }) { Text(stringResource(R.string.home_night_change)) }
        }
    }
}

/**
 * The quiet states the card's pill doesn't show (the other side, a fast-change alert, reminders slowed down), one chip
 * each with its line counting down; a tap opens that side's ways out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuietChips(
    quiet: List<AlertQuietSide>,
    now: Instant,
    onOpen: (QuietTarget) -> Unit,
) {
    val words = rememberAlertWords()
    Reveal(quiet.isNotEmpty()) {
        FlowRow(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (q in quiet) {
                val line = MuteText.side(q, now, words) ?: continue
                val side = QuietExits.side(q) ?: continue
                AssistChip(
                    onClick = { onOpen(QuietTarget(side)) },
                    label = { Text(line) },
                    leadingIcon = {
                        Icon(
                            painterResource(DsR.drawable.ds_ic_notifications_off),
                            contentDescription = null,
                            modifier = Modifier.size(AssistChipDefaults.IconSize),
                        )
                    },
                )
            }
        }
    }
}

/**
 * Mute alerts' lengths: THE number input with the schema's spec ("For 30 min" … "For 8 h", "Until you turn it off",
 * Custom), worded by [MuteText]; [onChoose] gets the minutes (null = until turned off).
 */
@Composable
private fun MuteAllDialog(
    onClose: () -> Unit,
    onChoose: (Int?) -> Unit,
) {
    val words = rememberAlertWords()
    val spec = SettingsSpec.MUTE_ALL
    NumberDialog(
        stringResource(R.string.home_mute_alerts),
        NumberInput(spec),
        spec.default,
        { m -> MuteText.line(if (m <= 0.0) MuteLine.ChoiceForever else MuteLine.Choice(m.roundToInt()), words) },
        onClose,
    ) { m -> onChoose(if (m <= 0.0) null else m.roundToInt()) }
}

/**
 * The last 24 h of entries (#207, docs/37): each a [TreatmentRow] (tap edits or opens a pen's doses, long press opens
 * *Edit* / *Delete*, swipe deletes, *Undo* on the snackbar), newest first; *See all* opens the Treatments page with
 * the last 31 days. Shown while there is anything to list or to see there.
 */
@Composable
private fun Treatments(
    state: HomeUiState,
    openClinicUpload: () -> Unit,
    openPen: (Treatment) -> Unit,
    onEdit: (Treatment) -> Unit,
    onRetry: (Treatment) -> Unit,
    penRead: PenRead? = null,
    openPenPage: (String) -> Unit = {},
    openAll: () -> Unit = {},
    onDelete: (Treatment) -> Unit,
) {
    val treatments = state.treatments
    val listed = state.listRows()
    var pumpSheet by remember { mutableStateOf<ListRow?>(null) }
    val now = state.now
    val resources = LocalContext.current.resources
    val words = remember(resources) { CardWords.of(resources) }
    val stale = penRead?.takeIf { now.epochSecond - it.at > PEN_STALE_S }
    val older = state.chartTreatments.any { it.at <= now }
    Reveal(listed.isNotEmpty() || stale != null || older) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.home_treatments),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = openAll) { Text(stringResource(R.string.home_treatments_see_all)) }
        }
        // the pen hasn't been read for a day: a quiet reminder where the doses are, opening that pen
        if (stale != null) {
            val ago = TreatmentMarks.duration(now.epochSecond - stale.at, words)
            TextButton(onClick = { openPenPage(stale.serial) }, modifier = Modifier.padding(start = 4.dp)) {
                Text(stringResource(R.string.home_pen_read_ago, ago), style = MaterialTheme.typography.labelLarge)
            }
        }
        Reveal(listed.isEmpty()) {
            Text(
                stringResource(R.string.home_treatments_none_today),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        val r = LocalReducedMotion.current
        Column(Modifier.animateContentSize(Motion.defaultSpatial(r))) {
            listed.forEach { item ->
                // keyed by the entry: a row's state stays with its treatment when one is added or removed above it
                key(item.key) {
                    when (item) {
                        is ListRow.Entry -> {
                            val row = item.row
                            val t = row.treatment
                            TreatmentRow(
                                row,
                                now,
                                state.config.unit,
                                state.config.arrows,
                                onOpen = {
                                    when {
                                        row.fromPen -> openPen(t)
                                        row.fromPump -> pumpSheet = item
                                        else -> onEdit(t)
                                    }
                                },
                                onDelete = { onDelete(t) },
                                onOpenUpload = openClinicUpload,
                                onRetry = { onRetry(t) },
                            )
                        }

                        is ListRow.Pile -> {
                            PumpPileRow(item.pile, now, onOpen = { pumpSheet = item })
                        }

                        is ListRow.Run -> {
                            PumpRunRow(item.run, now, onOpen = { pumpSheet = item })
                        }
                    }
                }
            }
        }
    }
    pumpSheet?.let { PumpEntrySheet(it, onDismiss = { pumpSheet = null }) }
    // carbs logged, no rapid insulin near them yet, and a pen at hand: the quiet way to log it (an hour at most)
    Reveal(penRead != null && PenHints.carbsWithoutInsulin(treatments, now)) {
        Text(
            stringResource(R.string.home_pen_hint_carbs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/** The pen's passive hints on home (docs/29): when they show, from the entries alone (pure, tested). */
object PenHints {
    /** Carbs logged in the last hour with no rapid insulin within 30 min of them. */
    fun carbsWithoutInsulin(
        treatments: List<Treatment>,
        now: Instant,
    ): Boolean {
        val carbs =
            treatments
                .filter { it.kind == TreatmentKind.Carbs && !it.deleted && Duration.between(it.at, now) < Duration.ofHours(1) }
                .maxByOrNull { it.at } ?: return false
        return treatments.none {
            it.kind == TreatmentKind.RapidInsulin && !it.deleted && Duration.between(it.at, carbs.at).abs() <= Duration.ofMinutes(30)
        }
    }
}

/** *Pen read 2d ago* shows once the newest read is older than a day. */
private const val PEN_STALE_S = 24 * 3600L

/**
 * [min] minutes as the card's spoken sentence says the sensor's time left: whole days from 24 h ("13 days"), else the
 * shared duration words ("4 h 59 min", "45 min"; `Durations.text`), so home never says "In 4 hours" beside a "5 h".
 */
@Composable
private fun spanText(min: Long): String {
    if (min >= MINUTES_PER_DAY) return pluralStringResource(DsR.plurals.ds_days, (min / MINUTES_PER_DAY).toInt(), min / MINUTES_PER_DAY)
    val resources = LocalContext.current.resources
    return Durations.text(min, remember(resources) { CardWords.of(resources) }.durations)
}

private const val MINUTES_PER_DAY = 1440L

/** Room kept under a safety banner at the viewport's bottom edge. */
private val SECTION_GAP = 8.dp

/** Room kept under a safety banner where the floating button is: its 56 dp and its 16 dp margin. */
private val FAB_SPACE = 72.dp

/**
 * How far a safety banner's buttons stop from its end while the banner reaches the floating button: the button (56 dp)
 * and its margin (16 dp) and 8 dp between, less the card's margin and padding (16 + 16 dp).
 */
private val FAB_CLEARANCE = 48.dp

/** "1:24 AM" within the last 12 hours, else the date and time ("Oct 26, 11:40 PM"): when a silence began. */
@Composable
private fun sinceTime(
    t: Instant,
    now: Instant,
): String {
    if (Duration.between(t, now) < Duration.ofHours(12)) return clockTime(t)
    val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
    return DateUtils.formatDateTime(LocalContext.current, t.toEpochMilli(), flags)
}

/** The time of day in the phone's 12/24-hour setting (the renderer's one clock formatter). */
private fun clockTime(t: Instant): String = ClockText.time(t.epochSecond)
