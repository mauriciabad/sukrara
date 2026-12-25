// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.feature.sharing.SourcePort
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/**
 * A follow asked for while this phone reads a source (contracts/sources/link.json `asked`, #392): that source goes on, with its
 * alerts, until the wearer allows this phone, and only then the link takes its place, once. Any other end changes nothing. So too
 * where nothing reads any more and the history here is another person's: it stays until then.
 *
 * The request lives in the follower record, so a restart finds it: it is sent again and its answer read ([listen]) while the
 * monitoring service reads the source in use. The change ([take]) is made again from its start when something cut it: until
 * [taken], the engine hands on nothing of the wearer's, so what is deleted here is never theirs.
 */
class AskedFollow(
    private val follow: StateFlow<FollowState>,
    private val sources: SourcePort,
    /** The link connected for the answer alone, until cancelled. */
    private val listen: suspend () -> Unit,
    /** The link is the source: what the wearer sends counts from now; true = the person is told of the change. */
    private val taken: suspend (tell: Boolean) -> Unit,
    /**
     * The alert state back to nothing (another person's alerts, or the same one's through the wearer's phone) and "monitoring
     * since" too, without a fence: the link's backfill must arm no data.
     */
    private val resetMonitoring: suspend () -> Unit,
    private val startMonitoring: suspend () -> Unit,
    /** Setup's *Follow someone* is answered. */
    private val joined: suspend () -> Unit = {},
) {
    private enum class Now { Listens, Takes, IsSource }

    /** Runs for as long as the app does. */
    suspend fun run() =
        combine(follow, sources.stored) { f, spec ->
            val asked = f.asked ?: return@combine null
            val beside = (f as FollowState.Following).beside ?: return@combine null
            when {
                Link.asked(reads = true, asked.answer).linkIsSource -> Now.Takes

                // the change was made and cut before it was said, or the person made the link the source meanwhile
                sources.made(beside) -> Now.IsSource

                // the link was the source when this was asked, its own follow over: the service has it connected
                spec?.stream == true -> null

                // after the invite's end too: allowed in time, their answer may be heard only now
                asked.answer.heard -> Now.Listens

                else -> null
            }
        }.distinctUntilChanged().collectLatest { now ->
            when (now) {
                Now.Listens -> listen()
                Now.Takes -> withContext(NonCancellable) { take() }
                Now.IsSource -> withContext(NonCancellable) { isSource() }
                null -> Unit
            }
        }

    /**
     * Allowed: the old source reads, with its alerts, until [SourcePort.follow]'s one write, and the link from then on. A write
     * that fails (a full phone) leaves it reading. Everything else here can be done again, so a change cut anywhere is made from
     * its start at the next one.
     */
    private suspend fun take() {
        val asked = (follow.value as? FollowState.Following)?.beside ?: return
        sources.follow(asked)
        resetMonitoring()
        joined()
        taken(true)
        startMonitoring()
    }

    private suspend fun isSource() {
        sources.finish()
        taken(false)
    }
}
