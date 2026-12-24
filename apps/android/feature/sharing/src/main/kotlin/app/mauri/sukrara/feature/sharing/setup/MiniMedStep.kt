// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import android.os.Build
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.RestrictedPhase
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.source.MiniMedLanes
import app.mauri.sukrara.designsystem.source.miniMedStateText
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.graph.ClockText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Read MiniMed Mobile and CareLink* (docs/51 "Android, setup"): the two are one setup, the way MiniMed is used. How
 * the glucose travels (the pump → MiniMed Mobile → Sukrara, on the phone), then a checklist that ticks by itself:
 * notification access (*Allow* opens Sukrara's own access page; Android blocks it for an install from a file: the steps
 * past restricted settings in its place, [AccessRows]), MiniMed's version checked on the phone (a ring filling as the
 * checks run, the count beside it; failed: the error mark, *Send report*, *Check for updates*), MiniMed's next reading.
 * Developer options on: a warning with *Turn off*. MiniMed's unit differs: *Show mmol/L in Sukrara too?* once. Then
 * CareLink's sign-in in the same step ([CareLinkPlace.Paired]). *Continue* once access is on and the check passed, or
 * CareLink reads (a reading isn't needed: the last line says why it's still waiting); *Later* keeps it on home's
 * *Finish setup*. MiniMed Mobile not on this phone: it says so, with *Use CareLink alone*; installed meanwhile, the
 * checklist shows on return. Someone else's MiniMed, or yours picked as *MiniMed CareLink*: CareLink alone
 * ([MiniMedCareLinkStep]).
 */
@Composable
internal fun ColumnScope.MiniMedStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val m = u.miniMed
    // someone else's MiniMed (their MiniMed Mobile is on their phone), or yours picked as *MiniMed CareLink*: CareLink alone
    val theirs = (u.connecting ?: u.facts.spec ?: u.facts.running)?.person == Person.Theirs
    if (theirs || m.careLinkOnly) {
        MiniMedCareLinkStep(m, theirs, actions)
        return
    }
    // the listener stays bound while the step shows (MiniMed may not be the source yet); access may change outside
    DisposableEffect(Unit) {
        val hold = actions.miniMedHold()
        onDispose { hold.close() }
    }
    LifecycleResumeEffect(Unit) {
        actions.miniMedRefresh()
        onPauseOrDispose { }
    }
    StepHeader(stringResource(R.string.sh_setup_minimed_title), stringResource(R.string.sh_setup_minimed_body), Service.MiniMed)
    // both ways in one picture: the notification lands first, CareLink waits in the cloud
    MiniMedLanes()
    if (!m.installed) {
        // nothing to allow or check yet: install it (the step looks again on return), or read CareLink alone
        NoticeCard(
            stringResource(R.string.sh_setup_minimed_missing),
            tone = NoticeTone.Warning,
            action = NoticeAction(stringResource(R.string.sh_setup_minimed_carelink_alone), { actions.reviewMiniMed(true) }),
        )
        actions.careLink(CareLinkPlace.Paired)
        StepButtons(
            stringResource(R.string.sh_setup_continue).takeIf { m.careLinkConnected },
            actions.completeConnect,
            secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) }),
        )
        return
    }
    AccessRows(m, actions)
    CheckRow(m, actions)
    val received = m.channel == MiniMedChannelState.Live && m.newest != null
    StepRow(
        stringResource(if (received) R.string.sh_setup_minimed_received else R.string.sh_setup_minimed_waiting),
        // why it is still waiting, once the listener has something to say
        if (received || !m.access || !m.trusted) {
            null
        } else {
            miniMedStateText(
                m.channel,
                since = m.since?.let { ClockText.time(it.epochSecond) },
                lastPost = m.lastPost?.let { ClockText.time(it.epochSecond) },
                message = m.message,
                messageKind = m.messageKind,
                messageLang = m.messageLang,
                version = m.version,
            ).takeIf { m.channel != MiniMedChannelState.NotPosting || m.lastPost != null }
        },
        done = received,
    )
    if (m.devOptions) {
        NoticeCard(
            stringResource(DsR.string.ds_minimed_dev_options),
            tone = NoticeTone.Warning,
            action = NoticeAction(stringResource(DsR.string.ds_minimed_turn_off), { actions.miniMedOpen(MiniMedScreen.DevOptions) }),
        )
    }
    val unit = m.unit
    if (unit != null && unit != m.sukraraUnit && !m.unitAsked) {
        NoticeCard(
            stringResource(R.string.sh_setup_minimed_unit, unit.symbol),
            action = NoticeAction(stringResource(R.string.sh_setup_minimed_unit_switch, unit.symbol), { actions.miniMedAnswerUnit(true) }),
            secondary =
                listOf(
                    NoticeAction(
                        stringResource(R.string.sh_setup_minimed_unit_keep, m.sukraraUnit.symbol),
                        { actions.miniMedAnswerUnit(false) },
                    ),
                ),
        )
    }
    // the second channel, part of the same setup: the last 24 hours, exact times, boluses, meals and the sensor's end
    actions.careLink(CareLinkPlace.Paired)
    StepButtons(
        stringResource(R.string.sh_setup_continue),
        actions.completeConnect,
        greyed = greyedUnless((m.access && m.trusted) || m.careLinkConnected, stringResource(R.string.sh_needs_minimed)),
        secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) }),
    )
}

