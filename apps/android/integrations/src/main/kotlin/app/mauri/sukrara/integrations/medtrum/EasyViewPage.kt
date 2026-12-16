// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.medtrum

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.designsystem.source.WhosePumpGroup
import app.mauri.sukrara.designsystem.source.WhosePumpState
import app.mauri.sukrara.designsystem.source.iconRes
import app.mauri.sukrara.integrations.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** The sign-in dialog's state. */
sealed interface EvSignInUi {
    data object Idle : EvSignInUi

    data object Busy : EvSignInUi

    data class Done(
        val result: EvSignIn,
    ) : EvSignInUi
}

class EasyViewViewModel(
    private val pump: EasyViewPump,
    /** Whose pump it is, and the person's answer (`PumpPerson`). */
    val whose: Flow<WhosePumpState?>,
    private val answer: suspend (pump: String, same: Boolean) -> Unit,
    private val now: () -> Instant,
) : ViewModel() {
    val view: StateFlow<EasyViewView> = pump.view
    private val signInFlow = MutableStateFlow<EvSignInUi>(EvSignInUi.Idle)
    val signIn: StateFlow<EvSignInUi> = signInFlow.asStateFlow()

    fun actions() =
        EasyViewActions(
            signIn = { email, password, server ->
                signInFlow.value = EvSignInUi.Busy
                viewModelScope.launch {
                    // a store that can't write says so as a failed sign-in (never a crash)
                    val r = runCatching { pump.signIn(email, password, server) }.getOrElse { EvSignIn.Unreachable }
                    signInFlow.value = EvSignInUi.Done(r)
                }
            },
            signOut = { viewModelScope.launch { runCatching { pump.signOut() } } },
            retry = { viewModelScope.launch { runCatching { pump.retry() } } },
            choose = { viewModelScope.launch { runCatching { pump.choose(it) } } },
            reset = { signInFlow.value = EvSignInUi.Idle },
            answerPump = { p, same -> viewModelScope.launch { answer(p, same) } },
            lookUp = { viewModelScope.launch { runCatching { pump.lookUp() } } },
        )

    fun nowInstant() = now()
}

class EasyViewActions(
    val signIn: (String, String, String) -> Unit = { _, _, _ -> },
    val signOut: () -> Unit = {},
    val retry: () -> Unit = {},
    val choose: (String) -> Unit = {},
    val reset: () -> Unit = {},
    val answerPump: (pump: String, same: Boolean) -> Unit = { _, _ -> },
    /** Signed in, and whom the account follows isn't known yet: asked when the page opens. */
    val lookUp: () -> Unit = {},
)

@Composable
fun EasyViewPage(
    viewModel: EasyViewViewModel,
    modifier: Modifier = Modifier,
) {
    val view by viewModel.view.collectAsStateWithLifecycle()
    val signIn by viewModel.signIn.collectAsStateWithLifecycle()
    val whose by viewModel.whose.collectAsStateWithLifecycle(null)
    val actions = viewModel.actions()
    LifecycleResumeEffect(view.signedIn) {
        if (view.signedIn) actions.lookUp()
        onPauseOrDispose { }
    }
    EasyViewContent(view, signIn, viewModel.nowInstant(), actions, modifier, whose)
}

