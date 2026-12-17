// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.feature.sharing.HistoryLoss
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/** The online source's site as setup's Connect step sees it (docs/44 step 1: a Nightscout site). */
data class SiteConnection(
    /** The saved site's root, "" = none yet. */
    val root: String = "",
    val host: String = "",
    /** A token or API secret is saved. */
    val saved: Boolean = false,
    val health: OnlineHealth = OnlineHealth.Connecting,
    /** The newest reading the site had, null = none yet. */
    val newest: Instant? = null,
    /** The site's sensor's warm-up end, said while [health] is [OnlineHealth.WarmingUp]. */
    val readyAt: Instant? = null,
    /**
     * The site read for the person before a change of whose glucose, offered to confirm (nothing is read until
     * *Connect*; its saved token is kept for it); "" = none.
     */
    val earlier: String = "",
)

/** The answer of *Connect* (the field the problem belongs to shows it). */
sealed interface SiteConnectResult {
    data object Connected : SiteConnectResult

    /**
     * The site [next] answered, and another one ([before], hosts) is read: the person says whether it is the same
     * person's before anything changes ([SiteAnswer]).
     */
    data class Whose(
        val before: String,
        val next: String,
    ) : SiteConnectResult

    /** Not a web address (the address field). */
    data object BadAddress : SiteConnectResult

    /** Plain http to another device (the address field). */
    data object NeedsHttps : SiteConnectResult

    /** The token or secret was refused, or none was given (the token field). */
    data object Refused : SiteConnectResult

    /** Something answered, but not a Nightscout (the address field). */
    data object NotNightscout : SiteConnectResult

    /** No answer from the site. */
    data object Unreachable : SiteConnectResult

    /** No internet on this phone. */
    data object Offline : SiteConnectResult
}

/** Whose the new site is ([SiteConnectResult.Whose]). */
sealed interface SiteAnswer {
    /** The same person's (the site moved): the history on this phone stays. */
    data object Same : SiteAnswer

    /** Nobody was asked (no history to lose): the site is taken, and nothing said before holds for whoever it is. */
    data object Unasked : SiteAnswer

    /** Someone else's: [leave] deletes the history of the person before, once the new site answered. */
    class Another(
        val leave: suspend () -> Unit,
    ) : SiteAnswer
}

/** Setup's way to the online source (`:integrations`' Nightscout account and source, joined in `:app`). */
interface SiteSourcePort {
    val connection: Flow<SiteConnection>

    /**
     * Tries [address] with [credential] (a pasted `?token=` fills an empty one) and saves both when the site answers.
     * Another site than the one read asks whose it is first ([SiteConnectResult.Whose]) unless [whose] says it.
     */
    suspend fun connect(
        address: String,
        credential: String,
        whose: SiteAnswer? = null,
    ): SiteConnectResult

    companion object {
        /** No online source in this build or test. */
        val None =
            object : SiteSourcePort {
                override val connection: Flow<SiteConnection> = flowOf(SiteConnection())

                override suspend fun connect(
                    address: String,
                    credential: String,
                    whose: SiteAnswer?,
                ): SiteConnectResult = SiteConnectResult.Unreachable
            }
    }
}

/** The Connect step's own state: the last attempt and whether one is running. */
data class SiteUi(
    val connection: SiteConnection = SiteConnection(),
    val connecting: Boolean = false,
    /** The last *Connect*'s answer (null = none in this visit). */
    val result: SiteConnectResult? = null,
    /** The question another site asks ([SiteConnectResult.Whose]), null = none. */
    val whose: SiteWhose? = null,
)

/**
 * *Same person's site?*: the site read [before] and the one that answered ([next]), the [person] whose glucose shows and
 * the history that goes when it is someone else's ([loss]); [deleting] = *Someone else's* was tapped, its confirmation shows.
 */
data class SiteWhose(
    val before: String,
    val next: String,
    val person: Person,
    val loss: HistoryLoss,
    val deleting: Boolean = false,
)