/**
 * Notification access: one line (*Allow* opens Sukrara's own access page), or, where Android blocks it as a restricted
 * setting (an install from a file; another installer only after a return without access), the three steps past it in
 * its place (docs/51 "Restricted settings", #216): *Try it once* (Android refuses: *App was denied access*), *Allow
 * restricted settings* (App info › ⋮), *Notification access*. They tick from what the person did (Android's state is
 * hidden from apps); back from App info, the access page opens again by itself after a beat (the tick seen first). Back
 * from the access page still without access after App info: that step to do again.
 */
@Composable
private fun AccessRows(
    m: MiniMedSetup,
    actions: SetupActions,
) {
    var phase by rememberSaveable { mutableStateOf(RestrictedPhase.Start) }
    // where the person went: back from there (the step resumed), the phase moves on
    var away by rememberSaveable { mutableStateOf<MiniMedScreen?>(null) }
    var shown by rememberSaveable { mutableStateOf(false) }
    val access by rememberUpdatedState(m.access)
    val reduced = LocalReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun go(screen: MiniMedScreen) {
        away = screen
        actions.miniMedOpen(screen)
    }
    var back by remember { mutableStateOf<MiniMedScreen?>(null) }
    LifecycleResumeEffect(Unit) {
        back = away
        away = null
        onPauseOrDispose { }
    }
    // the access re-read on resume lands first, then the step ticks (or the App info step is to do again)
    LaunchedEffect(back) {
        val from = back ?: return@LaunchedEffect
        delay(SETTLE_MS)
        phase = phase.back(fromAppInfo = from == MiniMedScreen.AppInfo, access = access)
        back = null
    }
    val steps = RestrictedSteps.of(m.restriction, phase, m.access, shown)
    LaunchedEffect(steps != null) { if (steps != null) shown = true }
    // back from App info: the access page again once the tick has shown (none if access came meanwhile)
    LaunchedEffect(phase) {
        if (phase != RestrictedPhase.Allowed || access) return@LaunchedEffect
        delay(if (reduced) 0L else REOPEN_MS)
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        if (!access && phase == RestrictedPhase.Allowed && away == null) go(MiniMedScreen.Access)
    }
    if (steps == null) {
        StepRow(
            stringResource(R.string.sh_setup_minimed_access),
            stringResource(R.string.sh_setup_minimed_access_why),
            done = m.access,
            action = stringResource(R.string.sh_setup_allow) to { go(MiniMedScreen.Access) },
        )
        return
    }
    // Android's refusal, in this phone's words: a dialog of its own from 15 on
    val oldDialog = Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM
    StepRow(
        stringResource(R.string.sh_setup_minimed_try),
        stringResource(if (oldDialog) R.string.sh_setup_minimed_try_text_13 else R.string.sh_setup_minimed_try_text),
        done = steps.tried,
        action = (stringResource(R.string.sh_setup_allow) to { go(MiniMedScreen.Access) }).takeIf { steps.tryAllow },
    )
    StepRow(
        stringResource(R.string.sh_setup_minimed_restricted),
        stringResource(R.string.sh_setup_minimed_restricted_text),
        done = steps.allowed,
        action = (stringResource(R.string.sh_setup_minimed_app_info) to { go(MiniMedScreen.AppInfo) }).takeIf { steps.appInfo },
    )
    StepRow(
        stringResource(R.string.sh_setup_minimed_access),
        stringResource(R.string.sh_setup_minimed_access_why),
        done = steps.access,
        action = (stringResource(R.string.sh_setup_allow) to { go(MiniMedScreen.Access) }).takeIf { steps.allow },
    )
}