/** The status in this page's words, null = nothing to say beyond the card. */
@Composable
fun easyViewStatusText(
    view: EasyViewView,
    now: Instant,
): String =
    when {
        !view.signedIn && view.email.isNotEmpty() -> {
            stringResource(R.string.in_mt_status_signed_out)
        }

        view.pick -> {
            stringResource(R.string.in_mt_status_pick)
        }

        view.noPump -> {
            stringResource(R.string.in_mt_status_no_pump)
        }

        else -> {
            when (view.health) {
                OnlineHealth.Live -> {
                    view.newest?.let {
                        val ago =
                            if (now.epochSecond - it < 60) {
                                stringResource(DsR.string.ds_online_just_now)
                            } else {
                                DateUtils
                                    .getRelativeTimeSpanString(it * 1000, now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS)
                                    .toString()
                            }
                        stringResource(R.string.in_mt_status_live, ago)
                    } ?: stringResource(R.string.in_mt_status_connecting)
                }

                OnlineHealth.Offline -> {
                    stringResource(R.string.in_mt_status_offline)
                }

                OnlineHealth.Unreachable -> {
                    stringResource(R.string.in_mt_status_unreachable)
                }

                OnlineHealth.SignedOut -> {
                    stringResource(R.string.in_mt_status_signed_out)
                }

                OnlineHealth.RateLimited -> {
                    stringResource(R.string.in_mt_status_rate_limited)
                }

                OnlineHealth.NotShared -> {
                    stringResource(R.string.in_mt_status_nobody)
                }

                else -> {
                    stringResource(R.string.in_mt_status_connecting)
                }
            }
        }
    }

/**
 * Settings › Source › Medtrum Nano (docs/54 I5): once signed in, whose pump it is, asked right after ([whose]: until
 * somebody answers it isn't on the card, and the page says why first); the follower account (sign in / signed in as, the
 * server), which person when several share a pump with it, the status with its one exit (*Sign in again*, *Try again*, *Pick*), and
 * *Sign out* (confirmed: the pump leaves the card). The password is never shown.
 */
@Composable
fun EasyViewContent(
    view: EasyViewView,
    signIn: EvSignInUi,
    now: Instant,
    actions: EasyViewActions,
    modifier: Modifier = Modifier,
    whose: WhosePumpState? = null,
) = Column(modifier) {
    val reduced = LocalReducedMotion.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val open = {
        actions.reset()
        editing = true
    }
    SettingsIntro(stringResource(R.string.in_mt_intro))
    // several people with a pump: which one first, then whose it is
    whose?.let { WhosePumpGroup(it, actions.answerPump) }
    SettingsGroup {
        NavigationRow(
            stringResource(R.string.in_mt_account),
            open,
            summary = view.email.ifEmpty { stringResource(R.string.in_mt_sign_in) },
            leading = { ServiceIcon(Service.EasyView) },
        )
        val pumps = view.people.filter { it.pump }
        if (view.signedIn && pumps.size > 1) {
            NavigationRow(
                stringResource(R.string.in_mt_follows),
                { choosing = true },
                summary = view.name.ifEmpty { stringResource(R.string.in_mt_whose_none) },
                icon = DsR.drawable.ds_ic_dia_pump,
            )
        } else if (view.signedIn && view.name.isNotEmpty()) {
            InfoRow(stringResource(R.string.in_mt_follows), summary = view.name, icon = DsR.drawable.ds_ic_dia_pump)
        }
        // a pump that isn't on the card isn't read: the group above says it, and no status is waited for
        val unread = view.health == OnlineHealth.Live && whose?.shows == false
        if (view.email.isNotEmpty() && (!view.signedIn || (view.health != OnlineHealth.Connecting && !unread))) {
            val text = easyViewStatusText(view, now)
            val health = if (!view.signedIn) OnlineHealth.SignedOut else view.health
            // the state changes by itself as calls come back: cross-fades, and TalkBack hears it once
            AnimatedContent(
                Triple(health, view.pick, text),
                transitionSpec = { Motion.fadeThrough(reduced) },
                label = "easyview-health",
            ) { (h, pick, t) ->
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    when {
                        h == OnlineHealth.SignedOut -> {
                            NavigationRow(
                                stringResource(R.string.in_mt_sign_in_again),
                                open,
                                summary = t,
                                icon = h.iconRes(),
                                warning = true,
                            )
                        }

                        pick -> {
                            NavigationRow(
                                stringResource(R.string.in_mt_follows),
                                { choosing = true },
                                summary = t,
                                icon = h.iconRes(),
                                warning = true,
                            )
                        }

                        h == OnlineHealth.Unreachable || h == OnlineHealth.Offline || h == OnlineHealth.NotShared -> {
                            NavigationRow(
                                stringResource(DsR.string.ds_online_try_again),
                                actions.retry,
                                summary = t,
                                icon = h.iconRes(),
                                warning = true,
                            )
                        }

                        else -> {
                            InfoRow(stringResource(R.string.in_mt_status), summary = t, icon = h.iconRes())
                        }
                    }
                }
            }
        }
    }
    if (view.email.isNotEmpty()) {
        SettingsGroup {
            DangerRow(
                stringResource(R.string.in_mt_sign_out),
                stringResource(R.string.in_mt_sign_out_title),
                stringResource(R.string.in_mt_sign_out_text),
                stringResource(R.string.in_mt_sign_out),
                actions.signOut,
                icon = DsR.drawable.ds_ic_person_remove,
            )
        }
    }
    FooterText(stringResource(R.string.in_mt_footer))
    if (editing) SignInDialog(view, signIn, actions) { editing = false }
    if (choosing) {
        ChoiceDialog(
            stringResource(R.string.in_mt_follows),
            view.people.filter { it.pump }.map { Choice(it.name.ifBlank { it.uid }, it.uid) },
            view.uid.orEmpty(),
            onClose = { choosing = false },
        ) { actions.choose(it) }
    }
}

