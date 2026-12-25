// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.designsystem.avatar.AvatarImage
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.banner.UpdateNotice
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.sharing.ConfirmWhenAllowed
import app.mauri.sukrara.feature.sharing.MatchCodeLine
import app.mauri.sukrara.feature.sharing.PairingCodeCard
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The follower's join step: paste the wearer's invite link (an invite opened on this phone fills it in and is looked up
 * by itself; [ScanInvite] reads it from their QR code, live or from a picture), with the name the wearer will see;
 * *Join* looks it up and shows who is inviting ([InviteConfirm]: *Follow* / *Cancel*, nothing sent before *Follow*);
 * then "waiting for Ana" with the match code as one quiet line ([MatchCodeLine]; a *Pair nearby* join shows
 * the 6-digit pairing code to compare instead, [PairingCodeCard]; *Different code* ends it). A follow that ended
 * (declined, the invite used by another phone, access removed) says so and asks for a new link here. Back returns to the
 * role (this phone wears the sensor after all).
 */
@Composable
internal fun ColumnScope.JoinStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val follow = u.follow
    // *Follow* on a request they allowed: whose the history here is, or that it goes
    SourceQuestions(u, actions)
    StepHeader(stringResource(R.string.sh_join_title), stringResource(R.string.sh_join_body), Service.Sukrara)
    if (follow is FollowState.Following && follow.asked?.answer == Link.Answer.Allowed) {
        AllowedOffer(u, follow, actions)
        return
    }
    if (follow is FollowState.Following && follow.status in WAITING) {
        val name = follow.wearer?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sh_join_someone)
        val pairing = follow.pairing
        if (pairing != null) {
            // Pair nearby: both phones show one code; nothing from the wearer is used until the person confirms it
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarImage(follow.wearer?.avatar, name, size = 48.dp)
                Text(
                    // whose turn it is: theirs, or this person's once the code shows here
                    stringResource(
                        if (pairing.code != null && !pairing.confirmed) R.string.sh_join_compare else R.string.sh_join_waiting,
                        name,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            PairingCodeCard(pairing, name, onSame = { actions.confirmNearby(true) }, onDifferent = { actions.confirmNearby(false) })
            if (pairing.confirmed) WaitingNote(u, name)
            // never blocks: the Following page shows the same card until the codes are compared
            StepButtons(stringResource(R.string.sh_setup_continue), onPrimary = actions.completeJoin, secondary = cancelRequest(u, actions))
            return
        }
        // the wearer's Allow arrives over the follow's open subscription: the card turns into "You follow Ana"
        ConfirmWhenAllowed(follow.status)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AvatarImage(follow.wearer?.avatar, name, size = 48.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(
                        stringResource(
                            if (follow.status ==
                                FollowStatus.Active
                            ) {
                                R.string.sh_join_active
                            } else {
                                R.string.sh_join_waiting
                            },
                            name,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (follow.status != FollowStatus.Active) MatchCodeLine(name, follow.code)
                }
            }
        }
        if (follow.status != FollowStatus.Active) WaitingNote(u, name)
        StepButtons(stringResource(R.string.sh_setup_continue), onPrimary = actions.completeJoin, secondary = cancelRequest(u, actions))
        return
    }
    if (follow is FollowState.Following) {
        val name = wearerName(follow, starts = true)
        val ended =
            when (follow.status) {
                FollowStatus.Declined -> R.string.sh_join_declined
                FollowStatus.InviteUsed -> R.string.sh_join_used
                FollowStatus.Expired -> R.string.sh_join_expired
                else -> R.string.sh_join_revoked
            }
        NoticeCard(stringResource(ended, name), tone = NoticeTone.Error)
    }
    AskingNotice(u)
    var name by rememberSaveable { mutableStateOf("") }
    // kept while the confirmation shows: Cancel returns to a pasted link (an opened one leaves with the invite)
    var link by rememberSaveable(u.invite) { mutableStateOf(u.invite.orEmpty()) }
    // an invite link opened on this phone: looked up by itself, so who is inviting shows at once (nothing is sent)
    LaunchedEffect(u.invite) { u.invite?.let { actions.lookUp(it, true) } }
    val confirm = u.join as? JoinUi.Confirm
    if (confirm != null) {
        InviteConfirm(confirm.invite, name, { name = it }, actions)
        return
    }
    val busy = u.join == JoinUi.Busy
    SukraraTextField(
        value = link,
        onValueChange = {
            link = it
            actions.clearJoinError()
        },
        label = { Text(stringResource(R.string.sh_join_link)) },
        greyed = greyedWhile(busy),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    ScanInvite(
        greyed = greyedWhile(busy),
        onInvite = {
            link = it
            actions.clearJoinError()
        },
    )
    NameField(name, { name = it }, greyed = greyedWhile(busy))
    // why it didn't open comes and goes with the shared reveal (it keeps its words while it leaves)
    val failed = (u.join as? JoinUi.Failed)?.result
    var lastFailed by remember { mutableStateOf(failed) }
    if (failed != null) lastFailed = failed
    Reveal(failed != null) { lastFailed?.let { JoinFailed(it, actions.updateSukrara) } }
    if (busy) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Text(stringResource(R.string.sh_join_looking), style = MaterialTheme.typography.bodyMedium)
        }
    }
    StepButtons(
        stringResource(R.string.sh_join_action),
        onPrimary = { actions.lookUp(link, false) },
        greyed = greyedWhile(busy) ?: greyedUnless(link.isNotBlank(), stringResource(R.string.sh_needs_link)),
        // a request beside the source in use that ended: what it said is closed with it
        secondary =
            listOfNotNull(
                (stringResource(R.string.sh_join_close) to actions.cancelRequest).takeIf { u.follow.asked != null && !busy },
            ),
    )
    FindNearby(u.nearby, name, greyed = greyedWhile(busy), actions = actions)
}

