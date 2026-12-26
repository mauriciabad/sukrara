// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.TrendSame
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedFix
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.ONE_LINE_SEPARATOR
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.sets.pumpName
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.TrendMark
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import app.mauri.sukrara.core.designsystem.R as DsR

/** The Trend arrow page: the parent, the person's own two choices under it, and what is in use. */
data class TrendArrowUi(
    val same: TrendSame = TrendSame.Auto,
    /** The person's own, which turning [same] off brings back. */
    val own: TrendSetting = TrendSetting.DEFAULT,
    val ownArrows: ArrowStyle = ArrowStyle.TURNING,
    /** The readings come from a pump that sends its own arrow (#289). */
    val pump: Boolean = false,
    /** The readings come with a rate of their own (the pump's arrow or the sensor's): there is something to take. */
    val arrives: Boolean = true,
    /** The pump's name (*MiniMed 780G*); null = not known. */
    val pumpName: String? = null,
    /** A pump sends its active insulin: the example has it, as their card. */
    val insulin: Boolean = pump,
    /** The readings are a FreeStyle Libre's. */
    val libre: Boolean = false,
    /** The newest reading is a Dexcom's, through any way: the Dexcom app shows that arrow. */
    val dexcom: Boolean = false,
    /** The newest reading as the card says it now; null = none. */
    val newest: GlucoseLook? = null,
    val from: TrendFrom? = null,
    /** The card's settings in use, with the arrow's look in use. */
    val config: GraphConfig = GraphConfig(),
) {
    val on: Boolean get() = same.isOn(pump)

    /** How the trend is calculated now: with the parent on the rate that comes, or where none does what stands in for it. */
    val calculation: TrendSetting
        get() =
            when {
                !on -> own
                arrives -> TrendSetting.Sensor
                else -> same.use(own, pump).otherwise ?: TrendSetting.DEFAULT
            }

    /** How the arrow looks now. */
    val look: ArrowStyle get() = if (on) ArrowStyle.same(pump) else ownArrows

    /** Where the example's trend would come from. */
    internal val exampleFrom: TrendFrom
        get() =
            when {
                calculation != TrendSetting.Sensor -> TrendFrom.Readings
                pump -> TrendFrom.Pump
                else -> TrendFrom.Sensor
            }
}

