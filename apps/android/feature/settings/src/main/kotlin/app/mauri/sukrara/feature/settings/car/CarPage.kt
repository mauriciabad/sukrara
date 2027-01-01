// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CarPort
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.minimed.AccessReader
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.GreyedFix
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.PreviewTile
import app.mauri.sukrara.designsystem.rows.PreviewTiles
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.ConfirmDialog
import app.mauri.sukrara.feature.settings.LocalExampleQuiet
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewFrame
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.StateStrip
import app.mauri.sukrara.feature.settings.graph.SHOWN
import app.mauri.sukrara.feature.settings.graph.shownName
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.showsYours
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CarCover
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.CoverLook
import app.mauri.sukrara.graph.CoverShape
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.cover
import app.mauri.sukrara.graph.wholeOnly
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * What Settings › Android Auto shows: the person's [choices], what the phone and the car say ([car]), the graph's settings, and who else
 * uses the notification access ([reader]).
 */
data class CarUi(
    val choices: CarChoices = CarChoices(),
    val car: CarState = CarState(),
    val config: GraphConfig = GraphConfig(),
    val reader: AccessReader? = null,
)

/** What the page does; the setters store a choice, the others open a page. */
class CarActions(
    val setOn: (Boolean) -> Unit = {},
    val setLook: (CoverLook) -> Unit = {},
    val setSize: (CoverSize) -> Unit = {},
    val setLabels: (Boolean) -> Unit = {},
    /** Null = Same as the app. */
    val setMetrics: (Int?) -> Unit = {},
    val setOwnCard: (Boolean) -> Unit = {},
    /** Android's notification access page, or App info while that comes first ([AccessWalk]). */
    val openAccess: () -> Unit = {},
    /** Android Auto's page on Google Play: installs it, or turns it on again. */
    val getAndroidAuto: () -> Unit = {},
    val openMetrics: () -> Unit = {},
    val openGraph: () -> Unit = {},
    val setScreen: (Boolean) -> Unit = {},
    val setLarge: (Boolean) -> Unit = {},
    val setFullArea: (Boolean) -> Unit = {},
    val launcherHelp: (() -> Unit)? = null,
    val setUseHeaderSpace: (Boolean) -> Unit = {},
)

/** A build, or a test, without the car's module: Android Auto isn't there. */
object NoCar : CarPort {
    override val state: StateFlow<CarState> = MutableStateFlow(CarState(installed = false))

    override val carMayTap: StateFlow<Boolean?> = MutableStateFlow(false)

    override fun refresh() = Unit

    override fun openAccess() = Unit

    override fun openAppInfo() = Unit

    override fun showLetter(letter: Char?) = Unit
}

