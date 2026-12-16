// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.PreviewTile
import app.mauri.sukrara.designsystem.rows.PreviewTiles
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.shapeName
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.BadgeFormat
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.FloorKind
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.MarkShow
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.graph.PumpPreview
import app.mauri.sukrara.graph.PumpShapeKind
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * What Settings › Insulin pump shows: the [look] (`GraphConfig.pump`), *I use an insulin pump* ([user]), active insulin
 * beside the glucose ([iobBeside]) and from the pump hub the [source] linked (null = none). [readOnly] = a follower
 * mirroring the wearer's (the mirrored rows show her values and can't change).
 */
data class PumpUi(
    val look: PumpLook = PumpLook(),
    val user: Boolean = false,
    val iobBeside: Boolean = false,
    val source: app.mauri.sukrara.core.model.pump.PumpSourceInfo? = null,
    val readOnly: Boolean = false,
    /** Every pump source the hub holds (`PumpState.attached`): AAPS's broadcast among them once it spoke. */
    val attached: List<String> = emptyList(),
    /** Medtrum EasyView's account: whose pump, else the email; null = not signed in. */
    val medtrum: String? = null,
    /** The new-time-zone prompt's switch (`pump.clockPrompt`). */
    val clockPrompt: Boolean = true,
    /** Omnipod 5's reader: on or off; null = no row (off, and Omnipod 5 isn't on this phone). */
    val omnipod5: Boolean? = null,
    /** Omnipod 5's reader is on and its pump isn't shown: the glucose shown is someone else's (`PumpPerson`). */
    val omnipod5Withheld: Boolean = false,
) {
    /** The pump's clock is known only through CareLink: the new-time-zone prompt's switch shows there. */
    val clock: Boolean get() = source?.id == "minimed"

    /** The page's rows show: a pump is linked, or she says she uses one. */
    val on: Boolean get() = source != null || user
}

/** What the pump pages change; each writes one schema setting ([GraphSettings.Pump]). */
class PumpActions(
    val user: (Boolean) -> Unit = {},
    /** Her name for a mode, "" = her pump's word. */
    val modeName: (OverrideKind, String) -> Unit = { _, _ -> },
    val iobBeside: (Boolean) -> Unit = {},
    val clockPrompt: (Boolean) -> Unit = {},
    /** Active insulin shape, and Graph, where what the card shows of the pump is set. */
    val openShape: () -> Unit = {},
    val openGraph: () -> Unit = {},
    /** The Pump page: the set's types and reminders live there. */
    val openInfusionSet: () -> Unit = {},
    /** Settings › Insulin pump › Medtrum EasyView. */
    val openMedtrum: () -> Unit = {},
    /** Settings › Insulin pump › Omnipod 5. */
    val openOmnipod5: () -> Unit = {},
)

