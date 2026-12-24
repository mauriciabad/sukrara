// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.feature.sharing.FollowerSharing
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.follower.NearbyOffer
import app.mauri.sukrara.share.follower.NearbySearch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The follower role for setup and the Following page, with what the rest of the app does around it: a join starts
 * monitoring afresh (no alarm armed from a previous role: the alert state and "monitoring since" are reset, then the
 * service connects and sends the request). One asked for beside the source in use changes nothing here ([AskedFollow]).
 * Leaving is [AppLink]'s (one person, one link).
 */
class AppFollowerSharing(
    private val engine: FollowerEngine,
    /**
     * Alert state and "monitoring since" back to nothing (the alert runtime's reset + the hub's); `fence` = an ending
     * (#128): readings still on their way from it can't arm no data; false on a join.
     */
    private val resetMonitoring: suspend (fence: Boolean) -> Unit,
    private val startMonitoring: suspend () -> Unit,
    /** Sukrara on your other phone is the source: your history here stays with the join, as the question before it says. */
    private val yours: suspend () -> Boolean = { false },
) : FollowerSharing {
    override val state: StateFlow<FollowState> = engine.state

    override val nearby: StateFlow<NearbyStatus> = engine.nearbyStatus

    override fun refreshNearby() = engine.refreshNearby()

    override fun reconnect() {
        engine.reconnectNow()
        engine.refreshNearby()
    }

    override suspend fun lookUp(link: String): InviteLookup = engine.lookUp(link)

    override suspend fun join(
        invite: Invite,
        me: Profile?,
        beside: AskedBeside?,
    ): JoinResult = started(engine.join(invite, me, beside, keepHistory = yours()), beside)

    override suspend fun cancelRequest(): Boolean = engine.cancelRequest()

    override fun findNearby(): Flow<NearbySearch> = engine.findNearby()

    override suspend fun joinNearby(
        offer: NearbyOffer,
        me: Profile?,
        beside: AskedBeside?,
    ): JoinResult = started(engine.joinNearby(offer, me, beside, keepHistory = yours()), beside)

    /** Beside a source that is read here nothing of its monitoring changes: [AskedFollow] sends the request and hears the answer. */
    private suspend fun started(
        result: JoinResult,
        beside: AskedBeside?,
    ): JoinResult {
        if (result == JoinResult.Joined && beside == null) {
            resetMonitoring(false)
            startMonitoring()
        }
        return result
    }

    override suspend fun confirmNearby(same: Boolean): Boolean {
        val beside = engine.state.value.asked != null
        val done = engine.confirmNearby(same)
        // the codes differed: the join is gone, nothing was ever trusted; the role stays (setup's join step again), and so
        // does a source the request waited beside
        if (done && !same && !beside) resetMonitoring(true)
        return done
    }
}
