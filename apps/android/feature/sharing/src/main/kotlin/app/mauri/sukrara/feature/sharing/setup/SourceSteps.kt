// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceGroup
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.ChoiceRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.source.PICK_BEAT_MS
import app.mauri.sukrara.designsystem.source.PersonChoiceCard
import app.mauri.sukrara.designsystem.source.SourceIcon
import app.mauri.sukrara.designsystem.source.labelRes
import app.mauri.sukrara.designsystem.source.sourceMeans
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.sharing.KeepFollowingDialog
import app.mauri.sukrara.feature.sharing.LeaveLinkDialog
import app.mauri.sukrara.feature.sharing.R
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
 * *Where does your (their) glucose come from?*: the sources for the person picked, grouped by what the person feels
 * (on this phone, offline / from another Sukrara), each with what it brings, the most direct one marked *Recommended*
 * (its line starts with it: a label at the row's end squeezed the title): reading your sensor here, or MiniMed Mobile
 * when it is on the phone. A tap acts (#267, [SetupMachine.pick]: the
 * designsystem's [ChoiceRow], no *Continue*): the source in use says *In use* and goes on to its own step; the first
 * pick, or one replacing a source with nothing to lose, is stored and its step slides in; a change that takes something
 * says what first (*Switch to …?*, *Keep following?*, *Delete the earlier history?*), *Cancel* = the picker as it was.
 * An online source then switches only once it connects ([SetupUi.connecting]).
 */
@Composable
internal fun ColumnScope.SourceStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val running = u.facts.spec ?: u.facts.running
    val person = u.person ?: running?.person ?: Person.Yours
    // the source in use for the person shown (another person's picker has none in use)
    val inUse =
        u.facts.spec
            ?.takeIf { it.person == person }
            ?.kind
    StepHeader(
        stringResource(if (person == Person.Yours) R.string.sh_setup_source_title else R.string.sh_setup_source_title_theirs),
        null,
    )
    val kinds = SourceKind.forPerson(person)
    // the most direct: your sensor read here; with MiniMed Mobile on the phone, it (the pump keeps its sensor: reading it
    // directly would cut SmartGuard off, docs/51)
    val recommended =
        when {
            person != Person.Yours -> null
            u.miniMed.installed && SourceKind.MiniMed in kinds -> SourceKind.MiniMed
            else -> SourceKind.Sensor
        }
    // your MiniMed has two rows, always: *MiniMed Mobile + CareLink* here, *MiniMed CareLink* (CareLink alone) online
    val rows = pickerRows(kinds, person)
    for (group in SourceGroup.entries) {
        val inGroup = rows.filter { it.group == group }
        if (inGroup.isEmpty()) continue
        SettingsGroup(
            title =
                stringResource(
                    when (group) {
                        SourceGroup.Sukrara -> R.string.sh_setup_source_group_sukrara
                        SourceGroup.Online -> R.string.sh_setup_source_group_online
                        SourceGroup.Offline, SourceGroup.Network -> R.string.sh_setup_source_group_offline
                    },
                ),
        ) {
            for (row in inGroup) {
                val kind = row.kind
                val spec = SourceSpec(person, kind)
                val miniMed = person == Person.Yours && kind == SourceKind.MiniMed
                ChoiceRow(
                    title = stringResource(spec.titleRes(row.careLinkOnly)),
                    onClick = {
                        if (!u.busy) {
                            if (miniMed) {
                                actions.reviewMiniMed(row.careLinkOnly)
                            } else {
                                actions.reviewSource(spec)
                            }
                        }
                    },
                    inUse = inUse == kind && (!miniMed || row.careLinkOnly == u.miniMed.careLinkOnly),
                    summary =
                        sourceMeans(spec, grouped = true, careLinkOnly = row.careLinkOnly).let { means ->
                            if (kind == recommended && !row.careLinkOnly) {
                                stringResource(R.string.sh_setup_source_recommended, means)
                            } else {
                                means
                            }
                        },
                    leading = { SourceIcon(spec, careLinkOnly = row.careLinkOnly) },
                )
            }
        }
        // reading your sensor directly vs LibreLinkUp: explained under the direct option, before picking
        if (person == Person.Yours && u.direct.worth && inGroup.any { it.kind == SourceKind.Sensor }) {
            CompareDirectButton(actions.compareDirect)
        }
    }
    if (u.direct.asking) DirectReadSheet(u.direct.libreApp, actions.readDirectly, actions.keepLlu, actions.dismissDirect)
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
            text = stringResource(R.string.sh_setup_same_person_source),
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

/** A row of the source picker: [kind], read through CareLink alone ([careLinkOnly]: your MiniMed's online row), in [group]. */
internal data class PickerRow(
    val kind: SourceKind,
    val careLinkOnly: Boolean,
    val group: SourceGroup,
)

/**
 * The picker's rows for [person]: one per source in its own group, except your MiniMed, listed twice whatever is
 * installed (the page also says what Sukrara reads): *MiniMed Mobile + CareLink* on this phone and *MiniMed CareLink*,
 * CareLink alone, online.
 */
internal fun pickerRows(
    kinds: List<SourceKind>,
    person: Person,
): List<PickerRow> =
    kinds.flatMap { kind ->
        val own = PickerRow(kind, careLinkOnly = false, group = kind.group(person))
        if (person == Person.Yours && kind == SourceKind.MiniMed) {
            listOf(own, PickerRow(kind, careLinkOnly = true, group = SourceGroup.Online))
        } else {
            listOf(own)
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