class CarViewModel(
    private val settings: SettingsRepository,
    private val port: CarPort,
    /** The readings come from a pump that sends its own arrow: the car draws that one, so the page does too. */
    pumpArrows: Flow<Boolean>,
    reader: Flow<AccessReader?> = flowOf(null),
) : ViewModel() {
    val ui: StateFlow<CarUi?> =
        // the page never waits for the reader, which asks the source and the pump
        combine(
            CarSettings.choices(settings),
            port.state,
            GraphSettings.config(settings, pumpArrows),
            reader.onStart { emit(null) },
            ::CarUi,
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun <T : Any> set(
        setting: Setting<T>,
        value: T,
    ) {
        viewModelScope.launch { settings.set(setting, value) }
    }

    fun setScreen(on: Boolean) = set(CarSettings.Screen, on)

    fun setFullArea(full: Boolean) = set(CarSettings.FullArea, full)

    fun setUseHeaderSpace(on: Boolean) = set(CarSettings.UseHeaderSpace, on)

    fun setLarge(on: Boolean) = set(CarSettings.Large, on)

    fun setOn(on: Boolean) = set(CarSettings.On, on)

    fun setLook(look: CoverLook) = set(CarSettings.Look, look.key)

    fun setSize(size: CoverSize) = set(CarSettings.Size, size.key)

    fun setLabels(on: Boolean) = set(CarSettings.AxisLabels, on)

    fun setMetrics(n: Int?) = set(CarSettings.Metrics, n?.toString() ?: CarChoices.SAME_AS_APP)

    fun setOwnCard(on: Boolean) = set(CarSettings.OwnCard, on)

    /** The access may have changed on Android's page. */
    fun refresh() = port.refresh()

    fun openAccess() = port.openAccess()

    fun openAppInfo() = port.openAppInfo()
}

/** A look's name ([CoverLook]). */
@StringRes
fun coverLookName(look: CoverLook): Int =
    when (look) {
        CoverLook.MINI -> R.string.st_car_look_mini
        CoverLook.NUMBER -> R.string.st_car_look_number
        CoverLook.GRAPH -> R.string.st_car_look_graph
        CoverLook.HALF -> R.string.st_car_look_half
        CoverLook.CORNER -> R.string.st_car_look_corner
    }

/** What a look's picture shows, for TalkBack. */
@StringRes
private fun coverLookSpoken(look: CoverLook): Int =
    when (look) {
        CoverLook.MINI -> R.string.st_car_look_mini_spoken
        CoverLook.NUMBER -> R.string.st_car_look_number_spoken
        CoverLook.GRAPH -> R.string.st_car_look_graph_spoken
        CoverLook.HALF -> R.string.st_car_look_half_spoken
        CoverLook.CORNER -> R.string.st_car_look_corner_spoken
    }

/** The looks in the page's order: the default first. */
private val LOOKS = listOf(CoverLook.MINI, CoverLook.NUMBER, CoverLook.GRAPH, CoverLook.HALF, CoverLook.CORNER)

/**
 * Settings › Android Auto (docs/58): first the car app and the two ways it can fill its area. Then the independent
 * glucose display on the cover of what plays in the car. Its main switch, the
 * notification access it needs ([access] = what the row says now), what the car shows now, the cover as the car draws it with
 * the example's glucose or the person's own ([ownCard]), and the choices: how large, which decides the looks there is room for,
 * the look, each by its picture, the axis labels, how many metrics, Sukrara's card. [pump]: with a pump that sends its active
 * insulin.
 */
@Composable
fun CarContent(
    ui: CarUi,
    actions: CarActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    access: CarAccess = if (ui.car.access) CarAccess.Allowed else CarAccess.Off,
    pump: Boolean = false,
    preview: OwnPreview = OwnPreview(),
    launcher: Boolean = true,
    supportsFullArea: Boolean = true,
    ownCard: @Composable () -> CardModel? = { null },
) {
    val choices = ui.choices
    val cover = choices.cover(ui.config)
    var asking by rememberSaveable { mutableStateOf(false) }
    var choosingMetrics by rememberSaveable { mutableStateOf(false) }
    var askingWhole by rememberSaveable { mutableStateOf(false) }
    // THE page's one way to a size, whatever was tapped: *Whole cover* is stored only by the question's own button
    val chooseSize = { size: CoverSize ->
        if (size == CoverSize.WHOLE && choices.size != CoverSize.WHOLE) askingWhole = true else actions.setSize(size)
    }
    ConfirmsAccess(ui.car.access)
    val needsAuto =
        greyedUnless(
            ui.car.installed,
            stringResource(R.string.st_car_needs),
            GreyedFix(stringResource(R.string.st_car_get), actions.getAndroidAuto),
        )
    val off = needsAuto ?: greyedBySwitch(choices.on)
    val own = if (preview.showsYours(null)) ownCard() else null
    val scene = CoverScene(ui.config, pump, own)
    SettingsPage(stringResource(R.string.st_car_title), onBack, modifier) {
        val unavailable = greyedUnless(launcher, stringResource(R.string.st_car_github))
        MainSwitchRow(
            stringResource(R.string.st_car_screen),
            launcher && choices.screen,
            actions.setScreen,
            greyed = unavailable ?: needsAuto,
            note = stringResource(if (launcher) R.string.st_car_screen_what else R.string.st_car_github),
        )
        val displayOff = unavailable ?: needsAuto ?: greyedBySwitch(choices.screen)
        GreyedBelow(displayOff) {
            SettingsGroup {
                SwitchRow(
                    stringResource(R.string.st_car_large),
                    choices.large,
                    actions.setLarge,
                    summary = stringResource(R.string.st_car_large_what),
                    icon = DsR.drawable.ds_ic_monitoring,
                )
                SwitchRow(
                    stringResource(R.string.st_car_header_space),
                    choices.useHeaderSpace,
                    actions.setUseHeaderSpace,
                    summary = stringResource(R.string.st_car_header_space_what),
                    greyed = greyedUnless(supportsFullArea && choices.fullArea, stringResource(R.string.st_car_header_space_needs)),
                )
            }
        }
        // PreviewTiles has its own page margins. Leave the Example / Your data selector usable when the display is off.
        PreviewFrame(preview, ground = false, horizontalPadding = 0.dp) {
            GreyedBelow(displayOff) {
                CarDisplayPreview(scene, choices, supportsFullArea, actions.setFullArea)
            }
        }
        if (launcher) {
            FooterText(stringResource(if (supportsFullArea) R.string.st_car_visibility else R.string.st_car_compact_visibility))
            actions.launcherHelp?.let { open ->
                SettingsGroup {
                    NavigationRow(
                        stringResource(R.string.st_car_launcher_help),
                        open,
                        summary = stringResource(R.string.st_car_launcher_help_summary),
                        icon = DsR.drawable.ds_ic_open_in_new,
                    )
                }
            }
        }
        MainSwitchRow(
            stringResource(R.string.st_car_on),
            choices.on,
            // without the access nothing would show: it is on once the person goes on to it
            { on -> if (on && !ui.car.access) asking = true else actions.setOn(on) },
            greyed = needsAuto,
            note = stringResource(if (choices.on && !ui.car.access) R.string.st_car_on_waits else R.string.st_car_on_what),
        )
        GreyedBelow(off) {
            SettingsGroup {
                AccessRow(access, ui.reader, choices.on, actions.openAccess)
                InfoRow(
                    stringResource(R.string.st_car_now),
                    summary = nowText(ui.car, choices.on),
                    icon = DsR.drawable.ds_ic_directions_car,
                )
            }
        }
        PreviewFrame(preview) { CoverPreview(scene, cover) }
        GreyedBelow(off) {
            SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_car_size)) {
                for (size in CoverSize.entries) SizeRow(size, scene, choices, chooseSize)
            }
        }
        WaitingLook(choices, cover, usable = off == null) { chooseSize(CoverSize.WHOLE) }
        // of neither size (docs/58), and it counts before the switch is on: never greyed
        FooterText(stringResource(R.string.st_car_tall))
        GreyedBelow(off) {
            SettingsGroup(title = stringResource(R.string.st_car_look)) { Looks(scene, choices, actions.setLook) }
            SettingsGroup {
                SwitchRow(
                    stringResource(R.string.st_car_labels),
                    choices.axisLabels,
                    actions.setLabels,
                    summary = stringResource(R.string.st_car_labels_what),
                    icon = DsR.drawable.ds_ic_straighten,
                    greyed = labelsNeed(cover),
                )
                ValueRow(
                    stringResource(R.string.st_shown),
                    choices.metrics?.let { shownName(it) } ?: stringResource(R.string.st_same_as_app),
                    { choosingMetrics = true },
                    icon = DsR.drawable.ds_ic_visibility,
                    greyed = greyedUnless(cover.options.look.metrics > 0, stringResource(R.string.st_car_metrics_corner)),
                    description = stringResource(R.string.st_car_metrics_what),
                )
            }
            SettingsGroup(title = stringResource(R.string.st_car_no_music)) {
                SwitchRow(
                    stringResource(R.string.st_car_own),
                    choices.ownCard,
                    actions.setOwnCard,
                    // while it waits, how it comes says more than what it costs
                    summary =
                        stringResource(R.string.st_car_own_what) + "\n" +
                            stringResource(
                                if (choices.ownCard && ui.car.ownCardWaits) R.string.st_car_own_waits else R.string.st_car_own_cost,
                            ),
                    icon = DsR.drawable.ds_ic_status_sukrara,
                )
            }
        }
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_metrics_title),
                    stringResource(R.string.st_overview_metrics),
                    Section.Metrics,
                    actions.openMetrics,
                ),
                SeeAlsoLink(
                    stringResource(R.string.st_graph_title),
                    stringResource(R.string.st_overview_graph),
                    Section.Graph,
                    actions.openGraph,
                ),
            ),
        )
        FooterText(stringResource(R.string.st_car_footer))
    }
    val goOn = {
        actions.setOn(true)
        actions.openAccess()
    }
    if (asking) AskAccess(ui.car.restriction, goOn) { asking = false }
    if (askingWhole) AskWhole(ui.config.unit, { actions.setSize(CoverSize.WHOLE) }) { askingWhole = false }
    if (choosingMetrics) MetricsDialog(ui, actions.setMetrics) { choosingMetrics = false }
}

