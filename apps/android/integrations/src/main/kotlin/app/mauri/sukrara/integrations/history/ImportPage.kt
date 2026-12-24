// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.content.Context
import android.content.Intent
import android.icu.text.ListFormatter
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.designsystem.dialog.DialogButtons
import app.mauri.sukrara.designsystem.dialog.DialogRadio
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.motion.Swap
import app.mauri.sukrara.designsystem.open
import app.mauri.sukrara.designsystem.openWeb
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.version.AppBuildInfo
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.healthconnect.HcAccess
import app.mauri.sukrara.integrations.healthconnect.HcImportRow
import app.mauri.sukrara.integrations.healthconnect.HealthConnectImport
import app.mauri.sukrara.integrations.healthconnect.healthImportSummary
import app.mauri.sukrara.integrations.healthconnect.number
import app.mauri.sukrara.integrations.ui.dayWithYear
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.widget.dialog.SettingsDialog
import com.android.settingslib.spa.widget.ui.SettingsBody
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/** What Import history shows. */
data class ImportUi(
    /** Only the wearer imports: a follower's history is the wearer's, shared from their phone. */
    val wearer: Boolean,
    val state: ImportState,
    val tidepoolSignedIn: Boolean,
    val tidepoolEmail: String = "",
    /** The app's LibreView account (the one to download the file with); "" when signed out. */
    val libreViewEmail: String = "",
    /** The first day of CareLink's 90 days (now − 90 days): its file steps' *from* date. */
    val periodStart: LocalDate = LocalDate.now().minusDays(HistoryImport.RECENT.toDays()),
    /** The CareLink row: a download (MiniMed's own CareLink signed in), *Sign in to CareLink first*, or the file's steps. */
    val careLink: CareLinkAccess = CareLinkAccess.File,
    /** An open online CareLink import: how far it got (the row says *Continue*). */
    val careLinkLeft: OnlineProgress? = null,
    /** A source is chosen (setup answered): before that, Sukrara doesn't know whose glucose it shows. */
    val setUp: Boolean = true,
    /** The last import's outcome (kept after its card's *OK* and the app's restart), null before any. */
    val last: LastImport? = null,
    /** Tandem Source's row (docs/54 I6): its account's region as last chosen, else the phone's country's; null: no row. */
    val tandem: TandemRegion? = null,
    /** Health Connect's row (docs/57): what it allows and the apps on; null: not wired (tests of other rows). */
    val health: HcImportRow? = null,
) {
    val running: Boolean get() = state is ImportState.Running
}

class ImportActions(
    val importTidepool: () -> Unit = {},
    val openTidepool: () -> Unit = {},
    /** The online CareLink import: starts it, or continues an open one. */
    val importCareLink: () -> Unit = {},
    /** Settings › Source › MiniMed › CareLink: its *Sign in again*. */
    val openCareLinkSource: () -> Unit = {},
    /** LibreView's site inside Sukrara ([LibreViewDownloadActivity]): its *Download glucose data* comes straight here. */
    val openLibreView: () -> Unit = {},
    /** LibreView in the person's own browser (the file's steps, after they chose it on LibreView's page). */
    val openLibreViewBrowser: () -> Unit = {},
    /** CareLink's site (the region's), where *Reports › Data export (CSV)* is. */
    val openCareLink: () -> Unit = {},
    /** The system picker, several files at once. */
    val chooseFile: () -> Unit = {},
    /** Import history › Health Connect: what is allowed, its apps, *Import*. */
    val openHealthConnect: () -> Unit = {},
    /** Tandem's sign-in page in Sukrara for the account in [TandemRegion] (after the row's note); the download follows. */
    val signInTandem: (TandemRegion) -> Unit = {},
    val stop: () -> Unit = {},
    val dismiss: () -> Unit = {},
    /** *Report the problem*: a file's dates weren't read; gets the first one's layout ([FileDates.shape]). */
    val report: (String) -> Unit = {},
)

