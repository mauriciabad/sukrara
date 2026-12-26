// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.dexcomshare

import app.mauri.sukrara.core.model.CallOutcome
import app.mauri.sukrara.core.model.Reading

/** The ids a round keeps for the next one: the account's, and the session used until Share refuses it. */
data class DexcomIds(
    val account: String? = null,
    val session: String? = null,
) {
    override fun toString() = "DexcomIds(${if (account == null) "-" else "account"}, ${if (session == null) "-" else "session"})"
}

/** How a round ended; [health] = the same in contracts/sources/health.json. */
enum class DexcomOutcome(val health: CallOutcome) {
    Ok(CallOutcome.Ok),
    Network(CallOutcome.Network),
    Server(CallOutcome.Server),
    Refused(CallOutcome.Refused),
    Locked(CallOutcome.RateLimited),
    RateLimited(CallOutcome.RateLimited),
    Retired(CallOutcome.Retired),
}

data class DexcomRound(
    val outcome: DexcomOutcome,
    val ids: DexcomIds,
    /** Oldest first; only of an [DexcomOutcome.Ok] round. */
    val readings: List<Reading> = emptyList(),
    val retryAfterS: Long? = null,
    /** Dexcom took a sign-in and gave a session in it, whatever the readings call said then. */
    val signedIn: Boolean = false,
    /** It ended with an answer nobody knows ([DexcomAnswer.Odd], [DexcomPoll.renews]). */
    val odd: Boolean = false,
)

/**
 * One round (contracts/sources/dexcomshare/rounds.json): the session in [kept] is used until Share refuses it, then one
 * sign-in in the same round and never two, whatever happens: a lock is counted in sign-ins, and it locks the person's own
 * Dexcom app too. [call] makes one call with the ids so far; [save] keeps the ids before the call that uses them, so a
 * round cut short doesn't cost another sign-in. Without [maySignIn] (its time hasn't come, [DexcomTries.waitS]) a session
 * that ends then ends the round, with no try. [renew]: the kept session brings odd answers, so a new one is asked for
 * first; the old one stays unless Dexcom gives another or refuses the account.
 */
suspend fun dexcomRound(
    kept: DexcomIds,
    save: suspend (DexcomIds) -> Unit = {},
    maySignIn: Boolean = true,
    renew: Boolean = false,
    call: suspend (DexcomCall, DexcomIds) -> DexcomAnswer,
): DexcomRound {
    var ids = kept
    var asked = false
    var signedIn = false

    suspend fun keep(next: DexcomIds) {
        ids = next
        save(next)
    }

    fun failed(a: DexcomAnswer): DexcomRound =
        when (a) {
            is DexcomAnswer.RateLimited -> DexcomRound(DexcomOutcome.RateLimited, ids, retryAfterS = a.retryAfterS)
            DexcomAnswer.Locked -> DexcomRound(DexcomOutcome.Locked, ids)
            DexcomAnswer.Refused -> DexcomRound(DexcomOutcome.Refused, ids)
            DexcomAnswer.Retired -> DexcomRound(DexcomOutcome.Retired, ids)
            DexcomAnswer.Network -> DexcomRound(DexcomOutcome.Network, ids)
            DexcomAnswer.Odd -> DexcomRound(DexcomOutcome.Server, ids, odd = true)
            else -> DexcomRound(DexcomOutcome.Server, ids)
        }.copy(signedIn = signedIn)

    if (renew) {
        asked = true
        val a = call(DexcomCall.Login, ids)
        if (a == DexcomAnswer.Refused || a == DexcomAnswer.Locked) keep(ids.copy(session = null))
        keep(ids.copy(session = (a as? DexcomAnswer.Id)?.id ?: return failed(a)))
        signedIn = true
    }
    while (true) {
        if (ids.session == null) {
            if (!maySignIn) return failed(DexcomAnswer.RateLimited(null))
            if (asked) return failed(DexcomAnswer.Server)
            asked = true
            if (ids.account == null) {
                val a = call(DexcomCall.Authenticate, ids)
                keep(DexcomIds(account = (a as? DexcomAnswer.Id)?.id ?: return failed(a)))
            }
            val a = call(DexcomCall.Login, ids)
            keep(ids.copy(session = (a as? DexcomAnswer.Id)?.id ?: return failed(a)))
            signedIn = true
        }
        when (val a = call(DexcomCall.Read, ids)) {
            is DexcomAnswer.Readings -> return DexcomRound(DexcomOutcome.Ok, ids, a.readings, signedIn = signedIn)
            DexcomAnswer.Expired -> keep(ids.copy(session = null))
            else -> return failed(a)
        }
    }
}
