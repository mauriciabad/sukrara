// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.flow.FlowMap
import app.mauri.sukrara.core.model.flow.FlowPump
import app.mauri.sukrara.core.model.flow.FlowSensor
import app.mauri.sukrara.core.model.flow.FlowSource
import app.mauri.sukrara.core.model.flow.FlowState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.PickRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.source.SourceIcon
import app.mauri.sukrara.designsystem.source.WhosePumpDialog
import app.mauri.sukrara.designsystem.source.WhosePumpGroup
import app.mauri.sukrara.designsystem.source.WhosePumpState
import app.mauri.sukrara.designsystem.source.flow.FlowRow
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** Where the glucose comes from once a pump is connected: as [Now], or a sensor that goes with that pump. */
enum class GlucoseWith {
    /** Today's source, which the pump leaves as it is. */
    Now,

    /** A Dexcom Sukrara reads beside its app; an Omnipod 5 or a Tandem hears the same sensor. */
    Dexcom,

    /** The same Dexcom from its app's notification on this phone: a G6 stays with its app. */
    DexcomApp,

    /** The same Dexcom from what its app shares online: the app may be on another phone, or an iPhone. */
    DexcomShare,

    /** A Libre 2 Plus or 3 Plus an Omnipod 5 reads: its glucose comes through LibreLinkUp. */
    LibrePlus,

    /** The 780G's own sensor. */
    PumpSensor,
}

/**
 * A pump's page before and after it is connected (Settings › Source › *Choose pump* › a pump): [system], what arrives now
 * ([now]), whether it is the one in use ([used]), and whether Sukrara may read its app's notifications ([access]).
 */
data class ConnectPumpState(
    val system: PumpSystem,
    val now: SourceNow,
    val used: Boolean = false,
    val access: Boolean = false,
) {
    private val spec get() = now.spec?.takeIf { it.person == Person.Yours }

    /** Today's source goes on beside this pump: it doesn't come with the pump in use, nor with this one. */
    val keeps: Boolean get() = spec != null && !now.together && spec?.kind != SourceKind.MiniMed

    /** The glucose came with the pump in use: another source first, nothing is ticked. */
    val leaves: Boolean get() = spec != null && !keeps && system.source == null

    /**
     * What is ticked when the page opens: today's source when it goes on, the 780G's own sensor when there is no glucose yet
     * (nothing to swap); null = the person says where the glucose comes from now.
     */
    val start: GlucoseWith?
        get() =
            when {
                keeps && GlucoseWith.Now in choices -> GlucoseWith.Now
                now.spec == null && system == PumpSystem.MiniMed -> GlucoseWith.PumpSensor
                else -> null
            }

    private val dexcom get() = now.sensorSource == SourceId.DexcomG7 || now.sensorSource == SourceId.DexcomG6

    /** What can bring the glucose beside this pump, in order. */
    val choices: List<GlucoseWith>
        get() =
            buildList {
                if (keeps && system != PumpSystem.MiniMed) add(GlucoseWith.Now)
                when (system) {
                    PumpSystem.MiniMed -> {
                        add(GlucoseWith.PumpSensor)
                    }

                    PumpSystem.Omnipod5 -> {
                        if (!dexcom) add(GlucoseWith.Dexcom)
                        if (spec?.kind != SourceKind.DexcomApp) add(GlucoseWith.DexcomApp)
                        if (spec?.kind != SourceKind.DexcomShare) add(GlucoseWith.DexcomShare)
                        if (spec?.kind != SourceKind.LibreLinkUp) add(GlucoseWith.LibrePlus)
                    }

                    PumpSystem.Tandem, PumpSystem.TandemMobi -> {
                        if (!dexcom) add(GlucoseWith.Dexcom)
                        if (spec?.kind != SourceKind.DexcomApp) add(GlucoseWith.DexcomApp)
                        if (spec?.kind != SourceKind.DexcomShare) add(GlucoseWith.DexcomShare)
                    }

                    else -> {
                        Unit
                    }
                }
            }
}

