// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkPatient
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.haptics.Haptics
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.ChoiceRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.designsystem.source.ReadAnotherPersonDialog
import app.mauri.sukrara.designsystem.source.iconRes
import app.mauri.sukrara.designsystem.source.onlineHealthText
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * A page's CareLink sign-in (docs/51 "CareLink sign-in"; the Mac's `CareLinkModel`): discovery for the region, Medtronic's
 * page in the browser ([CareLinkSignInActivity]: an Auth Tab, or the WebView), then the code swapped; a care partner's
 * patients read. Back or closing the page saves nothing. [busy] while it runs ([signingIn] while Medtronic's page is
 * open), the last [result] or what stopped it before the page ([refused]) until the next attempt; [changing] = *Change
 * account* over a signed-in account. A confirm haptic when it signs in, a reject when it doesn't.
 */
@Stable
class CareLinkSignIn internal constructor(
    private val channel: CareLinkChannel,
    private val scope: CoroutineScope,
    private val haptics: Haptics,
    /** The page opens in Sukrara's WebView even where the browser could (a debug walk of the fallback). */
    internal val webView: Boolean,
) {
    var busy by mutableStateOf(false)
        private set
    var signingIn by mutableStateOf(false)
        private set
    var result by mutableStateOf<CareLinkConnectResult?>(null)
        private set
    var refused by mutableStateOf<CareLinkBegin?>(null)
        private set
    var changing by mutableStateOf(false)

    internal var open: (CareLinkSignInActivity.Page) -> Unit = {}

    /** *Sign in to CareLink* for [country] (an ISO code: its region's cloud). */
    fun signIn(country: String) {
        if (busy) return
        busy = true
        clear()
        scope.launch {
            when (val b = channel.begin(country)) {
                is CareLinkBegin.Page -> {
                    signingIn = true
                    open(CareLinkSignInActivity.Page(b.url, b.scheme, webView))
                }

                else -> {
                    refused = b
                    busy = false
                    haptics.reject()
                }
            }
        }
    }

    /** Medtronic's page came back with [callback] (null = closed: nothing saved, nothing to say). */
    internal fun returned(callback: String?) {
        scope.launch {
            val r = channel.finish(callback)
            signingIn = false
            busy = false
            answered(r)
        }
    }

    /** *Try again* (no one shares with the care partner account yet): whom it follows, read again. */
    fun recheck() {
        if (busy) return
        busy = true
        clear()
        scope.launch {
            val r = channel.recheck()
            busy = false
            answered(r)
        }
    }

    private fun answered(r: CareLinkConnectResult) {
        result = r.takeIf { it != CareLinkConnectResult.Cancelled }
        when (r) {
            is CareLinkConnectResult.Connected -> {
                haptics.confirm()
                changing = false
            }

            CareLinkConnectResult.Cancelled -> {
                Unit
            }

            CareLinkConnectResult.NoOne -> {
                haptics.reject()
                changing = false
            }

            else -> {
                haptics.reject()
            }
        }
    }

    /** Whom to read: a care partner's pick, or the OK to read another person than the one this phone holds. */
    fun read(patient: String) {
        scope.launch { channel.confirm(patient) }
    }

    /** *Cancel* on another person a sign-in found: not read; that sign-in ends (the readings held stay). */
    fun decline() {
        scope.launch { channel.signOut() }
    }

    fun signOut() {
        clear()
        changing = false
        scope.launch { channel.signOut() }
    }

    fun retry() = channel.retry()

    fun clear() {
        result = null
        refused = null
    }
}

/** THE sign-in of a page: its launcher for Medtronic's page lives as long as the page. */
@Composable
fun rememberCareLinkSignIn(
    channel: CareLinkChannel,
    webView: Boolean,
): CareLinkSignIn {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val s = remember(channel) { CareLinkSignIn(channel, scope, haptics, webView) }
    val launcher = rememberLauncherForActivityResult(CareLinkSignInActivity.Contract()) { s.returned(it) }
    s.open = { launcher.launch(it) }
    return s
}

/**
 * The country CareLink is asked with: the one picked on the *Region* row, else MiniMed Mobile's US package says the US,
 * else the phone's region.
 */
fun careLinkCountry(
    saved: String,
    usPackage: Boolean,
): String =
    saved.ifEmpty {
        if (usPackage) "US" else Locale.getDefault().country.ifEmpty { "GB" }
    }

