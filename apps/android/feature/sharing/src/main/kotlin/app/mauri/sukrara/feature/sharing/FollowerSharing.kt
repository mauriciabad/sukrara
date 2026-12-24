// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.follower.NearbyOffer
import app.mauri.sukrara.share.follower.NearbySearch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

/**
 * What setup and the Following page do with the follower role (the `FollowerEngine`); a port so screens and view
 * models are tested without relays. The app adds what follows a join around the engine (monitoring starts, the alert
 * state is reset). Leaving is the [LinkPort]'s (one person, one link).
 */
interface FollowerSharing {
    val state: StateFlow<FollowState>

    /** Opens the invite behind [link] (reads only): who is inviting, for the person to confirm before anything is sent. */
    suspend fun lookUp(link: String): InviteLookup

    /**
     * The person tapped *Follow* on [invite]: asks the wearer for access as [me]. [beside]: another source is read here and
     * goes on, with its alerts, until the wearer allows this phone (contracts/sources/link.json `asked`).
     */
    suspend fun join(
        invite: Invite,
        me: Profile?,
        beside: AskedBeside? = null,
    ): JoinResult

    /**
     * *Cancel request* on a follow asked for beside the source in use (the wearer is told), or closing one that ended: it goes,
     * the source and its history stay as they are. False when the key store refused, or they allowed it: the source is being
     * changed by then.
     */
    suspend fun cancelRequest(): Boolean = false

    /** The Bluetooth link to the wearer's phone (following goes on over the internet in every state). */
    val nearby: StateFlow<NearbyStatus> get() = MutableStateFlow(NearbyStatus.Stopped)

    /** Bluetooth turned on / Nearby devices allowed: look again. */
    fun refreshNearby() = Unit

    /** *Reconnect*: the relays and Bluetooth try again now instead of after their wait. */
    fun reconnect() = Unit

    /** *Find phones nearby* (join step): while collected, the phones in Bluetooth range offering *Pair nearby*. */
    fun findNearby(): Flow<NearbySearch> = flowOf(NearbySearch(NearbyStatus.Unsupported, emptyList()))

    /** Asks the wearer whose phone made [offer] for access as [me] (no link, no relay lookup); [beside] as [join]. */
    suspend fun joinNearby(
        offer: NearbyOffer,
        me: Profile?,
        beside: AskedBeside? = null,
    ): JoinResult = JoinResult.NotFound

    /**
     * The person compared the *Pair nearby* codes: [same] lets the wearer's key in; a different code ends the join
     * (nothing is sent; the role stays, so they can try again). False when there was nothing to confirm.
     */
    suspend fun confirmNearby(same: Boolean): Boolean = false

    companion object {
        /** Not following anyone (screenshot tests, a wearer). */
        val None: FollowerSharing =
            object : FollowerSharing {
                override val state = MutableStateFlow<FollowState>(FollowState.NotFollowing)

                override suspend fun lookUp(link: String) = InviteLookup.Failed(JoinResult.NotFound)

                override suspend fun join(
                    invite: Invite,
                    me: Profile?,
                    beside: AskedBeside?,
                ) = JoinResult.NotFound
            }
    }
}

private val ENDED = setOf(FollowStatus.Declined, FollowStatus.InviteUsed, FollowStatus.Revoked, FollowStatus.Expired)

/** A follow that ended: declined, the invite used by another phone, expired unanswered, or access removed. */
val FollowState.ended: Boolean
    get() = this is FollowState.Following && status in ENDED

/** Following someone (waiting for approval or active); an unreadable key counts: never "not following" on a Keystore hiccup. */
val FollowState.following: Boolean
    get() = (this is FollowState.Following && !ended) || this is FollowState.Unreadable

/**
 * A follow asked for while another source is read here ([name] as the wearer gives it, "" = none yet) and its [answer]; [code]
 * = this request's, to tell it from the next.
 */
data class AskedFollowState(
    val name: String,
    val answer: Link.Answer,
    val code: String,
)

/** The request beside the source in use, null = none (the link is the source, or nobody is followed). */
val FollowState.asked: AskedFollowState?
    get() {
        val f = (this as? FollowState.Following)?.takeIf { it.beside != null } ?: return null
        val answer =
            when (f.status) {
                FollowStatus.New, FollowStatus.Requested -> {
                    if (f.pairing?.let { it.code != null && !it.confirmed } == true) Link.Answer.Compare else Link.Answer.None
                }

                FollowStatus.Active -> {
                    Link.Answer.Allowed
                }

                FollowStatus.InviteUsed -> {
                    Link.Answer.InviteUsed
                }

                FollowStatus.Expired -> {
                    Link.Answer.Expired
                }

                FollowStatus.Declined, FollowStatus.Revoked -> {
                    Link.Answer.Declined
                }
            }
        return AskedFollowState(Profile.shownName(f.wearer?.name.orEmpty()), answer, f.code)
    }
