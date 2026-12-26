// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.designsystem.source.SamePersonDialog
import app.mauri.sukrara.designsystem.source.iconRes
import app.mauri.sukrara.designsystem.source.labelRes
import app.mauri.sukrara.designsystem.source.onlineHealthText
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.graph.ClockText
import kotlinx.coroutines.delay
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the Dexcom Share step shows now. */
private enum class DexcomMode { Form, NoGlucose, Connected }

/**
 * The connect step for Dexcom Share (docs/56 "The person's way through it"): the country of residence, the name and the
 * password, one tap for one try. Dexcom doesn't say which of the three is wrong and locks the account after some refusals,
 * in the Dexcom app too, so nothing is tried by itself and a locked account waits with the button greyed. An account
 * without glucose says what to look at and is used only when the person wants it. No glucose value shows here (a value is
 * a card surface).
 */
@Composable
internal fun ColumnScope.DexcomStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val dx = u.dexcom
    val c = dx.connection
    val person = (u.connecting ?: u.facts.spec ?: u.facts.running)?.person ?: Person.Yours
    val haptics = rememberHaptics()
    val usable = c.signedIn && c.health != OnlineHealth.SignedOut
    var changing by rememberSaveable(c.name) { mutableStateOf(false) }
    var country by rememberSaveable(c.country) { mutableStateOf(c.country) }
    var name by rememberSaveable(c.name) { mutableStateOf(c.name) }
    // the password is never kept in saved state: a rotation asks for it again
    var password by remember { mutableStateOf("") }
    LaunchedEffect(dx.result) {
        when (dx.result) {
            DexcomConnectOutcome.Connected -> {
                haptics.confirm()
                changing = false
                password = ""
            }

            DexcomConnectOutcome.NoGlucose -> {
                haptics.tick()
            }

            null -> {
                Unit
            }

            else -> {
                haptics.reject()
            }
        }
    }
    val mode =
        when {
            dx.waiting -> DexcomMode.NoGlucose
            changing || !usable -> DexcomMode.Form
            else -> DexcomMode.Connected
        }
    val now by produceState(Instant.now()) {
        while (true) {
            delay(NOW_MS)
            value = Instant.now()
        }
    }
    val reduced = LocalReducedMotion.current
    // a step with a title of its own comes whole: its title changing apart from it made the form jump as it faded
    AnimatedContent(
        mode,
        transitionSpec = { Motion.fadeThrough(reduced) },
        contentKey = { it == DexcomMode.NoGlucose },
        label = "dexcom-title",
    ) { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            StepHeader(
                stringResource(if (shown == DexcomMode.NoGlucose) R.string.sh_setup_dexcom_none_title else R.string.sh_setup_dexcom_title),
                if (shown == DexcomMode.NoGlucose) {
                    null
                } else {
                    stringResource(if (person == Person.Yours) R.string.sh_setup_dexcom_body else R.string.sh_setup_dexcom_body_theirs)
                },
                Service.Dexcom,
            )
            ConnectingNotice(u)
            AnimatedContent(shown, transitionSpec = { Motion.fadeThrough(reduced) }, label = "dexcom-step") { m ->
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (m) {
                        DexcomMode.Form -> {
                            val typed = { edit: () -> Unit ->
                                edit()
                                actions.clearDexcomResult()
                            }
                            CountryField(country) { typed { country = it } }
                            val locked = c.locked?.waits(country, name, now)?.let { ClockText.time(it.epochSecond) }
                            val greyed =
                                greyedWhile(dx.connecting)
                                    ?: locked?.let { greyedUnless(false, stringResource(R.string.sh_setup_dexcom_wait_until, it)) }
                                    ?: greyedUnless(
                                        name.isNotBlank() && password.isNotEmpty(),
                                        stringResource(R.string.sh_setup_dexcom_needs),
                                    )
                            val connect = { actions.connectDexcom(country, name.trim(), password) }
                            DexcomFields(
                                name,
                                { typed { name = it } },
                                password,
                                { typed { password = it } },
                                dx,
                                locked,
                                connect.takeIf { greyed == null },
                            )
                            AnimatedVisibility(dx.connecting) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            StepButtons(
                                stringResource(if (dx.connecting) R.string.sh_setup_llu_connecting else R.string.sh_setup_llu_connect),
                                connect,
                                greyed = greyed,
                                secondary =
                                    if (usable) {
                                        listOf(
                                            stringResource(R.string.sh_setup_llu_keep) to {
                                                changing = false
                                                password = ""
                                                actions.clearDexcomResult()
                                            },
                                        )
                                    } else {
                                        listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) })
                                    },
                            )
                            Text(
                                stringResource(R.string.sh_setup_dexcom_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        DexcomMode.NoGlucose -> {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                CheckPoint(DsR.drawable.ds_ic_share, R.string.sh_setup_dexcom_none_share)
                                CheckPoint(DsR.drawable.ds_ic_account_circle, R.string.sh_setup_dexcom_none_account)
                                CheckPoint(DsR.drawable.ds_ic_dia_sensor, R.string.sh_setup_dexcom_none_sensor)
                            }
                            DexcomProblem(dx.result)
                            AnimatedVisibility(dx.connecting) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            val greyed = greyedWhile(dx.connecting)
                            StepButtons(
                                stringResource(R.string.sh_setup_llu_try_again),
                                actions.recheckDexcom,
                                greyed = greyed,
                                secondary =
                                    listOf(
                                        stringResource(R.string.sh_setup_dexcom_use_anyway) to
                                            { if (greyed == null) actions.useDexcomAnyway() },
                                        stringResource(R.string.sh_setup_llu_change) to {
                                            changing = true
                                            password = ""
                                            actions.changeDexcom()
                                        },
                                    ),
                            )
                        }

                        DexcomMode.Connected -> {
                            DexcomConnected(u, c, now, actions) { changing = true }
                        }
                    }
                }
            }
        }
    }
    dx.whose?.let { DexcomWhoseDialogs(it, actions) }
}