/** The *Region* row's answer for [us] as the country to keep (the default stays "" when it already says so). */
fun careLinkRegion(
    us: Boolean,
    usPackage: Boolean,
): String {
    val default = careLinkCountry("", usPackage)
    return when {
        us == CareLinkParse.isUS(default) -> ""
        us -> "US"
        else -> "GB"
    }
}

/**
 * The margin of a flow's text and buttons beside its row groups: none in setup (the step's margin), the page's on a settings
 * page (its groups keep their own).
 */
@Composable
private fun Inset(
    inset: Dp,
    content: @Composable ColumnScope.() -> Unit,
) = Column(Modifier.fillMaxWidth().padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)

/** What a CareLink flow shows now (the Mac's `CareLinkModel.Mode`). */
private enum class CareLinkMode { SignIn, Choose, Problem, Connected }

private fun modeOf(
    v: CareLinkView,
    signIn: CareLinkSignIn,
): CareLinkMode =
    when {
        signIn.changing || !v.signedIn -> CareLinkMode.SignIn

        // whose glucose the phone shows changed under this account: its people (or itself) are checked by a tap
        v.unchecked && signIn.result == null && v.readable.isNotEmpty() -> CareLinkMode.Choose

        v.choose -> CareLinkMode.Choose

        v.role == CareLinkRole.CarePartner && (v.patient.isEmpty() || v.health == OnlineHealth.NotShared) -> CareLinkMode.Problem

        else -> CareLinkMode.Connected
    }

/** A care partner signed in with no one picked yet, or a sign-in still to make: the source can't read. */
val CareLinkView.connected: Boolean get() = signedIn && !waiting && (role != CareLinkRole.CarePartner || patient.isNotEmpty())

/** Signed in, and nothing is read until the person says whose account it is (no question of a sign-in open). */
private val CareLinkView.unchecked: Boolean get() = waiting

/** Whom this account can read: the people a care partner follows, or the account's own. */
private val CareLinkView.readable: List<CareLinkPatient>
    get() = if (role == CareLinkRole.CarePartner) patients else listOf(CareLinkPatient(username, ""))

/**
 * The CareLink sign-in flow of setup (docs/51 "CareLink sign-in"; the Mac's `CareLinkConnect`): the region and Medtronic's
 * page (*Signing in…* while it is open), then *Whose glucose?* for a care partner following several people, then
 * *Signed in as …* with whose glucose and how it's going, ticking to *Reading received* (the check pops in with a confirm
 * haptic, TalkBack hears it) once the 24 hours arrive. [person]: someone else's glucose says how a care partner account
 * is set up. No glucose value shows here.
 */
@Composable
fun CareLinkFlow(
    view: CareLinkView,
    signIn: CareLinkSignIn,
    country: String,
    onRegion: (Boolean) -> Unit,
    person: Person,
    now: Instant,
    modifier: Modifier = Modifier,
    /** The margin of the flow's text and buttons beside its row groups (a settings page's; setup's step has its own). */
    inset: Dp = 0.dp,
    /** The sign-in is the second action of the page (setup's paired step: *Continue* is the main one). */
    second: Boolean = false,
    /** The section's title over the sign-in's rows (Settings › Source's *MiniMed CareLink*); null = none. */
    title: String? = null,
) {
    val reduced = LocalReducedMotion.current
    val mode = modeOf(view, signIn)
    AnimatedContent(mode, modifier, transitionSpec = { Motion.fadeThrough(reduced) }, label = "carelink-flow") { m ->
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (m) {
                CareLinkMode.SignIn -> {
                    // CareLink ended the session (another device signed in): said until a new attempt says more
                    if (view.signInAgain && !signIn.busy && (signIn.result == null || signIn.result is CareLinkConnectResult.Connected)) {
                        Inset(inset) {
                            NoticeCard(
                                stringResource(DsR.string.ds_online_carelink_signed_out),
                                tone = NoticeTone.Warning,
                                icon = DsR.drawable.ds_ic_key,
                            )
                        }
                    }
                    CareLinkSignInRows(view, signIn, country, onRegion, person, inset, second, title)
                }

                CareLinkMode.Choose -> {
                    CareLinkWhose(view, signIn, inset)
                }

                CareLinkMode.Problem -> {
                    Inset(inset) {
                        NoticeCard(
                            stringResource(DsR.string.ds_online_carelink_not_shared),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            title = stringResource(R.string.in_carelink_signed_in_as, view.username),
                            tone = NoticeTone.Warning,
                        )
                        AnimatedVisibility(signIn.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        Greyable(greyedWhile(signIn.busy)) { usable ->
                            Button(signIn::recheck, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = usable) {
                                Text(stringResource(DsR.string.ds_online_try_again))
                            }
                        }
                        TextButton(
                            { signIn.changing = true },
                            Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.in_carelink_change)) }
                    }
                }

                CareLinkMode.Connected -> {
                    Inset(inset) { CareLinkConnected(view, now) { signIn.changing = true } }
                }
            }
        }
    }
    CareLinkAnotherPerson(view, signIn)
}