class ImportViewModel(
    private val importer: HistoryImporter,
    wearer: Flow<Boolean>,
    /** Tidepool signed in, and the account's email ("" unknown). */
    tidepool: Flow<Pair<Boolean, String>>,
    /** The app's LibreView account's email, null when signed out. */
    libreView: Flow<String?>,
    private val io: CoroutineDispatcher,
    careLink: Flow<CareLinkAccess> = flowOf(CareLinkAccess.File),
    careLinkLeft: Flow<OnlineProgress?> = flowOf(null),
    /** A debug build's `LIBREVIEW_WEB` fake page instead of LibreView's site (release: always null). */
    val libreViewFake: String? = null,
    /** A source is chosen ([ImportUi.setUp]). */
    setUp: Flow<Boolean> = flowOf(true),
    /** A CSV opened with Sukrara ([OpenedFile]), until this page takes it ([takeOpened]). */
    private val openedFile: MutableStateFlow<Uri?> = MutableStateFlow(null),
    /** Tandem Source's sign-in (docs/54 I6); null: no Tandem Source row. */
    private val tandem: TandemSource? = null,
    /** The phone's country: the Tandem account's region until the person picks one. */
    country: String = Locale.getDefault().country,
    /** Health Connect on this phone (docs/57); null: no row (tests). */
    private val healthConnect: HealthConnectImport? = null,
) : ViewModel() {
    /** The region of the last Tandem sign-in started (this page's life), else the phone's country's. */
    private val tandemRegion = MutableStateFlow(TandemRegion.of(country))

    /** The Tandem sign-in on its way (memory only: a process that ends under it drops it, nothing is kept). */
    private var tandemSignIn: TandemSignIn? = null

    val ui: StateFlow<ImportUi?> =
        combine(
            combine(wearer, importer.state, tidepool, libreView, setUp) { w, s, tp, lv, set -> listOf(w, s, tp, lv, set) },
            careLink,
            careLinkLeft,
            importer.lastImport,
        ) { (w, s, tp, lv, set), cl, left, last ->
            @Suppress("UNCHECKED_CAST")
            val account = tp as Pair<Boolean, String>
            val (signed, email) = account
            ImportUi(
                w as Boolean,
                s as ImportState,
                signed,
                email,
                (lv as String?).orEmpty(),
                LocalDate.now().minusDays(HistoryImport.RECENT.toDays()),
                cl,
                left,
                set as Boolean,
                last,
            )
        }.combine(tandemRegion) { ui, region -> ui.copy(tandem = region.takeIf { tandem != null }) }
            .combine(healthRow()) { ui, health -> ui.copy(health = health) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun healthRow(): Flow<HcImportRow?> {
        val health = healthConnect ?: return flowOf(null)
        health.recheck()
        return combine(health.permissions.filterNotNull(), health.choice) { p, choice -> HcImportRow.of(p, health.otherApps, choice) }
    }

    /** The page is in front again: Health Connect's permissions may have changed. */
    fun recheck() {
        healthConnect?.recheck()
    }

    /** A file opened with Sukrara that this page hasn't taken yet. */
    val opened: StateFlow<Uri?> = openedFile.asStateFlow()

    private val mutableRefusal = MutableStateFlow<OpenedFile.Refusal?>(null)

    /** Why the file opened with Sukrara wasn't imported, until *OK*; null: none. */
    val refusal: StateFlow<OpenedFile.Refusal?> = mutableRefusal.asStateFlow()

    /**
     * Takes the file opened with Sukrara (once): imports it at once by Import history's rules ([OpenedFile.decide]), or
     * says why not. Never read when refused. Waits for the page's state ([ui]).
     */
    fun takeOpened(context: Context) {
        val now = ui.value ?: return
        val uri = openedFile.getAndUpdate { null } ?: return
        val refused = OpenedFile.decide(now.setUp, now.wearer, now.running)
        mutableRefusal.value = refused
        if (refused == null) importFiles(context, listOf(uri))
    }

    /** *OK* on why the opened file wasn't imported. */
    fun dismissRefusal() {
        mutableRefusal.value = null
    }

    /**
     * Copies the chosen files (the system picker's grant) to this app's cache off the main thread, never held whole
     * ([HistorySpool]: LibreView's file holds years), and imports them as one import (the copies go after it).
     */
    fun importFiles(
        context: Context,
        uris: List<Uri>,
    ) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        importer.launchFiles(
            uris.mapIndexed { i, uri ->
                suspend {
                    withContext(io) {
                        runCatching {
                            app.contentResolver
                                .openInputStream(
                                    uri,
                                )?.use { HistorySpool.copy(it, File(HistorySpool.dir(app), "chosen-$i.csv")) }
                        }.getOrNull()
                    }
                }
            },
        )
    }

    /**
     * Imports the file LibreView's page in Sukrara caught ([LibreViewDownloadActivity.inbox]; read and deleted); its
     * outcome goes to the page's log line ([LibreViewWeb.importLine]).
     */
    fun importCaught(context: Context) {
        val app = context.applicationContext
        importer.launchFile(
            { withContext(io) { runCatching { LibreViewDownloadActivity.take(app) }.getOrNull() } },
            ended = { Log.i(LibreViewWeb.TAG, LibreViewWeb.importLine(it)) },
        )
    }

    /**
     * A file LibreView's page caught that Import history never got (the page's answer lost with a recreated screen):
     * imported when Import history opens, if it is recent and nothing else runs.
     */
    fun importWaiting(context: Context): Boolean {
        val now = ui.value ?: return false
        if (!now.wearer || now.running || !LibreViewDownloadActivity.waiting(context)) return false
        importCaught(context)
        return true
    }

    fun importTidepool() = importer.launchTidepool()

    fun importCareLink() = importer.launchCareLink()

    /** Starts a Tandem sign-in in [region]: the page to open (null: no Tandem Source here). */
    fun beginTandem(region: TandemRegion): TandemSignIn? {
        tandemRegion.value = region
        return tandem?.begin(region)?.also { tandemSignIn = it }
    }

    /** Tandem's page came back at [callback] (null: closed): the download starts; a closed page changes nothing. */
    fun tandemBack(callback: String?) {
        val signIn = tandemSignIn ?: return
        tandemSignIn = null
        if (callback != null) importer.launchTandem(signIn, callback)
    }

    fun stop() = importer.stop()

    fun dismiss() = importer.dismiss()
}

