// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.flow.FlowList
import app.mauri.sukrara.core.model.flow.FlowMap
import app.mauri.sukrara.core.model.flow.FlowPump
import app.mauri.sukrara.core.model.flow.FlowSource
import app.mauri.sukrara.core.model.flow.FlowState
import app.mauri.sukrara.core.model.flow.FlowWhose
import app.mauri.sukrara.core.model.pump.PumpPicture
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.rows.PickRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.source.PICK_BEAT_MS
import app.mauri.sukrara.designsystem.source.PersonChoiceCard
import app.mauri.sukrara.designsystem.source.SamePersonDialog
import app.mauri.sukrara.designsystem.source.flow.FlowRow
import app.mauri.sukrara.designsystem.source.labelRes
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.sharing.KeepFollowingDialog
import app.mauri.sukrara.feature.sharing.LeaveLinkDialog
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.graph.drawable
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.delay
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Whose glucose will Sukrara show?* (docs/44 "Setup"): two big illustrated choices, yours or someone else's, and the
 * line that says it can be changed later (it once said "reinstall"). Marked with what the phone runs on (an update from
 * before the question; Settings › Source; Back from the source step), never with a guess on a new install. A tap acts
 * (#267: no *Continue*): the card lifts, its art plays its first beat ([PICK_BEAT_MS]; reduced motion: none) and the
 * source step slides in; nothing is stored until the source is.
 */
@Composable
internal fun ColumnScope.PersonStep(
    u: SetupUi,
    actions: SetupActions,
) {
    var selected by rememberSaveable { mutableStateOf((u.person ?: u.facts.running?.person)?.id) }
    // the tap that goes on (a rotation mid-beat doesn't go on twice: the next step is screen state by then)
    var tapped by remember { mutableStateOf<Person?>(null) }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(tapped) {
        val picked = tapped ?: return@LaunchedEffect
        if (!reduced) delay(PICK_BEAT_MS)
        actions.choosePerson(picked)
        // Back while the sources still slide in: this page is the same one, and takes a tap again
        tapped = null
    }
    StepHeader(stringResource(R.string.sh_setup_person_title), null)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (person in Person.entries) {
            PersonChoiceCard(
                person = person,
                title = stringResource(person.labelRes()),
                means =
                    stringResource(
                        if (person ==
                            Person.Yours
                        ) {
                            R.string.sh_setup_person_yours_means
                        } else {
                            R.string.sh_setup_person_theirs_means
                        },
                    ),
                selected = selected == person.id,
                onSelect = {
                    if (tapped == null && !u.busy) {
                        selected = person.id
                        tapped = person
                    }
                },
            )
        }
    }
    // opened from Settings › Source it is no news that it can be changed there
    if (!u.visit) {
        Text(
            stringResource(R.string.sh_setup_person_later),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * *Where does your (their) glucose come from?*: [SourceList] under the step's title, with what a tap may ask first
 * ([SourceQuestions]). Opened from Settings › Source it is the page *Choose source* ([ChooseSourcePage]).
 */
@Composable
internal fun ColumnScope.SourceStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepHeader(
        stringResource(if (personOf(u) == Person.Yours) R.string.sh_setup_source_title else R.string.sh_setup_source_title_theirs),
        leavingText(u),
    )
    WideList { SourceList(u, actions) }
    SourceQuestions(u, actions)
}

/** Settings › Source › *Choose source*: the same list, as a settings page. */
@Composable
internal fun ChooseSourcePage(
    u: SetupUi,
    actions: SetupActions,
) = SettingsScaffoldPage(stringResource(DsR.string.ds_choose_source), actions.back) {
    val name = u.personName
    SettingsIntro(
        leavingText(u)
            ?: when {
                personOf(u) == Person.Yours -> stringResource(R.string.sh_source_intro)
                name != null -> stringResource(R.string.sh_source_intro_theirs, name)
                else -> stringResource(R.string.sh_source_intro_theirs_unnamed)
            },
    )
    SourceList(u, actions)
    SourceQuestions(u, actions)
}

/** The person the picker is for: the one just picked, else the one shown. */
private fun personOf(u: SetupUi): Person = u.person ?: (u.facts.spec ?: u.facts.running)?.person ?: Person.Yours

/** The pump in use brought the glucose and is being left: why the source is asked; null = it isn't. */
@Composable
private fun leavingText(u: SetupUi): String? =
    u.pending
        ?.left
        ?.takeIf { u.pending.system?.source == null }
        ?.let { stringResource(R.string.sh_source_leaving, stringResource(it.nameRes)) }

/** A list of rows with the settings pages' own side margin, inside a setup step's wider one. */
@Composable
internal fun WideList(content: @Composable ColumnScope.() -> Unit) =
    Box(
        Modifier.layout { measurable, constraints ->
            val beyond = (STEP_MARGIN - LIST_MARGIN).roundToPx()
            val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + 2 * beyond))
            layout(constraints.maxWidth, p.height) { p.place(-beyond, 0) }
        },
    ) { Column(content = content) }

