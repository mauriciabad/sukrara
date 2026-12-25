// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.feature.sharing.FollowAnswer
import app.mauri.sukrara.feature.sharing.Followed
import app.mauri.sukrara.feature.sharing.SourcePort
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/**
 * A follow asked for while this phone reads a source, or keeps a history (contracts/sources/link.json `asked`, #392). No answer
 * changes anything here: the source goes on, with its alerts, and once the wearer allows this phone the person is told. Their
 * tap on *Follow* ([follow]) is the one place where the link takes the source's place.
 *
 * The request lives in the follower record, so a restart finds it: it is sent again and its answer read ([listen]) for as long
 * as the app runs, also after they allowed it, as they may take it back.
 */
class AskedFollow(
    private val follow: StateFlow<FollowState>,
    private val sources: SourcePort,
    /** The link connected for the wearer's answer alone, until cancelled. */
    private val listen: suspend () -> Unit,
    /** Whether what this phone knows of the request is what the wearer said last (`FollowerEngine.upToDate`). */
    private val upToDate: suspend () -> Boolean,
    /**
     * Runs the change while the wearer allows this phone; cut = it was made already, and is finished. Null = they don't allow it,
     * false = the change changed nothing (`FollowerEngine.take`).
     */
    private val take: suspend (cut: Boolean, change: suspend (AskedBeside) -> Boolean) -> Boolean?,
    /**
     * The alert state back to nothing (another person's alerts, or the same one's through the wearer's phone) and "monitoring
     * since" too, without a fence: the link's backfill must arm no data.
     */
    private val resetMonitoring: suspend () -> Unit,
    private val startMonitoring: suspend () -> Unit,
    /** Setup's *Follow someone* is answered. */
    private val joined: suspend () -> Unit = {},
) {
    private enum class Now { Listens, Cut }

    /** Runs for as long as the app does. */
    suspend fun run() =
        combine(follow, sources.stored) { f, spec ->
            val beside = (f as? FollowState.Following)?.beside ?: return@combine null
            when {
                sources.made(beside) -> Now.Cut

                // the link was the source when this was asked, its own follow over: the service has it connected
                spec?.stream == true -> null

                f.asked?.answer?.heard == true -> Now.Listens

                else -> null
            }
        }.distinctUntilChanged().collectLatest { now ->
            when (now) {
                Now.Listens -> listen()

                // the source was changed, and Android ended the app before the rest
                Now.Cut -> changed(cut = true) { sources.finish().let { true } }

                null -> Unit
            }
        }

    /**
     * THE change (*Follow* tapped, [answer] = what was said of the history here just now). The old source reads, with its alerts,
     * until [SourcePort.follow]'s one write, and the link from then on. Everything after that write can be done again, so a
     * change cut anywhere is finished at the next start ([run]). A write that fails (a full phone) changes nothing.
     */
    suspend fun follow(answer: FollowAnswer): Followed {
        if (!upToDate()) return Followed.Offline
        return when (changed(cut = false) { sources.follow(answer, it.request) }) {
            null -> Followed.NotAllowed
            false -> Followed.AskAgain
            true -> Followed.Done
        }
    }

    private suspend fun changed(
        cut: Boolean,
        change: suspend (AskedBeside) -> Boolean,
    ): Boolean? =
        withContext(NonCancellable) {
            val done =
                take(cut) { asked ->
                    change(asked).also {
                        if (it) {
                            resetMonitoring()
                            joined()
                        }
                    }
                }
            if (done == true) startMonitoring()
            done
        }
}