/** The *Trend arrow* settings (`glucose.trendSame`, `glucose.trend`, `graph.arrowStyle`) and what they come to now. */
class TrendArrowViewModel(
    private val settings: SettingsRepository,
    recent: Flow<List<Reading>>,
    private val clock: Clock,
    pump: Flow<Boolean> = flowOf(false),
    pumpState: Flow<PumpState> = flowOf(PumpState()),
) : ViewModel() {
    val ui: StateFlow<TrendArrowUi?> =
        combine(
            combine(TrendReadings.same(settings), TrendReadings.setting(settings), settings.flow(GraphSettings.Arrows), ::Triple),
            recent,
            GraphSettings.config(settings, pump),
            pump,
            pumpState,
        ) { (same, own, arrows), readings, config, p, state ->
            val now = clock.now()
            val newest = readings.lastOrNull()
            TrendArrowUi(
                same = same,
                own = own,
                ownArrows = ArrowStyle.of(arrows),
                pump = p,
                arrives = TrendRate.arrives(readings, now),
                pumpName = pumpName(state.source?.model),
                insulin = state.source?.caps?.sendsIob == true,
                libre = newest?.source in LIBRE,
                dexcom = newest?.source in DEXCOM,
                newest = TrendArrowPreview.look(readings, now, config.unit),
                from = newest?.trend?.from,
                config = config,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun same(on: Boolean) {
        viewModelScope.launch { settings.set(TrendReadings.Same, (if (on) TrendSame.On else TrendSame.Off).id) }
    }

    fun choose(s: TrendSetting) {
        viewModelScope.launch { settings.set(TrendReadings.TrendArrow, s.id) }
    }

    fun arrows(a: ArrowStyle) {
        viewModelScope.launch { settings.set(GraphSettings.Arrows, a.key) }
    }

    private companion object {
        val LIBRE = setOf(SourceId.Libre3, SourceId.LibreLinkUp, SourceId.Juggluco)
        val DEXCOM = SourceId.Dexcom + SourceId.DexcomG7 + SourceId.DexcomG6
    }
}

/** The page's own value (glyph surface `trend-preview`). */
object TrendArrowPreview {
    /** The newest of [readings] (oldest first, each with THE trend) as the card says it at [now], in [unit]. */
    fun look(
        readings: List<Reading>,
        now: Instant,
        unit: GlucoseUnit,
    ): GlucoseLook? = readings.lastOrNull()?.let { GlucoseCard.face(it.toPoint(), now.epochSecond, null, CardSurface.TREND_PREVIEW, unit) }
}

/** What the page does. */
data class TrendArrowActions(
    val same: (Boolean) -> Unit = {},
    val calculation: (TrendSetting) -> Unit = {},
    val arrows: (ArrowStyle) -> Unit = {},
)

/**
 * Readings › Trend arrow (#204, #289, #295, #315): the card's glucose and its arrow on top, with the rate and where it
 * comes from; the parent, *Same as your pump* / *Same as your sensor's app*; and under it how the trend is calculated and
 * how the arrow looks, greyed with the ones in use picked while the parent is on. The parent is greyed only while it is
 * off and no reading brings an arrow, so it can always be turned off. [readOnly] = a follower mirroring the wearer: what
 * is in use, nothing to change here (the preview's note says why and opens *Settings from*).
 */
@Composable
fun TrendArrowContent(
    ui: TrendArrowUi,
    actions: TrendArrowActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    preview: OwnPreview = OwnPreview(),
) {
    SettingsPage(stringResource(R.string.st_trend_title), onBack, modifier) {
        SettingsPreview(
            ExampleCard.Header(pump = ui.insulin, moment = ExampleCard.Moment.RISING, all = false),
            ui.config.copy(arrows = ui.look),
            preview,
            line = { yours -> trendLine(ui, yours) },
        )
        MainSwitchRow(
            sameTitle(ui.pump),
            ui.on,
            actions.same,
            greyed = greyedUnless(ui.on || ui.pump || ui.arrives, stringResource(R.string.st_trend_same_sends_none)),
            readOnly = readOnly,
            note = sameNote(ui),
        )
        val under = greyedReadOnly(readOnly) ?: greyedBySame(ui)
        SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_trend_from), greyedAbove = under) {
            for (s in TrendSetting.OWN) {
                RadioRow(
                    trendChoiceName(s, ui.pump),
                    selected = ui.calculation == s,
                    onSelect = { actions.calculation(s) },
                    summary = trendChoiceSummary(s, ui.pump),
                    mark = if (s == TrendSetting.DEFAULT) stringResource(R.string.st_recommended) else null,
                )
            }
        }
        ArrowStyleGroup(ui.look, actions.arrows, under)
        FooterText(stringResource(R.string.st_trend_footer))
    }
}

/** The parent's name: the pump's with one that sends its arrow, else the sensor's app's. */
@Composable
private fun sameTitle(pump: Boolean): String = stringResource(if (pump) R.string.st_trend_same_pump else R.string.st_trend_same_sensor)

/** What the parent's state means, and the other one's. */
@Composable
private fun sameNote(ui: TrendArrowUi): String {
    if (ui.on && !ui.arrives) return stringResource(R.string.st_trend_same_missing)
    return when {
        ui.pump -> {
            val name = ui.pumpName ?: stringResource(R.string.st_trend_same_any_pump)
            stringResource(if (ui.on) R.string.st_trend_same_pump_on else R.string.st_trend_same_pump_off, name)
        }

        ui.libre -> {
            stringResource(if (ui.on) R.string.st_trend_same_libre_on else R.string.st_trend_same_libre_off)
        }

        ui.dexcom -> {
            stringResource(if (ui.on) R.string.st_trend_same_dexcom_on else R.string.st_trend_same_dexcom_off)
        }

        else -> {
            stringResource(if (ui.on) R.string.st_trend_same_sensor_on else R.string.st_trend_same_sensor_off)
        }
    }
}

/** Greyed by the parent, which is on. */
@Composable
private fun greyedBySame(
    ui: TrendArrowUi,
    fix: GreyedFix? = null,
): Greyed? = greyedUnless(!ui.on, stringResource(R.string.st_trend_needs_same_off, sameTitle(ui.pump)), fix)

