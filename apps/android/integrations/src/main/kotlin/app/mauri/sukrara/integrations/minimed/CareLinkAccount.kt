// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkAuth
import app.mauri.sukrara.core.data.carelink.CareLinkCall
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkPoll
import app.mauri.sukrara.core.data.carelink.CareLinkRegion
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSignIn
import app.mauri.sukrara.core.data.carelink.CareLinkTokenAnswer
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the CareLink account answers when a call needs a working access token. */
sealed interface CareLinkSession {
    data class Ready(
        val account: CareLinkAccount.Stored,
    ) : CareLinkSession {
        override fun toString() = "Ready(***)"
    }

    /** No account, or CareLink refused its refresh token: sign in again. */
    data object SignedOut : CareLinkSession

    data class RateLimited(
        val retryAfterS: Long?,
    ) : CareLinkSession

    /** The sign-in service's answers changed: Medtronic changed it. */
    data object Retired : CareLinkSession

    /** No answer, or a 5xx: try again later (the token kept). */
    data object Failed : CareLinkSession
}

/**
 * The MiniMed source's CareLink sign-in (schema `source.careLinkSecret`, the secure store; the Mac's Keychain item, the
 * same JSON): the country, the region's endpoints, the SSO client, the username and role, and the tokens. Never exported,
 * never backed up, never copied to another device: a copy would reuse a refresh token, and a reused one ends the session.
 *
 * Every refresh goes through one [Mutex] (single flight: a second refresh would reuse the rotated token), and a rotated
 * refresh token is written to the secure store **before** the new access token is used (docs/51 "Tokens"). A refresh
 * answer that never arrives is asked again once at once (inside Auth0's reuse interval, if Medtronic set one: E2).
 */