/** The pump pages' state and edits: [GraphSettings.Pump]'s settings over the pump hub's [pump] state. */
class PumpViewModel(
    private val settings: SettingsRepository,
    pump: Flow<PumpState>,
    readOnly: Flow<Boolean>,
    /** She no longer uses a pump: her Alert sources answer goes too (SPEC §2: no preset outlives its page). */
    private val forgetRings: suspend () -> Unit = {},
    medtrum: Flow<String?> = kotlinx.coroutines.flow.flowOf(null),
    omnipod5: Flow<Boolean?> = kotlinx.coroutines.flow.flowOf(null),
) : ViewModel() {
    private val p = GraphSettings.Pump

    val ui: StateFlow<PumpUi?> =
        combine(
            GraphSettings.config(settings),
            combine(
                settings.flow(p.User),
                settings.flow(p.IobBeside),
                settings.flow(p.ClockPrompt),
                ::Triple,
            ),
            pump,
            combine(readOnly, medtrum, omnipod5) { ro, m, o -> Triple(ro, m, o) },
        ) { c, (user, iob, clockPrompt), state, (ro, medtrum, omnipod5) ->
            PumpUi(
                look = c.pump,
                user = user,
                iobBeside = iob,
                source = state.source,
                readOnly = ro,
                attached = state.attached,
                medtrum = medtrum,
                clockPrompt = clockPrompt,
                omnipod5 = omnipod5,
                omnipod5Withheld = "omnipod5" in state.withheld,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun <T : Any> set(
        s: Setting<T>,
        v: T,
    ) {
        viewModelScope.launch { settings.set(s, v) }
    }

    private fun look(): PumpLook = ui.value?.look ?: PumpLook()

    val actions =
        PumpActions(
            user = { on ->
                viewModelScope.launch {
                    GraphSettings.usePump(settings, on)
                    if (!on) forgetRings()
                }
            },
            modeName = { kind, name -> set(p.ModeNames, PumpLook.modeNamesText(look().modeNames + (kind to name.trim()))) },
            iobBeside = { set(p.IobBeside, it) },
            clockPrompt = { set(p.ClockPrompt, it) },
        )
}

private sealed interface PumpDialog {
    data class Mode(
        val kind: OverrideKind,
    ) : PumpDialog
}

/** The modes she can rename, with their rows' titles. */
private val MODES =
    listOf(
        OverrideKind.Less to R.string.st_pump_mode_less,
        OverrideKind.More to R.string.st_pump_mode_more,
        OverrideKind.Sleep to R.string.st_pump_mode_sleep,
    )

/**
 * Settings › Insulin pump (docs/50 "Settings"): *I use an insulin pump* while no pump is linked (off: only the switch and
 * what it does), where its data comes from, the pump's clock, the active insulin's shape, her names for the modes, and
 * active insulin beside the glucose in the chip. What the card shows of the pump is in Metrics and Graph (#315): *See
 * also*. A follower on *Their settings* sees the mirrored rows read-only.
 */
@Suppress("ktlint:compose:content-slot-reused") // drawn once at the top (the rule counts the early return as a branch)
@Composable
fun PumpContent(
    ui: PumpUi,
    actions: PumpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit = {},
) {
    var dialog by remember { mutableStateOf<PumpDialog?>(null) }
    val look = ui.look
    SettingsPage(stringResource(R.string.st_pump_title), onBack, modifier) {
        app.mauri.sukrara.feature.settings.graph
            .PreviewCard(preview)
        if (ui.source == null) {
            SettingsGroup {
                MainSwitchRow(
                    stringResource(R.string.st_pump_user),
                    ui.user,
                    actions.user,
                    note = stringResource(if (ui.user) R.string.st_pump_no_source else R.string.st_pump_user_off),
                )
            }
        }
        // AAPS on this phone: how to bring its pump here, then where it comes from (docs/54 I3)
        val aaps = rememberAapsInstalled()
        when {
            ui.source?.id == AapsSystem.ID -> FooterText(stringResource(R.string.st_pump_aaps_on))
            aaps && AapsSystem.ID !in ui.attached -> FooterText(stringResource(R.string.st_pump_aaps_off))
        }
        // a pump read from its maker's cloud: Medtrum EasyView's follower account (docs/54 I5), whether or not she said
        // she uses a pump yet (signing in is how a Medtrum pump comes to Sukrara)
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_pump_medtrum),
                actions.openMedtrum,
                // not on the card yet, signed in or not: whose pump the account follows isn't known (PumpPerson)
                summary = stringResource(R.string.st_pump_medtrum_withheld),
                icon = DsR.drawable.ds_ic_cloud,
            )
            // Omnipod 5 on this phone (docs/54 I4): its notifications, read once she turns it on; the row stays while on
            ui.omnipod5?.let { on ->
                NavigationRow(
                    stringResource(R.string.st_pump_omnipod5),
                    actions.openOmnipod5,
                    summary =
                        stringResource(
                            when {
                                !on -> R.string.st_pump_omnipod5_off
                                ui.omnipod5Withheld -> R.string.st_pump_omnipod5_withheld
                                else -> R.string.st_pump_omnipod5_on
                            },
                        ),
                    icon = if (on) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
                )
            }
        }
        if (!ui.on) return@SettingsPage

        SettingsGroup {
            // the new-time-zone prompt: CareLink tells the pump's clock (docs/54 L3)
            if (ui.clock) {
                SwitchRow(
                    stringResource(R.string.st_pump_clock),
                    ui.clockPrompt,
                    actions.clockPrompt,
                    summary = stringResource(R.string.st_pump_clock_summary),
                    icon = DsR.drawable.ds_ic_schedule,
                    modifier = Modifier.testTag("pump-clock-prompt"),
                )
            }
        }

        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_iob_shape),
                actions.openShape,
                summary =
                    stringResource(
                        R.string.st_iob_shape_summary,
                        stringResource(shapeName(look.shape)),
                        numberLabeler()(SettingsSpec.RATE_WINDOW, look.windowMin.toDouble()),
                    ),
                icon = DsR.drawable.ds_ic_dia_active_insulin,
            )
        }
        SettingsGroup(title = stringResource(R.string.st_pump_modes)) {
            for ((kind, title) in MODES) {
                ValueRow(
                    stringResource(title),
                    look.modeNames[kind] ?: stringResource(R.string.st_pump_mode_system),
                    { dialog = PumpDialog.Mode(kind) },
                    readOnly = ui.readOnly,
                )
            }
        }

        SettingsGroup {
            SwitchRow(
                stringResource(R.string.st_pump_iob),
                ui.iobBeside,
                actions.iobBeside,
                summary = stringResource(R.string.st_pump_iob_summary),
            )
        }
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_graph_title),
                    stringResource(R.string.st_pump_see_graph),
                    Section.Graph,
                    actions.openGraph,
                ),
                SeeAlsoLink(
                    stringResource(R.string.st_set_title),
                    stringResource(R.string.st_set_overview),
                    Section.InfusionSet,
                    actions.openInfusionSet,
                ),
            ),
        )
    }

    val close = { dialog = null }
    when (val d = dialog) {
        is PumpDialog.Mode -> {
            ModeNameDialog(
                stringResource(MODES.first { it.first == d.kind }.second),
                look.modeNames[d.kind].orEmpty(),
                { actions.modeName(d.kind, it) },
                close,
            )
        }

        null -> {}
    }
}

