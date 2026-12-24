// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.feature.sharing.SourcePort
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * A follow asked for while this phone reads a source (contracts/sources/link.json `asked`, #392): that source goes on, with its
 * alerts, until the wearer allows this phone, and only then the link takes its place, once. Any other end changes nothing.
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
    /** The alert state back to nothing: another person's alerts, or the same one's through the wearer's phone. */
    private val resetAlerts: suspend () -> Unit,
    /** "Monitoring since" too, without a fence: the link's backfill must arm no data. */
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
            when {
                Link.asked(reads = true, asked.answer).linkIsSource -> Now.Takes

                // the person made the link the source meanwhile (the one in use had nothing left to read): nothing to wait beside
                spec?.stream == true -> Now.IsSource

                asked.answer == Link.Answer.None -> Now.Listens

                else -> null
            }
        }.distinctUntilChanged().collectLatest { now ->
            when (now) {
                Now.Listens -> listen()
                Now.Takes -> withContext(NonCancellable) { take() }
                Now.IsSource -> withContext(NonCancellable) { taken(false) }
                null -> Unit
            }
        }

    private suspend fun take() {
        val beside = (follow.value as? FollowState.Following)?.beside ?: return
        val next = specOf(beside)
        val before = sources.running.first()
        resetAlerts()
        sources.set(next, same = !beside.another)
        // someone else than the someone else shown until now (or the change cut before the history went)
        if (beside.another && before?.person == next.person) sources.leavePerson(null)
        resetMonitoring()
        joined()
        taken(true)
        startMonitoring()
    }

    companion object {
        fun specOf(beside: AskedBeside): SourceSpec = SourceSpec(Person.of(beside.person) ?: Person.Theirs, SourceKind.Sukrara)
    }
}
