// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.dexcomshare.DexcomAnswer
import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.data.dexcomshare.DexcomTries
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.dexcomshare.DexcomConnectResult
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareAccount
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareConfig
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSource
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareState
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareView
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Dexcom Share as a source (docs/67 "The sources"): the wearer's own account, read by Android's [DexcomShareSource], and what the window
 * asks and shows of it. **One `signIn` is one try**: each refused one counts towards Dexcom's lock, which locks the person's own Dexcom app
 * too, so nothing here tries by itself what the person typed, and what was counted outlives a sign-in taken back.
 */
class DexcomAccount(
    private val logic: Logic,
    /** Tests: a Dexcom Share of this machine; null = Dexcom's own. */
    server: String?,
) {
    private val clock = logic.moment.clock

    /** A sign-in may go out while another source reads. */
    val calls =
        Calls(
            logic.data.http,
            { clock.now().epochSecond },
            gated = false,
            newest = { "ReadPublisherLatestGlucoseValues" in it.url.encodedPath },
            readable = { DexcomShare.parseReadings(200, it, null) is DexcomAnswer.Readings },
        )
    private val secure = logic.data.secureStore
    private val account = DexcomShareAccount(secure, DexcomShare(calls.http) { server }, clock) { logic.log("dexcom", it) }
    private val file = logic.data.typedStore("dexcomshare-source", DexcomShareState.serializer(), DexcomShareState(), DexcomShareState())

    /** Whose readings there are, of the history that is here: another account's is asked about before it is read. */
    private val state =
        object : StateStore<DexcomShareState> {
            override val data =
                combine(file.data, logic.people.data, logic.source.data) { f, i, r ->
                    f.copy(held = i.readThrough(SourceKind.DexcomShare, r.dexcomShareAccount, f.held).orEmpty())
                }.distinctUntilChanged()

            override suspend fun update(transform: (DexcomShareState) -> DexcomShareState) = file.update(transform)
        }

    /** What the person said of the account that waits, only as it is taken ([patient]). */
    @Volatile private var same: Boolean? = null

    private val config =
        object : DexcomShareConfig {
            override val account = logic.source.data.map { it.dexcomShareAccount }.distinctUntilChanged()

            /** Whose history is here is said first: the source goes on over it as soon as the account changes. */
            override suspend fun set(
                account: String,
                samePerson: Boolean,
            ) {
                val reads = reads()
                if (account.isNotEmpty()) logic.people.update { it.told(Whom(SourceKind.DexcomShare, account), same, reads) }
                logic.source.update { r ->
                    val next = r.copy(dexcomShareAccount = account)
                    // what was said of a pump was said beside the account before; it stands while another source is read
                    if (!reads || account.isEmpty() || account == r.dexcomShareAccount || same == true) next else next.anotherShown()
                }
            }
        }

    val source =
        DexcomShareSource(
            config,
            account,
            state,
            logic.network,
            clock,
            DefaultDispatchers.io,
            logic.given.lifeOf(SourceKind.DexcomShare, logic.spec),
            { logic.log("dexcom", it) },
            logic.wakes,
        )

    /** The account Dexcom took that isn't read until the person says so. */
    private val waits = MutableStateFlow<Waits?>(null)

    /** Its line in `sources`. */
    val setUp: Flow<SourceSetUp> =
        combine(source.view, account.saved, logic.source.data.map { it.dexcomShareAccount }, state.data.map { it.held }, waits, ::shown).distinctUntilChanged()

    /** Who is signed in, before `ready`. */
    suspend fun load() {
        account.load()
        // the account is kept before it is the one that is read: a process that ended in between has the one of another than it reads, and
        // nothing would ever come of either
        val kept = saved()?.identity() ?: return
        val reads = logic.source.data.first().dexcomShareAccount
        if (kept == reads) return
        val said = logic.people.now().said?.takeIf { it.of == Whom(SourceKind.DexcomShare, kept).key }
        if (said != null) {
            // the person had said whose it is: it is read now
            logic.source.update { r -> r.copy(dexcomShareAccount = kept).let { if (said.same == true) it else it.anotherShown() } }
        } else {
            // nobody can tell: it has to be signed in to again, and the page says so
            val lock = saved()
            account.forget()
            putLock(lock)
            account.load()
        }
    }

    private suspend fun reads() = logic.source.data.first().spec?.kind == SourceKind.DexcomShare

    /** Null = done, else why not. [holds]: the readings the person answered about are still the ones here. */
    suspend fun act(
        m: Question,
        holds: () -> Boolean,
    ): String? =
        when (m) {
            is SignIn -> signIn(DexcomRegion.byId(m.region) ?: return "unknown", m.account.orEmpty(), m.password.orEmpty())
            is Retry -> again()
            is Patient -> patient(m.id, m.same, holds)
            is SignOut -> signOut()
            else -> "unknown"
        }

    private suspend fun signIn(
        region: DexcomRegion,
        name: String,
        password: String,
    ): String? {
        waits.value = null
        val said = endsWithIt { source.connect(region, name, password) }
        waiting(said, "${region.id}:${DexcomShare.accountName(name)}", name.trim())
        return read(said)
    }

    /** Runs [call]; called off, it ends at once, not when Dexcom answers. */
    private suspend fun <T> endsWithIt(call: suspend () -> T): T =
        coroutineScope {
            var done = false
            val watch =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!done) calls.stop()
                    }
                }
            calls.ofAnother(call).also {
                done = true
                watch.cancel()
            }
        }

    /** The answer, once their history is the one here if the account is read now. */
    private suspend fun read(r: DexcomConnectResult): String? {
        if (r == DexcomConnectResult.Connected) logic.settled()
        return why(r)
    }

    private suspend fun waiting(
        r: DexcomConnectResult,
        id: String,
        name: String,
    ) {
        when (r) {
            DexcomConnectResult.Connected -> waits.value = null
            // whose it is can only be asked where there are readings of another account
            DexcomConnectResult.NoGlucose -> waits.value = Waits(id, name, glucose = false, other = state.data.first().held.isNotEmpty())
            DexcomConnectResult.Whose -> waits.value = Waits(id, name, glucose = true, other = true)
            else -> Unit
        }
    }

    /** *Try again*: the account that waits is read again, without a new sign-in; the one in use as soon as it may be. */
    private suspend fun again(): String? {
        val w = waits.value
        if (w != null) {
            val said = endsWithIt { source.recheck() }
            if (waits.value == w) waiting(said, w.id, w.name.orEmpty())
            return read(said)
        }
        val v = source.view.first()
        source.kick()
        return if (v.signInAgain) "refused" else null
    }

    /** The one that waits is read from now on, or forgotten ([id] null). */
    private suspend fun patient(
        id: String?,
        said: Boolean?,
        holds: () -> Boolean,
    ): String? {
        val w = waits.value
        if (id == null) {
            source.discard()
            waits.value = null
            return null
        }
        // of the one that is read nobody is asked: *someone else's* never passes for done when nothing was
        if (w?.id != id) return if (id == logic.source.data.first().dexcomShareAccount && said != false) null else "unknown"
        var taken: DexcomConnectResult? = null
        logic.asked {
            logic.whileItHolds(holds) {
                same = said
                try {
                    taken = source.accept(said == true)
                } finally {
                    same = null
                }
            }
        }
        // somebody else's history is here by now: it waits on, and the window asks anew
        val done = taken ?: return "changed"
        waits.value = null
        return why(done)
    }

    /** The account goes; the history stays, and whose it is. */
    private suspend fun signOut(): String? {
        waits.value = null
        if (reads()) logic.asked { source.signOut() } else source.signOut()
        return null
    }

    /**
     * The account as it is now: what it gives puts it back, whatever a sign-in did meanwhile. **What Dexcom counts is no part of it**: a
     * refusal and a lock stay, for they stay there too.
     */
    suspend fun asIs(): suspend () -> Unit {
        val was = logic.source.data.first().dexcomShareAccount
        val before = file.data.first()
        val who = saved()?.who()
        val secret = logic.secretAsIs(DexcomShareAccount.NAME)
        val histories = logic.historiesAsIs(SourceKind.DexcomShare)
        return {
            source.discard()
            waits.value = null
            val now = saved()
            // else the source may have put a newer session there
            if (now?.who() != who || now == null) {
                secret()
                putLock(now)
                account.load()
            }
            file.update {
                DexcomShareState(
                    held = before.held,
                    refusals = maxOf(it.refusals, before.refusals),
                    // a sign-in that Dexcom took ended the waits of the account before
                    tries = it.tries.takeIf { t -> t != DexcomTries() } ?: before.tries,
                    asked = it.asked ?: before.asked,
                )
            }
            val back: suspend () -> Unit = { logic.source.update { it.copy(dexcomShareAccount = was) } }
            if (!histories(back)) back()
            source.kick()
        }
    }

    /** What is kept of the account and of a lock, as [DexcomShareAccount] writes it; null = nothing, or it can't be read. */
    private suspend fun saved(): JsonObject? =
        try {
            secure.read(DexcomShareAccount.NAME)?.let { Json.parseToJsonElement(it.decodeToString()) as? JsonObject }
        } catch (e: SecretUnreadableException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

    /** Whose it is, as the source's record has it ([DexcomShareAccount.Result.identity]). */
    private fun JsonObject.identity() =
        (get(ACCOUNT) as? JsonObject)?.let { a -> listOf("region", "account").joinToString(":") { (a[it] as? JsonPrimitive)?.contentOrNull.orEmpty() } }

    /** The account without its session. */
    private fun JsonObject.who() = (get(ACCOUNT) as? JsonObject)?.let { a -> a - setOf("session", "sessionS") }

    /** The lock that [now] has, beside the account that is back; one that can't be read isn't written over. */
    private suspend fun putLock(now: JsonObject?) {
        val back = saved() ?: if (secure.exists(DexcomShareAccount.NAME)) return else JsonObject(emptyMap())
        val both = JsonObject(back - LOCK + listOfNotNull(now?.get(LOCK)?.let { LOCK to it }))
        when {
            both == back -> Unit
            both.isEmpty() -> secure.delete(DexcomShareAccount.NAME)
            else -> secure.write(DexcomShareAccount.NAME, both.toString().encodeToByteArray())
        }
    }

    companion object {
        private val KIND = SourceKind.DexcomShare.id
        private const val ACCOUNT = "account"
        private const val LOCK = "lock"

        /** The question is about it, and [act] answers. */
        fun isOf(m: Question): Boolean =
            KIND ==
                when (m) {
                    is SignIn -> m.kind
                    is Retry -> m.kind
                    is Patient -> m.kind
                    is SignOut -> m.kind
                    else -> null
                }

        /** Null = Dexcom took it: it is read, or it `waits`. */
        private fun why(r: DexcomConnectResult): String? =
            when (r) {
                DexcomConnectResult.Connected, DexcomConnectResult.NoGlucose, DexcomConnectResult.Whose -> null
                DexcomConnectResult.Refused -> "refused"
                DexcomConnectResult.Locked -> "locked"
                DexcomConnectResult.RateLimited -> "rateLimited"
                DexcomConnectResult.Unreachable -> "unreachable"
                DexcomConnectResult.Offline -> "offline"
                DexcomConnectResult.Stopped -> "stopped"
            }

        fun shown(
            v: DexcomShareView,
            saved: DexcomShareAccount.Saved?,
            reads: String,
            held: String,
            waits: Waits?,
        ) = SourceSetUp(
            kind = KIND,
            account = v.name.ifEmpty { null },
            state =
                when {
                    v.signedIn -> v.health.name.replaceFirstChar(Char::lowercase)
                    v.signInAgain -> "signedOut"
                    else -> null
                },
            last = v.newest?.epochSecond,
            reads = reads.ifEmpty { null },
            waits = waits,
            held = held.ifEmpty { null },
            trouble = "lost".takeIf { saved == DexcomShareAccount.Saved.Unreadable },
            region = v.region?.id,
            locked = v.locked?.let { (lock, until) -> Locked(lock.name, lock.region, until.epochSecond) },
        )
    }
}