/** Which of Dexcom's servers has the account, in Dexcom's own words for it: a menu, as the form's other fields. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CountryField(
    country: DexcomCountry,
    onPick: (DexcomCountry) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            stringResource(country.label),
            {},
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            label = { Text(stringResource(R.string.sh_setup_dexcom_country)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            singleLine = true,
            readOnly = true,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.exposedDropdownSize()) {
            for (c in DexcomCountry.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(c.label)) },
                    onClick = {
                        open = false
                        onPick(c)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

private val DexcomCountry.label: Int
    get() =
        when (this) {
            DexcomCountry.UnitedStates -> R.string.sh_setup_dexcom_country_us
            DexcomCountry.Japan -> R.string.sh_setup_dexcom_country_japan
            DexcomCountry.Another -> R.string.sh_setup_dexcom_country_another
        }

/** The name and the password. A refusal is about all three fields, so it stands under them, not on one. */
@Composable
private fun DexcomFields(
    name: String,
    onName: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    dx: DexcomUi,
    /** Until when the account typed waits, as a clock time; null = it isn't locked. */
    lockedUntil: String?,
    /** *Sign in*, also on the keyboard's own key, as the keyboard can cover the button; null = greyed: the key only closes it. */
    connect: (() -> Unit)?,
) {
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            name,
            onName,
            label = { Text(stringResource(R.string.sh_setup_dexcom_name)) },
            supportingText = { Text(stringResource(R.string.sh_setup_dexcom_name_help)) },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
            modifier =
                Modifier.fillMaxWidth().semantics {
                    contentType = ContentType.Username + ContentType.EmailAddress + ContentType.PhoneNumber
                },
        )
        OutlinedTextField(
            password,
            onPassword,
            label = { Text(stringResource(R.string.sh_setup_llu_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions =
                KeyboardActions {
                    focus.clearFocus()
                    connect?.invoke()
                },
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
        )
        // a field has 8 dp over it for its label: the notice stands as far from the password as the fields do
        DexcomProblem(
            dx.result,
            Modifier.padding(top = 8.dp),
            lockWarning = dx.connection.refusals >= 2,
            lockedUntil = lockedUntil,
        )
    }
}

/** What the last try met, said once where it happened. [lockWarning]: from the second refusal, what more tries do.
 * A locked account says so and until when, also when the step is opened again. */
@Composable
private fun DexcomProblem(
    result: DexcomConnectOutcome?,
    modifier: Modifier = Modifier,
    lockWarning: Boolean = false,
    lockedUntil: String? = null,
) {
    val text =
        when (if (lockedUntil != null) DexcomConnectOutcome.Locked else result) {
            DexcomConnectOutcome.Refused -> R.string.sh_setup_dexcom_refused

            DexcomConnectOutcome.Locked -> R.string.sh_setup_dexcom_locked

            DexcomConnectOutcome.RateLimited -> R.string.sh_setup_dexcom_rate

            DexcomConnectOutcome.Unreachable -> R.string.sh_setup_dexcom_unreachable

            DexcomConnectOutcome.Offline -> R.string.sh_setup_site_problem_offline

            DexcomConnectOutcome.Stopped -> DsR.string.ds_online_dexcom_stopped

            // the step itself says it
            DexcomConnectOutcome.Connected, DexcomConnectOutcome.NoGlucose, DexcomConnectOutcome.Whose, null -> null
        }?.let { stringResource(it) }
    val more =
        when {
            lockedUntil != null -> stringResource(R.string.sh_setup_dexcom_wait_until, lockedUntil)
            lockWarning && result == DexcomConnectOutcome.Refused -> stringResource(R.string.sh_setup_dexcom_refused_again)
            else -> null
        }
    AnimatedVisibility(text != null) {
        NoticeCard(
            listOfNotNull(text, more).joinToString("\n").ifEmpty { null },
            modifier.semantics { liveRegion = LiveRegionMode.Polite },
            icon = NoticeTone.Warning.icon,
            tone = NoticeTone.Warning,
        )
    }
}

/** One thing to look at in the Dexcom app. */
@Composable
private fun CheckPoint(
    icon: Int,
    text: Int,
) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}