/** Email, password and server (the password stays in this dialog only). */
@Composable
private fun SignInDialog(
    view: EasyViewView,
    ui: EvSignInUi,
    actions: EasyViewActions,
    onClose: () -> Unit,
) {
    var email by rememberSaveable { mutableStateOf(view.email) }
    var server by rememberSaveable { mutableStateOf(view.server) }
    // never in saved state: a rotation asks for it again
    var password by remember { mutableStateOf("") }
    val reset by rememberUpdatedState(actions.reset)
    LaunchedEffect(Unit) { if (ui !is EvSignInUi.Busy) reset() }
    // signed in: close (also after the activity was recreated mid sign-in)
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(ui) { if (ui is EvSignInUi.Done && ui.result == EvSignIn.Done) close() }
    val busy = ui == EvSignInUi.Busy
    val ready = email.isNotBlank() && password.isNotEmpty() && !busy
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.in_mt_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    email,
                    {
                        email = it
                        actions.reset()
                    },
                    label = { Text(stringResource(R.string.in_mt_email)) },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
                )
                OutlinedTextField(
                    password,
                    {
                        password = it
                        actions.reset()
                    },
                    label = { Text(stringResource(R.string.in_mt_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions =
                        KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    supportingText = { Text(stringResource(R.string.in_mt_password_note)) },
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                )
                Text(stringResource(R.string.in_mt_server), style = MaterialTheme.typography.labelLarge)
                Column(Modifier.selectableGroup()) {
                    for ((id, label) in listOf("eu" to R.string.in_mt_server_eu, "fr" to R.string.in_mt_server_fr)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(server == id, role = Role.RadioButton) {
                                    server = id
                                    actions.reset()
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(server == id, onClick = null)
                            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                val result =
                    when (ui) {
                        EvSignInUi.Idle -> {
                            null
                        }

                        EvSignInUi.Busy -> {
                            stringResource(R.string.in_mt_signing_in)
                        }

                        is EvSignInUi.Done -> {
                            when (ui.result) {
                                EvSignIn.Done -> null
                                EvSignIn.Refused -> stringResource(R.string.in_mt_bad_credentials)
                                EvSignIn.RateLimited -> stringResource(R.string.in_mt_sign_in_wait)
                                EvSignIn.Unreachable -> stringResource(R.string.in_mt_sign_in_failed)
                                EvSignIn.Offline -> stringResource(R.string.in_mt_status_offline)
                            }
                        }
                    }
                if (result != null) {
                    Text(
                        result,
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (busy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            Greyable(greyedWhile(busy) ?: greyedUnless(ready, stringResource(DsR.string.ds_needs_sign_in))) { usable ->
                TextButton(onClick = { actions.signIn(email, password, server) }, enabled = usable) {
                    Text(stringResource(R.string.in_mt_sign_in))
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.in_cancel)) } },
    )
}