/** The stateful page: the view model, the file picker and LibreView's page in the browser. */
@Composable
fun ImportPage(
    viewModel: ImportViewModel,
    openTidepool: () -> Unit,
    modifier: Modifier = Modifier,
    /** Settings › Source › MiniMed › CareLink (its *Sign in again*). */
    openCareLinkSource: () -> Unit = {},
    /** Import history › Health Connect. */
    openHealthConnect: () -> Unit = {},
    /** Opens LibreView's page in Sukrara at once (home's and setup's *Bring back 90 days from LibreView*, #299). */
    libreViewPage: Boolean = false,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val openedFile by viewModel.opened.collectAsStateWithLifecycle()
    val refusal by viewModel.refusal.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(viewModel) {
        viewModel.recheck()
        onPauseOrDispose {}
    }
    // a CSV opened with Sukrara (Chrome's Open, Files' Open with): imported at once, or why not, once the page's state is read
    LaunchedEffect(openedFile, ui != null) {
        if (openedFile != null && ui != null) viewModel.takeOpened(context)
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            viewModel.importFiles(context, uris)
        }
    // the file's steps: after the person chose their own browser on LibreView's page; an import that starts (the file
    // opened with Sukrara from the browser) puts them away
    var steps by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ui?.running) {
        if (ui?.running == true) steps = false
    }
    val libreView =
        rememberLauncherForActivityResult(LibreViewDownloadActivity.Contract()) { result ->
            when (result) {
                LibreViewDownloadActivity.Result.Caught -> viewModel.importCaught(context)
                LibreViewDownloadActivity.Result.Browser -> steps = true
                LibreViewDownloadActivity.Result.Closed -> Unit
            }
        }
    val tandemPage =
        rememberLauncherForActivityResult(TandemSignInActivity.Contract()) { callback -> viewModel.tandemBack(callback) }
    val openLibreView = {
        libreView.launch(LibreViewDownloadActivity.Page(ui?.libreViewEmail.orEmpty(), viewModel.libreViewFake))
    }
    // once per visit (Back from LibreView's page leaves Import history as usual); a file LibreView's page caught whose
    // answer never reached this page is imported first (then the page isn't opened again)
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ui != null) {
        if (ui == null) return@LaunchedEffect
        val waited = viewModel.importWaiting(context)
        if (libreViewPage && !opened && ui?.wearer == true) {
            opened = true
            if (!waited) openLibreView()
        }
    }
    ui?.let {
        ImportContent(
            it,
            ImportActions(
                importTidepool = viewModel::importTidepool,
                openTidepool = openTidepool,
                importCareLink = viewModel::importCareLink,
                openCareLinkSource = openCareLinkSource,
                openLibreView = openLibreView,
                openLibreViewBrowser = { open(context, LibreViewWeb.SITE) },
                openCareLink = { open(context, careLinkSite(Locale.getDefault().country)) },
                chooseFile = { picker.open(context, FILE_TYPES) },
                openHealthConnect = openHealthConnect,
                signInTandem = { region -> viewModel.beginTandem(region)?.let(tandemPage::launch) },
                stop = viewModel::stop,
                dismiss = viewModel::dismiss,
                report = { shape ->
                    open(context, ImportProblem.issueUrl(shape, ImportProblem.appVersion(context), Build.VERSION.RELEASE))
                },
            ),
            modifier,
            libreViewSteps = steps,
            closeLibreViewSteps = { steps = false },
            refusal = refusal,
            dismissRefusal = viewModel::dismissRefusal,
        )
    }
}

/** CareLink's sites: *Reports › Data export (CSV)* is there (behind Medtronic's sign-in). */
const val CARELINK_EU = "https://carelink.minimed.eu"
const val CARELINK_US = "https://carelink.minimed.com"

/** The CareLink site of the phone's [country] (the US cloud serves the US and Puerto Rico, docs/49). */
fun careLinkSite(country: String): String = if (CareLinkParse.isUS(country)) CARELINK_US else CARELINK_EU

private fun open(
    context: Context,
    url: String,
) {
    context.openWeb(url)
}

/**
 * *Report the problem* on a file whose dates weren't read: a new GitHub issue on the project with the dates' layout
 * only (digits as 0), the app and Android versions. Never a time, a value or an account.
 */
object ImportProblem {
    const val REPO = "https://github.com/mauriciabad/sukrara"

    fun issueUrl(
        shape: String,
        appVersion: String,
        android: String,
    ): String {
        val q =
            linkedMapOf(
                "title" to "Import history: dates not read",
                "body" to
                    "A glucose file's dates weren't read.\n\nThe first one looks like: `$shape` (digits shown as 0)\n" +
                    "Where the file came from: \n\nSukrara $appVersion, Android $android",
            )
        return "$REPO/issues/new?" + q.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
    }