class ConnectPumpActions(
    /** The page's button: this pump, with the glucose from there. */
    val connect: (GlucoseWith) -> Unit = {},
    val openSource: () -> Unit = {},
    val openApp: () -> Unit = {},
    val openImport: () -> Unit = {},
    val answerPump: (pump: String, same: Boolean) -> Unit = { _, _ -> },
)

/**
 * One pump, connected: *Where your glucose comes from* with the map that follows the answer, then what that pump needs. The
 * button stores the pump and goes on to what the chosen source needs; Back before it changes nothing. Beside someone else's
 * glucose only the pump is connected, and Sukrara asks whose it is.
 */
@Composable
fun ConnectPumpContent(
    state: ConnectPumpState,
    now: Instant,
    actions: ConnectPumpActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val n = state.now
    val system = state.system
    val theirs = n.spec?.person == Person.Theirs
    var picked by rememberSaveable { mutableStateOf(state.start) }
    // a pump of this phone beside someone else's glucose: whose it is first, or it would be connected and never show
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) {
        val asked = WhosePumpState(system.pumps.first(), system, Person.Theirs, n.name)
        WhosePumpDialog(asked, { same ->
            asking = false
            actions.answerPump(asked.id, same)
            actions.connect(GlucoseWith.Now)
        }) { asking = false }
    }
    if (state.used) n.whose?.let { WhosePumpGroup(it, actions.answerPump) }
    if (!theirs) {
        if (state.leaves) {
            n.pump?.let { SettingsIntro(stringResource(R.string.st_connect_leaving, stringResource(it.nameRes))) }
        }
        if (system == PumpSystem.Aaps) AapsGlucose(state, now, actions) else GlucoseChoices(state, picked) { picked = it }
    }
    if (system == PumpSystem.Aaps) AapsSteps(state, now, actions)
    if (system == PumpSystem.Tandem || system == PumpSystem.TandemMobi) {
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_source_import),
                actions.openImport,
                summary = stringResource(R.string.st_connect_tandem_import),
                leading = { SectionIcon(Section.ImportHistory) },
            )
        }
    }
    val from =
        when {
            theirs || system == PumpSystem.Aaps -> GlucoseWith.Now.takeIf { !state.leaves || theirs }
            else -> picked
        }
    if (!state.used) {
        Greyable(
            greyedUnless(from != null, stringResource(R.string.st_connect_choose)),
            Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        ) { usable ->
            Button(onClick = {
                if (theirs) asking = true else from?.let(actions.connect)
            }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = usable) {
                Text(
                    when {
                        system == PumpSystem.MiniMed -> stringResource(R.string.st_connect_minimed)
                        system == PumpSystem.Omnipod5 && !state.access -> stringResource(R.string.st_connect_access)
                        else -> stringResource(R.string.st_connect_use, stringResource(system.nameRes))
                    },
                )
            }
        }
    }
    when (system) {
        PumpSystem.MiniMed -> {
            FooterText(stringResource(R.string.st_connect_minimed_foot))
        }

        PumpSystem.Omnipod5 -> {
            if (picked == GlucoseWith.LibrePlus) FooterText(stringResource(R.string.st_connect_libre_plus_foot))
            FooterText(stringResource(R.string.st_connect_omnipod_foot))
        }

        PumpSystem.Tandem, PumpSystem.TandemMobi -> {
            FooterText(stringResource(R.string.st_connect_tandem_foot))
        }

        else -> {
            Unit
        }
    }
}

