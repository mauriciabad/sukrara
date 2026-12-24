// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.integrations.nightscout.site.NsTreatmentSync.text
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Instant

/**
 * The person's site answers at [to] now ([NightscoutSource.moves]): kept until the pump's rows of the addresses before
 * ([from]; empty = nobody said whose the site is, so none follow) are under it too (#324).
 */
@Serializable
data class SiteMove(
    val from: List<String>,
    val to: String,
)

/**
 * So many of the last entries are remembered whatever the clock says. By the clock alone, one that is ahead for a moment makes
 * them all old, and what is forgotten then is gone for good.
 */
internal const val NEWEST_ENTRIES = 300

/** The deletion that left an entry of this phone's with the `modifiedAt` [u] (epoch ms). */
@Serializable
data class Deletion(
    /** The site it was deleted on; null = the person deleted it on this phone; [NOBODY_KNOWS]. */
    val site: String?,
    val u: Long,
) {
    companion object {
        /** From before Sukrara remembered whose a deletion is: it counts as a site's, whichever it was. */
        const val NOBODY_KNOWS = ""
    }
}

/** What an entry said at one time: kind, amount, time (epoch s) and note. */
@Serializable
data class EntryVersion(
    val k: TreatmentKind,
    val a: Double,
    val t: Long,
    val n: String,
)

/**
 * What the source remembers (typed state file `nightscout-source`): this install's name there and the treatment ledger. The
 * log itself is another store, and Android can end the app between any two writes: what a round will change is remembered
 * before it is changed ([NightscoutSource]'s `syncTreatments`).
 */
