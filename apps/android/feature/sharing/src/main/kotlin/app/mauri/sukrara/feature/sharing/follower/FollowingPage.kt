// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.follower

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.designsystem.avatar.AvatarImage
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.sharing.WearerSourceText
import app.mauri.sukrara.designsystem.sharing.wearerSourceState
import app.mauri.sukrara.feature.sharing.ConfirmWhenAllowed
import app.mauri.sukrara.feature.sharing.FollowerSharing
import app.mauri.sukrara.feature.sharing.LeaveAnswers
import app.mauri.sukrara.feature.sharing.LeaveFacts
import app.mauri.sukrara.feature.sharing.LeaveLinkDialog
import app.mauri.sukrara.feature.sharing.LinkPort
import app.mauri.sukrara.feature.sharing.MatchCodeLine
import app.mauri.sukrara.feature.sharing.NearbyFixRow
import app.mauri.sukrara.feature.sharing.PairingCodeCard
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.nearbySummary
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.ble.AndroidNearbyCentral
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/** The Following page's view model: the follower state and Stop following (the leave questions, then the leave). */
class FollowingViewModel(
    private val follower: FollowerSharing,
    private val link: LinkPort = LinkPort.None,
) : ViewModel() {
    val state = follower.state
    val nearby = follower.nearby

    /** What *Stop following* asks now (null = nothing to leave). */
    suspend fun leaveFacts(): LeaveFacts? = link.facts(null)

    /** Leaves the link with [answers]; this phone then has no source (setup asks). False when the key store refused. */
    suspend fun stop(answers: LeaveAnswers): Boolean = link.leave(answers, null)

    fun refreshNearby() = follower.refreshNearby()

    fun reconnect() = follower.reconnect()

    suspend fun confirmNearby(same: Boolean): Boolean = follower.confirmNearby(same)

    companion object {
        fun factory(
            follower: FollowerSharing,
            link: LinkPort = LinkPort.None,
        ) = viewModelFactory { initializer { FollowingViewModel(follower, link) } }
    }
}

/**
 * Settings › Source's rows for a Sukrara stream: who this phone follows (picture and name from the wearer's roster), whether
 * the request still waits (with the code the wearer may ask for), when the last reading arrived, whether this phone may
 * add entries, the relay connection, and the way out: Stop following, through the leave questions ([LeaveLinkDialog]:
 * the settings and the history this phone keeps). A follow that ended says why and offers Join with a new link
 * (setup's join step). [onLeft] runs after Stop following worked (the app reopens setup: no source until one is picked).
 */
@Composable
fun FollowingPage(
    viewModel: FollowingViewModel,
    onJoinAgain: () -> Unit,
    onLeft: () -> Unit,
    modifier: Modifier = Modifier,
    /** The page's foot: *See also* the other data pages (the app draws them). */
    links: @Composable () -> Unit = {},
    /** Inside a scrolling page (Settings › Source): no scroll of its own. */
    embedded: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nearby by viewModel.nearby.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var failed by rememberSaveable { mutableStateOf(false) }
    var mismatch by rememberSaveable { mutableStateOf(false) }
    // the leave questions while open (asked again after a rotation: they depend on what this phone holds now)
    var leaving by remember { mutableStateOf<LeaveFacts?>(null) }
    FollowingContent(
        state = state,
        failed = failed,
        mismatch = mismatch,
        onConfirmNearby = { same ->
            scope.launch { mismatch = viewModel.confirmNearby(same) && !same }
        },
        onStop = {
            scope.launch {
                leaving =
                    viewModel.leaveFacts() ?: LeaveFacts(null, false, false, Link.leave(false, Link.Theirs.None, false, false), null)
            }
        },
        onJoinAgain = onJoinAgain,
        nearby = nearby,
        onRefreshNearby = viewModel::refreshNearby,
        onReconnect = {
            haptics.confirm()
            viewModel.reconnect()
        },
        modifier = modifier,
        links = links,
        embedded = embedded,
    )
    leaving?.let { facts ->
        LeaveLinkDialog(
            facts,
            onCancel = { leaving = null },
            onLeave = { answers ->
                leaving = null
                scope.launch {
                    val ok = viewModel.stop(answers)
                    failed = !ok
                    if (ok) {
                        haptics.confirm()
                        onLeft()
                    }
                }
            },
        )
    }
}

