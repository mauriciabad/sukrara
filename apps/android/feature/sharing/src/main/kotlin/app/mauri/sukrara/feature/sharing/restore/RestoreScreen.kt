// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.restore

import android.app.Activity
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.findActivity
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.designsystem.source.shortRes
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.backup.PasswordManager
import app.mauri.sukrara.feature.sharing.conflict.ConflictContent
import app.mauri.sukrara.feature.sharing.profile.ProfileEditor
import app.mauri.sukrara.feature.sharing.profile.ProfileSaver
import app.mauri.sukrara.feature.sharing.profile.randomAvatar
import app.mauri.sukrara.feature.sharing.setup.ConfirmDialog
import app.mauri.sukrara.feature.sharing.setup.NumberedItem
import app.mauri.sukrara.feature.sharing.setup.RestoreBlock
import app.mauri.sukrara.feature.sharing.setup.RestoreGate
import app.mauri.sukrara.feature.sharing.setup.RestoreUi
import app.mauri.sukrara.feature.sharing.setup.SetupActions
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.feature.sharing.setup.SetupUi
import app.mauri.sukrara.feature.sharing.setup.StepButtons
import app.mauri.sukrara.feature.sharing.setup.StepHeader
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.usecase.RestoreIdentity
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The sharing identity step: restore from a recovery code (gated, P2) or start fresh (confirmed, P10).
 * Already sharing → Continue. Another app sharing as this identity → the conflict content (no restore, no new identity).
 */
@Composable
internal fun ColumnScope.IdentityStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepHeader(stringResource(R.string.sh_identity_title), stringResource(R.string.sh_identity_body))
    when (val share = u.share) {
        is OwnerShareState.Sharing -> {
            NoticeCard(stringResource(R.string.sh_identity_sharing, share.followers.count { it.active }))
            StepButtons(stringResource(R.string.sh_setup_continue), actions.completeIdentity)
        }

        is OwnerShareState.AnotherAppSharingAsYou -> {
            ConflictContent(share, onRetry = actions.retryConflict)
            StepButtons(null, {}, secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Identity) }))
        }

        else -> {
            if (share is OwnerShareState.IdentityUnreadable) {
                NoticeCard(
                    stringResource(R.string.sh_identity_unreadable),
                    tone = NoticeTone.Error,
                )
            }
            RestoreForm(u.gate, u.restore, u.busy, actions.restore, actions.clearRestoreError, offer = true)
            if (share is OwnerShareState.NoIdentity) {
                HorizontalDivider()
                StartFresh(u.busy, actions)
            }
            StepButtons(null, {}, secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Identity) }))
        }
    }
}

/**
 * The recovery code form (setup's identity step, Backup › Replace this identity): the gate as a checklist, the password
 * manager, the code (and its password for an `ncryptsec`), [action] (default *Restore*) and every result inline.
 * [onRestore] gets the typed code; the code never leaves this composition otherwise. [offer]: the password manager's sheet
 * comes up by itself when it has something for Sukrara (setup on a new phone); [ask] = [PasswordManager.get].
 */
