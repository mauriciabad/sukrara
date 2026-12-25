// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.sharing.HistoryLoss
import app.mauri.sukrara.feature.sharing.SourcePort
import app.mauri.sukrara.feature.sharing.setup.AlertSettingsAccess
import app.mauri.sukrara.monitor.alerts.AlertStateStore
import app.mauri.sukrara.share.follower.AskedBeside
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * Setup's [SourcePort] on the app's `source` store (the hub and the alert runtime read the same one). A change of whose
 * glucose never mixes two people: every reading and treatment (the previous person's) is deleted. A source change for
 * the same person keeps them as one continuous history: the fence goes at the last reading kept ([setFence],
 * contracts/sources/link.json `fence`), so the new source's backfill fills gaps behind it and never replaces what the
 * previous source read (docs/44 Appendix G finding 5); after it, the rank rule keeps one reading per measurement. The person is
 * compared with what the phone runs on ([running]: an install updated from before the question has history of that
 * person). Setup asks [loss] first and confirms with the person before deleting anything (#125). The other person's
 * Nightscout site and LibreLinkUp pick go too ([SourceRecord.forAnotherPerson]).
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
    /** The history on this phone is gone: the pump's goes too. */
    private val left: suspend () -> Unit = {},
    /** The kept history's fence (`history.json`): the last kept reading, null = none (the history went). */
    private val setFence: suspend (Instant?) -> Unit = {},
) : SourcePort {
    override val stored: Flow<SourceSpec?> = store.data.map { it.spec }

    /** *Stop following* alone keeps whose glucose in the record, with no source. */
    override suspend fun person(): Person? = running.first()?.person ?: Person.of(store.data.first().person)

    override suspend fun loss(spec: SourceSpec): HistoryLoss? {
        val before = person() ?: return null
        if (before == spec.person) return null
        return held()
    }

    override suspend fun held(): HistoryLoss? = HistoryLoss.of(readings.span(), treatments.span())

    /** One change at a time: a follow that is allowed makes its own, whatever is on the screen. */
    private val changing = Mutex()

    override suspend fun leavePerson(next: SourceKind?) =
        changing.withLock {
            // connected before it replaces the source: the new person's already. Any other source's sign-in is checked on its own
            // step
            val except = next.takeIf { it?.connectsFirst == true }
            store.update { it.forAnotherPerson(except).copy(leaving = except?.id.orEmpty()) }
            delete(except)
        }

    private suspend fun delete(except: SourceKind? = null) {
        leaving(except)
        readings.deleteAll()
        treatments.deleteAll()
        setFence(null)
        left()
        store.update { it.copy(leaving = null) }
    }

    override suspend fun finish() = changing.withLock { finishChange() }

    private suspend fun finishChange() {
        val except = store.data.first().leaving ?: return
        delete(SourceKind.of(except))
    }

    override suspend fun set(
        spec: SourceSpec,
        same: Boolean,
    ) = changing.withLock {
        val before = person()
        change(spec, same, another = before != null && before != spec.person)
    }

    override suspend fun shown(): String {
        store.update { it.named() }
        return store.data.first().shown
    }

    override suspend fun made(asked: AskedBeside): Boolean = madeOf(asked, store.data.first())

    /** Whoever shows here now came with the link: the source was already a link when [asked] was asked, while they showed. */
    private fun madeOf(
        asked: AskedBeside,
        now: SourceRecord,
    ) = now.spec?.stream == true && now.shown != asked.shown

    override suspend fun follow(asked: AskedBeside) =
        changing.withLock {
            val now = store.data.first()
            val spec = SourceSpec(Person.of(asked.person) ?: Person.Theirs, SourceKind.Sukrara)
            if (madeOf(asked, now)) {
                // Android cut the change after its write, or the person picked the link meanwhile: the rest of it
                finishChange()
            } else {
                val same = asked.keeps(now.shown) && person() == spec.person
                change(spec, same, another = !same)
            }
        }

    /**
     * THE change of source: one write says the new source and, with [another] person's glucose, that the history here still has to
     * go. Before it the old source is what this phone reads, after it the new one, wherever it is cut.
     */
    private suspend fun change(
        spec: SourceSpec,
        same: Boolean,
        another: Boolean,
    ) {
        val before = running.first()
        val was = store.data.first()
        // before the write: a cut in between leaves the old source with a fence behind it, which changes nothing it reads
        if (!another && before != null && before.kind != spec.kind) setFence(readings.latest().first()?.t)
        store.update { r -> r.with(spec, same).let { if (another) it.forAnotherPerson().copy(leaving = "") else it } }
        if (another) {
            delete()
            anotherPerson(was, spec)
        }
    }
}

/** Setup's alert step on the alert runtime's own settings store: confirmed values are what it checks. */
class AppAlertSettings(private val store: AlertStateStore) : AlertSettingsAccess {
    override val settings: Flow<AlertSettings> = store.settings

    override suspend fun save(settings: AlertSettings) = store.setSettings(settings)
}