    fun appVersion(context: Context): String = AppBuildInfo.report(context)

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
}

/** What the picker offers: CSV under its many names (some file managers label it as plain text or Excel). */
private val FILE_TYPES =
    arrayOf(
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "text/plain",
        "application/vnd.ms-excel",
        "application/octet-stream",
    )

/**
 * Settings › Share with apps › Import history (wearer): the last 90 days from Tidepool, LibreView's file, CareLink's
 * export or a Sukrara export (several files at once), the import's progress with *Stop*, and what it added. A follower's
 * page says their history comes from the wearer.
 */
@Composable
fun ImportContent(
    ui: ImportUi,
    actions: ImportActions,
    modifier: Modifier = Modifier,
    /** LibreView's file steps (the person chose their own browser on LibreView's page in Sukrara). */
    libreViewSteps: Boolean = false,
    closeLibreViewSteps: () -> Unit = {},
    /** Why the file opened with Sukrara wasn't imported ([OpenedFile.decide]), until [dismissRefusal]; null: none. */
    refusal: OpenedFile.Refusal? = null,
    dismissRefusal: () -> Unit = {},
) = Column(modifier) {
    if (!ui.wearer) {
        // no import here: a file opened with Sukrara says so in place of the note (the same reason, once)
        if (refusal != null) {
            SettingsGroup { CardRow { RefusalCard(refusal, dismissRefusal) } }
        } else {
            SettingsIntro(stringResource(if (ui.setUp) R.string.in_import_follower else R.string.in_import_setup_first))
        }
        return@Column
    }
    var careLink by rememberSaveable { mutableStateOf(false) }
    // Tandem Source's note before its sign-in (what comes back, the delay, the terms, the account's region)
    var tandem by rememberSaveable { mutableStateOf(false) }
    // an import that starts (a file opened with Sukrara from the browser) puts the CareLink steps and Tandem's note away
    LaunchedEffect(ui.running) {
        if (ui.running) {
            careLink = false
            tandem = false
        }
    }
    SettingsIntro(stringResource(R.string.in_import_intro))
    // a wearer's opened file is refused only while another import runs (its card below)
    Reveal(refusal == OpenedFile.Refusal.Busy) {
        SettingsGroup { CardRow { RefusalCard(OpenedFile.Refusal.Busy, dismissRefusal) } }
    }
    Reveal(ui.state !is ImportState.Idle) {
        SettingsGroup { CardRow { ImportStatus(ui.state, actions, openTandem = { tandem = true }) } }
    }
    // once its card is put away (or the app restarted), the last import's outcome stays here
    val last = ui.last
    Reveal(ui.state is ImportState.Idle && last != null) {
        if (last != null) SettingsGroup(title = stringResource(R.string.in_import_last)) { CardRow { LastImportLines(last) } }
    }
    // one import at a time: its card is right above
    val needsEnd = greyedUnless(!ui.running, stringResource(R.string.in_import_needs_end))
    ui.health?.let { health ->
        SettingsGroup(title = stringResource(R.string.in_hcim_group), greyedAbove = needsEnd) {
            NavigationRow(
                stringResource(R.string.in_hc_title),
                actions.openHealthConnect,
                summary = healthImportSummary(health.copy(unfinished = health.unfinished && !ui.running)),
                greyed = greyedUnless(health.access != HcAccess.Unavailable, stringResource(R.string.in_hc_unavailable_short)),
                leading = { ServiceIcon(Service.HealthConnect) },
            )
        }
    }
    SettingsGroup(
        title = stringResource(R.string.in_import_accounts_group),
        greyedAbove = needsEnd,
    ) {
        if (ui.tidepoolSignedIn) {
            ActionRow(
                stringResource(R.string.in_tp_title),
                actions.importTidepool,
                summary =
                    if (ui.tidepoolEmail.isEmpty()) {
                        stringResource(R.string.in_import_tidepool_summary_plain)
                    } else {
                        stringResource(R.string.in_import_tidepool_summary, ui.tidepoolEmail)
                    },
                leading = { ServiceIcon(Service.Tidepool) },
                onClickLabel = stringResource(R.string.in_import_action),
            )
        } else {
            NavigationRow(
                stringResource(R.string.in_tp_title),
                actions.openTidepool,
                summary = stringResource(R.string.in_import_tidepool_sign_in),
                leading = { ServiceIcon(Service.Tidepool) },
            )
        }
        ActionRow(
            stringResource(R.string.in_lv_title),
            actions.openLibreView,
            summary = stringResource(R.string.in_import_libreview_summary),
            leading = { ServiceIcon(Service.LibreView) },
            onClickLabel = stringResource(R.string.in_import_libreview_open),
        )
        // online with the MiniMed source's own session (docs/52 H2), else its sign-in first, else the file's steps (H1)
        when (val cl = ui.careLink) {
            is CareLinkAccess.Online -> {
                // an open import says how far it got; while one runs the row is disabled and says what it does
                val left = ui.careLinkLeft.takeIf { !ui.running }
                ActionRow(
                    stringResource(R.string.in_carelink_row),
                    actions.importCareLink,
                    summary =
                        if (left != null) {
                            stringResource(R.string.in_import_carelink_continue, left.daysDone, left.days)
                        } else {
                            stringResource(R.string.in_import_carelink_online, cl.username)
                        },
                    leading = { ServiceIcon(Service.CareLink) },
                    onClickLabel = stringResource(R.string.in_import_action),
                )
            }

            CareLinkAccess.SignIn -> {
                NavigationRow(
                    stringResource(R.string.in_carelink_row),
                    actions.openCareLinkSource,
                    summary = stringResource(R.string.in_import_carelink_sign_in),
                    leading = { ServiceIcon(Service.CareLink) },
                )
            }

            CareLinkAccess.File -> {
                ActionRow(
                    stringResource(R.string.in_carelink_row),
                    { careLink = true },
                    summary = stringResource(R.string.in_import_carelink_summary),
                    leading = { ServiceIcon(Service.CareLink) },
                )
            }
        }
        // history only, after a note and Tandem's own sign-in page (docs/54 I6)
        if (ui.tandem != null) {
            ActionRow(
                stringResource(R.string.in_tandem_title),
                { tandem = true },
                summary = stringResource(R.string.in_import_tandem_summary),
                leading = { ServiceIcon(Service.TandemSource) },
            )
        }
    }
    SettingsGroup(
        title = stringResource(R.string.in_apps_files_group),
        greyedAbove = needsEnd,
    ) {
        ActionRow(
            stringResource(R.string.in_import_file),
            actions.chooseFile,
            summary = stringResource(R.string.in_import_file_summary),
            onClickLabel = stringResource(R.string.in_import_action),
        )
    }
    FooterText(stringResource(R.string.in_import_footer))
    if (libreViewSteps) {
        AlertDialog(
            onDismissRequest = closeLibreViewSteps,
            title = { Text(stringResource(R.string.in_import_libreview_title)) },
            text = {
                Text(
                    if (ui.libreViewEmail.isEmpty()) {
                        stringResource(R.string.in_import_libreview_steps)
                    } else {
                        stringResource(R.string.in_import_libreview_steps_as, ui.libreViewEmail)
                    },
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = actions.openLibreViewBrowser) { Text(stringResource(R.string.in_import_libreview_open)) }
                    TextButton(onClick = {
                        closeLibreViewSteps()
                        actions.chooseFile()
                    }) { Text(stringResource(R.string.in_import_libreview_choose)) }
                }
            },
            dismissButton = { TextButton(onClick = closeLibreViewSteps) { Text(stringResource(R.string.in_import_cancel)) } },
        )
    }
    val region = ui.tandem
    if (tandem && region != null) {
        TandemNote(
            region,
            close = { tandem = false },
            signIn = {
                tandem = false
                actions.signInTandem(it)
            },
        )
    }
    if (careLink) {
        val from =
            remember(ui.periodStart) {
                DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).format(ui.periodStart)
            }
        AlertDialog(
            onDismissRequest = { careLink = false },
            title = { Text(stringResource(R.string.in_import_carelink_steps_title)) },
            text = { Text(stringResource(R.string.in_import_carelink_steps, from)) },
            confirmButton = {
                Row {
                    TextButton(onClick = actions.openCareLink) { Text(stringResource(R.string.in_import_carelink_open)) }
                    TextButton(onClick = {
                        careLink = false
                        actions.chooseFile()
                    }) { Text(stringResource(R.string.in_import_libreview_choose)) }
                }
            },
            dismissButton = { TextButton(onClick = { careLink = false }) { Text(stringResource(R.string.in_import_cancel)) } },
        )
    }
}