class CareLinkAccount(
    private val secure: SecureStore,
    val api: CareLink,
    private val clock: Clock,
) {
    /** The secure store's item, as the Mac's Keychain item (`CareLinkSource.Account`). */
    @Serializable
    data class Stored(
        val country: String,
        val region: CareLinkRegion,
        val signIn: CareLinkSignIn,
        val username: String,
        /** [CareLinkRole.id]. */
        val role: String,
        val access: String,
        val refresh: String,
        /** Epoch s. */
        val expiresAt: Long,
        /** CareLink refused the refresh token: sign in again. */
        val signedOut: Boolean = false,
    ) {
        val carePartner: Boolean get() = role == CareLinkRole.CarePartner.id

        override fun toString() = "Stored(***)"
    }

    /** Whether an account is saved: none, readable (its username), or saved but unreadable (sign in again). */
    sealed interface Saved {
        data object None : Saved

        data class Readable(
            val username: String,
            val role: CareLinkRole,
            val signedOut: Boolean,
        ) : Saved

        data object Unreadable : Saved
    }

    private val savedFlow = MutableStateFlow<Saved>(Saved.None)
    val saved: StateFlow<Saved> = savedFlow.asStateFlow()

    /** The one refresh at a time (and every write of the item). */
    private val mutex = Mutex()

    /** Reads which account is saved (the app's load step). */
    suspend fun load() {
        savedFlow.value =
            try {
                read()?.let(::readable) ?: Saved.None
            } catch (e: SecretUnreadableException) {
                Saved.Unreadable
            }
    }

    private fun readable(s: Stored) =
        Saved.Readable(s.username, if (s.carePartner) CareLinkRole.CarePartner else CareLinkRole.Patient, s.signedOut)

    /** The saved account, null without one. */
    suspend fun read(): Stored? {
        val bytes = secure.read(NAME) ?: return null
        return try {
            json.decodeFromString(Stored.serializer(), bytes.decodeToString())
        } catch (e: IllegalArgumentException) {
            throw SecretUnreadableException(NAME, transient = false, cause = e)
        }
    }

    /** The saved account, or null (none, or unreadable). */
    suspend fun current(): Stored? = runCatching { read() }.getOrNull()

    /** Written to the secure store, then known (the store first: a rotated token must survive a crash). */
    private suspend fun write(s: Stored) {
        secure.write(NAME, json.encodeToString(Stored.serializer(), s).encodeToByteArray())
        savedFlow.value = readable(s)
    }

    /** A new sign-in's account, saved (the older one's session is ended by the caller first). */
    suspend fun save(s: Stored) = mutex.withLock { write(s) }

    suspend fun forget() =
        mutex.withLock {
            secure.delete(NAME)
            savedFlow.value = Saved.None
        }

    /** CareLink refused the account after a refresh (a 401 then): sign in again. */
    suspend fun signedOut() =
        mutex.withLock {
            current()?.let { write(it.copy(access = "", signedOut = true)) }
        }

    /**
     * An access token that works now: the saved one, or one refresh. [refused] = the access token CareLink just refused
     * (a 401 before its time): refreshed only when it is still the saved one, else another caller refreshed already.
     */
    suspend fun session(refused: String? = null): CareLinkSession =
        mutex.withLock {
            val a =
                try {
                    read()
                } catch (e: SecretUnreadableException) {
                    return@withLock if (e.transient) CareLinkSession.Failed else CareLinkSession.SignedOut
                } ?: return@withLock CareLinkSession.SignedOut
            if (a.signedOut) return@withLock CareLinkSession.SignedOut
            val stale = refused != null && refused == a.access
            if (!stale && a.access.isNotEmpty() && !CareLinkPoll.renew(a.expiresAt, clock.now().epochSecond)) {
                return@withLock CareLinkSession.Ready(a)
            }
            // never cancelled half-way: a rotated token answered must be written
            withContext(NonCancellable) { refresh(a) }
        }

    /** One refresh (holding [mutex]): a lost answer asked again once; the rotated token written before it's used. */
    private suspend fun refresh(old: Stored): CareLinkSession {
        val form = CareLinkAuth.refreshForm(old.signIn.clientId, old.refresh)
        val answer = api.form(old.signIn.token, form) ?: api.form(old.signIn.token, form) ?: return CareLinkSession.Failed
        return when (val t = CareLinkParse.token(answer.code, answer.body, clock.now().epochSecond, old.refresh, answer.retryAfterS)) {
            is CareLinkTokenAnswer.Ok -> {
                val a = old.copy(access = t.tokens.access, refresh = t.tokens.refresh, expiresAt = t.tokens.expiresAtS)
                write(a)
                CareLinkSession.Ready(a)
            }

            CareLinkTokenAnswer.SignedOut -> {
                write(old.copy(access = "", signedOut = true))
                CareLinkSession.SignedOut
            }

            is CareLinkTokenAnswer.RateLimited -> {
                CareLinkSession.RateLimited(t.retryAfterS)
            }

            CareLinkTokenAnswer.Server -> {
                CareLinkSession.Failed
            }

            CareLinkTokenAnswer.Changed -> {
                CareLinkSession.Retired
            }
        }
    }

    /** One authenticated call's answer: its outcome, the body when ok, and Retry-After. */
    data class Called(
        val call: CareLinkCall,
        val body: String = "",
        val retryAfterS: Long? = null,
    ) {
        override fun toString() = "Called($call)"
    }

    /**
     * One authenticated call with [first]'s access token ([send] makes it): a 401 refreshes once and asks again; a 401
     * after it signs out (calls.json `display`).
     */
    suspend fun call(
        first: Stored,
        send: (access: String) -> CareLink.Answer?,
    ): Called {
        val a = send(first.access) ?: return Called(CareLinkCall.Network)
        val c = CareLinkParse.call(a.code, a.body)
        if (c != CareLinkCall.Refresh) return Called(c, a.body, a.retryAfterS)
        val fresh =
            when (val s = session(refused = first.access)) {
                is CareLinkSession.Ready -> s.account
                CareLinkSession.SignedOut -> return Called(CareLinkCall.SignedOut)
                is CareLinkSession.RateLimited -> return Called(CareLinkCall.RateLimited, retryAfterS = s.retryAfterS)
                CareLinkSession.Retired -> return Called(CareLinkCall.Retired)
                CareLinkSession.Failed -> return Called(CareLinkCall.Network)
            }
        val b = send(fresh.access) ?: return Called(CareLinkCall.Network)
        val c2 = CareLinkParse.call(b.code, b.body, refreshed = true)
        if (c2 == CareLinkCall.SignedOut) signedOut()
        return Called(c2, b.body, b.retryAfterS)
    }

    /** Ends the session at CareLink (the refresh token's family), best effort: a failure changes nothing here. */
    fun revoke(a: Stored) {
        val url = a.signIn.revoke ?: return
        runCatching { api.form(url, CareLinkAuth.revokeForm(a.signIn.clientId, a.refresh)) }
    }

    companion object {
        /** The secure store's name (schema `source.careLinkSecret`). */
        val NAME = SettingsSpec.Keys.CARE_LINK_SOURCE
        private val json = Json { ignoreUnknownKeys = true }
    }
}