/** A section's map, as the first cell of its group (contracts/sources/flow.json `list`). */
@Composable
private fun MapCell(
    section: FlowList,
    state: FlowState,
) = FlowRow(FlowMap.list(section, state))

/**
 * The sources for the person picked, what goes with the pump first, then by how the glucose gets here: each group with its
 * map, each row with what it brings. A tap acts (#267, [SetupMachine.pick]): the one in use says *In use* and goes on to its
 * own step; a change that takes something says what first ([SourceQuestions]). What can't work with the pump says so before
 * it is picked.
 */
@Composable
internal fun SourceList(
    u: SetupUi,
    actions: SetupActions,
) {
    val person = personOf(u)
    val state = FlowState(whose = if (person == Person.Yours) FlowWhose.Yours else FlowWhose.Theirs, name = u.personName, clinic = u.clinic)
    if (person == Person.Yours) YourSources(u, actions, state) else TheirSources(u, actions, state)
    if (u.direct.asking) DirectReadSheet(u.direct.libreApp, actions.readDirectly, actions.keepLlu, actions.dismissDirect)
}

/** The kind in use, for the person the picker is for. */
private fun inUse(u: SetupUi): SourceKind? =
    u.facts.spec
        ?.takeIf { it.person == personOf(u) }
        ?.kind

/** A tap on [spec]: your MiniMed is read the way it is now, or with its app's notification when that is on this phone. */
private fun pick(
    u: SetupUi,
    actions: SetupActions,
    spec: SourceSpec,
) {
    if (u.busy) return
    if (spec == SourceSpec(Person.Yours, SourceKind.MiniMed)) {
        actions.reviewMiniMed(if (inUse(u) == SourceKind.MiniMed) u.miniMed.careLinkOnly else !u.miniMed.installed)
    } else {
        actions.reviewSource(spec)
    }
}

@Composable
private fun SourceRow(
    u: SetupUi,
    actions: SetupActions,
    kind: SourceKind,
    service: Service,
    title: String,
    summary: String,
    tag: String? = null,
) = PickRow(
    title,
    { pick(u, actions, SourceSpec(personOf(u), kind)) },
    summary = summary,
    tag = tag,
    inUse = inUse(u) == kind,
) { ServiceIcon(service) }

/** A sensor Sukrara reads itself, by its drawing; [profiles]: its families. Another than the one paired: the new-sensor flow. */
@Composable
private fun SensorRow(
    u: SetupUi,
    actions: SetupActions,
    profiles: Set<String>,
    look: SensorLook?,
    title: String,
    summary: String,
    tag: String? = null,
) {
    val reads = inUse(u) == SourceKind.Sensor
    val this1 = reads && u.sensor in profiles
    PickRow(
        title,
        { if (reads && u.sensor != null && !this1 && !u.busy) actions.openSensorSetup() else pick(u, actions, SourceSpec.YourSensor) },
        summary = summary,
        tag = tag,
        inUse = this1,
    ) { look?.let { LookImage(it.drawable, 40.dp) } ?: RowGlyph(DsR.drawable.ds_ic_dia_sensor) }
}

