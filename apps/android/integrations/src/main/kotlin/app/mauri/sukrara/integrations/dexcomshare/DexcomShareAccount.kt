// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomshare

import app.mauri.sukrara.core.data.dexcomshare.DexcomAnswer
import app.mauri.sukrara.core.data.dexcomshare.DexcomAsk
import app.mauri.sukrara.core.data.dexcomshare.DexcomCall
import app.mauri.sukrara.core.data.dexcomshare.DexcomIds
import app.mauri.sukrara.core.data.dexcomshare.DexcomOutcome
import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.core.data.dexcomshare.DexcomRound
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.data.dexcomshare.dexcomRound
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant

/** An account Dexcom said is locked: whose ([name] as it is sent, so it lives in the secure store alone) and when. */
@Serializable
data class DexcomLock(
    val region: String,
    val name: String,
    val atS: Long,
) {
    /** Until when *Sign in* leaves it alone, null = that is over (also when the clock was set back before it). */
    fun until(now: Instant): Instant? =
        Instant.ofEpochSecond(atS + HOLD_S).takeIf { it > now && Duration.between(now, it).seconds <= HOLD_S }

    /** It is the account of [typed] in [region]: another one may be tried. */
    fun isOf(
        region: DexcomRegion,
        typed: String,
    ): Boolean = region.id == this.region && DexcomShare.sameAccount(name, typed)

    override fun toString() = "DexcomLock(***)"

    companion object {
        /** *Sign in* is greyed this long after Dexcom said the account is locked: what others report a lock lasts. */
        const val HOLD_S = 900L
    }
}

/**
 * The Dexcom Share source's account (schema `source.dexcomShareSecret`, the secure store): the region and name the person
 * said, the password, the account's id and the session. The session is used until Share refuses it ([dexcomRound]); every
 * round goes through one lock, so two sign-ins never run at once (each counts towards the lock, which locks the person's
 * own Dexcom app too). A lock is kept beside it, with the name it is of: the name last tried may not be the account's.
 * Nothing of it is ever logged but a session's age at its end.
 */