/**
 * The sign-in itself: the *Region* row (its cloud: outside the US or the United States), who should sign in here (a
 * login no other device uses; someone following uses a care partner account), *Sign in to CareLink* (*Signing in…*
 * with a progress bar while Medtronic's page is open), the problem said once under it, and *Keep this account* while
 * changing one that works.
 */
@Composable
private fun CareLinkSignInRows(
    view: CareLinkView,
    signIn: CareLinkSignIn,
    country: String,
    onRegion: (Boolean) -> Unit,
    person: Person,
    inset: Dp,
    second: Boolean,
    title: String?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        var picking by rememberSaveable { mutableStateOf(false) }
        val us = CareLinkParse.isUS(country)
        SettingsGroup(title = title) {
            NavigationRow(
                stringResource(R.string.in_carelink_region),
                { picking = true },
                summary = stringResource(if (us) R.string.in_carelink_region_us else R.string.in_carelink_region_outside),
                icon = DsR.drawable.ds_ic_public,
                greyed = greyedWhile(signIn.busy),
                opensGreyed = false,
            )
        }
        Inset(inset) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Note(stringResource(R.string.in_carelink_note_login))
                if (person == Person.Theirs) Note(stringResource(R.string.in_carelink_note_partner))
            }
            if (!signIn.webView) BrowserAutofillNotice()
            AnimatedVisibility(signIn.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val label: @Composable () -> Unit = {
                Text(stringResource(if (signIn.signingIn) R.string.in_carelink_signing_in else R.string.in_carelink_sign_in))
            }
            if (second) {
                Greyable(greyedWhile(signIn.busy)) { usable ->
                    FilledTonalButton(
                        { signIn.signIn(country) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = usable,
                    ) { label() }
                }
            } else {
                Greyable(greyedWhile(signIn.busy)) { usable ->
                    Button({ signIn.signIn(country) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = usable) { label() }
                }
            }
            if (signIn.changing && view.signedIn) {
                TextButton({
                    signIn.changing = false
                    signIn.clear()
                }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.in_carelink_keep)) }
            }
            val problem = signIn.problem()
            AnimatedVisibility(problem != null) {
                NoticeCard(
                    problem,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    tone = NoticeTone.Warning,
                )
            }
        }
        if (picking) {
            ChoiceDialog(
                stringResource(R.string.in_carelink_region),
                listOf(
                    Choice(stringResource(R.string.in_carelink_region_outside), false),
                    Choice(stringResource(R.string.in_carelink_region_us), true),
                ),
                us,
                onClose = { picking = false },
            ) {
                picking = false
                signIn.clear()
                onRegion(it)
            }
        }
    }
}