@Composable
internal fun RowGlyph(
    @DrawableRes icon: Int,
) = Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun YourSources(
    u: SetupUi,
    actions: SetupActions,
    state: FlowState,
) {
    // the pump just chosen, else the one used; one that brings its own glucose is the source itself
    val pump = if (u.pending != null) u.pending.system else u.facts.pumpSystem
    val omnipod = pump == PumpSystem.Omnipod5
    val untested = stringResource(DsR.string.ds_tag_untested)
    val recommended = stringResource(DsR.string.ds_tag_recommended)
    val reads = inUse(u)
    val dexcom = reads == SourceKind.Sensor && u.sensor in DEXCOM
    when {
        omnipod -> {
            SettingsGroup(title = stringResource(R.string.sh_source_with_pump, stringResource(pump.nameRes))) {
                SensorRow(
                    u,
                    actions,
                    DEXCOM,
                    SensorLook.DexcomG7,
                    stringResource(R.string.sh_source_dexcom_short),
                    stringResource(R.string.sh_source_dexcom_beside),
                    untested,
                )
                SourceRow(
                    u,
                    actions,
                    SourceKind.DexcomShare,
                    Service.Dexcom,
                    stringResource(DsR.string.ds_source_dexcom_share),
                    stringResource(R.string.sh_source_dexcom_share_means),
                    untested,
                )
                SourceRow(
                    u,
                    actions,
                    SourceKind.LibreLinkUp,
                    Service.LibreLinkUp,
                    stringResource(R.string.sh_source_libre_plus),
                    stringResource(R.string.sh_source_libre_plus_means),
                    untested,
                )
            }
        }

        // the 780G brings its glucose: another source only for another sensor
        reads == SourceKind.MiniMed && u.pending?.left == null -> {
            SettingsGroup(title = stringResource(R.string.sh_source_with_pump, stringResource(PumpSystem.MiniMed.nameRes))) {
                PickRow(
                    stringResource(R.string.sh_source_pump_sensor),
                    { pick(u, actions, SourceSpec(Person.Yours, SourceKind.MiniMed)) },
                    summary = stringResource(R.string.sh_source_pump_sensor_means),
                    inUse = true,
                ) { RowGlyph(DsR.drawable.ds_ic_dia_sensor) }
            }
        }
    }
    val miniMedHere = u.miniMed.installed && pump == null
    SettingsGroup(title = stringResource(R.string.sh_source_group_sensor)) {
        MapCell(FlowList.Sensor, state)
        SensorRow(
            u,
            actions,
            LIBRE3,
            SensorLook.Libre3,
            stringResource(R.string.sh_source_libre3),
            stringResource(if (omnipod) R.string.sh_source_libre3_not_pump else R.string.sh_source_libre3_means),
            // a 780G keeps its sensor: reading it directly would cut SmartGuard off (docs/51)
            recommended.takeIf { pump == null && !miniMedHere && reads != SourceKind.Sensor },
        )
        if (!omnipod) {
            SensorRow(
                u,
                actions,
                DEXCOM,
                SensorLook.DexcomG7,
                stringResource(R.string.sh_source_dexcom),
                stringResource(R.string.sh_source_dexcom_means),
                untested.takeIf { !dexcom || pump != null },
            )
        }
        SensorRow(
            u,
            actions,
            OTHERS,
            null,
            stringResource(R.string.sh_source_other_sensor),
            stringResource(R.string.sh_source_other_sensor_means),
            untested,
        )
    }
    // reading your sensor directly vs LibreLinkUp: explained under the direct option, before picking
    if (u.direct.worth) CompareDirectButton(actions.compareDirect)
    SettingsGroup(title = stringResource(R.string.sh_source_group_app)) {
        MapCell(FlowList.App, state)
        SourceRow(
            u,
            actions,
            SourceKind.PhoneApp,
            Service.Juggluco,
            stringResource(R.string.sh_source_juggluco),
            stringResource(R.string.sh_source_juggluco_means),
        )
    }
    SettingsGroup(title = stringResource(R.string.sh_source_group_online)) {
        MapCell(FlowList.Online, state)
        if (!omnipod) {
            SourceRow(
                u,
                actions,
                SourceKind.LibreLinkUp,
                Service.LibreLinkUp,
                stringResource(DsR.string.ds_source_librelinkup),
                stringResource(R.string.sh_source_llu_means),
            )
            SourceRow(
                u,
                actions,
                SourceKind.DexcomShare,
                Service.Dexcom,
                stringResource(DsR.string.ds_source_dexcom_share),
                stringResource(R.string.sh_source_dexcom_share_means),
                untested,
            )
        }
        SourceRow(
            u,
            actions,
            SourceKind.Nightscout,
            Service.Nightscout,
            stringResource(DsR.string.ds_source_nightscout),
            stringResource(R.string.sh_source_ns_means),
        )
    }
    if (pump == null && reads != SourceKind.MiniMed) {
        SettingsGroup(title = stringResource(DsR.string.ds_pump_yours)) {
            FlowRow(FlowMap.of(state.copy(source = FlowSource.MiniMed, pump = FlowPump.MiniMed, clinic = FlowClinic())))
            // named after the pump: its drawing, as a sensor's row has the sensor's
            PickRow(
                stringResource(DsR.string.ds_pump_minimed),
                { pick(u, actions, SourceSpec(Person.Yours, SourceKind.MiniMed)) },
                summary = stringResource(R.string.sh_source_minimed_means),
                tag = recommended.takeIf { miniMedHere },
                inUse = inUse(u) == SourceKind.MiniMed,
            ) { LookImage(PumpPicture.Minimed.drawable, 40.dp) }
        }
    }
    SettingsGroup(title = stringResource(R.string.sh_source_group_sukrara)) {
        MapCell(FlowList.Other, state)
        SourceRow(
            u,
            actions,
            SourceKind.Sukrara,
            Service.Sukrara,
            stringResource(DsR.string.ds_source_sukrara_yours),
            stringResource(R.string.sh_source_sukrara_means),
        )
    }
}

