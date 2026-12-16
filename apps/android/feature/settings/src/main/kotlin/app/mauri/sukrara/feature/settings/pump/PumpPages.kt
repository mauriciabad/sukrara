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
 * beside the glucose ([iobBeside]), whether the treatments' mute lines show ([muteLines]: any kind's), and from the pump
 * hub the [source] linked (null = none), her [usual] now (u/h; null under a day of data), the pump's maximum [max]
 * (null = not sent) and her shape now ([card]; null = no pump data). [now] = the clock (epoch s); [readOnly] = a
 * follower mirroring the wearer's (the mirrored rows show her values and can't change).
 */
data class PumpUi(
    val look: PumpLook = PumpLook(),
    val user: Boolean = false,
    val iobBeside: Boolean = false,
    val muteLines: Boolean = true,
    val source: app.mauri.sukrara.core.model.pump.PumpSourceInfo? = null,
    val usual: Double? = null,
    val max: Double? = null,
    val card: PumpCard? = null,
    val now: Long = 0,
    val readOnly: Boolean = false,
    /** *Show icons* and each state's own switch as stored (kept while the icons are off). */
    val iconsOn: Boolean = true,
    val iconKinds: Set<FloorKind> = PumpLook.ICONS,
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

    /** *Automatic corrections* shows only where the source tells them apart from basal. */
    val corrections: Boolean get() = source?.caps?.separatesAutoBoluses == true

    /** The usual the pictures use: hers, else the made-up 780G's. */
    val shownUsual: Double get() = usual ?: PumpPreview.TYPICAL_USUAL

    /** Her shape now for the previews (its active insulin and rate, no state over it), else the tiles' typical moment (2u active, her usual going in). */
    fun preview(): PumpCard =
        card?.copy(states = emptyList(), bolus = null, extended = null, chart = null)
            ?: PumpPreview.card(now, PumpPreview.TILE_IOB, shownUsual, shownUsual)
}

/** What the pump pages change; each writes one schema setting ([GraphSettings.Pump]). */
class PumpActions(
    val user: (Boolean) -> Unit = {},
    val shape: (PumpShapeKind) -> Unit = {},
    val corrections: (Boolean) -> Unit = {},
    val window: (Double) -> Unit = {},
    /** *Full at*: a fixed rate (u/h), null = twice her usual. */
    val full: (Double?) -> Unit = {},
    val badges: (BadgeFormat) -> Unit = {},
    /** Her name for a mode, "" = her pump's word. */
    val modeName: (OverrideKind, String) -> Unit = { _, _ -> },
    val icons: (Boolean) -> Unit = {},
    val iconKind: (FloorKind, Boolean) -> Unit = { _, _ -> },
    val band: (FloorKind, Boolean) -> Unit = { _, _ -> },
    val flow: (Boolean) -> Unit = {},
    val muteLines: (Boolean) -> Unit = {},
    val iobBeside: (Boolean) -> Unit = {},
    val clockPrompt: (Boolean) -> Unit = {},
    val openLine: () -> Unit = {},
    val openBands: () -> Unit = {},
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
    private val clock: Clock,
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
                settings.flow(p.Icons),
                settings.flow(p.IconKinds),
                settings.flow(p.ClockPrompt),
            ) { u, i, on, k, clock ->
                listOf(u, i, on, clock) to PumpLook.kinds(k)
            },
            pump,
            combine(readOnly, medtrum, omnipod5) { ro, m, o -> Triple(ro, m, o) },
        ) { c, (flags, kinds), state, (ro, medtrum, omnipod5) ->
            val (user, iob, iconsOn, clockPrompt) = flags
            val now = clock.now().epochSecond
            val n = state.now(now, c.pumpParams())
            PumpUi(
                look = c.pump,
                user = user,
                iobBeside = iob,
                muteLines = MarkShow.KINDS.any { c.marks.has(it, MarkShow.LINE) },
                source = state.source,
                usual = n?.usual,
                max = state.maxBasal,
                card = PumpCard.of(state, now, c.pumpParams()),
                now = now,
                readOnly = ro,
                iconsOn = iconsOn,
                iconKinds = kinds,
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
            shape = { set(p.Shape, it.id) },
            corrections = { set(p.Corrections, it) },
            window = { set(p.Window, it) },
            full = { fixed ->
                viewModelScope.launch {
                    if (fixed != null) settings.set(p.Fixed, fixed)
                    settings.set(p.Full, if (fixed != null) GraphSettings.Pump.FULL_FIXED else GraphSettings.Pump.FULL_USUAL)
                }
            },
            badges = { set(p.Badges, it.id) },
            modeName = { kind, name -> set(p.ModeNames, PumpLook.modeNamesText(look().modeNames + (kind to name.trim()))) },
            icons = { set(p.Icons, it) },
            iconKind = { kind, on ->
                viewModelScope.launch {
                    settings.update(p.IconKinds) { t -> PumpLook.kindsText(PumpLook.kinds(t).let { if (on) it + kind else it - kind }) }
                }
            },
            band = { kind, on ->
                viewModelScope.launch {
                    settings.update(p.Bands) { t -> PumpLook.bandsText(PumpLook.bands(t).let { if (on) it + kind else it - kind }) }
                }
            },
            flow = { set(p.Flow, it) },
            muteLines = { on ->
                viewModelScope.launch {
                    settings.update(
                        GraphSettings.Marks,
                    ) { GraphSettings.pumpMarks(MarkShow.parse(it), pump = !on).text }
                }
            },
            iobBeside = { set(p.IobBeside, it) },
            clockPrompt = { set(p.ClockPrompt, it) },
        )
}