/** A problem a sign-in or *Try again* met, in words (null = none to show). */
@Composable
private fun CareLinkSignIn.problem(): String? {
    val id =
        when (refused) {
            CareLinkBegin.Offline -> R.string.in_carelink_problem_offline
            CareLinkBegin.Unreachable -> R.string.in_carelink_problem_unreachable
            CareLinkBegin.UnsupportedCountry -> R.string.in_carelink_problem_country
            CareLinkBegin.Stopped -> DsR.string.ds_online_carelink_stopped
            is CareLinkBegin.Page, null -> null
        } ?: when (result) {
            CareLinkConnectResult.Refused -> R.string.in_carelink_problem_refused
            CareLinkConnectResult.Offline -> R.string.in_carelink_problem_offline
            CareLinkConnectResult.Unreachable -> R.string.in_carelink_problem_unreachable
            CareLinkConnectResult.RateLimited -> R.string.in_carelink_problem_rate
            CareLinkConnectResult.Stopped -> DsR.string.ds_online_carelink_stopped
            CareLinkConnectResult.NoOne -> DsR.string.ds_online_carelink_not_shared
            is CareLinkConnectResult.Connected, CareLinkConnectResult.Cancelled, null -> null
        }
    return id?.let { stringResource(it) }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** *Whose glucose?*: the people a care partner account follows; a tap reads them (another person: asked first). */
@Composable
private fun CareLinkWhose(
    view: CareLinkView,
    signIn: CareLinkSignIn,
    inset: Dp,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        var confirming by rememberSaveable { mutableStateOf<String?>(null) }
        Inset(inset) {
            Text(
                stringResource(R.string.in_carelink_whose),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(if (view.unchecked) R.string.in_carelink_check_body else R.string.in_carelink_whose_body),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SettingsGroup {
            for (p in view.readable) {
                ChoiceRow(
                    title = p.shown(),
                    onClick = { if (view.another(p.username)) confirming = p.username else signIn.read(p.username) },
                    inUse = view.held.endsWith("/${p.username}"),
                )
            }
        }
        Inset(
            inset,
        ) { TextButton({ signIn.changing = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.in_carelink_change)) } }
        confirming?.let { u ->
            ReadAnotherPersonDialog(
                who = view.patients.firstOrNull { it.username == u }?.shown() ?: u,
                held = view.name.ifEmpty { null },
                onRead = {
                    confirming = null
                    signIn.read(u)
                },
                onCancel = { confirming = null },
            )
        }
    }
}

/** A care partner's person by name (the username when CareLink gives none). */
private fun CareLinkPatient.shown(): String = name.ifBlank { username }

/**
 * *Signed in as …*: whose glucose (a care partner's pick), then *Waiting for the first reading from CareLink* with how it's
 * going, ticking to *Reading received* with the readings the last 24 hours brought.
 */
@Composable
private fun CareLinkConnected(
    view: CareLinkView,
    now: Instant,
    change: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val health = view.health ?: OnlineHealth.Connecting
        val received = view.newest != null && (health == OnlineHealth.Live || health == OnlineHealth.Late)
        Column {
            StepRow(
                stringResource(R.string.in_carelink_signed_in_as, view.username),
                view.name.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.in_carelink_reading_whose, it) },
                done = true,
            )
            StepRow(
                stringResource(if (received) R.string.in_carelink_received else R.string.in_carelink_waiting),
                if (received) {
                    view.received.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.in_carelink_received_count, it, it) }
                } else {
                    careLinkHealthText(view, health, now).takeIf { health != OnlineHealth.Connecting }
                },
                done = received,
                progress = (0 to 0).takeIf { !received && health == OnlineHealth.Connecting },
            )
        }
        TextButton(change, Modifier.fillMaxWidth()) { Text(stringResource(R.string.in_carelink_change)) }
    }
}

/** CareLink's health in words (contracts/sources/health.json; Medtronic's words for its states). */
@Composable
fun careLinkHealthText(
    view: CareLinkView,
    health: OnlineHealth,
    now: Instant,
): String =
    onlineHealthText(
        health,
        view.newest,
        now,
        "CareLink",
        SourceKind.MiniMed,
        since = view.quietSince?.let { ClockText.time(it.epochSecond) },
    )

/** A sign-in found another person than the one whose readings this phone holds: *Read …'s glucose?* first. */
@Composable
private fun CareLinkAnotherPerson(
    view: CareLinkView,
    signIn: CareLinkSignIn,
) {
    if (!view.waiting) return
    // only a sign-in's (or *Try again*'s) answer: an account kept through a change of whose glucose is checked in place
    val r = signIn.result as? CareLinkConnectResult.Connected ?: return
    val pick = r.picked ?: view.patient
    val who = view.patients.firstOrNull { it.username == pick }?.shown() ?: pick.ifEmpty { view.username }
    ReadAnotherPersonDialog(
        who = who,
        held = view.name.ifEmpty { null },
        onRead = { signIn.read(pick) },
        onCancel = signIn::decline,
    )
}

/** What Settings › Source's CareLink page can do besides the sign-in. */
class CareLinkPageActions(
    val setTreatments: (Boolean) -> Unit = {},
    /** Settings › Sensor (CareLink's end, the wear length). */
    val openSensor: () -> Unit = {},
    /** *Bring back 90 days*: Import history's online CareLink import (docs/52 H2); null = not offered (a care partner). */
    val bringBack: (() -> Unit)? = null,
    /** The automatic fill (#299): what the *Bring back 90 days* row says. */
    val fill: FillStatus = FillStatus.None,
)