/** Someone else's: each row says whether their pump comes too. Their Juggluco has no map: how their glucose reaches it isn't known. */
@Composable
private fun TheirSources(
    u: SetupUi,
    actions: SetupActions,
    state: FlowState,
) {
    SettingsGroup(title = stringResource(R.string.sh_source_group_sukrara)) {
        MapCell(FlowList.Other, state)
        SourceRow(
            u,
            actions,
            SourceKind.Sukrara,
            Service.Sukrara,
            stringResource(DsR.string.ds_source_sukrara_theirs),
            stringResource(R.string.sh_source_theirs_sukrara),
        )
    }
    SettingsGroup(title = stringResource(R.string.sh_source_group_online)) {
        MapCell(FlowList.Online, state)
        SourceRow(
            u,
            actions,
            SourceKind.MiniMed,
            Service.CareLink,
            stringResource(DsR.string.ds_source_carelink),
            stringResource(R.string.sh_source_theirs_carelink),
        )
        SourceRow(
            u,
            actions,
            SourceKind.Nightscout,
            Service.Nightscout,
            stringResource(DsR.string.ds_source_nightscout),
            stringResource(R.string.sh_source_theirs_ns),
        )
        SourceRow(
            u,
            actions,
            SourceKind.LibreLinkUp,
            Service.LibreLinkUp,
            stringResource(DsR.string.ds_source_librelinkup),
            stringResource(R.string.sh_source_theirs_llu),
        )
        SourceRow(
            u,
            actions,
            SourceKind.DexcomShare,
            Service.Dexcom,
            stringResource(DsR.string.ds_source_dexcom_share),
            stringResource(R.string.sh_source_theirs_dexcom_share),
            stringResource(DsR.string.ds_tag_untested),
        )
    }
    SettingsGroup(title = stringResource(R.string.sh_source_group_app)) {
        SourceRow(
            u,
            actions,
            SourceKind.PhoneApp,
            Service.Juggluco,
            stringResource(R.string.sh_source_juggluco),
            stringResource(R.string.sh_source_theirs_juggluco),
        )
    }
}