/**
 * Tandem Source's note before its sign-in (docs/54 I6): what comes back, that it is history (the pump's upload delay),
 * Tandem's terms, and the account's region; *Sign in to Tandem* opens Tandem's page, *Cancel* (or Back) leaves.
 */
@Composable
private fun TandemNote(
    region: TandemRegion,
    close: () -> Unit,
    signIn: (TandemRegion) -> Unit,
) {
    var chosen by rememberSaveable(region) { mutableStateOf(region) }
    SettingsDialog(title = stringResource(R.string.in_tandem_title), onDismissRequest = close) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(SettingsDimension.dialogItemPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsBody(stringResource(R.string.in_tandem_intro_body))
                SettingsBody(stringResource(R.string.in_tandem_intro_terms))
                Text(
                    stringResource(R.string.in_tandem_region),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Column(Modifier.selectableGroup()) {
                for ((r, label) in listOf(
                    TandemRegion.US to R.string.in_tandem_region_us,
                    TandemRegion.EU to R.string.in_tandem_region_eu,
                )) {
                    DialogRadio(stringResource(label), null, chosen == r) { chosen = r }
                }
            }
            DialogButtons(
                dismiss = stringResource(R.string.in_import_cancel),
                onDismiss = close,
                confirm = stringResource(R.string.in_tandem_sign_in),
            ) { signIn(chosen) }
        }
    }
}