/** Her name for a mode: typed (one line), *Save*; *Use the pump's word* while she has one; *Cancel* changes nothing. */
@Composable
private fun ModeNameDialog(
    title: String,
    current: String,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.st_pump_mode_dialog_text))
                OutlinedTextField(
                    typed,
                    { typed = it.take(MAX_NAME) },
                    label = { Text(stringResource(R.string.st_pump_mode_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Greyable(greyedUnless(typed.isNotBlank(), stringResource(R.string.st_needs_name))) { usable ->
                TextButton(
                    onClick = {
                        onSave(typed)
                        onClose()
                    },
                    enabled = usable,
                ) { Text(stringResource(R.string.st_pump_mode_save)) }
            }
        },
        dismissButton = {
            Row {
                if (current.isNotEmpty()) {
                    TextButton(onClick = {
                        onSave("")
                        onClose()
                    }) { Text(stringResource(R.string.st_pump_mode_reset)) }
                }
                TextButton(onClick = onClose) { Text(stringResource(R.string.st_cancel)) }
            }
        },
    )
}

/** A slot is narrow: her names stay short (docs/50: "the system's word, short"). */
private const val MAX_NAME = 16

/** One of AAPS's builds is on this phone (its broadcast can bring the pump), looked up off the main thread. */
@Composable
private fun rememberAapsInstalled(): Boolean {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        on =
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                AapsSystem.PACKAGES.any { pkg ->
                    runCatching {
                        ctx.packageManager.getApplicationInfo(
                            pkg,
                            android.content.pm.PackageManager.ApplicationInfoFlags
                                .of(0),
                        )
                    }.isSuccess
                }
            }
    }
    return on
}