/** The sensor families (`SensorProfile` ids) behind each row. */
private val LIBRE3 = setOf("libre3")
private val DEXCOM = setOf("dexcom-g7", "dexcom-g7-15", "dexcom-g6")
private val OTHERS = setOf("accu-chek-smartguide", "aidex-x")

/** What a tap in [SourceList] asks before it changes anything: the link left, the same person, the history that goes, the switch. */
@Composable
internal fun SourceQuestions(
    u: SetupUi,
    actions: SetupActions,
) {
    val change = u.sourceChange ?: return
    // one person, one link: another source picked on a phone that follows a Sukrara asks first
    change.link?.let { link ->
        if (link.keep) {
            KeepFollowingDialog(
                link.facts.name,
                link.facts.yours,
                change.spec.kind,
                onKeep = actions.cancelSource,
                onStop = actions.stopFollowingFirst,
            )
        } else {
            LeaveLinkDialog(link.facts, onCancel = actions.cancelSource, onLeave = actions.leaveAndChoose, onExport = actions.exportHistory)
        }
        return
    }
    val loss = change.loss
    if (change.whose != null && !change.another) {
        SamePersonDialog(
            title = stringResource(R.string.sh_setup_same_person_title),
            text =
                change.offer?.let { offer ->
                    val name = offer.name.ifEmpty { stringResource(R.string.sh_join_someone) }
                    val here = if (offer.here == Person.Yours) R.string.sh_join_whose_yours else R.string.sh_join_whose_theirs
                    stringResource(here, name)
                } ?: stringResource(R.string.sh_setup_same_person_source),
            same = stringResource(R.string.sh_setup_same_person_yes),
            another = stringResource(R.string.sh_setup_same_person_no),
            onSame = { actions.chooseSource(change.spec) },
            onAnother = actions.anotherSomeone,
            onCancel = actions.cancelSource,
        )
    } else if (loss != null) {
        HistoryLossDialog(
            personName = stringResource(change.spec.person.labelRes()),
            loss = loss,
            onExport = actions.exportHistory,
            onDelete = { actions.chooseSource(change.spec) },
            onCancel = actions.cancelSource,
        )
    } else {
        ConfirmDialog(
            title = stringResource(R.string.sh_setup_source_change_title, stringResource(change.spec.titleRes(change.careLinkOnly))),
            text =
                stringResource(
                    sourceChangeText(
                        change,
                        following = (u.follow as? FollowState.Following)?.status == FollowStatus.Active,
                        careLinkOnly = change.careLinkOnly,
                    ),
                ),
            confirm = stringResource(R.string.sh_setup_source_change_confirm),
            onConfirm = { actions.chooseSource(change.spec) },
            onDismiss = actions.cancelSource,
        )
    }
}

/**
 * On a Connect step of a source waiting to connect ([SetupUi.connecting], #267): nothing changes until it connects, the
 * source stored keeps running (Back or *Later* leave it as it was).
 */
@Composable
internal fun ConnectingNotice(u: SetupUi) {
    if (u.connecting == null) return
    val stored = u.facts.spec ?: return
    NoticeCard(stringResource(R.string.sh_setup_connect_keeps, stringResource(stored.titleRes())))
}

/** *Follow someone* beside a source that reads here ([ConnectingNotice]'s for a request, #392): it goes on until *Follow*. */
@Composable
internal fun AskingNotice(u: SetupUi) {
    val stored = u.facts.spec?.takeIf { !it.stream && u.reads } ?: return
    if (u.connecting?.stream != true && u.follow.asked == null) return
    NoticeCard(stringResource(R.string.sh_join_keeps, stringResource(stored.titleRes())))
}