/** The access that came while the page was open is what the person went for: one haptic. */
@Composable
private fun ConfirmsAccess(access: Boolean) {
    val haptics = rememberHaptics()
    var had by remember { mutableStateOf(access) }
    LaunchedEffect(access) {
        if (access && !had) haptics.confirm()
        had = access
    }
}

/**
 * Sukrara's one notification access: allowed (a tap opens Android's page, where it is taken back), or that it isn't and the
 * way there; the switch above says that nothing shows until then. While that is off, the row only says what it is for. [reader]: what else
 * would go with it, the glucose itself with MiniMed Mobile.
 */
@Composable
private fun AccessRow(
    access: CarAccess,
    reader: AccessReader?,
    on: Boolean,
    open: () -> Unit,
) {
    val title = stringResource(R.string.st_car_access)
    val alsoFor =
        when (reader) {
            AccessReader.MiniMed -> R.string.st_car_access_minimed
            AccessReader.Omnipod5 -> R.string.st_car_access_omnipod5
            null -> null
        }
    val what = listOfNotNull(R.string.st_car_access_what, alsoFor).map { stringResource(it) }.joinToString("\n")
    if (access == CarAccess.Allowed) {
        ValueRow(title, stringResource(R.string.st_car_access_on), open, icon = DsR.drawable.ds_ic_notifications, description = what)
        return
    }
    val missing =
        stringResource(
            when (access) {
                CarAccess.MaybeRefused -> R.string.st_car_access_maybe_refused
                CarAccess.RefusedOnce -> RefusalTexts.row
                else -> R.string.st_car_access_off
            },
        )
    val error = MaterialTheme.colorScheme.error
    NavigationRow(
        title,
        open,
        summary =
            if (on) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = error)) { append(missing) }
                    append("\n")
                    append(what)
                }
            } else {
                what
            },
        icon = DsR.drawable.ds_ic_notifications_off,
        opensGreyed = false,
    )
}