/** The page for [state] (also what the screenshot tests render). */
@Composable
fun FollowingContent(
    state: FollowState,
    failed: Boolean,
    onStop: () -> Unit,
    onJoinAgain: () -> Unit,
    modifier: Modifier = Modifier,
    nearby: NearbyStatus = NearbyStatus.Stopped,
    onRefreshNearby: () -> Unit = {},
    /** A *Pair nearby* join ended because the codes differed (said once the page shows "not following"). */
    mismatch: Boolean = false,
    onConfirmNearby: (same: Boolean) -> Unit = {},
    /** *Reconnect* (approved or waiting): the relays and Bluetooth try again now. */
    onReconnect: () -> Unit = {},
    /** Below the page, full width: *See also* the other data pages. */
    links: @Composable () -> Unit = {},
    /** Inside a scrolling page (Settings › Source): no scroll of its own. */
    embedded: Boolean = false,
) {
    val someone = stringResource(R.string.sh_join_someone)
    val name = Profile.shownName((state as? FollowState.Following)?.wearer?.name.orEmpty()).ifEmpty { someone }
    Column(if (embedded) modifier.fillMaxWidth() else modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (state) {
                FollowState.Loading -> {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                }

                FollowState.NotFollowing -> {
                    if (mismatch) NoticeCard(stringResource(R.string.sh_join_err_mismatch), tone = NoticeTone.Error)
                    OutlinedButton(onClick = onJoinAgain, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sh_join_title))
                    }
                }

                is FollowState.Unreadable -> {
                    NoticeCard(stringResource(R.string.sh_following_unreadable), tone = NoticeTone.Error)
                }

                FollowState.Damaged -> {
                    NoticeCard(stringResource(R.string.sh_following_damaged), tone = NoticeTone.Error)
                }

                is FollowState.Following -> {
                    ConfirmWhenAllowed(state.status)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarImage(state.wearer?.avatar, name, size = 64.dp)
                        Text(
                            stringResource(
                                when (state.status) {
                                    FollowStatus.Active -> R.string.sh_following_active

                                    FollowStatus.New, FollowStatus.Requested -> R.string.sh_following_waiting

                                    // ended: never "Waiting for …" when no answer can come (#181)
                                    else -> R.string.sh_following_ended
                                },
                                name,
                            ),
                            style = MaterialTheme.typography.titleLarge,
                            // the status changes by itself (Allow, Deny, removed): TalkBack says so
                            modifier =
                                Modifier.padding(start = 16.dp).semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Polite
                                },
                        )
                    }
                    when (state.status) {
                        FollowStatus.Declined, FollowStatus.InviteUsed, FollowStatus.Revoked, FollowStatus.Expired -> {
                            val why =
                                when (state.status) {
                                    FollowStatus.Declined -> R.string.sh_join_declined
                                    FollowStatus.InviteUsed -> R.string.sh_join_used
                                    FollowStatus.Expired -> R.string.sh_join_expired
                                    else -> R.string.sh_join_revoked
                                }
                            NoticeCard(stringResource(why, name), tone = NoticeTone.Error)
                            OutlinedButton(onClick = onJoinAgain, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.sh_following_join_again))
                            }
                        }

                        FollowStatus.New, FollowStatus.Requested -> {
                            val pairing = state.pairing
                            if (pairing != null) {
                                PairingCodeCard(pairing, name, onSame = { onConfirmNearby(true) }, onDifferent = { onConfirmNearby(false) })
                            } else {
                                MatchCodeLine(name, state.code)
                            }
                        }

                        FollowStatus.Active -> {
                            val heard = state.lastHeardAt
                            Text(
                                if (heard == null) {
                                    stringResource(R.string.sh_following_never)
                                } else {
                                    stringResource(
                                        R.string.sh_following_last_heard,
                                        // under a minute: *just now*, never "0 minutes ago"
                                        if (System.currentTimeMillis() - heard.toEpochMilli() < DateUtils.MINUTE_IN_MILLIS) {
                                            stringResource(DsR.string.ds_online_just_now)
                                        } else {
                                            DateUtils.getRelativeTimeSpanString(heard.toEpochMilli()).toString()
                                        },
                                    )
                                },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            state.source?.let { WearerSourceRows(it) }
                            Text(
                                stringResource(if (state.canWrite) R.string.sh_following_can_write else R.string.sh_following_cannot_write),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    val relays = state.relays
                    Text(
                        if (relays.isEmpty()) {
                            stringResource(R.string.sh_following_relays_off)
                        } else {
                            stringResource(R.string.sh_following_relays, relays.values.count { it.connected }, relays.size)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // "connected" only once the phone proved it's this wearer's (B§6), never on a bare connection
                    Text(
                        stringResource(R.string.sh_following_nearby, nearbySummary(nearby, on = true, wearer = false)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NearbyFixRow(nearby, AndroidNearbyCentral.PERMISSIONS, onRefreshNearby)
                }
            }
            if (failed) NoticeCard(stringResource(R.string.sh_following_stop_failed), tone = NoticeTone.Error)
            val live =
                state is FollowState.Following && state.status in setOf(FollowStatus.Active, FollowStatus.Requested, FollowStatus.New)
            if (live) {
                OutlinedButton(onClick = onReconnect, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sh_following_reconnect))
                }
            }
            if (state !is FollowState.Loading && state != FollowState.NotFollowing) {
                OutlinedButton(
                    onClick = onStop,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.sh_following_stop)) }
            }
        }
        links()
    }
}

/**
 * What the followed person's phone says of its source (#265): *Their source: LibreLinkUp* with how it is doing
 * (*Working*, or the reason's sentence, in the error colour), and *Sensor: FreeStyle Libre 3* when their phone reads it
 * itself. Nothing to tap: the fix is on their phone.
 */
@Composable
private fun WearerSourceRows(source: WearerSource) {
    val name = WearerSourceText.name(source.kind)?.let { stringResource(it) } ?: source.src
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.sh_following_row, stringResource(DsR.string.ds_wearer_row_source), name),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            wearerSourceState(source, source.until?.let { ClockText.time(it.epochSecond) }),
            style = MaterialTheme.typography.bodyMedium,
            color = if (source.fine) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        WearerSourceText.sensor(source)?.let {
            Text(
                stringResource(R.string.sh_following_row, stringResource(DsR.string.ds_wearer_row_sensor), it),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
