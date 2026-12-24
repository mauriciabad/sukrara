// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.icons.PackageIcon
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.open
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportActions
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.ImportStatus
import app.mauri.sukrara.integrations.history.origin
import app.mauri.sukrara.integrations.ui.dayWithYear
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** An app on the page: [label] null when it isn't on this phone any more. */
data class HcAppRow(
    val app: HcApp,
    val label: String?,
    val on: Boolean,
)

/** The page's look through Health Connect for who saved glucose there. */
sealed interface HcLook {
    /** [reached]: the oldest record read so far. */
    data class Looking(
        val reached: Instant? = null,
    ) : HcLook

    data class Found(
        val apps: List<HcAppRow>,
    ) : HcLook

    data object Failed : HcLook
}

data class HcImportUi(
    /** This phone shows the person's own glucose. */
    val wearer: Boolean,
    /** A source is chosen. */
    val setUp: Boolean = true,
    val access: HcAccess,
    /** This version may read other apps' glucose ([HealthConnectImport.otherApps]). */
    val otherApps: Boolean = true,
    /** Android's sheet said no to reading ([askedPast]: to the past data): Health Connect's own page is the way now. */
    val asked: Boolean = false,
    val askedPast: Boolean = false,
    val look: HcLook = HcLook.Looking(),
    val state: ImportState = ImportState.Idle,
    /** The last import didn't get to its end ([HcMemory.unfinished]). */
    val unfinished: Boolean = false,
    /** What Health Connect brought that is here now, and how deleting it goes. */
    val here: StoredSpan = StoredSpan.EMPTY,
    val deletion: HistoryImporter.Deletion = HistoryImporter.Deletion.None,
)

class HcImportActions(
    /** Health Connect's sheet: reading glucose and past data. */
    val allow: () -> Unit = {},
    val allowPast: () -> Unit = {},
    val openHealthConnect: () -> Unit = {},
    val turn: (HcApp, Boolean) -> Unit = { _, _ -> },
    val lookAgain: () -> Unit = {},
    /** The apps turned on, of the ones the page offers. */
    val start: (on: List<HcApp>, shown: List<HcApp>) -> Unit = { _, _ -> },
    /** *Delete what came from Health Connect*, confirmed. */
    val delete: () -> Unit = {},
    val stop: () -> Unit = {},
    val dismiss: () -> Unit = {},
)