/**
 * What the car has of Sukrara's now; nothing yet: that it takes music, unless the switch or the access above is the reason, or the card
 * comes by itself in some seconds.
 */
@Composable
private fun nowText(
    car: CarState,
    on: Boolean,
): String {
    val music = car.onMusicOf
    return when {
        !car.connected -> stringResource(R.string.st_car_now_none)
        music != null -> stringResource(R.string.st_car_now_music, music)
        car.ownCard -> stringResource(R.string.st_car_own)
        on && car.access && !car.soon -> stringResource(R.string.st_car_now_play)
        else -> stringResource(R.string.st_car_now_nothing)
    }
}

/**
 * The cover as a car shows it: cut and dimmed on the older side card (*Fits wide screens*), or whole. As tall in both, so
 * choosing below never moves the page; one line under it says which of Android Auto's designs that is.
 */
@Composable
private fun CoverPreview(
    scene: CoverScene,
    cover: CarCover,
) {
    val whole = cover.shape == CoverShape.WHOLE
    val spoken = spoken(scene, cover)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.height(PREVIEW), contentAlignment = Alignment.Center) {
            CoverPicture(
                scene,
                cover,
                Modifier.height(PREVIEW).clearAndSetSemantics { contentDescription = spoken },
                if (whole) CoverView.WHOLE else CoverView.CARD,
            )
        }
        Text(
            stringResource(if (whole) R.string.st_car_preview_whole else R.string.st_car_preview_cut),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** The card's own sentence for what stands on the cover. */
@Composable
private fun spoken(
    scene: CoverScene,
    cover: CarCover,
): String {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    val shown = scene.config.copy(appMetrics = cover.options.metrics, appSensorTime = false)
    val surface = CardSurface.SETTINGS_EXAMPLE
    if (scene.own != null) return A11y.card(scene.own, shown.appPanelStyle(), surface)
    return stringResource(
        R.string.st_preview_spoken,
        ExampleCard.describe(ExampleCard.Card(scene.pump), shown, words, surface, LocalExampleQuiet.current),
    )
}

/** Every look by its own drawing, in the size chosen; one that only a whole cover has room for shows itself there, greyed. */
@Composable
private fun Looks(
    scene: CoverScene,
    choices: CarChoices,
    onChoose: (CoverLook) -> Unit,
) {
    val any = choices.size == CoverSize.ANY
    val needsWhole = stringResource(R.string.st_car_needs_whole)
    val tiles =
        LOOKS.map { look ->
            val waits = any && look.wholeOnly
            val shown = choices.copy(look = look.key, size = if (waits) CoverSize.WHOLE else choices.size).cover(scene.config)
            PreviewTile(
                stringResource(coverLookName(look)),
                mark = stringResource(R.string.st_recommended).takeIf { look.key == CarChoices.LOOK },
                greyed = greyedUnless(!waits, needsWhole),
                spoken = stringResource(coverLookSpoken(look)),
            ) { CoverPicture(scene, shown, Modifier.fillMaxWidth(), CoverView.CLOSE) }
        }
    PreviewTiles(
        tiles,
        LOOKS.indexOf(CoverLook.of(choices.look)),
        { onChoose(LOOKS[it]) },
        pictureHeight = null,
        perRow = looksPerRow(),
    )
}

/** Two looks side by side; with the phone turned, or on a tablet, as many as leave each whole on the screen. Fewer with a large text. */
@Composable
private fun looksPerRow(): Int {
    val large = LocalDensity.current.fontScale >= LARGE_TEXT
    val wide = LocalConfiguration.current.screenWidthDp
    return when {
        wide >= 1_000 -> if (large) 3 else 5
        wide >= 720 -> if (large) 3 else 4
        wide >= 560 -> if (large) 2 else 3
        else -> if (large) 1 else 2
    }
}

/** *Fits wide screens* or *Whole cover*, with the look chosen drawn in it. *Whole cover* always says what a cut does to it. */
@Composable
private fun SizeRow(
    size: CoverSize,
    scene: CoverScene,
    choices: CarChoices,
    onChoose: (CoverSize) -> Unit,
) {
    val whole = size == CoverSize.WHOLE
    val what = stringResource(if (whole) R.string.st_car_size_whole_what else R.string.st_car_size_any_what)
    RadioRow(
        stringResource(if (whole) R.string.st_car_size_whole else R.string.st_car_size_any),
        choices.size == size,
        { onChoose(size) },
        summary = if (whole) what + "\n" + cutExample(R.string.st_car_size_whole_cut, scene.config.unit) else what,
        trailing = {
            Box(Modifier.height(SIZE_PICTURE), contentAlignment = Alignment.Center) {
                CoverPicture(
                    scene,
                    choices.copy(size = size).cover(scene.config),
                    Modifier.height(SIZE_PICTURE),
                    if (whole) CoverView.WHOLE else CoverView.CARD,
                )
            }
        },
    )
}

/**
 * The look chosen needs the whole cover, and the size isn't that: what the car shows until then, and the way back. Under the
 * size, where the tap was that made it wait, so that nothing above the finger moves.
 */
@Composable
private fun WaitingLook(
    choices: CarChoices,
    cover: CarCover,
    usable: Boolean,
    useWhole: () -> Unit,
) {
    val chosen = CoverLook.of(choices.look)
    val waits = usable && chosen != cover.options.look
    // what it said, while it leaves
    var last by remember { mutableStateOf(chosen to cover.options.look) }
    if (waits) last = chosen to cover.options.look
    Reveal(waits) {
        StateStrip(
            DsR.drawable.ds_ic_info,
            stringResource(R.string.st_car_waits, stringResource(coverLookName(last.first)), stringResource(coverLookName(last.second))),
            listOf(stringResource(R.string.st_car_waits_use) to useWhole),
        )
    }
}

/** Why the axis labels can't be chosen on [cover]: the look's reason first, as another size wouldn't help there. */
@Composable
private fun labelsNeed(cover: CarCover): Greyed? =
    when {
        cover.options.look != CoverLook.MINI && cover.options.look != CoverLook.GRAPH -> {
            Greyed(stringResource(R.string.st_car_labels_mini))
        }

        cover.shape != CoverShape.WHOLE -> {
            Greyed(stringResource(R.string.st_car_needs_whole))
        }

        cover.options.look == CoverLook.GRAPH -> {
            Greyed(stringResource(R.string.st_car_labels_graph))
        }

        else -> {
            null
        }
    }

/** *Metrics shown* on the cover, as every place has it (docs/38): Same as the app, or its own, two at most. */
@Composable
private fun MetricsDialog(
    ui: CarUi,
    onChoose: (Int?) -> Unit,
    onClose: () -> Unit,
) {
    // inside the sentence the choice starts small: "Same as the app (up to 2)"
    val app = shownName(ui.config.appMetrics.coerceAtMost(MOST)).replaceFirstChar { it.lowercase(LocalConfiguration.current.locales[0]) }
    val same = Choice<Int?>(stringResource(R.string.st_same_as_app_value, app), null)
    ChoiceDialog(
        stringResource(R.string.st_shown),
        listOf(same) + (0..MOST).map { Choice<Int?>(shownName(it), it, stringResource(SHOWN[it].second)) },
        ui.choices.metrics,
        onClose,
        onChoose,
    )
}

/** The one question on the way in: why Android's page opens now. *Not now* leaves the switch off. */
@Composable
private fun AskAccess(
    restriction: AccessRestriction,
    onContinue: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val name = remember(context) { context.accessName() }
    val text =
        listOfNotNull(
            stringResource(R.string.st_car_ask),
            name?.let { stringResource(R.string.st_car_ask_name, it) },
            stringResource(RefusalTexts.question).takeIf { restriction == AccessRestriction.Restricted },
        )
    ConfirmDialog(
        stringResource(R.string.st_car_access),
        text.joinToString("\n\n"),
        stringResource(R.string.st_car_ask_continue),
        onClose,
        dismiss = stringResource(R.string.st_car_ask_later),
        onConfirm = onContinue,
    )
}

/**
 * The question before *Whole cover*: on Android Auto's older design, still the usual one, the cover loses its sides and the
 * glucose its first digit, and what is left looks like a value. *Cancel* leaves *Fits wide screens*.
 */
@Composable
private fun AskWhole(
    unit: GlucoseUnit,
    onUse: () -> Unit,
    onClose: () -> Unit,
) = ConfirmDialog(
    stringResource(R.string.st_car_size_whole),
    cutExample(R.string.st_car_size_whole_ask, unit),
    stringResource(R.string.st_car_waits_use),
    onClose,
    onConfirm = onUse,
)

/** [text] with a value and what a cut leaves of it, as the person's [unit] writes them: 163 and 63, 16.3 and 6.3. */
@Composable
private fun cutExample(
    @StringRes text: Int,
    unit: GlucoseUnit,
): String {
    val value = unit.text(if (unit == GlucoseUnit.MMOL) CUT_MMOL else CUT_MGDL, LocalConfiguration.current.locales[0])
    return stringResource(text, value, value.drop(1))
}

/** [cutExample]'s value, mg/dL: high enough in either unit that the rest of it is a value too. */
private const val CUT_MGDL = 163
private const val CUT_MMOL = 294

/** The preview's height, and a size's picture's. */
private val PREVIEW = 240.dp
private val SIZE_PICTURE = 88.dp

/** The most metrics any look has room for. */
private const val MOST = 2

private const val LARGE_TEXT = 1.5f