/**
 * The connect step for Juggluco on this phone: what to turn on in Juggluco, *Open Juggluco* (or, Juggluco not
 * installed, that it is missing), then *Reading received* once the first reading arrives (the same notice as the
 * sensor's). *Later* keeps it on home's *Finish setup*.
 */
@Composable
internal fun ColumnScope.JugglucoStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val context = LocalContext.current
    StepHeader(stringResource(R.string.sh_setup_juggluco_title), stringResource(R.string.sh_setup_juggluco_body), Service.Juggluco)
    if (u.facts.ownSensorLive) {
        NoticeCard(stringResource(R.string.sh_setup_sensor_live), icon = DsR.drawable.ds_ic_check_circle)
        StepButtons(stringResource(R.string.sh_setup_continue), actions.completeSensor)
    } else {
        val open = context.packageManager.getLaunchIntentForPackage(JUGGLUCO_PACKAGE)
        // not installed: waiting would never end, so say what is missing
        NoticeCard(stringResource(if (open == null) R.string.sh_setup_juggluco_missing else R.string.sh_setup_juggluco_waiting))
        StepButtons(
            stringResource(R.string.sh_setup_juggluco_open).takeIf { open != null },
            { open?.let { context.startSafely(it) } },
            secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) }),
        )
    }
}

/** Juggluco's package (its launcher opens it so the person can turn its web server on). */
private const val JUGGLUCO_PACKAGE = "tk.glucodata"

/**
 * What a source change (same person) says it does, in the words of whose glucose it is and of what is really there:
 * only a sensor Sukrara read and paired has a connection to stop and a pairing that stays; taking the sensor from
 * LibreLinkUp's Libre app stops that app's alarms and sharing; a follow already allowed shows again without a request.
 */
internal fun sourceChangeText(
    change: SourceChange,
    following: Boolean,
    careLinkOnly: Boolean = false,
): Int {
    val theirs = change.spec.person == Person.Theirs
    val fromSensor = change.replaces?.kind == SourceKind.Sensor && change.paired
    return when (change.spec.kind) {
        SourceKind.Sensor -> {
            if (change.replaces?.kind == SourceKind.LibreLinkUp) {
                R.string.sh_setup_source_change_sensor_from_llu
            } else {
                R.string.sh_setup_source_change_sensor
            }
        }

        SourceKind.PhoneApp -> {
            if (fromSensor) R.string.sh_setup_source_change_phone_app_from_sensor else R.string.sh_setup_source_change_phone_app
        }

        SourceKind.Nightscout -> {
            if (theirs) R.string.sh_setup_source_change_nightscout_theirs else R.string.sh_setup_source_change_nightscout
        }

        // from the sensor Sukrara reads: the way back to the Libre app (it scans the sensor again)
        SourceKind.LibreLinkUp -> {
            when {
                fromSensor -> R.string.sh_setup_source_change_llu_from_sensor
                theirs -> R.string.sh_setup_source_change_llu_theirs
                else -> R.string.sh_setup_source_change_llu
            }
        }

        // the notification isn't offered yet: both ways leave the sensor and its alarms to the Dexcom app
        SourceKind.DexcomApp, SourceKind.DexcomShare -> {
            if (theirs) R.string.sh_setup_source_change_dexcom_theirs else R.string.sh_setup_source_change_dexcom
        }

        SourceKind.MiniMed -> {
            when {
                theirs -> R.string.sh_setup_source_change_minimed_theirs
                careLinkOnly -> R.string.sh_setup_source_change_carelink
                else -> R.string.sh_setup_source_change_minimed
            }
        }

        SourceKind.Sukrara -> {
            if (following) R.string.sh_setup_source_change_sukrara_again else R.string.sh_setup_source_change_sukrara
        }
    }
}