@OptIn(ExperimentalCoroutinesApi::class)
class HealthConnectImportViewModel(
    private val health: HealthConnectImport,
    private val importer: HistoryImporter,
    private val wearer: Flow<Boolean>,
    setUp: Flow<Boolean>,
    context: Context,
    private val io: CoroutineDispatcher,
) : ViewModel() {
    private val packages = context.applicationContext.packageManager
    private val look = MutableStateFlow<HcLook>(HcLook.Looking())

    /** Switches moved before the first import: kept only when it starts. */
    private val moved = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    /** What Android's sheet said no to: reading, past data. */
    private val said = MutableStateFlow(false to false)
    private var looking: Job? = null
    private var lookedWith: HcPermissions? = null

    /** This version may read other apps' glucose. */
    val otherApps: Boolean get() = health.otherApps

    /** What came in: counted again when an import ends and after a fill or a deletion, never while one runs. */
    private val here: Flow<StoredSpan> =
        // by its outcome: a short import can end before anyone saw it run
        combine(importer.state.map { it.takeUnless { s -> s is ImportState.Running } }.distinctUntilChanged(), importer.changed, ::Pair)
            .mapLatest { counted() }

    /** What [here] counted last. */
    private var last = StoredSpan.EMPTY

    /** A storage that refuses to delete may refuse to count too: the row keeps what it said, and the alarms' process lives. */
    private suspend fun counted(): StoredSpan =
        try {
            importer.fromHealthConnect().also { last = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            last
        }

    val ui: StateFlow<HcImportUi?> =
        combine(
            combine(wearer, setUp) { w, s -> w to s },
            combine(health.permissions.filterNotNull(), said) { p, no -> p to no },
            combine(health.choice, moved) { c, m -> c to m },
            look,
            importer.state,
        ) { (w, set), (p, no), (choice, edits), l, state ->
            HcImportUi(
                w,
                set,
                HealthConnectHistory.access(p, no.first),
                health.otherApps,
                no.first,
                no.second,
                if (l is HcLook.Found) HcLook.Found(l.apps.map { it.copy(on = on(it.app, choice, edits)) }) else l,
                state,
                choice.unfinished,
            )
        }.combine(combine(here, importer.deletion, ::Pair)) { ui, (span, how) -> ui.copy(here = span, deletion = how) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun on(
        app: HcApp,
        choice: HcChoice,
        edits: Map<String, Boolean>,
    ): Boolean = if (choice.made) choice.on(app) else app.kind.offered && edits[app.app] == true

    /** The page is in front: permissions change in Health Connect meanwhile, and what may be read with them. */
    fun refresh() {
        val p = health.recheck()
        if (p.read) said.update { false to (it.second && !p.history) }
        if (p == lookedWith && look.value != HcLook.Failed) return
        lookAgain()
    }

    fun lookAgain() {
        val p = health.recheck()
        lookedWith = p
        looking?.cancel()
        look.value = HcLook.Looking()
        looking =
            viewModelScope.launch {
                if (!p.available || !(p.read || p.write) || !wearer.first()) {
                    look.value = HcLook.Found(emptyList())
                    return@launch
                }
                look.value =
                    try {
                        val counter = HealthConnectHistory.Counter()
                        health.read(app = null) { records ->
                            counter.add(records)
                            look.value = HcLook.Looking(records.lastOrNull()?.t)
                        }
                        withContext(io) { HcLook.Found(counter.apps().map { HcAppRow(it, label(it.app), on = false) }) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // not allowed any more, a limit, Health Connect busy: the page says it couldn't look
                        HcLook.Failed
                    }
            }
    }

    private fun label(app: String): String? =
        runCatching {
            packages.getApplicationLabel(packages.getApplicationInfo(app, PackageManager.ApplicationInfoFlags.of(0))).toString()
        }.getOrNull()

    /** Android's sheet closed: what of [asked] it allows. */
    fun answered(result: Map<String, Boolean>) {
        said.update { (read, past) ->
            val reading = result[PlatformHealth.READ] ?: result[PlatformHealth.PERMISSION]
            (reading?.not() ?: read) to (result[PlatformHealth.READ_HISTORY]?.not() ?: past)
        }
        refresh()
    }

    /** Before the first import a switch waits for it; from then on it counts at once. */
    fun turn(
        app: HcApp,
        on: Boolean,
    ) {
        viewModelScope.launch {
            if (health.choice.first().made) health.turn(app.app, on) else moved.update { it + (app.app to on) }
        }
    }

    fun start(
        on: List<HcApp>,
        shown: List<HcApp>,
    ) = importer.launchHealthConnect(on, shown)

    /** Every app is off after it, also one turned on here before the first import. */
    fun delete() {
        moved.value = emptyMap()
        importer.deleteHealthConnect()
    }

    fun stop() = importer.stop()

    fun dismiss() = importer.dismiss()
}

/** Import history › Health Connect (docs/57): the stateful page, with Android's permission sheet. */
@Composable
fun HealthConnectImportPage(
    viewModel: HealthConnectImportViewModel,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions(), viewModel::answered)
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    ui?.let {
        HealthConnectImportContent(
            it,
            HcImportActions(
                allow = {
                    // Google Play's version declares no permission to read: the one to write lets it read back its own
                    val wanted =
                        if (viewModel.otherApps) {
                            arrayOf(PlatformHealth.READ, PlatformHealth.READ_HISTORY)
                        } else {
                            arrayOf(PlatformHealth.PERMISSION)
                        }
                    ask.open(context, wanted)
                },
                allowPast = { ask.open(context, arrayOf(PlatformHealth.READ_HISTORY)) },
                openHealthConnect = { context.openPage(*PlatformHealth.managePages(context)) },
                turn = viewModel::turn,
                lookAgain = viewModel::lookAgain,
                start = viewModel::start,
                delete = viewModel::delete,
                stop = viewModel::stop,
                dismiss = viewModel::dismiss,
            ),
            modifier,
        )
    }
}

/**
 * The page: what is allowed and how to allow the rest, the apps that saved glucose there with a switch each (all off until
 * the person turns on their own; a meter's and Lingo's greyed with the reason), *Import*, the import's card as on Import
 * history, and *Delete what came from Health Connect*, whatever is allowed now.
 */
@Composable
fun HealthConnectImportContent(
    ui: HcImportUi,
    actions: HcImportActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    if (!ui.wearer) {
        SettingsIntro(stringResource(if (ui.setUp) R.string.in_import_follower else R.string.in_import_setup_first))
        return@Column
    }
    SettingsIntro(stringResource(R.string.in_hcim_intro))
    // another way's import has its own card on Import history: here it only greys the page
    val mine = ui.state.origin == ImportSource.HealthConnect
    Reveal(mine) {
        SettingsGroup {
            CardRow {
                ImportStatus(ui.state, ImportActions(stop = actions.stop, dismiss = actions.dismiss), openTandem = {})
            }
        }
    }
    val running = ui.state is ImportState.Running
    val busy = greyedUnless(!running, stringResource(R.string.in_import_needs_end))
    // the reason of a greyed page is written once: in the card above, else on its first group
    if (ui.asks) Allowing(ui, actions, busy, above = mine)
    Apps(ui, actions, busy, above = mine || ui.asks)
    val apps = (ui.look as? HcLook.Found)?.apps.orEmpty()
    if (ui.access.reads && apps.isNotEmpty()) {
        val on = apps.filter { it.on }.map { it.app }
        val shown = apps.filter { it.on || it.app.kind.offered }.map { it.app }
        // its own card says so while it is there
        if (ui.unfinished && !running && !mine) FooterText(stringResource(R.string.in_hcim_unfinished))
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
            Greyable(busy ?: greyedUnless(on.isNotEmpty(), stringResource(R.string.in_hcim_pick))) { usable ->
                Button(onClick = { actions.start(on, shown) }, enabled = usable) { Text(stringResource(R.string.in_hcim_import)) }
            }
        }
    }
    CameIn(ui, actions, busy)
}

/** What came in, and the way to take it out again: someone else's, or no longer wanted. Whatever is allowed now. */
@Composable
private fun CameIn(
    ui: HcImportUi,
    actions: HcImportActions,
    busy: Greyed?,
) {
    val first = ui.here.first
    val last = ui.here.last
    val what =
        if (first == null || last == null) {
            null
        } else {
            val (a, b) = dayWithYear(first) to dayWithYear(last)
            val days = if (a == b) stringResource(R.string.in_hcim_day, a) else stringResource(R.string.in_hcim_days, a, b)
            pluralStringResource(R.plurals.in_hcim_here, ui.here.count, number(ui.here.count), days)
        }
    val deleting = ui.deletion == HistoryImporter.Deletion.Running
    SettingsGroup(greyedAbove = busy) {
        DangerRow(
            stringResource(R.string.in_hcim_delete),
            stringResource(R.string.in_hcim_delete_title),
            stringResource(R.string.in_hcim_delete_text, what.orEmpty()),
            stringResource(DsR.string.ds_delete),
            actions.delete,
            summary = if (ui.deletion == HistoryImporter.Deletion.Failed) stringResource(R.string.in_hcim_delete_failed) else what,
            greyed =
                greyedUnless(!deleting, stringResource(R.string.in_hcim_deleting))
                    ?: greyedUnless(what != null, stringResource(R.string.in_hcim_delete_none)),
        )
    }
}

/** 28,800: every count of an import is written the same way. */
@Composable
internal fun number(n: Int): String = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(n)

/** More can be allowed. Google Play's version has all it may read once it may write. */
private val HcImportUi.asks get() = access != HcAccess.All && (otherApps || access != HcAccess.Own)

/** Something can be read with it. */
private val HcAccess.reads get() = this == HcAccess.Own || this == HcAccess.Recent || this == HcAccess.All

/** What isn't allowed yet, and the way to allow it: Android's sheet, or Health Connect once the sheet said no. */
@Composable
private fun Allowing(
    ui: HcImportUi,
    actions: HcImportActions,
    busy: Greyed?,
    /** The card right above says what [busy] is. */
    above: Boolean,
) {
    @Composable
    fun Group(content: @Composable () -> Unit) =
        SettingsGroup(greyed = busy.takeUnless { above }, greyedAbove = busy.takeIf { above }) { content() }

    val title = stringResource(if (ui.otherApps) R.string.in_hcim_allow else R.string.in_hcim_allow_own)
    val summary = stringResource(if (ui.otherApps) R.string.in_hcim_allow_summary else R.string.in_hcim_allow_own_summary)
    when (ui.access) {
        HcAccess.Unavailable -> {
            Group { ActionRow(title, actions.allow, summary = summary, greyed = Greyed(stringResource(R.string.in_hc_unavailable))) }
        }

        HcAccess.Ask, HcAccess.Refused, HcAccess.Own -> {
            Group {
                if (ui.asked) {
                    OpenRow(
                        stringResource(R.string.in_hc_title),
                        actions.openHealthConnect,
                        summary = stringResource(if (ui.otherApps) R.string.in_hcim_refused else R.string.in_hcim_refused_own),
                        leading = { ServiceIcon(Service.HealthConnect) },
                    )
                } else {
                    ActionRow(title, actions.allow, summary = summary)
                }
            }
        }

        HcAccess.Recent -> {
            Group {
                if (ui.askedPast) {
                    OpenRow(
                        stringResource(R.string.in_hc_title),
                        actions.openHealthConnect,
                        summary = stringResource(R.string.in_hcim_past_refused),
                        leading = { ServiceIcon(Service.HealthConnect) },
                    )
                } else {
                    ActionRow(
                        stringResource(R.string.in_hcim_past),
                        actions.allowPast,
                        summary = stringResource(R.string.in_hcim_past_summary),
                    )
                }
            }
        }

        HcAccess.All -> {}
    }
}

/** The apps that saved glucose there, or that Sukrara is still looking, found none or couldn't look. */
@Composable
private fun Apps(
    ui: HcImportUi,
    actions: HcImportActions,
    busy: Greyed?,
    above: Boolean,
) {
    val look = ui.look
    val apps = (look as? HcLook.Found)?.apps.orEmpty()
    // before anything is allowed only Google Play's version has something to say here: why other apps aren't
    if (!ui.access.reads && ui.otherApps) return
    // nothing of Sukrara's own, and the row above asks for the rest
    if (ui.access == HcAccess.Own && ui.otherApps && look is HcLook.Found && apps.isEmpty()) return
    SettingsGroup(
        title = stringResource(R.string.in_hcim_apps),
        greyed = busy.takeUnless { above },
        greyedAbove = busy.takeIf { above },
    ) {
        if (ui.access.reads) {
            when (look) {
                is HcLook.Looking -> {
                    CardRow {
                        Text(stringResource(R.string.in_hcim_looking), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        look.reached?.let {
                            Text(stringResource(R.string.in_import_reached, dayWithYear(it)), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                HcLook.Failed -> {
                    ActionRow(
                        stringResource(DsR.string.ds_online_try_again),
                        actions.lookAgain,
                        summary = stringResource(R.string.in_hcim_look_failed),
                    )
                }

                is HcLook.Found -> {
                    // before the switches: nothing says whose glucose an app has, so none is on by itself
                    if (apps.any { it.app.kind.offered }) {
                        InfoRow(
                            stringResource(R.string.in_hcim_yours),
                            summary = stringResource(R.string.in_hcim_yours_summary),
                            icon = DsR.drawable.ds_ic_info,
                        )
                    }
                    if (apps.isEmpty()) {
                        InfoRow(
                            stringResource(if (ui.otherApps) R.string.in_hcim_none else R.string.in_hcim_none_own),
                            summary = if (ui.otherApps) stringResource(R.string.in_hcim_none_summary) else null,
                            icon = DsR.drawable.ds_ic_info,
                        )
                    }
                    for (row in apps) {
                        AppRow(row, actions)
                    }
                }
            }
        }
        if (!ui.otherApps) {
            ActionRow(stringResource(R.string.in_hcim_others), {}, greyed = Greyed(stringResource(R.string.in_hcim_play)))
        }
    }
}

@Composable
private fun AppRow(
    row: HcAppRow,
    actions: HcImportActions,
) {
    val app = row.app
    SwitchRow(
        row.label ?: stringResource(R.string.in_hcim_gone),
        row.on,
        { actions.turn(app, it) },
        summary = app.first?.let { readingsSince(app, it) },
        greyed =
            when (app.kind.takeUnless { row.on }) {
                null, HcKind.Own, HcKind.Sensor -> null
                HcKind.Few -> Greyed(stringResource(R.string.in_hcim_few))
                HcKind.Clipped -> Greyed(clippedText())
                HcKind.Other -> Greyed(stringResource(R.string.in_hcim_not_sensor))
            },
        leading = { PackageIcon(app.app) },
    )
}

/** "8,640 readings since 23 Nov 2026"; Sukrara's own: that it saved them. */
@Composable
private fun readingsSince(
    app: HcApp,
    first: Instant,
): String {
    val words = if (app.kind == HcKind.Own) R.plurals.in_hcim_own else R.plurals.in_hcim_readings
    return pluralStringResource(words, app.readings, number(app.readings), dayWithYear(first))
}

/** Lingo's range in the person's unit. */
@Composable
private fun clippedText(): String {
    val unit = LocalGlucoseUnit.current
    val locale = LocalConfiguration.current.locales[0]
    return stringResource(
        R.string.in_hcim_clipped,
        unit.text(HealthConnectHistory.CLIPPED_LOW, locale),
        unit.text(HealthConnectHistory.CLIPPED_HIGH, locale),
        unit.symbol,
    )
}

/** Import history's row to this page: what may be read, and how many other apps are on. */
data class HcImportRow(
    val access: HcAccess,
    val otherApps: Boolean = true,
    /** Other apps turned on (their missing readings come in by themselves). */
    val on: Int = 0,
    /** The last import didn't get to its end. */
    val unfinished: Boolean = false,
) {
    companion object {
        fun of(
            permissions: HcPermissions,
            otherApps: Boolean,
            choice: HcChoice,
        ) = HcImportRow(
            HealthConnectHistory.access(permissions, refused = false),
            otherApps,
            if (permissions.read) (choice.apps - HealthConnectHistory.OWN).size else 0,
            choice.unfinished,
        )
    }
}

@Composable
fun healthImportSummary(row: HcImportRow): String =
    when {
        row.unfinished -> stringResource(R.string.in_hcim_unfinished)
        row.on > 0 -> pluralStringResource(R.plurals.in_hcim_row_on, row.on, row.on)
        row.otherApps -> stringResource(R.string.in_hcim_row)
        else -> stringResource(R.string.in_hcim_row_own)
    }