/** The page's ground under a picture: dark when its colour is. */
private fun Color.dark() = luminance() < 0.5f

/**
 * [card]'s shape in [kind] as the card draws it (`PumpPreview`, the renderer), centred in a [size] box on [ground]:
 * decorative (the row or the grid says it in words).
 */
@Composable
private fun ShapePicture(
    card: PumpCard,
    kind: PumpShapeKind,
    fullFixed: Double?,
    now: Long,
    ground: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val words = CardWords.of(LocalContext.current.resources)
    Canvas(modifier.size(size)) {
        drawIntoCanvas {
            PumpPreview.draw(
                it.nativeCanvas,
                card,
                kind,
                fullFixed,
                now,
                words,
                this.size.width / 2,
                this.size.height / 2,
                this.size.minDimension * 0.42f,
                density,
                ground.toArgb(),
                ground.dark(),
            )
        }
    }
}

/** [kind]'s floor-line icon as the chart draws it, in a row's icon box; decorative. */
@Composable
private fun FloorIconPicture(kind: FloorKind) {
    val ground = MaterialTheme.colorScheme.surfaceBright
    Canvas(Modifier.size(24.dp)) {
        drawIntoCanvas { PumpPreview.floorIcon(it.nativeCanvas, kind, RectF(0f, 0f, size.width, size.height), ground.dark(), density) }
    }
}

/** The summary adds what the title doesn't: only an AAPS-style source's own word (SMBs). */
@Composable
private fun correctionsOn(ui: PumpUi): String =
    stringResource(
        if (ui.source?.algorithm == PumpAlgorithm.Phone) R.string.st_pump_corrections_smb else R.string.st_pump_corrections_on,
    )

private sealed interface PumpDialog {
    data object Window : PumpDialog