@Composable
internal fun ColumnScope.RestoreForm(
    gate: RestoreGate,
    restore: RestoreUi,
    busy: Boolean,
    onRestore: (code: String, password: String?) -> Unit,
    onClearError: () -> Unit,
    action: String = stringResource(R.string.sh_restore_action),
    offer: Boolean = false,
    ask: suspend (Activity, offer: Boolean) -> PasswordManager.Got = PasswordManager::get,
) {
    // the secret stays in this composition only: never saved state, cleared once restored
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Text(stringResource(R.string.sh_restore_title), style = MaterialTheme.typography.titleMedium)
    NoticeCard(stringResource(R.string.sh_restore_warning))
    // the gate as a numbered checklist that ticks itself: 1 your glucose live here (in the source's words: the sensor
    // only when Sukrara reads it), 2 the code
    val live = RestoreBlock.NoLiveReading !in gate.blocks
    val sensor = gate.source == null || gate.source == SourceKind.Sensor
    val from = stringResource((gate.source ?: SourceKind.Sensor).shortRes())
    NumberedItem(
        1,
        if (sensor) stringResource(R.string.sh_restore_step_sensor) else stringResource(R.string.sh_restore_step_source, from),
        done = live,
    ) {
        if (!live) {
            Text(
                if (sensor) {
                    stringResource(R.string.sh_restore_block_no_reading)
                } else {
                    stringResource(R.string.sh_restore_block_no_reading_source, from)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    NumberedItem(2, stringResource(R.string.sh_restore_step_code)) {
        Text(
            stringResource(R.string.sh_restore_where),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val restoring = restore is RestoreUi.Busy
    val closed = greyedUnless(gate.open, stringResource(R.string.sh_needs_first_reading))
    // the password manager fills the same field (masked; an ncryptsec then asks for its password), then restores
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var managerError by remember { mutableStateOf<Int?>(null) }

    // true: an identity is in the field. Anything else is another password saved for Sukrara: never sent anywhere
    fun filled(secret: PasswordManager.Got.Secret): Boolean {
        val text = secret.text.trim()
        val identity = text.startsWith("nsec1") || text.startsWith("ncryptsec1")
        if (identity) code = text else managerError = R.string.sh_restore_manager_not_identity
        return identity
    }
    if (offer) {
        // once per visit, when the gate opens: the password manager's sheet comes up by itself if it has something for
        // Sukrara. It only fills the field: what a restore does to the other phone is read before *Restore* is tapped
        val asks by rememberUpdatedState(ask)
        var offered by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(gate.open) {
            val activity = context.findActivity()
            if (!gate.open || offered || busy || code.isNotEmpty() || activity == null) return@LaunchedEffect
            offered = true
            asking = true
            try {
                (asks(activity, true) as? PasswordManager.Got.Secret)?.let(::filled)
            } finally {
                // the gate closing meanwhile ends this effect: the button must come back
                asking = false
            }
        }
    }
    Greyable(closed ?: greyedWhile(restoring || busy || asking)) { usable ->
        OutlinedButton(
            onClick = {
                val activity = context.findActivity() ?: return@OutlinedButton
                asking = true
                managerError = null
                onClearError()
                scope.launch {
                    when (val got = ask(activity, false)) {
                        is PasswordManager.Got.Secret -> {
                            if (filled(got) && code.startsWith("nsec1")) onRestore(code, null)
                        }

                        PasswordManager.Got.NoneSaved -> {
                            managerError = R.string.sh_restore_manager_none
                        }

                        PasswordManager.Got.Cancelled -> {
                            Unit
                        }

                        PasswordManager.Got.Failed -> {
                            managerError = R.string.sh_restore_manager_failed
                        }
                    }
                    asking = false
                }
            },
            // the gate first: the secret is never fetched while the restore couldn't run
            enabled = usable,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.sh_restore_manager)) }
    }
    managerError?.let {
        Text(
            stringResource(it),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
        )
    }
    SukraraTextField(
        value = code,
        onValueChange = {
            code = it
            onClearError()
        },
        label = { Text(stringResource(R.string.sh_restore_code)) },
        greyed = greyedWhile(restoring),
        // the password manager offers the identity it saved (*Save to password manager*) when the field is tapped
        modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        visualTransformation = PasswordVisualTransformation(),
    )
    Reveal(code.trim().startsWith("ncryptsec")) {
        SukraraTextField(
            value = password,
            onValueChange = {
                password = it
                onClearError()
            },
            label = { Text(stringResource(R.string.sh_restore_password)) },
            greyed = greyedWhile(restoring),
            // the code's own password isn't what is saved for Sukrara: offered here, it would replace the code above
            modifier = Modifier.fillMaxWidth().semantics { contentDataType = ContentDataType.None },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            visualTransformation = PasswordVisualTransformation(),
        )
    }
    when (val r = restore) {
        RestoreUi.Busy -> {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.heightIn(max = 24.dp))
                Text(stringResource(R.string.sh_restore_busy), modifier = Modifier.padding(start = 12.dp))
            }
        }

        is RestoreUi.Failed -> {
            Text(
                restoreError(r.result),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }

        is RestoreUi.Restored -> {
            LaunchedEffect(r) {
                code = ""
                password = ""
            }
            NoticeCard(stringResource(R.string.sh_restore_done, r.followers), icon = DsR.drawable.ds_ic_check_circle)
        }

        RestoreUi.Idle -> {
            Unit
        }
    }
    StepButtons(
        action,
        onPrimary = { onRestore(code, password) },
        greyed =
            closed ?: greyedWhile(restoring || busy) ?: greyedUnless(code.isNotBlank(), stringResource(R.string.sh_needs_recovery_code)),
    )
}

/** Start fresh: how the wearer appears to followers (a name is needed), then a confirmed new identity. */
@Composable
private fun ColumnScope.StartFresh(
    busy: Boolean,
    actions: SetupActions,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    var profile by rememberSaveable(stateSaver = ProfileSaver) { mutableStateOf(Profile("", randomAvatar())) }
    Text(stringResource(R.string.sh_fresh_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.sh_fresh_body), style = MaterialTheme.typography.bodyMedium)
    ProfileEditor(profile, { profile = it })
    StepButtons(
        null,
        {},
        secondary = listOf(stringResource(R.string.sh_fresh_action) to { if (!busy && profile.name.isNotBlank()) confirming = true }),
    )
    if (profile.name.isBlank()) {
        Text(
            stringResource(R.string.sh_fresh_needs_name),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (confirming) {
        ConfirmDialog(
            title = stringResource(R.string.sh_fresh_confirm_title),
            text = stringResource(R.string.sh_fresh_confirm_text),
            confirm = stringResource(R.string.sh_fresh_confirm),
            onConfirm = { actions.startFresh(profile) },
            onDismiss = { confirming = false },
        )
    }
}

/** Every restore result has its own sentence and way forward; none drops the person into Start fresh. */
@Composable
fun restoreError(result: RestoreIdentity.Result): String =
    when (result) {
        RestoreIdentity.Result.NeedsPassword -> stringResource(R.string.sh_restore_err_needs_password)
        RestoreIdentity.Result.WrongPassword -> stringResource(R.string.sh_restore_err_wrong_password)
        RestoreIdentity.Result.NotAKey -> stringResource(R.string.sh_restore_err_not_a_key)
        RestoreIdentity.Result.RelaysUnreachable -> stringResource(R.string.sh_restore_err_offline)
        is RestoreIdentity.Result.NoBackupFound -> stringResource(R.string.sh_restore_err_no_backup)
        RestoreIdentity.Result.BackupUnreadable -> stringResource(R.string.sh_restore_err_unreadable)
        RestoreIdentity.Result.BackupOutdated -> stringResource(R.string.sh_restore_err_outdated)
        RestoreIdentity.Result.AlreadySharing -> stringResource(R.string.sh_restore_err_already)
        RestoreIdentity.Result.SameIdentity -> stringResource(R.string.sh_restore_err_same)
        RestoreIdentity.Result.Cancelled -> stringResource(R.string.sh_replace_cancelled)
        is RestoreIdentity.Result.Restored -> ""
    }
