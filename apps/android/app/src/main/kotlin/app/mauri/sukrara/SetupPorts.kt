// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.sharing.HistoryLoss
import app.mauri.sukrara.feature.sharing.SourcePort
import app.mauri.sukrara.feature.sharing.setup.AlertSettingsAccess
import app.mauri.sukrara.monitor.alerts.AlertStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Setup's [SourcePort] on the app's `source` store (the hub and the alert runtime read the same one). A change of whose
 * glucose never mixes two people: every reading and treatment (the previous person's) is deleted. A source change for
 * the same person keeps them as one continuous history: the fence goes at the last reading kept ([setFence],
 * contracts/sources/link.json `fence`), so the new source's backfill fills gaps behind it and never replaces what the
 * previous source read (docs/44 Appendix G finding 5); after it, the rank rule keeps one reading per measurement. The person is
 * compared with what the phone runs on ([running]: an install updated from before the question has history of that
 * person). Setup asks [loss] first and confirms with the person before deleting anything (#125). The other person's
 * Nightscout site and LibreLinkUp pick go too ([SourceRecord.forAnotherPerson]).
 *
 * **A change of whose glucose is one write, then the rest of it** (#402): the write says the new source and that the person before
 * still has to go ([SourceRecord.leaves]). From it until all of theirs is gone nothing leaves this phone ([SourceRecord.settled]);
 * the new glucose is read, shown and rings meanwhile. What fails (a full phone) is tried again until it works, and a change that
 * Android cut goes on at the next start ([goOn]).
 */
class AppSources(
    private val store: StateStore<SourceRecord>,
    override val running: Flow<SourceSpec?>,
    private val readings: ReadingsRepository,
    private val treatments: TreatmentsRepository,
    /**
     * After a change of whose glucose, with the record before it: the sources let go of what was the other person's
     * (the site to confirm, LibreLinkUp's name).
     */
    private val anotherPerson: suspend (before: SourceRecord, spec: SourceSpec) -> Unit = { _, _ -> },
    /**
     * Before the history of the person read until now is deleted: what could still add to it stops (an import, a call under
     * way), and the sign-ins that stay wait until the person says whose they are, except the source that reads the new
     * person already.
     */
    private val leaving: suspend (except: SourceKind?) -> Unit = {},
    /** The person before is gone from here: no alarm counts from what they left. */
    private val left: suspend () -> Unit = {},
    /** The kept history's fence (`history.json`): the last kept reading, null = none (the history went). */
    private val setFence: suspend (Instant?) -> Unit = {},
    /** The pump's history of the person before goes. */
    private val forgetPump: suspend () -> Unit = {},
    /** The stores are empty of the person before: waits until what holds readings in memory has read them again. */
    private val reread: suspend () -> Unit = {},
    /** The change is over, some time after it was made: what was asked for meanwhile may have gone with the history. */
    private val late: suspend () -> Unit = {},
    private val clock: Clock = SystemClock,
    /** Where a change that couldn't be finished goes on; null = whoever made it hears why. */
    private val scope: CoroutineScope? = null,
) : SourcePort {
    override val stored: Flow<SourceSpec?> = store.data.map { it.spec }

    /**
     * Whose the history is: what the phone runs on, else the person a left link kept it for (*Stop following* alone
     * keeps whose glucose in the record, with no source).
     */
    private suspend fun personBefore(): Person? = running.first()?.person ?: Person.of(store.data.first().person)

    override suspend fun loss(spec: SourceSpec): HistoryLoss? {
        val before = personBefore() ?: return null
        if (before == spec.person) return null
        return held()
    }

    override suspend fun held(): HistoryLoss? = HistoryLoss.of(readings.span(), treatments.span())

    /** One change at a time. */
    private val changing = Mutex()

    /** How many parts of the change are done, since it was made or since this start ([finish]): none is done twice. */
    private var done = 0
    private var again: Job? = null

    /** A change begun is never left half-way because its screen closed. */
    private suspend fun change(make: suspend () -> Unit) = changing.withLock { withContext(NonCancellable) { make() } }

    // connected before it replaces the source: the new person's already. Any other source's sign-in is checked on its own step
    override suspend fun leavePerson(next: SourceKind?) = another(next.takeIf { it?.connectsFirst == true })

    /** Another person's glucose from now on, the source stays: theirs starts clean. [kind] reads them already: its sign-in stays. */
    suspend fun another(kind: SourceKind?) =
        change {
            val at = moment()
            store.update { it.forAnotherPerson(kind).leaves(kind, at) }
            finishNow()
        }

    override suspend fun set(
        spec: SourceSpec,
        same: Boolean,
    ) = change {
        val before = running.first()
        val person = personBefore()
        val was = store.data.first()
        if (person != null && person != spec.person) {
            val at = moment()
            store.update { it.with(spec, same).forAnotherPerson().leaves(except = null, at) }
            finishNow()
            anotherPerson(was, spec)
        } else {
            store.update { it.with(spec, same) }
            if (before != null && before.kind != spec.kind) setFence(readings.latest().first()?.t)
        }
    }

    /** Now, or just after the newest reading: every one stored is from before it, also on a phone whose clock is behind. */
    private suspend fun moment(): Instant {
        val now = clock.now()
        val next =
            runCatching {
                readings
                    .latest()
                    .first()
                    ?.t
                    ?.plusMillis(1)
            }.getOrNull()
        return if (next != null && next > now) next else now
    }

    /** The rest of a change that a full phone or the end of the app cut, if there is one. */
    suspend fun goOn() = change { finishOrLater(first = false) }

    private suspend fun finishNow() {
        done = 0
        finishOrLater(first = true)
    }

    /**
     * Whatever [finish] fails with is tried again, or nothing would leave this phone until the next start. A cancellation too: nobody
     * can cancel a [change], so it comes from inside (a database closed under a query, a timeout).
     */
    @Suppress("TooGenericExceptionCaught") // no memory left, too
    private suspend fun finishOrLater(first: Boolean) {
        try {
            finish(first)
        } catch (e: Throwable) {
            val scope = scope ?: throw e
            Survived.report(UNFINISHED, e)
            // only the history is left: the new person's alerts don't wait for it
            if (done > 0) runCatching { letGo() }
            // one that still waits for its turn starts over; one that just ended would try nothing more
            again?.cancel()
            again =
                scope.keep(UNFINISHED, first = AGAIN, most = AGAIN_MOST) {
                    delay(AGAIN)
                    change {
                        val waits = !store.data.first().settled
                        finish(first = false)
                        if (waits) late()
                    }
                }
        }
    }

    /**
     * What is left of the change, in order. [first] = right after it was made: everything stored goes. Later, what the new person
     * has read and logged since then stays.
     */
    private suspend fun finish(first: Boolean) {
        val r = store.data.first()
        if (r.settled) return
        val before = Instant.ofEpochMilli(r.leftAt).takeUnless { first }
        val parts =
            listOf<suspend () -> Unit>(
                { if (r.leaving != null) leaving(SourceKind.of(r.leaving)) },
                { forgetPump() },
                { treatments.deleteAll(before) },
                { readings.deleteAll(before) },
                { setFence(null) },
            )
        while (done < parts.size) {
            parts[done]()
            done++
        }
        letGo()
        reread()
        store.update { it.copy(leftAt = 0) }
    }

    /** Once per change: its sign-ins let go, no alarm counts from the person before any more. */
    private suspend fun letGo() {
        if (store.data.first().leaving == null) return
        left()
        store.update { it.copy(leaving = null) }
    }

    private companion object {
        const val UNFINISHED = "history of the person before"

        /** Tried again after this, then slower: each try writes, on a phone that may be full. */
        val AGAIN = 5.seconds
        val AGAIN_MOST = 2.minutes
    }
}

/** Setup's alert step on the alert runtime's own settings store: confirmed values are what it checks. */
class AppAlertSettings(private val store: AlertStateStore) : AlertSettingsAccess {
    override val settings: Flow<AlertSettings> = store.settings

    override suspend fun save(settings: AlertSettings) = store.setSettings(settings)
}