/** The running import (progress, what it added so far, *Stop*) or how it ended (*OK*). */
@Composable
internal fun ImportStatus(
    state: ImportState,
    actions: ImportActions,
    openTandem: () -> Unit,
) {
    val haptics = rememberHaptics()
    LaunchedEffect(state is ImportState.Done, state is ImportState.Failed) {
        when (state) {
            is ImportState.Done -> {
                haptics.confirm()
            }

            is ImportState.Failed -> {
                haptics.reject()
            }

            else -> {}
        }
    }
    Swap(state::class) { _ ->
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (state) {
                is ImportState.Running -> {
                    Title(stringResource(runningTitle(state.source)))
                    if (state.steps == 0) {
                        // how far back isn't known ahead (Tidepool): the day it got back to instead
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        val target = state.step.toFloat() / state.steps
                        val progress by animateFloatAsState(target, Motion.defaultSpatial(LocalReducedMotion.current), label = "import")
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    }
                    state.reached?.let {
                        Text(stringResource(R.string.in_import_reached, dayWithYear(it)), style = MaterialTheme.typography.bodyMedium)
                    }
                    state.online?.let { OnlineLines(it) }
                    Text(addedText(state.tally, state.source, counting = true), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = actions.stop) { Text(stringResource(R.string.in_import_stop)) }
                }

                is ImportState.Done -> {
                    Title(stringResource(doneTitle(state.source)))
                    TallyLines(state.tally, state.source, state.online)
                    Button(onClick = actions.dismiss) { Text(stringResource(R.string.in_import_ok)) }
                }

                is ImportState.Stopped -> {
                    Title(stringResource(R.string.in_import_stopped))
                    val online = state.online
                    if (online !=
                        null
                    ) {
                        Text(
                            stringResource(R.string.in_import_days, online.daysDone, online.days),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(addedText(state.tally, state.source), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(if (online != null) R.string.in_import_stopped_online else R.string.in_import_stopped_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (online != null) {
                            Button(onClick = actions.importCareLink) { Text(stringResource(R.string.in_import_continue)) }
                            OutlinedButton(onClick = actions.dismiss) { Text(stringResource(R.string.in_import_ok)) }
                        } else {
                            Button(onClick = actions.dismiss) { Text(stringResource(R.string.in_import_ok)) }
                        }
                    }
                }

                is ImportState.Failed -> {
                    Title(stringResource(R.string.in_import_failed))
                    Text(
                        failureText(state.why, state.source),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    state.online?.takeIf { it.days > 0 }?.let {
                        Text(stringResource(R.string.in_import_days, it.daysDone, it.days), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (state.tally.added > 0) Text(addedText(state.tally, state.source), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val why = state.why
                        if (state.source == ImportSource.Tandem) {
                            // signed out, refused or not answering: its note again (the account's region, Sign in)
                            if (why != ImportFailure.Refused) {
                                Button(onClick = {
                                    actions.dismiss()
                                    openTandem()
                                }) { Text(stringResource(R.string.in_tandem_sign_in)) }
                            }
                        } else if (why == ImportFailure.SignedOut && state.source == ImportSource.CareLink) {
                            // the source's own sign-in (never one of the import's)
                            Button(onClick = {
                                actions.dismiss()
                                actions.openCareLinkSource()
                            }) { Text(stringResource(DsR.string.ds_online_sign_in)) }
                        } else if (why == ImportFailure.SignedOut) {
                            Button(onClick = {
                                actions.dismiss()
                                actions.openTidepool()
                            }) { Text(stringResource(R.string.in_import_tidepool_sign_in_action)) }
                        }
                        if (why == ImportFailure.Refused && state.source == ImportSource.CareLink) {
                            Button(onClick = actions.openCareLink) { Text(stringResource(R.string.in_import_carelink_open)) }
                            OutlinedButton(onClick = {
                                actions.dismiss()
                                actions.chooseFile()
                            }) { Text(stringResource(R.string.in_import_libreview_choose)) }
                        }
                        if (state.online != null &&
                            (why == ImportFailure.Unavailable || why == ImportFailure.TooSlow || why is ImportFailure.Network)
                        ) {
                            // what was added stays: only the days left are asked for
                            Button(onClick = actions.importCareLink) { Text(stringResource(DsR.string.ds_online_try_again)) }
                        }
                        if (why is ImportFailure.UnknownDates) {
                            // another file is the likelier way out; telling us adds the layout for everyone
                            Button(onClick = {
                                actions.dismiss()
                                actions.chooseFile()
                            }) { Text(stringResource(R.string.in_import_file_again)) }
                            OutlinedButton(onClick = { actions.report(FileDates.shape(why.example)) }) {
                                Text(stringResource(R.string.in_import_report))
                            }
                        }
                        OutlinedButton(onClick = actions.dismiss) { Text(stringResource(R.string.in_import_ok)) }
                    }
                }

                ImportState.Idle -> {}
            }
        }
    }
}

/** Why the file opened with Sukrara wasn't imported, what to do, and *OK*. */
@Composable
private fun RefusalCard(
    refusal: OpenedFile.Refusal,
    dismiss: () -> Unit,
) {
    val haptics = rememberHaptics()
    LaunchedEffect(refusal) { haptics.reject() }
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Title(stringResource(R.string.in_import_opened_title))
        Text(
            when (refusal) {
                OpenedFile.Refusal.NotSetUp -> {
                    stringResource(R.string.in_import_setup_first) + " " + stringResource(R.string.in_import_opened_again)
                }

                OpenedFile.Refusal.NotYours -> {
                    stringResource(R.string.in_import_follower)
                }

                OpenedFile.Refusal.Busy -> {
                    stringResource(R.string.in_import_opened_busy)
                }
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = dismiss) { Text(stringResource(R.string.in_import_ok)) }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

/** The last import: how it ended, when, and its counts (as its card said). */
@Composable
private fun LastImportLines(last: LastImport) {
    val fmt = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()) }
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val title =
            when (last.outcome) {
                LastImport.Outcome.Done -> doneTitle(last.importSource ?: ImportSource.File)
                LastImport.Outcome.Stopped -> R.string.in_import_stopped
                LastImport.Outcome.Failed -> R.string.in_import_failed
            }
        Title(stringResource(title))
        Text(
            fmt.format(Instant.ofEpochSecond(last.at)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TallyLines(last.tally, last.importSource, whole = last.outcome == LastImport.Outcome.Done)
    }
}

/** The online CareLink import's days, CareLink's first day, and what it is doing or waiting on. */
@Composable
private fun OnlineLines(o: OnlineProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val fmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
        Text(stringResource(R.string.in_import_days, o.daysDone, o.days), style = MaterialTheme.typography.bodyMedium)
        o.since?.let {
            Text(
                stringResource(R.string.in_import_carelink_since, fmt.format(it)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val w = o.window
        val doing =
            when {
                o.wait == OnlineWait.Network -> {
                    stringResource(R.string.in_import_wait_network)
                }

                o.wait == OnlineWait.Busy -> {
                    stringResource(R.string.in_import_wait_busy)
                }

                w != null && o.wait == OnlineWait.Preparing -> {
                    stringResource(
                        R.string.in_import_preparing,
                        fmt.format(w.first),
                        fmt.format(w.last),
                    )
                }

                w != null -> {
                    stringResource(R.string.in_import_asking, fmt.format(w.first), fmt.format(w.last))
                }

                else -> {
                    null
                }
            }
        if (doing != null) {
            Text(doing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TallyLines(
    t: ImportTally,
    /** Whose history it is; null: an unknown one's. */
    source: ImportSource?,
    online: OnlineProgress? = null,
    /** It came in whole: what it lacks is said. */
    whole: Boolean = true,
) {
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    // Health Connect's come in later by themselves while an app other than Sukrara is on
    val tooNew = if (t.later) R.plurals.in_hcim_too_new else R.plurals.in_import_too_new
    val lines =
        listOfNotNull(
            if (online?.none == true) stringResource(R.string.in_import_carelink_none) else null,
            online?.since?.let { stringResource(R.string.in_import_carelink_since, fmt.format(it)) },
            addedText(t, source),
            if (t.pump.any) pumpText(t.pump) else null,
            if (online?.none == true || !whole) null else missingText(t.pump, source),
            if (t.alreadyHere > 0) pluralStringResource(R.plurals.in_import_already, t.alreadyHere, number(t.alreadyHere)) else null,
            if (t.spare > 0) pluralStringResource(R.plurals.in_hcim_spare, t.spare, number(t.spare)) else null,
            if (t.corrected > 0) pluralStringResource(R.plurals.in_import_corrected, t.corrected, number(t.corrected)) else null,
            if (t.noClock > 0) pluralStringResource(R.plurals.in_import_no_clock, t.noClock, number(t.noClock)) else null,
            if (t.tooNew > 0) pluralStringResource(tooNew, t.tooNew, number(t.tooNew)) else null,
            if (t.skipped > 0) pluralStringResource(R.plurals.in_import_skipped, t.skipped, number(t.skipped)) else null,
            if (t.pumpOff > 0) pluralStringResource(R.plurals.in_import_pump_off, t.pumpOff, number(t.pumpOff)) else null,
            if (t.pumpEvents > 0) pluralStringResource(R.plurals.in_import_pump_events, t.pumpEvents, number(t.pumpEvents)) else null,
        )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (line in lines) Text(line, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What came of the pump's own history: "From the pump: 312 automatic doses, 4 set and reservoir changes". */
@Composable
private fun pumpText(p: PumpTally): String {
    val parts =
        listOf(
            R.plurals.in_import_pump_doses to p.doses,
            R.plurals.in_import_pump_basal to p.basal,
            R.plurals.in_import_pump_parts to p.parts,
            R.plurals.in_import_pump_modes to p.modes,
            R.plurals.in_import_pump_alarms to p.alarms,
            R.plurals.in_import_pump_iob to p.activeInsulin,
        ).filter { it.second > 0 }.map { (words, n) -> pluralStringResource(words, n, number(n)) }
    return stringResource(R.string.in_import_pump, ListFormatter.getInstance().format(parts))
}

/** What [source]'s history doesn't have, so nobody looks for it here; null: nothing to say. */
@Composable
private fun missingText(
    p: PumpTally,
    source: ImportSource?,
): String? =
    when {
        p.activeInsulin > 0 -> null
        source == ImportSource.CareLink && p.doses == 0 -> stringResource(R.string.in_import_carelink_missing)
        source == ImportSource.CareLink -> stringResource(R.string.in_import_carelink_missing_iob)
        source == ImportSource.Tandem -> stringResource(R.string.in_import_tandem_missing_iob)
        else -> null
    }

/** What was added; [counting]: the numbers count up to each new total (snap with *Remove animations*). */
@Composable
private fun addedText(
    t: ImportTally,
    /** Health Connect has no treatments to count. */
    source: ImportSource?,
    counting: Boolean = false,
): String {
    val reduced = LocalReducedMotion.current
    val readings =
        if (counting) {
            animateIntAsState(t.readings, if (reduced) snap() else tween(COUNT_MS), label = "readings").value
        } else {
            t.readings
        }
    val entries =
        if (counting) {
            animateIntAsState(t.entries, if (reduced) snap() else tween(COUNT_MS), label = "entries").value
        } else {
            t.entries
        }
    val read = pluralStringResource(R.plurals.in_import_readings, readings, number(readings))
    if (source == ImportSource.HealthConnect) return stringResource(R.string.in_hcim_added, read)
    return stringResource(
        R.string.in_import_added,
        read,
        pluralStringResource(R.plurals.in_import_entries, entries, number(entries)),
    )
}

private const val COUNT_MS = 700

@Composable
private fun failureText(
    why: ImportFailure,
    source: ImportSource,
): String =
    when (why) {
        ImportFailure.NotGlucoseData -> {
            stringResource(R.string.in_import_err_not_glucose)
        }

        is ImportFailure.UnknownDates -> {
            stringResource(R.string.in_import_err_dates, why.example)
        }

        ImportFailure.Unreadable -> {
            stringResource(R.string.in_import_err_unreadable)
        }

        ImportFailure.SignedOut -> {
            stringResource(
                when (source) {
                    ImportSource.CareLink -> R.string.in_import_err_carelink_signed_out
                    ImportSource.Tandem -> R.string.in_import_err_tandem_signed_out
                    else -> R.string.in_import_err_signed_out
                },
            )
        }

        ImportFailure.Refused -> {
            stringResource(
                when (source) {
                    ImportSource.Tandem -> R.string.in_import_err_tandem_refused
                    ImportSource.HealthConnect -> R.string.in_hcim_err_refused
                    else -> R.string.in_import_err_refused
                },
            )
        }

        ImportFailure.Unavailable -> {
            stringResource(
                when (source) {
                    ImportSource.Tandem -> R.string.in_import_err_tandem_unavailable
                    ImportSource.HealthConnect -> R.string.in_hcim_err_unavailable
                    else -> R.string.in_import_err_unavailable
                },
            )
        }

        ImportFailure.TooSlow -> {
            stringResource(R.string.in_import_err_too_slow)
        }

        is ImportFailure.Network -> {
            stringResource(why.why.text)
        }
    }

/** Whose import [this] is about, null when there is none. */
internal val ImportState.origin: ImportSource?
    get() =
        when (this) {
            is ImportState.Running -> source
            is ImportState.Done -> source
            is ImportState.Stopped -> source
            is ImportState.Failed -> source
            ImportState.Idle -> null
        }

private fun runningTitle(s: ImportSource): Int =
    when (s) {
        ImportSource.Tidepool -> R.string.in_import_running_tidepool
        ImportSource.LibreView -> R.string.in_import_running_libreview
        ImportSource.CareLink -> R.string.in_import_running_carelink
        ImportSource.Tandem -> R.string.in_import_running_tandem
        ImportSource.HealthConnect -> R.string.in_hcim_running
        ImportSource.File -> R.string.in_import_running_file
    }

private fun doneTitle(s: ImportSource): Int =
    when (s) {
        ImportSource.Tidepool -> R.string.in_import_done_tidepool
        ImportSource.LibreView -> R.string.in_import_done_libreview
        ImportSource.CareLink -> R.string.in_import_done_carelink
        ImportSource.Tandem -> R.string.in_import_done_tandem
        ImportSource.HealthConnect -> R.string.in_hcim_done
        ImportSource.File -> R.string.in_import_done_file
    }

/** The Share with apps row's summary: what is running, or what Import history does. */
@Composable
fun importStatusText(state: ImportState): String =
    when (state) {
        is ImportState.Running -> stringResource(runningTitle(state.source))
        is ImportState.Done -> stringResource(doneTitle(state.source))
        is ImportState.Failed -> stringResource(R.string.in_import_failed)
        is ImportState.Stopped -> stringResource(R.string.in_import_stopped)
        ImportState.Idle -> stringResource(R.string.in_import_row_summary)
    }