    data object Fixed : PumpDialog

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

/** The badge formats with their titles, and the example each says (the same insulin badge: 112u, two days left). */
private val BADGES =
    listOf(
        BadgeFormat.BOTH to R.string.st_pump_badges_both,
        BadgeFormat.UNITS to R.string.st_pump_badges_units,
        BadgeFormat.TIME to R.string.st_pump_badges_time,
        BadgeFormat.TIME_FIRST to R.string.st_pump_badges_time_first,
    )

/**
 * Settings › Insulin pump (docs/50 "Settings"): *I use an insulin pump* while no pump is linked (off: only the switch
 * and what it does), then Active insulin (*Shape* as tiles drawn by the renderer, *How to read it*, *Automatic
 * corrections* where the source tells them apart, *Time counted*, *Full at* with her own shape under each choice), what
 * the badges say, her names for the modes, the chart (the line's icons, the bands, insulin flowing, mute lines) and
 * active insulin beside the glucose. A follower on *Their settings* sees the mirrored rows read-only.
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
    val label = numberLabeler()
    val rate: (Double) -> String = { label(SettingsSpec.RATE_FIXED, it) }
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

        SettingsGroup(title = stringResource(R.string.st_pump_active)) {
            val tiles =
                PumpShapeKind.entries.map { k ->
                    PreviewTile(
                        stringResource(
                            if (k ==
                                PumpShapeKind.DROP
                            ) {
                                R.string.st_pump_shape_drop
                            } else {
                                R.string.st_pump_shape_cookie
                            },
                        ),
                    ) { ground ->
                        ShapePicture(ui.preview(), k, look.fullFixed, ui.now, ground, 88.dp)
                    }
                }
            Text(
                stringResource(R.string.st_pump_shape),
                Modifier.padding(start = 16.dp, top = 12.dp),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            PreviewTiles(tiles, PumpShapeKind.entries.indexOf(look.shape), { actions.shape(PumpShapeKind.entries[it]) })
            if (ui.corrections) {
                SwitchRow(
                    stringResource(R.string.st_pump_corrections),
                    look.corrections,
                    actions.corrections,
                    summary =
                        if (look.corrections) {
                            correctionsOn(ui)
                        } else {
                            stringResource(R.string.st_pump_corrections_off)
                        },
                    readOnly = ui.readOnly,
                )
            }
            ValueRow(
                stringResource(R.string.st_pump_window),
                label(SettingsSpec.RATE_WINDOW, look.windowMin.toDouble()),
                { dialog = PumpDialog.Window },
                readOnly = ui.readOnly,
            )
        }
        HowToRead(ui)

        // the note above says whose these are
        SettingsGroup(
            Modifier.selectableGroup(),
            title = stringResource(R.string.st_pump_full),
            greyedAbove = greyedReadOnly(ui.readOnly),
        ) {
            val twice = ui.usual?.let { 2 * it }
            RadioRow(
                stringResource(R.string.st_pump_full_usual),
                look.fullFixed == null,
                { actions.full(null) },
                summary = twice?.let(rate) ?: stringResource(R.string.st_pump_full_none),
                leading = {
                    ShapePicture(
                        ui.preview(),
                        look.shape,
                        null,
                        ui.now,
                        MaterialTheme.colorScheme.surfaceBright,
                        40.dp,
                    )
                },
            )
            RadioRow(
                stringResource(R.string.st_pump_full_fixed),
                look.fullFixed != null,
                { dialog = PumpDialog.Fixed },
                summary = look.fullFixed?.let(rate) ?: stringResource(R.string.st_pump_full_choose),
                leading = {
                    ShapePicture(
                        ui.preview(),
                        look.shape,
                        look.fullFixed ?: SettingsSpec.RATE_FIXED.default,
                        ui.now,
                        MaterialTheme.colorScheme.surfaceBright,
                        40.dp,
                    )
                },
            )
        }

        SettingsGroup(
            Modifier.selectableGroup(),
            title = stringResource(R.string.st_pump_badges),
            greyedAbove = greyedReadOnly(ui.readOnly),
        ) {
            for ((f, title) in BADGES) {
                RadioRow(
                    stringResource(title),
                    look.badges == f,
                    { actions.badges(f) },
                    // what an insulin badge says with it: the choice's own picture in words
                    summary = f.text("112u", "2d"),
                )
            }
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

        SettingsGroup(title = stringResource(R.string.st_pump_chart)) {
            val n = PumpLook.ICON_OPTIONS.count { it in look.icons }
            NavigationRow(
                stringResource(R.string.st_pump_line),
                actions.openLine,
                summary =
                    when {
                        n == 0 -> stringResource(R.string.st_pump_line_off)
                        n == PumpLook.ICON_OPTIONS.size -> stringResource(R.string.st_pump_line_all)
                        else -> stringResource(R.string.st_pump_line_some, n, PumpLook.ICON_OPTIONS.size)
                    },
                leading = { FloorIconPicture(FloorKind.PAUSED) },
            )
            val b = PumpLook.BAND_OPTIONS.count { it in look.bands }
            NavigationRow(
                stringResource(R.string.st_pump_bands),
                actions.openBands,
                summary =
                    if (b == 0) {
                        stringResource(R.string.st_pump_bands_none)
                    } else {
                        stringResource(R.string.st_pump_bands_some, b, PumpLook.BAND_OPTIONS.size)
                    },
                icon = DsR.drawable.ds_ic_monitoring,
            )
            SwitchRow(
                stringResource(R.string.st_pump_flow),
                look.flow,
                actions.flow,
                summary = stringResource(R.string.st_pump_flow_summary),
                readOnly = ui.readOnly,
            )
            SwitchRow(
                stringResource(R.string.st_pump_mute),
                ui.muteLines,
                actions.muteLines,
                summary = stringResource(R.string.st_pump_mute_summary),
                readOnly = ui.readOnly,
            )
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
        PumpDialog.Window -> {
            NumberDialog(
                stringResource(R.string.st_pump_window),
                NumberInput(SettingsSpec.RATE_WINDOW),
                look.windowMin.toDouble(),
                { label(SettingsSpec.RATE_WINDOW, it) },
                close,
            ) { actions.window(it) }
        }

        PumpDialog.Fixed -> {
            // pre-filled with twice her usual (the rate the shape fills at now), else the last fixed rate
            val start = look.fullFixed ?: ui.usual?.let { SettingsSpec.RATE_FIXED.coerce(2 * it) } ?: SettingsSpec.RATE_FIXED.default
            val usual =
                ui.usual?.let { stringResource(R.string.st_pump_usual_is, rate(it)) } ?: stringResource(R.string.st_pump_usual_unknown)
            val max = ui.max?.let { stringResource(R.string.st_pump_max_is, rate(it)) } ?: stringResource(R.string.st_pump_max_unknown)
            NumberDialog(
                stringResource(R.string.st_pump_full_fixed),
                NumberInput(SettingsSpec.RATE_FIXED),
                start,
                rate,
                close,
                live = { "$usual\n$max" },
            ) { actions.full(it) }
        }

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

/**
 * *How to read it* (the prototype's style picker): the chosen shape across active insulin (0, 0.5, 2, 8u) and down what
 * the pump gives now (none, low, her usual, a lot), then the states that change it (a bolus, paused, stopped, no data),
 * every shape drawn by the renderer; one sentence for TalkBack, the footer says how to read the number.
 */
@Composable
private fun HowToRead(
    ui: PumpUi,
    modifier: Modifier = Modifier,
) {
    val kind = ui.look.shape
    val ground = MaterialTheme.colorScheme.background
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val a11y = stringResource(R.string.st_pump_how_a11y)
    val rows = listOf(R.string.st_pump_how_none, R.string.st_pump_how_low, R.string.st_pump_how_usual, R.string.st_pump_how_lot)
    val others =
        listOf(
            PumpPreview.Other.BOLUS to R.string.st_pump_how_bolus,
            PumpPreview.Other.PAUSED to R.string.st_pump_how_paused,
            PumpPreview.Other.STOPPED to R.string.st_pump_how_stopped,
            PumpPreview.Other.NO_DATA to R.string.st_pump_how_no_data,
        )
    Column(modifier) {
        Text(
            stringResource(R.string.st_pump_how),
            Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                .padding(12.dp)
                .clearAndSetSemantics { contentDescription = a11y },
        ) {
            Row {
                Box(Modifier.width(LABEL_W))
                Text(
                    stringResource(R.string.st_pump_how_across),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                )
            }
            Row {
                Box(Modifier.width(LABEL_W))
                for (v in PumpPreview.COLUMNS) {
                    Text(
                        if (v == 0.0) "0" else "${if (v % 1.0 == 0.0) v.toInt() else v}u",
                        Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = soft,
                    )
                }
            }
            Text(
                stringResource(R.string.st_pump_how_down),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = ink,
            )
            for ((r, title) in rows.withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(title), Modifier.width(LABEL_W), style = MaterialTheme.typography.labelMedium, color = soft)
                    for (c in PumpPreview.COLUMNS.indices) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            ShapePicture(PumpPreview.cell(ui.now, r, c, ui.shownUsual), kind, null, ui.now, ground, 64.dp)
                        }
                    }
                }
            }
            Box(
                Modifier
                    .padding(vertical = 8.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
            )
            Row {
                for ((o, title) in others) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        ShapePicture(PumpPreview.other(ui.now, o, ui.shownUsual), kind, null, ui.now, ground, 56.dp)
                        Text(stringResource(title), style = MaterialTheme.typography.labelMedium, color = soft)
                    }
                }
            }
        }
        FooterText(stringResource(R.string.st_pump_how_footer))
    }
}