/** Who invited this phone; [starts] = the sentence starts with it. */
@Composable
private fun wearerName(
    follow: FollowState.Following,
    starts: Boolean,
): String =
    follow.wearer?.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.sh_join_someone).let { if (starts) it.replaceFirstChar(Char::uppercase) else it }

/**
 * They allow this phone, beside what is here (#392): *Follow* where *Continue* was while it waited, so with both people there it is
 * the next tap. *Not now* leaves the step, and the offer in Settings › Source.
 */
@Composable
private fun ColumnScope.AllowedOffer(
    u: SetupUi,
    follow: FollowState.Following,
    actions: SetupActions,
) {
    val name = wearerName(follow, starts = true)
    ConfirmWhenAllowed(follow.status)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AvatarImage(follow.wearer?.avatar, name, size = 48.dp)
            Text(
                stringResource(R.string.sh_join_allowed, name),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
    val stored = u.facts.spec?.takeIf { !it.stream && u.reads }
    NoticeCard(
        if (stored == null) {
            stringResource(R.string.sh_join_allowed_nothing)
        } else {
            stringResource(R.string.sh_join_allowed_keeps, stringResource(stored.titleRes()))
        },
    )
    val failed = (u.join as? JoinUi.Failed)?.result
    Reveal(failed != null) { failed?.let { JoinFailed(it, actions.updateSukrara) } }
    StepButtons(
        stringResource(R.string.sh_join_follow),
        onPrimary = actions.followAllowed,
        greyed = greyedWhile(u.busy),
        secondary =
            listOf(
                stringResource(R.string.sh_setup_updates_not_now) to actions.completeJoin,
                stringResource(R.string.sh_join_cancel_request) to actions.cancelRequest,
            ),
    )
}

/** What happens until they allow this phone: beside a source that reads here, that it goes on ([AskingNotice]). */
@Composable
private fun WaitingNote(
    u: SetupUi,
    name: String,
) {
    val stored = u.facts.spec?.takeIf { u.follow.asked != null && !it.stream && u.reads }
    NoticeCard(
        if (stored == null) {
            stringResource(R.string.sh_join_waiting_note, name)
        } else {
            stringResource(R.string.sh_join_waiting_beside, name, stringResource(stored.titleRes()))
        },
    )
}

/** *Cancel request* while one waits beside the source in use (a link that is the source is left with *Stop following*). */
@Composable
private fun cancelRequest(
    u: SetupUi,
    actions: SetupActions,
): List<Pair<String, () -> Unit>> {
    val asked = u.follow.asked
    if (asked?.answer?.open != true) return emptyList()
    return listOf(stringResource(R.string.sh_join_cancel_request) to actions.cancelRequest)
}

/** The name the wearer will see (optional). */
@Composable
private fun NameField(
    name: String,
    onName: (String) -> Unit,
    greyed: Greyed? = null,
) {
    SukraraTextField(
        value = name,
        onValueChange = onName,
        label = { Text(stringResource(R.string.sh_join_name)) },
        supportingText = { Text(stringResource(R.string.sh_join_name_hint)) },
        greyed = greyed,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * The invite was found: who is inviting (the name and picture in the invite) with *Follow* / *Cancel* (Back cancels
 * too). Nothing is saved or sent before *Follow*. The name and picture are the inviter's own words, so the note says to
 * follow only someone you know sent the link (another app could open a link it made up). It arrives with a tick and
 * is read by TalkBack as one polite announcement.
 */
@Composable
private fun ColumnScope.InviteConfirm(
    invite: Invite,
    name: String,
    onName: (String) -> Unit,
    actions: SetupActions,
) {
    val haptics = rememberHaptics()
    LaunchedEffect(invite) { haptics.tick() }
    val who = invite.profile?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sh_join_someone)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AvatarImage(invite.profile?.avatar, who, size = 56.dp)
            Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.sh_join_confirm_title, who), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.sh_join_confirm_body, who), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    NoticeCard(stringResource(R.string.sh_join_confirm_note))
    NameField(name, onName)
    StepButtons(
        stringResource(R.string.sh_join_follow),
        onPrimary = { actions.join(name) },
        secondary = listOf(stringResource(R.string.sh_setup_cancel) to actions.cancelInvite),
    )
}