class DexcomShareAccount(
    private val secure: SecureStore,
    private val api: DexcomShare,
    private val clock: Clock,
    private val log: (String) -> Unit = {},
) {
    /** What is saved: nothing, an account (its region and name), or one this phone can't read any more. */
    sealed interface Saved {
        data object None : Saved

        data class Readable(
            val region: DexcomRegion,
            val name: String,
            /** Dexcom refused the password for good: only a new sign-in reads again. */
            val signedOut: Boolean,
            /** Its session is still used: reading needs no sign-in. */
            val session: Boolean = false,
        ) : Saved {
            override fun toString() = "Readable(***, signedOut=$signedOut)"
        }

        data object Unreadable : Saved
    }

    /** An account Dexcom took, not read yet: kept in memory until the source takes it ([keep]). */
    class Candidate internal constructor(
        internal val stored: Stored,
        val round: DexcomRound,
    ) {
        /** `<region>:<account id>` (schema `source.dexcomShareAccount`). */
        val identity: String get() = stored.identity
        internal val region: DexcomRegion get() = stored.at
        internal val name: String get() = stored.name

        override fun toString() = "Candidate(***)"
    }

    /** A round of the saved account and whose it was; [left] = another sign-in, or a sign-out, took its place meanwhile. */
    class Result(
        val identity: String,
        val round: DexcomRound,
        val left: Boolean,
    )

    @Serializable
    internal data class Stored(
        val region: String,
        val name: String,
        /** null: Dexcom refused it for good; sign in again. */
        val password: String?,
        val account: String? = null,
        val session: String? = null,
        val sessionS: Long = 0,
    ) {
        val at: DexcomRegion get() = DexcomRegion.byId(region) ?: DexcomRegion.Elsewhere
        val ids: DexcomIds get() = DexcomIds(account, session)
        val identity: String get() = "$region:${account.orEmpty()}"

        override fun toString() = "Stored(***)"
    }

    /** The secure store's item. */
    @Serializable
    private data class Secret(
        val account: Stored? = null,
        val lock: DexcomLock? = null,
    ) {
        override fun toString() = "Secret(***)"
    }

    private val lockFlow = MutableStateFlow<DexcomLock?>(null)

    /** The last sign-in a locked account refused, null = none; over by itself ([DexcomLock.until]). */
    val lock: StateFlow<DexcomLock?> = lockFlow.asStateFlow()

    private val savedFlow = MutableStateFlow<Saved?>(null)

    /** null until [load] read it. */
    val saved: StateFlow<Saved?> = savedFlow.asStateFlow()

    /** One round at a time. */
    private val rounds = Mutex()

    /** One write at a time; [generation] counts the accounts, so a round never writes over the next one. */
    private val disk = Mutex()
    private var generation = 0

    /** Reads which account is saved (once at the app's load step). */
    suspend fun load() =
        disk.withLock {
            savedFlow.value =
                try {
                    val s = secret()
                    lockFlow.value = s?.lock?.takeIf { it.until(clock.now()) != null }
                    // a lock that is over leaves no name behind
                    if (s?.lock != null && lockFlow.value == null) write(s.account)
                    s?.account.asSaved()
                } catch (e: SecretUnreadableException) {
                    Saved.Unreadable
                }
        }

    private fun Stored?.asSaved(): Saved =
        this?.let { Saved.Readable(it.at, it.name, it.password == null, it.session != null) } ?: Saved.None

    private suspend fun read(): Stored? = secret()?.account

    private suspend fun secret(): Secret? {
        val bytes = secure.read(NAME) ?: return null
        return try {
            json.decodeFromString(Secret.serializer(), bytes.decodeToString())
        } catch (e: IllegalArgumentException) {
            throw SecretUnreadableException(NAME, transient = false, cause = e)
        }
    }

    /** Under [disk]; with the lock as it is now, nothing left = no item. */
    private suspend fun write(s: Stored?) {
        val all = Secret(s, lockFlow.value)
        if (all == Secret()) {
            secure.delete(NAME)
        } else {
            secure.write(NAME, json.encodeToString(Secret.serializer(), all).encodeToByteArray())
        }
        savedFlow.value = s.asSaved()
    }

    /** Dexcom said that the account of [name] in [region] is locked: that one is left alone, also after a restart. */
    suspend fun locked(
        region: DexcomRegion,
        name: String,
    ) = disk.withLock {
        lockFlow.value = DexcomLock(region.id, DexcomShare.accountName(name), clock.now().epochSecond)
        val s =
            try {
                read()
            } catch (e: SecretUnreadableException) {
                return@withLock // held in memory: what can't be read isn't written over
            }
        write(s)
    }

    /** The saved account is the one Dexcom said is locked. */
    suspend fun savedLocked() {
        val s = saved.value as? Saved.Readable ?: return
        locked(s.region, s.name)
    }

    /** Dexcom took a sign-in of the saved account: a lock of its own is over. */
    suspend fun unlocked() =
        disk.withLock {
            val s = read() ?: return@withLock
            if (lockFlow.value?.isOf(s.at, s.name) != true) return@withLock
            lockFlow.value = null
            write(s)
        }

    /** [name] in [region] is the account saved now. */
    fun isSaved(
        region: DexcomRegion,
        name: String,
    ): Boolean = (saved.value as? Saved.Readable)?.let { it.region == region && DexcomShare.sameAccount(it.name, name) } == true

    /**
     * One try with what the person typed: signs in and reads. Nothing is saved ([keep] does), and a round under way ends
     * first. The [Candidate] is null when Dexcom didn't take the account.
     */
    suspend fun tryOut(
        region: DexcomRegion,
        name: String,
        password: String,
        ask: DexcomAsk,
    ): Pair<DexcomRound, Candidate?> =
        rounds.withLock {
            val typed = Stored(region.id, name.trim(), password)
            val r = round(typed, ask) {}
            r to Candidate(typed.with(r.ids), r).takeIf { r.ids.session != null && r.outcome == DexcomOutcome.Ok }
        }

    /** Reads again with the account [c] Dexcom took (*Try again*: its glucose may be there now). */
    suspend fun again(
        c: Candidate,
        ask: DexcomAsk,
    ): Candidate =
        rounds.withLock {
            val r = round(c.stored, ask) {}
            Candidate(c.stored.with(r.ids), r)
        }

    /** The account [c] is the source's from now on. */
    suspend fun keep(c: Candidate) =
        disk.withLock {
            generation++
            // Dexcom took it: no lock of its own is left
            if (lockFlow.value?.isOf(c.region, c.name) == true) lockFlow.value = null
            write(c.stored)
        }

    /**
     * One round with the saved account; null = none, or its password was refused for good. [maySignIn], [renew]: as
     * [dexcomRound].
     */
    suspend fun round(
        ask: DexcomAsk,
        maySignIn: Boolean = true,
        renew: Boolean = false,
    ): Result? =
        rounds.withLock {
            val (mine, s) = disk.withLock { generation to read() }
            if (s == null || (s.password == null && s.session == null)) return@withLock null
            var kept: Stored = s
            val r =
                round(s, ask, maySignIn, renew && s.session != null) { ids ->
                    kept = kept.with(ids)
                    disk.withLock { if (generation == mine) write(kept) }
                }
            Result(kept.identity, r, left = disk.withLock { generation != mine })
        }

    /** Dexcom refused the password again: it is forgotten (the region and the name stay for the form). */
    suspend fun signedOut(identity: String) =
        disk.withLock {
            val s = read()?.takeIf { it.identity == identity } ?: return@withLock
            write(s.copy(password = null, session = null, sessionS = 0))
        }

    suspend fun forget() =
        disk.withLock {
            generation++
            // nothing of it stays on the phone; a lock is held in memory
            secure.delete(NAME)
            savedFlow.value = Saved.None
        }

    private fun Stored.with(ids: DexcomIds): Stored =
        copy(
            account = ids.account,
            session = ids.session,
            sessionS =
                when (ids.session) {
                    null -> 0
                    session -> sessionS
                    else -> clock.now().epochSecond
                },
        )

    private suspend fun round(
        s: Stored,
        ask: DexcomAsk,
        maySignIn: Boolean = true,
        renew: Boolean = false,
        save: suspend (DexcomIds) -> Unit,
    ): DexcomRound {
        val password = s.password
        return dexcomRound(s.ids, save, maySignIn, renew) { call, ids ->
            when (call) {
                DexcomCall.Authenticate -> {
                    if (password == null) DexcomAnswer.Refused else api.authenticate(s.at, s.name, password)
                }

                DexcomCall.Login -> {
                    // how long Share keeps a session isn't known: said once each time one ends
                    if (s.session != null) log("dexcom share: the session ended after ${(clock.now().epochSecond - s.sessionS) / 60} min")
                    if (password == null) DexcomAnswer.Refused else api.login(s.at, ids.account.orEmpty(), password)
                }

                DexcomCall.Read -> {
                    api.read(s.at, ids.session.orEmpty(), ask)
                }
            }
        }
    }

    companion object {
        /** The secure store's name (schema `source.dexcomShareSecret`). */
        val NAME = SettingsSpec.Keys.DEXCOM_SHARE_SOURCE
        private val json = Json { ignoreUnknownKeys = true }
    }
}
