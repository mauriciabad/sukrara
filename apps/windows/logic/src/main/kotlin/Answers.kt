// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSource
import app.mauri.sukrara.integrations.librelinkup.LluConnectResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.TimeZone

/**
 * The window's questions, one after the other; what the person does about an alert goes past all that wait ([behind]). One that asks a
 * network answers when it has: nothing else waits for it.
 */
class Answers(
    private val logic: Logic,
    private val send: (ToWindow) -> Unit,
    /** Sends what changed of the states: what a question did is told before its answer. */
    private val tell: suspend () -> Unit = {},
) {
    /** The sign-in of each source that is on its way or was the last thing done to its account, and what puts the account back. */
    private class SigningIn(
        val job: Job,
        val before: suspend () -> Unit,
    )

    private val signingIn = HashMap<String, SigningIn>()

    /** What may wait for a source, or for the end of a change of person, each in the order it came: the log's own, and the rest. */
    private val logs = Mutex()
    private val rest = Mutex()

    /** Whom [m] waits for; null = nobody: it is about the alerts, or what they go by, and nothing that was asked before holds it up. */
    private fun behind(m: Question): Mutex? =
        when (m) {
            is Mute, is Unmute, is RemindLess, is RemindAsUsual, is MuteAll, is UnmuteAll, is Seen, is Opened -> null
            is SetSettings, is Network, is Sleeps, is Awake, is ClockChanged, is Zone -> null
            is LogTreatment -> logs
            else -> rest
        }

    suspend fun answer(m: Question) {
        val order = behind(m) ?: return answerNow(m)
        // it stands in its line before the next question is read
        logic.scope.launch(start = CoroutineStart.UNDISPATCHED) { order.withLock { answerNow(m) } }
    }

    /** One that fails is answered so: a password that can't be read, a full disk… never end the process, or nobody could sign in again. */
    private suspend fun answerNow(m: Question) =
        try {
            take(m)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logic.log("window", "${m.javaClass.simpleName} failed: ${e.javaClass.simpleName}")
            send(Failed(m.q, "error"))
        }

    /** Whose account [m] signs in to; null = it doesn't, or there is no such account. */
    private fun signsIn(m: Question): String? =
        when {
            MiniMed.isOf(m) -> SourceKind.MiniMed.id.takeIf { m is SignIn || m is SignInPage }
            m is SignIn && (m.kind == SourceKind.LibreLinkUp.id || EasyViewAccount.isOf(m) || DexcomAccount.isOf(m)) -> m.kind
            else -> null
        }

    private suspend fun take(m: Question) {
        val signsIn = signsIn(m)
        if (signsIn != null) {
            // a second try takes the place of the first, whose account before is still the one to go back to
            val was = signingIn.remove(signsIn)?.takeIf { it.job.isActive }
            was?.job?.cancelAndJoin()
            val before =
                was?.before ?: when (signsIn) {
                    SourceKind.MiniMed.id -> logic.miniMed.asIs()
                    SourceKind.DexcomShare.id -> logic.dexcomAccount.asIs()
                    EasyViewAccount.KIND -> logic.easyView.asIs()
                    else -> logic.libreLinkUpAsIs()
                }
            was?.before?.invoke()
            signingIn[signsIn] = SigningIn(logic.scope.launch { answered(m) }, before)
            return
        }
        if (m is CancelSignIn) {
            signingIn.remove(m.kind)?.let {
                it.job.cancelAndJoin()
                it.before()
            }
            tell()
            return send(Ok(m.q))
        }
        // what the person does with the account next stands on the sign-in: there is no way back behind it
        if (m is Choose || m is Patient || m is SignOut || m is Retry || m is PumpIs) signingIn.values.removeAll { !it.job.isActive }
        val slow = m is SignIn || m is Retry || m is Awake || m is DeleteKept || m is Invite || m is Stored || m is SignOut && MiniMed.isOf(m)
        if (slow || OnThisNetwork.takesTime(m) || Sites.isOf(m)) logic.scope.launch { answered(m) } else answered(m)
    }

    private suspend fun answered(m: Question) {
        var says: JsonObject? = null
        val refused =
            try {
                act(m) { says = it }
            } catch (e: CancellationException) {
                send(Failed(m.q, "cancelled"))
                throw e
            } catch (e: Exception) {
                logic.log("window", "${m.javaClass.simpleName} failed: ${e.javaClass.simpleName}")
                "error"
            }
        tell()
        send(if (refused == null) Ok(m.q, says) else Failed(m.q, refused))
    }

    /** Null = done, else why not. */
    @Suppress("CyclomaticComplexMethod")
    private suspend fun act(m: Question, says: (JsonObject?) -> Unit): String? {
        if (answersAnother(m)) return "changed"
        if (OnThisNetwork.isOf(m)) return OnThisNetwork.act(m, logic) { !answersAnother(m) }
        inputOf(m, logic.moment.clock.now().epochSecond)?.let { input ->
            logic.log("alerts", "the person: ${m.javaClass.simpleName}")
            logic.alerts.process(input)
            return null
        }
        if (MiniMed.isOf(m)) return logic.miniMed.answer(m, says)
        if (EasyViewAccount.isOf(m)) return logic.easyView.answer(m)
        if (Sites.isOf(m)) return logic.sites.act(m) { !answersAnother(m) }
        if (DexcomAccount.isOf(m)) return logic.dexcomAccount.act(m) { !answersAnother(m) }
        when (m) {
            is PumpIs -> return logic.overThis(null) { logic.pumpWhose.answer(m.asked, m.same) }

            is Seen -> logic.seen(m.slot, m.id)

            is Opened -> logic.alerts.acknowledge()

            is SetSettings -> logic.given.put(m.settings)

            is SignIn -> return libreLinkUp(m.kind) { connect(m.account.orEmpty(), m.password.orEmpty()).problem().also { logic.settled() } }

            is Retry -> {
                if (m.kind != SourceKind.Sukrara.id) return libreLinkUp(m.kind) { recheck().problem().also { logic.settled() } }
                logic.follower.engine.reconnectNow()
                logic.radio.again()
            }

            is Patient -> {
                val id = m.id ?: return libreLinkUp(m.kind) { keepPerson().let { null } }
                return libreLinkUp(m.kind) { logic.readPatient(id, m.same).let { null } }
            }

            is SignOut -> return libreLinkUp(m.kind) { signOut().also { logic.people.update { it.changed() } }.let { null } }

            is Network -> logic.network.set(m.online, m.again)

            // everything is saved with each input: only its turn is waited for
            is Sleeps -> logic.alerts.refreshUi()

            is Choose -> {
                val kind = OnThisNetwork.kindOf(m.kind)?.takeIf { it in Logic.KINDS } ?: return "unknown"
                val next = SourceSpec(Person.of(m.person) ?: return "unknown", kind)
                logic.choose(next, m.same)
            }

            is Invite -> {
                val (found, why) = logic.following.look(m.link)
                says(found?.let { Wire.encodeToJsonElement(InviteSays.serializer(), it).jsonObject })
                return why
            }

            is Join -> return logic.following.join(logic.called(m.name, m.avatar), m.same)

            is SearchNearby -> logic.pairing.search(m.on)

            is JoinNearby -> {
                val offer = logic.pairing.offer(m.id) ?: return "noInvite"
                return logic.following.joinNearby(offer, logic.called(m.name, m.avatar), m.same)
            }

            is SameCode -> return logic.following.sameCode(m.code, m.same)

            is CancelJoin -> return logic.following.cancel()

            is LeaveThem -> return logic.following.leave(m.keep)

            is ProfileIs -> logic.follower.engine.changeMe(logic.called(m.name, m.avatar))

            is DeleteKept -> return if (logic.deleteKept(m.id)) null else "unknown"

            // the sources are asked first, then the rules look
            is Awake -> {
                logic.network.set(m.online)
                withTimeoutOrNull(ASK_MS) { logic.wakes.rang() }
                lookAgain()
            }

            // the rules at once; what waits by the clock goes on by itself
            is ClockChanged -> {
                lookAgain()
                logic.scope.launch { logic.wakes.rang() }
                logic.scope.launch { logic.miniMed.clockSet() }
            }

            is LogTreatment -> return logic.logbook.take(m.entry, m.history)

            // never two persons' readings in one file: the history stays while a piece of it is read
            is Stored -> {
                return logic.overThis(m.history) {
                    says(Wire.encodeToJsonElement(StoredReadings.serializer(), logic.stored(m.since)).jsonObject)
                    null
                }
            }

            is Zone -> {
                TimeZone.setDefault(TimeZone.getTimeZone(m.id))
                lookAgain()
            }

            // a source that doesn't do this, or what is answered before the others ([Main]). No `else`: a question that nobody answers
            // doesn't compile
            is Again, is BringBack, is CancelSignIn, is Ends, is Given, is LookFor, is Mute, is MuteAll, is Quit, is RemindAsUsual,
            is RemindLess, is SignInPage, is Site, is Time, is Unmute, is UnmuteAll,
            -> return "unknown"
        }
        return null
    }

    /** The person answered about readings that have given way to others since. */
    private fun answersAnother(m: Question): Boolean {
        val about =
            when (m) {
                is Choose -> m.history
                is Patient -> m.history
                is Site -> m.history
                is Join -> m.history
                is JoinNearby -> m.history
                else -> return false
            }
        return !logic.isHere(about)
    }

    private suspend fun lookAgain() {
        logic.hub.onClockChanged()
        logic.loop.look(force = true)
    }

    private suspend fun libreLinkUp(
        kind: String,
        block: suspend LibreLinkUpSource.() -> String?,
    ): String? = if (kind == SourceKind.LibreLinkUp.id) logic.libreLinkUp.block() else "unknown"

    private fun LluConnectResult.problem(): String? =
        when (this) {
            is LluConnectResult.Connected -> null
            LluConnectResult.BadCredentials -> "refused"
            else -> toString().replaceFirstChar(Char::lowercase)
        }

    companion object {
        /** How long a source has to answer after a wake before the rules look all the same. */
        private const val ASK_MS = 20_000L

        /** What the person does about the alerts, as the rules take it. */
        fun inputOf(
            m: Question,
            now: Long,
        ): AlertInput? {
            fun kind(side: String) = requireNotNull(AlertKind.fromWire(side)) { "no side" }
            return when (m) {
                is Mute -> AlertInput.Mute(kind(m.side), m.minutes)
                is Unmute -> AlertInput.Unmute(kind(m.side))
                is RemindLess -> AlertInput.RemindLess(kind(m.side))
                is RemindAsUsual -> AlertInput.RemindAsUsual(kind(m.side))
                // one that is over already changes nothing (the rules check it)
                is MuteAll -> AlertInput.MuteAll(m.until ?: Rules.NEVER)
                is UnmuteAll -> AlertInput.UnmuteAll
                else -> null
            }
        }
    }
}