/** *Signed in as …*: the source's health (or *Reading received*), *Continue* and *Change account*. */
@Composable
private fun ColumnScope.DexcomConnected(
    u: SetupUi,
    c: DexcomConnection,
    now: Instant,
    actions: SetupActions,
    change: () -> Unit,
) {
    val live = u.facts.ownSensorLive
    NoticeCard(
        if (live) {
            stringResource(R.string.sh_setup_sensor_live)
        } else {
            onlineHealthText(
                c.health,
                c.newest,
                now,
                "Dexcom Share",
                SourceKind.DexcomShare,
                readyAt = c.readyAt?.takeIf { it.isAfter(now) }?.let { ClockText.time(it.epochSecond) },
            )
        },
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        title = stringResource(R.string.sh_setup_llu_signed_in, c.name),
        icon = if (live) DsR.drawable.ds_ic_check_circle else c.health.iconRes(),
        tone = if (live || c.health.nothingToFix) NoticeTone.Info else NoticeTone.Warning,
    )
    StepButtons(
        stringResource(R.string.sh_setup_continue),
        actions.completeConnect,
        secondary = listOf(stringResource(R.string.sh_setup_llu_change) to change),
    )
}

/** Another account answered while one is read: whose it is ([DexcomWhose]), then what goes when it is someone else's. */
@Composable
private fun DexcomWhoseDialogs(
    asked: DexcomWhose,
    actions: SetupActions,
) {
    if (asked.deleting) {
        HistoryLossDialog(
            personName = stringResource(Person.Theirs.labelRes()),
            loss = asked.loss,
            onExport = actions.exportHistory,
            onDelete = { actions.answerDexcom(false) },
            onCancel = actions.cancelDexcomAnswer,
        )
        return
    }
    SamePersonDialog(
        title = stringResource(R.string.sh_setup_same_person_title),
        text = stringResource(R.string.sh_setup_dexcom_whose),
        same = stringResource(R.string.sh_setup_same_person_yes),
        another = stringResource(R.string.sh_setup_same_person_no),
        onSame = { actions.answerDexcom(true) },
        onAnother = { actions.answerDexcom(false) },
        onCancel = actions.cancelDexcomAnswer,
    )
}

/** How often *last reading 2 minutes ago* and *Wait until* are written again. */
private const val NOW_MS = 30_000L