private val WAITING = setOf(FollowStatus.New, FollowStatus.Requested, FollowStatus.Active)

/**
 * Why the invite didn't open. Another version (docs/48) is the app's update notice ([UpdateNotice]): the title names
 * the app to update, the text what then; *Update* only when it is this one.
 */
@Composable
private fun JoinFailed(
    r: JoinResult,
    onUpdate: () -> Unit,
) {
    when (r) {
        JoinResult.UpdateToJoin -> {
            UpdateNotice(stringResource(DsR.string.ds_update_sukrara), stringResource(R.string.sh_join_update_text), onUpdate)
        }

        JoinResult.InviterUpdates -> {
            UpdateNotice(
                stringResource(R.string.sh_join_inviter_update_title),
                stringResource(R.string.sh_join_inviter_update_text),
                onUpdate = null,
            )
        }

        else -> {
            NoticeCard(stringResource(joinError(r)), tone = NoticeTone.Error)
        }
    }
}

private fun joinError(r: JoinResult): Int =
    when (r) {
        JoinResult.InvalidLink -> R.string.sh_join_err_invalid
        JoinResult.NotFound -> R.string.sh_join_err_not_found
        JoinResult.Offline -> R.string.sh_join_err_offline
        JoinResult.Expired -> R.string.sh_join_err_expired
        JoinResult.WrongWearer -> R.string.sh_join_err_wrong
        JoinResult.AlreadyFollowing -> R.string.sh_join_err_already
        JoinResult.CodesDiffered -> R.string.sh_join_err_mismatch
        JoinResult.KeyStoreFailed, JoinResult.Joined, JoinResult.UpdateToJoin, JoinResult.InviterUpdates -> R.string.sh_join_err_store
    }