/** Back from another page: the wait for the access read again on resume. */
private const val SETTLE_MS = 400L

/** Back from App info: the wait before the access page opens again, so the step's tick is seen. */
private const val REOPEN_MS = 600L

/** The check of MiniMed's version: to do, running (the ring fills, the count beside it), passed (its count), failed. */
@Composable
private fun CheckRow(
    m: MiniMedSetup,
    actions: SetupActions,
) {
    val version = m.version.orEmpty()
    val running = m.checking
    val failed = m.check == MiniMedCheck.Failed
    StepRow(
        stringResource(
            when {
                running != null -> R.string.sh_setup_minimed_checking
                m.trusted -> R.string.sh_setup_minimed_checked
                else -> R.string.sh_setup_minimed_check
            },
            version,
        ),
        when {
            running != null -> null
            failed -> stringResource(DsR.string.ds_minimed_changed, version)
            m.check == MiniMedCheck.Reduced -> stringResource(DsR.string.ds_minimed_reduced)
            m.trusted -> stringResource(R.string.sh_setup_minimed_checks, m.total)
            else -> stringResource(R.string.sh_setup_minimed_check_why)
        },
        done = m.trusted && running == null,
        progress = running,
        failed = failed && running == null,
    ) {
        if (running != null) {
            // the count up beside the ring: visual only (the row's state says it is working; no announcement per case)
            val reduced = LocalReducedMotion.current
            val shown by animateIntAsState(running.first, if (reduced) tween(0) else tween(150), label = "checks")
            Text(
                stringResource(R.string.sh_setup_minimed_counting, shown, running.second),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        if (failed && running == null) {
            TextButton({ actions.miniMedOpen(MiniMedScreen.Report) }) { Text(stringResource(DsR.string.ds_minimed_send_report)) }
            TextButton({ actions.miniMedOpen(MiniMedScreen.Update) }) { Text(stringResource(DsR.string.ds_minimed_check_updates)) }
        }
        if (m.access && running == null && m.check != null) {
            TextButton(actions.miniMedCheckAgain) { Text(stringResource(DsR.string.ds_minimed_check_again)) }
        }
    }
}

/**
 * *MiniMed CareLink*: CareLink alone. Someone else's MiniMed (docs/51 J5), with a care partner account just for Sukrara
 * (they accept it in MiniMed Mobile); or yours with MiniMed Mobile on another phone (J2: an iPhone), your own login.
 * *Continue* once it reads someone; *Later* keeps it on home's *Finish setup*. *MiniMed Mobile + CareLink* in the picker
 * goes back to the paired step.
 */
@Composable
private fun ColumnScope.MiniMedCareLinkStep(
    m: MiniMedSetup,
    theirs: Boolean,
    actions: SetupActions,
) {
    StepHeader(
        stringResource(R.string.sh_setup_carelink_title),
        stringResource(if (theirs) R.string.sh_setup_carelink_body else R.string.sh_setup_carelink_body_yours),
        Service.CareLink,
    )
    actions.careLink(CareLinkPlace.Only)
    StepButtons(
        stringResource(R.string.sh_setup_continue).takeIf { m.careLinkConnected },
        actions.completeConnect,
        secondary =
            if (m.careLinkConnected) {
                emptyList()
            } else {
                listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) })
            },
    )
}