/**
 * Settings › Source › MiniMed › CareLink (docs/51 "Android, Settings › Source › MiniMed"; the Mac's `CareLinkRows`): how
 * it's going with its one exit (*Sign in again*, *Try again*, *Pick again*), *Account* (*Change account*), *Region*,
 * *Person* (a care partner's pick, another person asked first), *Boluses and meals from the pump* (on: read-only in the
 * log; never automatic doses) and *Sign out of CareLink* (confirmed: glucose from CareLink stops, the readings stay).
 * Signed out or never signed in: the sign-in flow in place. The note that CareLink is Medtronic's at the foot.
 */
@Composable
fun CareLinkPage(
    view: CareLinkView,
    signIn: CareLinkSignIn,
    country: String,
    onRegion: (Boolean) -> Unit,
    person: Person,
    treatments: Boolean,
    now: Instant,
    actions: CareLinkPageActions,
    modifier: Modifier = Modifier,
    /** Its own page (Settings › Source › MiniMed › CareLink): no group title, and the status says live too (no *Last reading* row). */
    standalone: Boolean = false,
) = Column(modifier) {
    val reduced = LocalReducedMotion.current
    val mode = modeOf(view, signIn)
    var signingOut by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf<String?>(null) }
    if (mode != CareLinkMode.Connected) {
        CareLinkFlow(
            view,
            signIn,
            country,
            onRegion,
            person,
            now,
            Modifier.padding(vertical = 8.dp),
            inset = 16.dp,
            title = if (standalone) null else stringResource(R.string.in_carelink_title),
        )
    } else {
        SettingsGroup(title = if (standalone) null else stringResource(R.string.in_carelink_title)) {
            val health = view.health ?: OnlineHealth.Connecting
            AnimatedContent(health to careLinkHealthText(view, health, now), transitionSpec = {
                Motion.fadeThrough(reduced)
            }, label = "carelink-health") { (h, text) ->
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    when (h) {
                        OnlineHealth.SignedOut -> {
                            NavigationRow(
                                stringResource(DsR.string.ds_online_sign_in),
                                { signIn.signIn(country) },
                                summary = text,
                                icon = h.iconRes(),
                                warning = true,
                            )
                        }

                        OnlineHealth.NotShared -> {
                            NavigationRow(
                                stringResource(
                                    if (view.patients.isNotEmpty()) R.string.in_carelink_pick_again else DsR.string.ds_online_try_again,
                                ),
                                if (view.patients.isNotEmpty()) ({ choosing = true }) else signIn::recheck,
                                summary = if (view.patients.isNotEmpty()) stringResource(R.string.in_carelink_picked_gone) else text,
                                icon = h.iconRes(),
                                warning = true,
                            )
                        }

                        OnlineHealth.Unreachable, OnlineHealth.Offline, OnlineHealth.Stopped, OnlineHealth.ActionNeeded,
                        OnlineHealth.Maintenance, OnlineHealth.NoNewReadings,
                        -> {
                            NavigationRow(
                                stringResource(DsR.string.ds_online_try_again),
                                signIn::retry,
                                summary = text,
                                icon = h.iconRes(),
                                warning = h != OnlineHealth.NoNewReadings,
                            )
                        }

                        // live, late, connecting: Settings › Source's *Last reading* says it already
                        OnlineHealth.Live, OnlineHealth.Late, OnlineHealth.Connecting -> {
                            if (standalone) InfoRow(stringResource(R.string.in_carelink_status), summary = text, icon = h.iconRes())
                        }

                        // a wait that ends by itself: the line, no action
                        else -> {
                            InfoRow(stringResource(R.string.in_carelink_status), summary = text, icon = h.iconRes())
                        }
                    }
                }
            }
            NavigationRow(
                stringResource(R.string.in_carelink_account),
                { signIn.changing = true },
                summary =
                    if (view.role == CareLinkRole.CarePartner) {
                        stringResource(R.string.in_carelink_account_partner, view.username)
                    } else {
                        view.username
                    },
                leading = { ServiceIcon(Service.CareLink) },
                onClickLabel = stringResource(R.string.in_carelink_change),
            )
            InfoRow(
                stringResource(R.string.in_carelink_region),
                summary =
                    stringResource(
                        if (CareLinkParse.isUS(country)) R.string.in_carelink_region_us else R.string.in_carelink_region_outside,
                    ),
                icon = DsR.drawable.ds_ic_public,
            )
            if (view.role == CareLinkRole.CarePartner && view.patients.isNotEmpty()) {
                NavigationRow(
                    stringResource(R.string.in_carelink_person),
                    { choosing = true },
                    summary = view.name.ifEmpty { view.patients.firstOrNull { it.username == view.patient }?.shown() ?: view.patient },
                    icon = DsR.drawable.ds_ic_account_circle,
                )
            }
        }
        SettingsGroup {
            SwitchRow(
                stringResource(R.string.in_carelink_treatments),
                treatments,
                actions.setTreatments,
                summary = stringResource(if (treatments) R.string.in_carelink_treatments_on else R.string.in_carelink_treatments_off),
                icon = DsR.drawable.ds_ic_dia_pump,
            )
        }
        // the person's own history (a care partner's reports aren't theirs to download)
        val bringBack = actions.bringBack
        if (bringBack != null && view.role == CareLinkRole.Patient) {
            SettingsGroup {
                ActionRow(
                    stringResource(R.string.in_carelink_history),
                    bringBack,
                    summary =
                        stringResource(
                            when (actions.fill) {
                                FillStatus.Fills -> R.string.in_history_fills
                                FillStatus.Running -> R.string.in_history_running
                                FillStatus.Stopped -> R.string.in_history_stopped
                                FillStatus.Retrying -> R.string.in_carelink_history_retrying
                                FillStatus.None -> R.string.in_carelink_history_summary
                            },
                        ),
                    icon = DsR.drawable.ds_ic_download,
                    onClickLabel = stringResource(R.string.in_import_open),
                )
            }
        }
    }
    if (view.username.isNotEmpty()) {
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.in_carelink_sign_out),
                { signingOut = true },
                summary = stringResource(R.string.in_carelink_sign_out_summary),
                icon = DsR.drawable.ds_ic_logout,
            )
        }
    }
    FooterText(stringResource(R.string.in_carelink_footer))
    // a sign-in over a working one found another person (the flow shows it while it isn't connected)
    if (mode == CareLinkMode.Connected) CareLinkAnotherPerson(view, signIn)
    if (choosing) {
        ChoiceDialog(
            stringResource(R.string.in_carelink_whose),
            view.patients.map { Choice(it.shown(), it.username) },
            view.patient,
            onClose = { choosing = false },
        ) { u ->
            choosing = false
            if (view.another(u)) confirming = u else signIn.read(u)
        }
    }
    confirming?.let { u ->
        ReadAnotherPersonDialog(
            who = view.patients.firstOrNull { it.username == u }?.shown() ?: u,
            held = view.name.ifEmpty { null },
            onRead = {
                confirming = null
                signIn.read(u)
            },
            onCancel = { confirming = null },
        )
    }
    if (signingOut) {
        AlertDialog(
            onDismissRequest = { signingOut = false },
            title = { Text(stringResource(R.string.in_carelink_sign_out_title)) },
            text = { Text(stringResource(R.string.in_carelink_sign_out_text)) },
            confirmButton = {
                TextButton({
                    signingOut = false
                    signIn.signOut()
                }) { Text(stringResource(R.string.in_carelink_sign_out_action)) }
            },
            dismissButton = { TextButton({ signingOut = false }) { Text(stringResource(DsR.string.ds_cancel)) } },
        )
    }
}

/**
 * CareLink in setup's *Read MiniMed Mobile and CareLink* (docs/51 "Android, setup"), under MiniMed Mobile's checklist
 * (the step's picture shows both lanes): the sign-in ([CareLinkFlow]) as the step's second action (*Continue* is the
 * main one).
 */
@Composable
fun CareLinkPaired(
    view: CareLinkView,
    signIn: CareLinkSignIn,
    country: String,
    onRegion: (Boolean) -> Unit,
    now: Instant,
    modifier: Modifier = Modifier,
) = Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(
        stringResource(R.string.in_carelink_title),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    if (!view.signedIn) Text(stringResource(R.string.in_carelink_intro), style = MaterialTheme.typography.bodyMedium)
    CareLinkFlow(view, signIn, country, onRegion, Person.Yours, now, second = true)
}