/** The map's state with the glucose [from]. A 780G's sensor is paired with the pump whatever is ticked. */
internal fun ConnectPumpState.flow(from: GlucoseWith?): FlowState {
    val pump =
        when (system) {
            PumpSystem.MiniMed -> FlowPump.MiniMed
            PumpSystem.Omnipod5 -> FlowPump.Omnipod5
            PumpSystem.Aaps -> FlowPump.Aaps
            else -> FlowPump.Tandem
        }
    return when (if (system == PumpSystem.MiniMed) GlucoseWith.PumpSensor else from) {
        null -> {
            FlowState(pump = pump)
        }

        GlucoseWith.Now -> {
            FlowState(
                source = now.spec?.kind?.let(FlowSource::of),
                sensor = now.sensorSource?.let(FlowSensor::of),
                pump = pump,
            )
        }

        GlucoseWith.Dexcom -> {
            FlowState(source = FlowSource.Sensor, sensor = FlowSensor.DexcomG7, pump = pump)
        }

        GlucoseWith.DexcomApp -> {
            FlowState(source = FlowSource.DexcomApp, pump = pump)
        }

        GlucoseWith.DexcomShare -> {
            FlowState(source = FlowSource.DexcomShare, pump = pump)
        }

        GlucoseWith.LibrePlus -> {
            FlowState(source = FlowSource.LibreLinkUp, pump = pump)
        }

        GlucoseWith.PumpSensor -> {
            FlowState(source = FlowSource.MiniMed, pump = pump)
        }
    }
}

/** Today's source by its own name. */
@Composable
private fun nowName(n: SourceNow): String {
    val spec = n.spec ?: return ""
    return when (spec.kind) {
        SourceKind.Sensor -> n.sensorName ?: stringResource(R.string.st_sensor)
        SourceKind.PhoneApp -> Service.Juggluco.name
        else -> stringResource(spec.titleRes())
    }
}

@Composable
private fun NowIcon(n: SourceNow) {
    val spec = n.spec ?: return
    val look = n.sensorLook
    if (spec.kind == SourceKind.Sensor && look != null) LookImage(look.drawable, 40.dp) else SourceIcon(spec)
}

@Composable
private fun Glyph(
    @DrawableRes icon: Int,
) = Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun GlucoseChoices(
    state: ConnectPumpState,
    picked: GlucoseWith?,
    onPick: (GlucoseWith) -> Unit,
) {
    val n = state.now
    val untested = stringResource(DsR.string.ds_tag_untested)
    SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_connect_glucose)) {
        val flow = state.flow(picked)
        FlowRow(remember(flow) { FlowMap.of(flow) })
        for (c in state.choices) {
            when (c) {
                GlucoseWith.Now -> {
                    PickRow(
                        nowName(n),
                        { onPick(c) },
                        summary =
                            stringResource(
                                when {
                                    // a Libre 3 read here isn't the pod's: it goes on until one is paired with the pump
                                    state.system == PumpSystem.Omnipod5 && n.sensorSource == SourceId.Libre3 -> {
                                        R.string.st_connect_now_until
                                    }

                                    // nothing of that pump arrives live
                                    state.system.unread -> {
                                        R.string.st_connect_now_only
                                    }

                                    else -> {
                                        R.string.st_connect_now
                                    }
                                },
                            ),
                        selected = picked == c,
                    ) { NowIcon(n) }
                }

                GlucoseWith.Dexcom -> {
                    PickRow(
                        stringResource(R.string.st_connect_dexcom),
                        { onPick(c) },
                        summary = stringResource(R.string.st_connect_dexcom_means),
                        tag = untested,
                        selected = picked == c,
                    ) { LookImage(SensorLook.DexcomG7.drawable, 40.dp) }
                }

                GlucoseWith.DexcomApp -> {
                    PickRow(
                        stringResource(DsR.string.ds_source_dexcom_app),
                        { onPick(c) },
                        summary = stringResource(R.string.st_connect_dexcom_app_means),
                        tag = untested,
                        selected = picked == c,
                    ) { ServiceIcon(Service.Dexcom) }
                }

                GlucoseWith.DexcomShare -> {
                    PickRow(
                        stringResource(DsR.string.ds_source_dexcom_share),
                        { onPick(c) },
                        summary = stringResource(R.string.st_connect_dexcom_share_means),
                        tag = untested,
                        selected = picked == c,
                    ) { ServiceIcon(Service.Dexcom) }
                }

                GlucoseWith.LibrePlus -> {
                    PickRow(
                        stringResource(R.string.st_connect_libre_plus),
                        { onPick(c) },
                        summary = stringResource(R.string.st_connect_libre_plus_means),
                        tag = untested,
                        selected = picked == c,
                    ) { ServiceIcon(Service.LibreLinkUp) }
                }

                GlucoseWith.PumpSensor -> {
                    // another maker's sensor beside a 780G: its pump can't be read without its glucose yet
                    if (state.keeps) {
                        PickRow(
                            nowName(n),
                            {},
                            summary = stringResource(R.string.st_connect_now),
                            selected = false,
                            greyed = Greyed(stringResource(R.string.st_connect_not_yet)),
                        ) { NowIcon(n) }
                    }
                    PickRow(
                        stringResource(R.string.st_connect_pump_sensor),
                        { onPick(c) },
                        summary = stringResource(R.string.st_connect_pump_sensor_means),
                        selected = picked == c,
                    ) { Glyph(DsR.drawable.ds_ic_dia_sensor) }
                }
            }
        }
        if ((state.system == PumpSystem.Tandem || state.system == PumpSystem.TandemMobi) && n.sensorSource != SourceId.Libre3) {
            PickRow(
                stringResource(R.string.st_connect_libre3_plus),
                {},
                summary = stringResource(R.string.st_connect_libre3_plus_means),
                selected = false,
                greyed = Greyed(stringResource(R.string.st_connect_libre3_paired)),
            ) { LookImage(SensorLook.Libre3.drawable, 40.dp) }
        }
    }
}

