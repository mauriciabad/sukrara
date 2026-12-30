// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import java.time.Instant
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.protocol.Wire as Protocol
import app.mauri.sukrara.protocol.event.Avatar
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.invite.Invite as FoundInvite
import app.mauri.sukrara.share.FollowerModule
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.follower.NearbyOffer
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A follow that was asked for ([Histories]' index keeps it, so a restart in between changes nothing). [same] = what the person said
 * of whose history was here then ([history]); null = nobody was asked, or it changed since. [person] and [kind]: the source that goes
 * on until somebody is followed. [done]: they are.
 */
@Serializable
data class AskedFollow(
    val same: Boolean? = null,
    val history: String,
    val person: String? = null,
    val kind: String? = null,
    val done: Boolean = false,
    /** What came through a link was in the history before this one: a leave can't tell the two apart. */
    val mixed: Boolean = false,
)

/** What the follower's engine stores: nothing while its wearer isn't the source ([open]), for what is here is of somebody else then. */
class TheirReadings(private val to: ReadingsRepository) : ReadingsRepository by to {
    // a person change opens another history (Histories): nothing is deleted for a join or a leave
    override suspend fun deleteAll(before: Instant?) = 0
}

class TheirTreatments(private val to: TreatmentsRepository, private val open: () -> Boolean) : TreatmentsRepository by to {
    override suspend fun deleteAll(before: Instant?) = Unit

    /** Refused as by a full disk: the engine doesn't count it as heard, and takes it when it comes again. */
    private fun refuse() {
        if (!open()) throw IOException("nobody is followed yet")
    }

    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean = refuse().let { to.upsertIfNewer(record) }

    override suspend fun replace(record: TreatmentRecord) = refuse().let { to.replace(record) }
}

/**
 * Following from this PC (docs/67 "The source while a follow waits"): **the source in use goes on, with its alerts, until somebody is
 * followed**; then everything changes at once ([become]). One coroutine runs the link while it waits, the source's loop once it is the
 * source, never both.
 */
class Following(
    private val module: () -> FollowerModule,
    private val data: DataModule,
    private val people: Histories,
    private val source: suspend () -> SourceSpec?,
    private val scope: CoroutineScope,
    /** Makes [SourceSpec.TheirSukrara] the source, over the history of whom [same] says. */
    private val become: suspend (same: Boolean?) -> Unit,
    /** The followed Sukrara is chosen, who isn't followed yet: nothing was. */
    private val chosen: suspend () -> Unit,
    /** The source of before and its history again; null = nothing is chosen, and what is here stays. */
    private val giveBack: suspend (AskedFollow?) -> Unit,
    /** As [giveBack] with null, at the start: nothing reads yet, and nothing is waited for. */
    private val nothingChosen: suspend () -> Unit,
) {
    private val engine get() = module().engine

    /** Who is followed, once the link is free for the source's loop; null = nobody. */
    val whom = MutableStateFlow<Whom?>(null)

    private val turn = Mutex()

    /** The follow as it shows: one that was allowed waits on until its wearer is the source. */
    val state: Flow<FollowState> by lazy {
        combine(engine.state, people.data) { f, i ->
            val waits = i.follow?.done == false
            if (waits && f is FollowState.Following && f.status == FollowStatus.Active) f.copy(status = FollowStatus.Requested) else f
        }.distinctUntilChanged()
    }

    /** Nothing comes of this follow any more: declined, its invite used or expired, or she stopped sharing. */
    val ended: Flow<Boolean> by lazy { engine.state.map { phase(it) == Phase.Ended || status(it) == FollowStatus.Revoked }.distinctUntilChanged() }

    private fun status(f: FollowState) = (f as? FollowState.Following)?.status

    private enum class Phase { None, Waits, Ended, Follows }

    private fun phase(f: FollowState): Phase =
        when (status(f)) {
            FollowStatus.New, FollowStatus.Requested -> Phase.Waits
            FollowStatus.Active, FollowStatus.Revoked -> Phase.Follows
            FollowStatus.Declined, FollowStatus.InviteUsed, FollowStatus.Expired -> Phase.Ended
            // keys that can't be read now: the source goes on trying
            null -> if (f is FollowState.Unreadable) Phase.Follows else Phase.None
        }

    /** Somebody is followed or asked, or it can't be told now: nobody else is asked. */
    private fun taken(f: FollowState) =
        f is FollowState.Loading || f is FollowState.Unreadable || phase(f) == Phase.Waits || (f as? FollowState.Following)?.status == FollowStatus.Active

    val free: Flow<Boolean> by lazy { engine.state.map { !taken(it) }.distinctUntilChanged() }

    fun start() {
        scope.keep("link", vital = true) {
            engine.state.map { f -> phase(f) to whomOf(f) }
                .distinctUntilChanged { a, b -> a.first == b.first && a.second.id == b.second.id }
                .collectLatest { (phase, w) ->
                    if (phase != Phase.Follows) whom.value = null
                    when (phase) {
                        // no reading of theirs goes anywhere yet
                        Phase.Waits -> engine.readings.collect { _: List<Reading> -> }

                        Phase.Follows -> follows(w)

                        else -> Unit
                    }
                }
        }
    }

    /** Without an id while the keys can't be read. */
    private fun whomOf(f: FollowState) = (f as? FollowState.Following).let { Whom(SourceKind.Sukrara, it?.identity.orEmpty(), it?.wearer?.name) }

    private suspend fun follows(w: Whom) {
        whom.value = w
        val asked = people.now().follow?.takeIf { !it.done } ?: return
        turn.withLock {
            // taken back meanwhile
            if (people.now().follow != asked) return
            become(asked.same)
            people.update { i -> i.copy(follow = i.follow?.copy(done = true)) }
        }
    }

    // region asking

    private var looking: Deferred<InviteLookup>? = null
    private var found: FoundInvite? = null

    /** Reads the invite behind [link]; a new look ends the one before. */
    suspend fun look(link: String): Pair<InviteSays?, String?> {
        stopLooking()
        val job = scope.async { engine.lookUp(link) }
        looking = job
        return when (val r = job.await()) {
            is InviteLookup.Found -> {
                found = r.invite
                InviteSays(r.invite.profile?.name, SCOPE_UNKNOWN, r.invite.expiry, Protocol.V, r.invite.profile?.avatar?.json) to null
            }

            is InviteLookup.Failed -> null to why(r.result)
        }
    }

    private suspend fun stopLooking() {
        looking?.cancelAndJoin()
        looking = null
        found = null
    }

    suspend fun join(me: Profile, same: Boolean?): String? {
        val invite = found ?: return "noInvite"
        return asks(same) { engine.join(invite, me).also { if (it == JoinResult.Joined) found = null } }
    }

    /** Asks whoever's phone nearby made [offer]. */
    suspend fun joinNearby(offer: NearbyOffer, me: Profile, same: Boolean?): String? = asks(same) { engine.joinNearby(offer, me) }

    private suspend fun asks(same: Boolean?, join: suspend () -> JoinResult): String? =
        turn.withLock {
            if (taken(engine.state.first { it != FollowState.Loading })) return@withLock "following"
            // who was followed before is left altogether first: beside the next one nobody could tell what is whose
            left()
            val i = people.now()
            val spec = source()
            // written first: a yes that comes at once finds what was said
            val ask = AskedFollow(same, i.now, spec?.person?.id, spec?.kind?.id)
            people.update { it.copy(follow = ask) }
            val r = join()
            if (r != JoinResult.Joined) {
                people.update { it.copy(follow = i.follow) }
                return@withLock why(r)
            }
            // with nothing chosen nobody goes without glucose for it
            if (spec == null) chosen()
            null
        }

    /**
     * Whether the wearer's phone shows [code] too, the one the person saw here. If not, the join ends as if it had never been, and nobody is
     * told: the phone that answered isn't the wearer's.
     */
    suspend fun sameCode(code: String, same: Boolean): String? =
        turn.withLock {
            val now = (engine.state.value as? FollowState.Following)?.pairing
            if (now == null || now.code != code) return@withLock "changed"
            if (same) return@withLock if (now.confirmed || engine.confirmNearby(same = true)) null else "changed"
            if (!engine.unfollow(keepHistory = true, tell = false)) return@withLock "key"
            neverAsked()
            null
        }

    /** Nobody is followed after it. An answer of theirs that crosses it is told as a leave, and what was read before is read again. */
    suspend fun cancel(): String? {
        stopLooking()
        return turn.withLock {
            val now = phase(engine.state.first { it != FollowState.Loading })
            if (now == Phase.None) return@withLock null
            if (!engine.unfollow(keepHistory = true)) return@withLock "key"
            neverAsked()
            null
        }
    }

    /** What was read before the follow that has just ended is read again, if it isn't still. */
    private suspend fun neverAsked() {
        val asked = people.now().follow
        people.update { it.copy(follow = null) }
        // it had become the source on its way
        if (asked?.done == true || (asked != null && asked.kind == null)) giveBack(asked)
    }

    // endregion

    /**
     * Stops following; without [keep] what the link brought goes, unless it can't be told from what was here before. It is noted first and struck
     * out last: a look over the whole log may be the first to meet damage, which ends the process, and a PC goes off when it likes. The next start
     * does the rest ([goOnLeaving]).
     */
    suspend fun leave(keep: Boolean): String? =
        turn.withLock {
            people.leaves(keep)
            if (!engine.unfollow(keepHistory = true)) {
                people.leaves(null)
                return@withLock "key"
            }
            whom.first { it == null }
            if (source()?.kind == SourceKind.Sukrara) giveBack(null)
            left()
            null
        }

    /**
     * The rest of a [leave] that the process before ended on. Somebody is followed still: it had not begun, and whoever asked for it sees that.
     * Keys that can't be read now say neither, and are waited for.
     */
    suspend fun goOnLeaving() {
        engine.state.first { it !is FollowState.Loading && it !is FollowState.Unreadable }
        turn.withLock {
            when {
                people.now().current.leaving == null -> Unit

                engine.state.value is FollowState.Following -> people.leaves(null)

                else -> {
                    if (source()?.kind == SourceKind.Sukrara) nothingChosen()
                    left()
                }
            }
        }
    }

    /** Nobody is followed any more: what is here of them becomes what [History.leaving] says, and that is done then. */
    private suspend fun left() {
        val i = people.now()
        val keep = i.current.leaving ?: return
        val theirs = i.current.people.any { it.startsWith("${SourceKind.Sukrara.id}:") }
        if (!keep && theirs && i.follow?.mixed != true) {
            data.deleteReceived()
            data.pumpStore.delete(SourceKind.Sukrara.id)
            keepLog()
        } else {
            // what is still to come back out of a damaged history comes back the same way
            data.linkLeft { keepLog() }
        }
        people.update { it.copy(follow = null).with(it.current.copy(leaving = null)) }
    }

    /**
     * What stays of their log is read-only from here on and goes nowhere, and what this PC added and nobody took is its own, as on
     * Android (`AppLink.keepHistory`). What was logged here beside another source stays as it was.
     */
    private suspend fun keepLog() {
        for (r in data.treatments.changedSince(Instant.EPOCH)) {
            val kept =
                when {
                    r.creator == null && r.via == null || r.imported || r.fromSite || r.fromLink || r.fromPump -> continue
                    r.delivery == TreatmentDelivery.Pending || r.delivery == TreatmentDelivery.Failed ->
                        r.copy(creator = null, author = null, via = null, delivery = TreatmentDelivery.Local)
                    else -> r.copy(via = TreatmentRecord.FROM_LINK)
                }
            data.treatments.replace(kept)
        }
    }

    private fun why(r: JoinResult): String =
        when (r) {
            JoinResult.Joined -> error("joined")
            JoinResult.InvalidLink -> "notAnInvite"
            JoinResult.NotFound -> "notFound"
            JoinResult.Offline -> "offline"
            JoinResult.Expired -> "expired"
            JoinResult.WrongWearer -> "mismatch"
            JoinResult.AlreadyFollowing -> "following"
            JoinResult.KeyStoreFailed -> "key"
            JoinResult.CodesDiffered -> "cancelled"
            JoinResult.UpdateToJoin -> "updateThis"
            JoinResult.InviterUpdates -> "updateWearer"
        }

    companion object {
        /** An invite doesn't say what it lets a follower do: the wearer decides as they allow it. */
        const val SCOPE_UNKNOWN = "read"

        fun profile(name: String, avatar: JsonObject?) = Profile(name.trim().take(Profile.MAX_NAME), avatar?.let(Avatar::of))
    }
}