@Serializable
data class NsSourceState(
    /** The site the ledger is about (its root); another site starts a new one. */
    val site: String = "",
    /** This install's name on the site (`Sukrara-<6 hex>`): its treatments go up with it. */
    val device: String = "",
    val ledger: NsSyncLedger = NsSyncLedger(),
    /** The site refused a treatment write: the token can only read, Sukrara's treatments stay on the phone. */
    val readOnly: Boolean = false,
    /**
     * The automatic fill's memory (#299): the site it is about, settled days, the person's *Stop*, its back-off, and how
     * far the read-back of everything (the first one, or the person's *Bring back your history*) has got.
     */
    val fill: FillMemory = FillMemory(),
    /** The sensor the site last said started (its *Sensor Start* / *Sensor Change*); empty = none known. */
    val sensorId: String = "",
    val sensorStartS: Long = 0,
    /** When the sensor events were last asked for (epoch s). */
    val sensorCheckedS: Long = 0,
    /** The person's site moved here ([NightscoutSource.moves]) and hasn't been read yet: [arrive] comes first. */
    val moved: Boolean = false,
    /**
     * Entries that this address hasn't answered for since the site moved here: before the day of its first answer, by this phone's
     * clock. What is remembered of them is of the addresses before, so nothing goes by it until [arrive] settles them too.
     */
    val unsettled: Set<String> = emptySet(),
    /** A move not finished yet, null = none. */
    val move: SiteMove? = null,
    /** Entries of the address before that the site doesn't have: they stay here, neither sent nor deleted. */
    val kept: Set<String> = emptySet(),
    /** The document (`_id`) of each of the last entries, by the address that showed it ([saw]): how one tells a copy. */
    val documents: Map<String, Map<String, String>> = emptyMap(),
    /**
     * Who deleted each of this phone's entries: the person here, which goes to every address, or a site, which counts there only
     * ([knowing]). null = this version hasn't read a site yet.
     */
    val deletions: Map<String, Deletion>? = null,
    /** The versions of this phone's entries that went to a site or were seen on one: a copy made earlier has them. */
    val past: Map<String, List<EntryVersion>> = emptyMap(),
) {
    val sensorLife: NsSensor? get() =
        if (sensorId.isNotEmpty() &&
            sensorStartS > 0
        ) {
            NsSensor(sensorId, Instant.ofEpochSecond(sensorStartS))
        } else {
            null
        }

    /** Logged on this phone, not taken from a site. */
    fun isOwn(id: String): Boolean = id !in ledger.pulled && id !in kept

    /** The deletion that [t] is under (null = it isn't deleted, or nothing is remembered of it). */
    private fun deletion(t: Treatment): Deletion? = deletions?.get(t.id)?.takeIf { t.deleted && it.u == t.modifiedAt.toEpochMilli() }

    /** The person deleted [t], this phone's, here. After [knowing]: any other deletion is a site's, or never went anywhere. */
    private fun deletedHere(t: Treatment): Boolean = deletion(t).let { it != null && it.site == null }

    /**
     * Whose each deletion in [log] is, before anything goes by it. A site's is remembered before it is made here, so one that isn't
     * is the person's when the entry waits to go to the site or may have been there ([past]). Otherwise it was deleted before it
     * was ever sent, and no site has to know; or, at this version's first read, nobody can say: in doubt no site loses a dose
     * for it.
     *
     * [sites]: the entries that the log itself says came from a site. One that the ledger no longer has is still that site's:
     * it stays here ([kept]), and never goes up as this phone's.
     */
    fun knowing(
        log: Collection<Treatment>,
        sites: Set<String> = emptySet(),
    ): NsSourceState {
        val whose = deletions.orEmpty().toMutableMap()
        val pushed = ledger.pushed.toMutableMap()
        val keeps = kept + (sites - ledger.pulled)
        for (t in log) {
            if (!t.deleted || t.id in ledger.pulled || t.id in keeps) continue
            val known = deletion(t)
            val u = t.modifiedAt.toEpochMilli()
            when {
                // the app ended before it could take it out
                known != null -> {
                    if (known.site != null) pushed -= t.id
                }

                t.id in pushed || t.id in past -> {
                    whose[t.id] = Deletion(null, u)
                    pushed.putIfAbsent(t.id, 0)
                }

                deletions == null -> {
                    whose[t.id] = Deletion(Deletion.NOBODY_KNOWS, u)
                }
            }
        }
        return copy(ledger = ledger.copy(pushed = pushed), kept = keeps, deletions = whose)
    }

    /**
     * This phone's entries the site should have as they are and [site] doesn't show: deleted there, or given a time outside the
     * read. The source asks for each by its identifier, so that only a deleted one is deleted here. One with a later time is asked
     * for too while [arrive] has to settle it.
     */
    fun unseen(
        site: List<JsonObject>,
        log: Collection<Treatment>,
        day: ClosedRange<Instant>,
    ): List<String> {
        val there = site.mapNotNullTo(HashSet()) { it.text("identifier") }
        return log
            .filter { t ->
                val settles = moved || t.id in unsettled
                val asked = if (settles) t.at >= day.start else t.at in day
                asked && !t.deleted && t.id !in there && isOwn(t.id) &&
                    (ledger.pushed[t.id] ?: Long.MIN_VALUE) >= t.modifiedAt.toEpochMilli()
            }.map { it.id }
            .sorted()
    }

    /**
     * The first read ([site], its documents) of the address the person's site moved to. It may be the same database, a copy of it
     * (whole or in part, older, still being made), a new site, or by mistake another person's.
     *
     * What the person did on this phone goes there. What someone did on a site counts on that site. A dose is taken for deleted
     * there only when that is certain ([deletedThere]): in doubt it stays, since one too many can be seen and deleted, and one
     * missing can't.
     * - Another app's entry that it lacks, or has under this phone's name only ([NsTreatmentSync.isFrom]), stays here ([kept]).
     * - One of this phone's that it lacks goes up, also one that another site had deleted: not when it is that site's copy.
     * - One it has in a version this phone knows was replaced since: the newer one goes there. In any other version, or deleted
     *   on another site only: the site's counts ([plan]).
     * - One the person deleted here is deleted there, whether or not the read shows it: only when it is known that they did
     *   ([deletedHere]).
     *
     * It speaks for the entries from the [day]'s start on, later ones too (the read has no end), and for any that it shows. The
     * others are still what the address before had, and "it lacks them" would delete them here one day: with a clock that is
     * wrong now, today's. They stay [unsettled], and the same goes for each at the first read that speaks for it.
     *
     * Returns the state it leaves and the entries that are back here, still deleted in [log].
     */
    fun arrive(
        site: List<JsonObject>,
        log: Collection<Treatment>,
        day: ClosedRange<Instant>,
    ): Pair<NsSourceState, List<Treatment>> {
        val having = site.mapNotNullTo(HashSet()) { it.text("_id") }
        // what it has a document of, also one that says it's deleted or that no longer stands for it
        val named = site.flatMapTo(HashSet()) { NsTreatmentSync.names(it) }
        // another app's isn't there by a document that this phone's upload sent on: [plan] never takes one of those for another app's
        val theirs = site.filterNot { NsTreatmentSync.isFrom(it, device) }.flatMapTo(HashSet()) { NsTreatmentSync.names(it) }
        val shown = NsTreatmentSync.own(site, log.mapNotNullTo(HashSet()) { t -> t.id.takeIf(::isOwn) })
        val pulled = ledger.pulled.toMutableSet()
        val keeps = kept.toMutableSet()
        val pushed = ledger.pushed.toMutableMap()
        val back = ArrayList<Treatment>()
        // all that something is remembered of: by the log's own times nothing is left out here
        val noted = ledger.pulled + kept + ledger.pushed.keys + deletions.orEmpty().keys
        val open = if (moved) noted else unsettled intersect noted
        val left = open.toMutableSet()
        for (t in log) {
            if (!moved && t.id !in open) continue
            if (t.at < day.start && t.id !in named) continue
            left -= t.id
            val its = shown[t.id]
            val missing = t.id !in (if (isOwn(t.id)) named else theirs) && !deletedThere(t, having)
            if (!isOwn(t.id)) {
                if (missing) {
                    pulled -= t.id
                    keeps += t.id
                } else {
                    keeps -= t.id
                    pulled += t.id
                }
            } else if (deletedHere(t)) {
                pushed.putIfAbsent(t.id, 0)
            } else {
                val deletion = deletion(t)
                // deleted before it was ever sent
                if (t.deleted && deletion == null) continue
                val older = its != null && !NsTreatmentSync.same(t, its) && its.version() in past[t.id].orEmpty()
                val known = deletion != null && isCopy(having, deletion.site)
                if (!older && (!missing || known)) continue
                // this phone's goes there, also one that another site had deleted
                pushed -= t.id
                if (t.deleted) back += t
            }
        }
        return copy(moved = false, unsettled = left, ledger = NsSyncLedger(pulled, pushed), kept = keeps) to back
    }

    /**
     * Whether [t], which the address now read lacks, was there and someone deleted it: it is a gap. The address has ([having], its
     * documents) one of this phone's entries made before it and one made after it, each still the same document as at an address
     * read before. A database makes that id once, so both came from there, and what was made between them came too. Missing at
     * either end, it can be from before the copy's start or after its end. An address that was read before is no copy of a
     * later one: only what it had itself can be deleted there.
     *
     * Not one that reached the site minutes after its own time: a copy that goes by date may have passed it by.
     */
    private fun deletedThere(
        t: Treatment,
        having: Set<String>,
    ): Boolean {
        val lists = documents[site]?.let { listOf(it) } ?: documents.values
        return lists.any { had ->
            val made = had[t.id]?.let(::made)
            if (made == null || made - t.at.epochSecond > PASSED_BY_S) return@any false
            val copied = had.filter { (id, document) -> isOwn(id) && document in having }.values.mapNotNull(::made)
            copied.any { it < made } && copied.any { it > made }
        }
    }

    /**
     * Whether the address read now is [site], or has ([having], its documents) any that [site] had ([Deletion.NOBODY_KNOWS] = that
     * any address had): then it is a copy, not another person's.
     */
    private fun isCopy(
        having: Set<String>,
        site: String?,
    ): Boolean =
        site == this.site ||
            documents.any { (address, had) -> (site == Deletion.NOBODY_KNOWS || site == address) && had.values.any { it in having } }

    /**
     * What to change here and there after [site], a read of its documents of the [day] ([NsTreatmentSync.plan]). One of this phone's
     * that a site deleted, not the person here, and that this site has is back, as it is there.
     */
    fun plan(
        site: List<JsonObject>,
        log: Collection<Treatment>,
        day: ClosedRange<Instant>,
    ): SyncPlan {
        val plan = NsTreatmentSync.plan(day.start, day.endInclusive, site, log.filter { it.id !in kept }, ledger, device)
        val deleted = log.filter { isOwn(it.id) && deletion(it)?.site != null }.mapTo(HashSet()) { it.id }
        return plan.copy(upsert = plan.upsert + NsTreatmentSync.own(site, deleted).values)
    }

    /**
     * What this phone remembers once [plan] is done, and the versions of entries that go into the log for it, each with its time
     * there (after [now] and after the version it replaces, or the log refuses it). An entry the site deleted still counts as
     * sent: only once the log has the deletion does that go. The ledger keeps what [log] has.
     */
    fun applied(
        plan: SyncPlan,
        log: Map<String, Treatment>,
        now: Instant,
    ): Pair<NsSourceState, List<Treatment>> {
        if (plan.empty) return this to emptyList()
        val changed = LinkedHashMap<String, Treatment>()
        val pulled = ledger.pulled.toMutableSet()
        val keeps = kept.toMutableSet()
        val pushed = ledger.pushed.toMutableMap()
        val whose = deletions.orEmpty().toMutableMap()
        for (e in plan.upsert) {
            val had = log[e.id]
            if (had != null && isOwn(e.id)) {
                // ours, changed on the site or back from it: its version, known from now on (nothing to send back)
                val at = had.after(now)
                changed[e.id] = had.copy(kind = e.kind, amount = e.amount, at = e.at, note = e.note, modifiedAt = at, deleted = false)
                pushed[e.id] = at.toEpochMilli()
                continue
            }
            // kept from the address before and on this site after all: the site's again, once also when it has another id here
            // (the one given up stays a site's too, never this phone's to send)
            for (id in keeps.filter { k -> k == e.id || log[k]?.let { NsTreatmentSync.same(it, e) } == true }) {
                keeps -= id
                pulled += id
                log[id]?.let { changed[id] = it.copy(deleted = true, modifiedAt = it.after(now)) }
            }
            changed[e.id] =
                Treatment(
                    e.id,
                    e.kind,
                    e.amount,
                    e.at,
                    e.note,
                    modifiedAt = had?.after(now) ?: Instant.ofEpochMilli(now.toEpochMilli()),
                    origin = TreatmentOrigin.Phone,
                )
            pulled += e.id
        }
        for (id in plan.delete) {
            val had = log[id] ?: continue
            val at = had.after(now)
            changed[id] = had.copy(deleted = true, modifiedAt = at)
            if (isOwn(id)) whose[id] = Deletion(site, at.toEpochMilli())
        }
        val left = NsSyncLedger(pulled.filterTo(HashSet()) { it in log || it in changed }, pushed.filterKeys { it in log })
        val sent = plan.push.mapNotNull { id -> log[id]?.let { id to it.version() } }
        return copy(ledger = left, kept = keeps, deletions = whose, past = past.with(sent)) to changed.values.toList()
    }

    /**
     * [site]'s documents as this round read them: which one each entry of [log] has there, and what they say of this phone's. One
     * that the address had and lacks now counts as had only while it is deleted here: kept or sent again, it isn't deleted
     * there, and must not look so later. One from before the [day] is as the address last showed it: this read says nothing of it.
     *
     * That a day has passed may only be what a wrong clock says, so nothing is forgotten for that alone. Who deleted an entry,
     * and what a corrected one said before, stays as long as [log] has the entry: a deletion must hold at any later address. The
     * rest is of use for a day, and stays for the [NEWEST_ENTRIES] at least.
     */
    fun saw(
        site: List<JsonObject>,
        log: Map<String, Treatment>,
        day: ClosedRange<Instant>,
    ): NsSourceState {
        fun stays(t: Treatment) = t.deleted || t.at < day.start
        val has = documents[this.site].orEmpty().filterKeys { id -> log[id]?.let(::stays) == true }.toMutableMap()
        for (doc in site) {
            val id = doc.text("_id") ?: continue
            val own = doc.text("identifier")?.takeIf { it in log }
            if (own != null) has[own] = id else NsTreatmentSync.entriesOf(doc).forEach { has[it.id] = id }
        }
        val seen = NsTreatmentSync.own(site, log.keys.filterTo(HashSet(), ::isOwn)).map { (id, e) -> id to e.version() }
        val newest = log.values.sortedByDescending { it.last() }.take(NEWEST_ENTRIES)
        val recent = (newest + log.values.filter { it.last() >= day.start }).mapTo(HashSet()) { it.id }
        return copy(
            kept = kept.filterTo(HashSet()) { it in log },
            documents =
                (documents + (this.site to has))
                    .mapValues { (_, had) -> had.filterKeys { it in recent } }
                    .filterValues { it.isNotEmpty() },
            deletions = deletions?.filterKeys { it in log },
            past = past.with(seen).filter { (id, versions) -> id in recent || (versions.size > 1 && id in log) },
        )
    }

    companion object {
        /** A dose that took longer to reach its site can be missing from a copy that goes by date (s). */
        private const val PASSED_BY_S = 120L

        /** When the document [id] was made (epoch s): MongoDB starts an ObjectId with it. null for an id of another kind. */
        internal fun made(id: String): Long? = if (id.length == 24) id.take(8).toLongOrNull(16) else null

        /** When it was given or last changed, whichever is later. */
        private fun Treatment.last(): Instant = maxOf(at, modifiedAt)

        /** The time of the version that replaces this one: [now], or right after it when the clock was set back since. */
        internal fun Treatment.after(now: Instant): Instant = Instant.ofEpochMilli(maxOf(now.toEpochMilli(), modifiedAt.toEpochMilli() + 1))

        private fun Treatment.version() = EntryVersion(kind, amount, at.epochSecond, note)

        private fun Map<String, List<EntryVersion>>.with(versions: List<Pair<String, EntryVersion>>): Map<String, List<EntryVersion>> =
            this + versions.map { (id, v) -> id to (this[id].orEmpty() + v).distinct() }

        private fun SyncEntry.version() = EntryVersion(kind, amount, at.epochSecond, note)
    }
}