/** AAPS leaves the glucose as it is: one row with today's source, which opens *Choose source*. */
@Composable
private fun AapsGlucose(
    state: ConnectPumpState,
    now: Instant,
    actions: ConnectPumpActions,
) {
    val n = state.now
    SettingsGroup(title = stringResource(R.string.st_connect_glucose)) {
        val flow = if (state.used) n.flow(now.epochSecond) else state.flow(GlucoseWith.Now.takeIf { state.keeps })
        FlowRow(remember(flow) { FlowMap.of(flow) })
        if (state.keeps) {
            NavigationRow(
                nowName(n),
                actions.openSource,
                summary = stringResource(R.string.st_connect_aaps_now),
                leading = { NowIcon(n) },
            )
        } else {
            NavigationRow(
                stringResource(DsR.string.ds_choose_source),
                actions.openSource,
                summary = stringResource(R.string.st_source_choose_any),
                icon = DsR.drawable.ds_ic_input,
            )
        }
    }
}

@Composable
private fun Number(n: Int) =
    Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text("$n", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }

/** What to turn on in AAPS, until its first data comes. */
@Composable
private fun AapsSteps(
    state: ConnectPumpState,
    now: Instant,
    actions: ConnectPumpActions,
) {
    SettingsGroup(title = stringResource(R.string.st_connect_aaps_title)) {
        InfoRow(
            stringResource(R.string.st_connect_aaps_config),
            summary = stringResource(R.string.st_connect_aaps_config_where),
            leading = { Number(1) },
        )
        InfoRow(
            stringResource(R.string.st_connect_aaps_plugin),
            summary = stringResource(R.string.st_connect_aaps_plugin_where),
            leading = { Number(2) },
        )
        OpenRow(stringResource(R.string.st_connect_aaps_app), actions.openApp, leading = { ServiceIcon(Service.Aaps) })
    }
    // a pump held back isn't waited for: the group above says why it isn't on the card
    if (state.used && state.now.held == null) {
        val at = state.now.pumpAt
        SettingsGroup {
            if (at == null) {
                InfoRow(
                    stringResource(R.string.st_connect_aaps_waiting),
                    summary = stringResource(R.string.st_connect_aaps_waiting_means),
                    icon = DsR.drawable.ds_ic_hourglass_top,
                )
            } else {
                InfoRow(
                    stringResource(R.string.st_source_pump),
                    summary = age(Instant.ofEpochSecond(at), now),
                    icon = DsR.drawable.ds_ic_schedule,
                )
            }
        }
    }
}