/** The name of a calculation; the rate that comes with each reading is the [pump]'s with one that sends its arrow. */
@Composable
private fun trendChoiceName(
    s: TrendSetting,
    pump: Boolean,
): String =
    stringResource(
        when (s) {
            TrendSetting.Quick -> R.string.st_trend_quick
            TrendSetting.Balanced -> R.string.st_trend_balanced
            TrendSetting.Smooth -> R.string.st_trend_smooth
            TrendSetting.Sensor, TrendSetting.Pump -> if (pump) R.string.st_trend_pump else R.string.st_trend_sensor
        },
    )

@Composable
private fun trendChoiceSummary(
    s: TrendSetting,
    pump: Boolean,
): String =
    stringResource(
        when (s) {
            TrendSetting.Quick -> R.string.st_trend_quick_summary
            TrendSetting.Balanced -> R.string.st_trend_balanced_summary
            TrendSetting.Smooth -> R.string.st_trend_smooth_summary
            TrendSetting.Sensor, TrendSetting.Pump -> if (pump) R.string.st_trend_pump_summary else R.string.st_trend_sensor_summary
        },
    )

/**
 * What the trend arrow follows now, as the Readings row says it: the parent while it is on, else how it is calculated and
 * how it looks (*Balanced · Precise angle*).
 */
@Composable
fun trendInUse(ui: TrendArrowUi): String =
    if (ui.on) sameTitle(ui.pump) else trendChoiceName(ui.own, ui.pump) + ONE_LINE_SEPARATOR + stringResource(arrowStyleName(ui.ownArrows))

/**
 * *How the trend is calculated* as a row of the fast alerts' pages (docs/35 §7: a setting editable where people expect
 * it, the same setting and store as Readings › Trend arrow, never a copy): the choice in use, a tap opens the choices
 * (SPA's ListPreference dialog). Greyed while the parent is on, with the way to its page ([openTrend]). [readOnly] = a
 * follower mirroring the wearer's.
 */
@Composable
fun TrendChoiceRow(
    ui: TrendArrowUi,
    onChoose: (TrendSetting) -> Unit,
    openTrend: () -> Unit = {},
    readOnly: Boolean = false,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    ValueRow(
        stringResource(R.string.st_trend_from),
        trendChoiceName(ui.calculation, ui.pump),
        { choosing = true },
        icon = DsR.drawable.ds_ic_trending_up,
        greyed = greyedBySame(ui, GreyedFix(stringResource(R.string.st_trend_open), openTrend)),
        readOnly = readOnly,
    )
    if (choosing) {
        ChoiceDialog(
            stringResource(R.string.st_trend_from),
            TrendSetting.OWN.map { Choice(trendChoiceName(it, ui.pump), it, sub = trendChoiceSummary(it, ui.pump)) },
            ui.own,
            { choosing = false },
            onChoose = onChoose,
        )
    }
}

/** The preview's line: the rate in the person's unit and where it comes from, the example's or their newest reading's ([yours]). */
@Composable
private fun trendLine(
    ui: TrendArrowUi,
    yours: Boolean,
): String {
    val look = ui.newest
    val rate = if (yours) look?.rate?.takeIf { look.shown && look.trend == TrendMark.ARROW } else ExampleCard.RISING_RATE
    val from = if (yours) ui.from else ui.exampleFrom
    return when {
        rate == null || from == null -> {
            stringResource(
                when {
                    look?.shown != true -> R.string.st_trend_preview_no_readings
                    ui.calculation == TrendSetting.Sensor -> R.string.st_trend_preview_no_rate
                    else -> R.string.st_trend_preview_none
                },
            )
        }

        else -> {
            stringResource(
                when (from) {
                    TrendFrom.Pump -> R.string.st_trend_line_pump
                    TrendFrom.Sensor -> R.string.st_trend_line_sensor
                    TrendFrom.Readings -> R.string.st_trend_line_readings
                },
                signed(rate, ui.config.unit, LocalLocale.current.platformLocale),
            )
        }
    }
}

/** A rate as the preview writes it: signed, in the person's unit ("+1.1 mg/dL/min", "−0.02 mmol/L/min"), the unit never broken at a slash. */
private fun signed(
    rate: Double,
    unit: GlucoseUnit,
    locale: Locale,
): String = (if (rate < 0) "−" else "+") + unit.rateText(abs(rate), locale) + " " + unit.rateSymbol.replace("/", "/\u2060")