private val LABEL_W = 56.dp

/** The floor line's states with their rows' titles (schema options `pumpIcon`, in their order). */
private val STATES =
    mapOf(
        FloorKind.HOLDING to R.string.st_pump_state_holding,
        FloorKind.PAUSED to R.string.st_pump_state_paused,
        FloorKind.STOPPED to R.string.st_pump_state_stopped,
        FloorKind.LIMITED to R.string.st_pump_state_limited,
        FloorKind.MANUAL to R.string.st_pump_state_manual,
        FloorKind.LESS to R.string.st_pump_mode_less,
        FloorKind.MORE to R.string.st_pump_mode_more,
        FloorKind.SLEEP to R.string.st_pump_mode_sleep,
    )

/**
 * Settings › Insulin pump › States on the line: *Show icons* (main switch), then one switch per state with its icon as
 * the line draws it. Off keeps each state's choice for when it's on again.
 */
@Composable
fun PumpLineContent(
    ui: PumpUi,
    actions: PumpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val on = ui.iconsOn
    SettingsPage(stringResource(R.string.st_pump_line), onBack, modifier) {
        SettingsGroup {
            MainSwitchRow(stringResource(R.string.st_pump_line_icons), on, actions.icons, readOnly = ui.readOnly)
        }
        if (on) {
            SettingsGroup(title = stringResource(R.string.st_pump_line_group)) {
                for (k in PumpLook.ICON_OPTIONS) {
                    SwitchRow(
                        stringResource(STATES.getValue(k)),
                        k in ui.iconKinds,
                        { actions.iconKind(k, it) },
                        readOnly = ui.readOnly,
                        leading = { FloorIconPicture(k) },
                    )
                }
            }
        }
        FooterText(stringResource(R.string.st_pump_line_footer))
    }
}

/** Settings › Insulin pump › Bands: one switch per state (paused and stopped together), the bands table's defaults. */
@Composable
fun PumpBandsContent(
    ui: PumpUi,
    actions: PumpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsPage(stringResource(R.string.st_pump_bands), onBack, modifier) {
        SettingsGroup(title = stringResource(R.string.st_pump_bands_group)) {
            for (k in PumpLook.BAND_OPTIONS) {
                SwitchRow(
                    stringResource(if (k == FloorKind.PAUSED) R.string.st_pump_band_paused else STATES.getValue(k)),
                    k in ui.look.bands,
                    { actions.band(k, it) },
                    readOnly = ui.readOnly,
                    leading = { FloorIconPicture(k) },
                )
            }
        }
        FooterText(stringResource(R.string.st_pump_bands_footer))
    }
}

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
