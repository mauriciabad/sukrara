// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.integrations.nightscout.site.NightscoutAccount
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSite
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
import app.mauri.sukrara.integrations.nightscout.site.NsConnectResult
import app.mauri.sukrara.integrations.nightscout.site.NsPump
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import app.mauri.sukrara.integrations.nightscout.site.NsSourceView
import app.mauri.sukrara.integrations.nightscout.site.NsTreatments
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Duration
import java.time.Instant

/** What is remembered of a site beside each history ([Histories]), by the history's id: it is about that log alone. */
@Serializable
data class SiteStates(val of: Map<String, NsSourceState> = emptyMap())

/**
 * This PC's log as a Nightscout site may have it: **nothing of a followed person goes there** (#402), not what they sent, nor what was
 * typed here for them. It counts as a left link's, by the source's own rule: not sent, and one that the site has too isn't shown twice.
 */
class OwnLog(private val to: TreatmentsRepository) : TreatmentsRepository by to {
    private fun TreatmentRecord.seen() = if (creator == null) this else copy(via = TreatmentRecord.FROM_LINK)

    override suspend fun recent(since: Instant, newest: Int) = to.recent(since, newest).map { it.seen() }

    override suspend fun records(from: Instant, to: Instant) = this.to.records(from, to).map { it.seen() }
}

/** The pump id of the site that is read: only that site's pump is the person's whose glucose shows (`PumpPerson`). */
fun SourceRecord.sitePump(): String? = nightscoutUrl.ifEmpty { null }?.let(NsPump::sourceId)

/**
 * Nightscout as a source (docs/67 "The sources"): the site the person gave, read by Android's [NightscoutSource], and what the window asks
 * and shows of it. A site is https only, and nothing is asked of it but what the person asked for while it isn't the source.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Sites(
    private val logic: Logic,
    /** Tests: where every site is asked, on this machine; null = at its own address. */
    at: String?,
) {
    private val clock = logic.moment.clock
    private val io = DefaultDispatchers.io
    private val http = at?.let { madeUp(logic.data.http, it.toHttpUrl()) } ?: logic.data.http
    val calls = Calls(http, { clock.now().epochSecond }) { "/api/v1/entries" in it.url.encodedPath }
    private val account =
        NightscoutAccount(logic.data.secureStore, http.newBuilder().callTimeout(ANSWERS_IN).build(), clock, io, logic.network::online)

    private val file = logic.data.typedStore("nightscout-sites", SiteStates.serializer(), SiteStates(), SiteStates())

    /** What is remembered beside the history that is here. */
    private val state =
        object : StateStore<NsSourceState> {
            override val data = combine(file.data, logic.people.data) { f, i -> f.of[i.now] ?: NsSourceState() }.distinctUntilChanged()

            override suspend fun update(transform: (NsSourceState) -> NsSourceState) {
                val here = logic.people.now().now
                file.update { f -> f.copy(of = f.of + (here to transform(f.of[here] ?: NsSourceState()))) }
            }
        }

    private val config =
        object : NsSourceConfig {
            override val data = logic.source.data.map { NsSourceSettings(it.nightscoutUrl, it.nightscoutTreatments) }.distinctUntilChanged()

            override suspend fun set(settings: NsSourceSettings) =
                logic.source.update { it.copy(nightscoutUrl = settings.url, nightscoutTreatments = settings.treatments) }
        }

    val source =
        NightscoutSource(
            config,
            account,
            state,
            OwnLog(logic.data.treatments),
            { null },
            logic.network,
            calls.http,
            clock,
            io,
            logic.given.lifeOf(SourceKind.Nightscout, logic.spec),
            { logic.log("nightscout", it) },
            own = logic.spec.map { it?.owner == true },
            slots = logic.data.historyImport::slotsPerHour,
            wakes = logic.wakes,
            movePump = { from, to -> logic.pumpHub.moved(from, to) },
        )

    /** When the site last answered; told once its readings had the time to be stored, or it would look like one that has none. */
    val answeredAt: Flow<Long?> = calls.answeredAt.mapLatest { it?.also { delay(STORED_MS) } }

    /** Its token can only read: what is logged here stays here. */
    val onlyReads: Flow<Boolean> =
        combine(logic.spec, source.view) { s, v -> s?.kind == SourceKind.Nightscout && v.treatments == NsTreatments.ReadOnly }.distinctUntilChanged()

    /** Its line in `sources`. */
    val setUp: Flow<SourceSetUp> =
        combine(source.view, account.saved, logic.source.data, combine(logic.people.data, state.data, ::Pair)) { v, saved, r, (i, st) -> shown(v, saved, r, i, st) }
            .distinctUntilChanged()

    /** Which token is kept, before `ready`. */
    suspend fun load() = account.load()

    /** History [id] is about to go: a new one may get its number. */
    suspend fun forget(id: String) = file.update { it.copy(of = it.of - id) }

    private val turn = Mutex()

    /** Null = done, else why not. [holds]: the readings the person answered about are still the ones here. */
    suspend fun act(
        m: Question,
        holds: () -> Boolean,
    ): String? =
        turn.withLock {
            when (m) {
                is Site -> site(m, holds)
                is Retry -> again()
                is SignOut -> signOut()
                is BringBack -> bringBack(m.on)
                else -> "unknown"
            }
        }

    private suspend fun reads() = logic.source.data.first().spec?.kind == SourceKind.Nightscout

    private suspend fun site(
        m: Site,
        holds: () -> Boolean,
    ): String? {
        val next = NightscoutSite.parse(m.url)
        // the token goes with every question: nowhere without https, and Android's own exception, the machine itself, is none here
        if (next.problem != null || !next.root.startsWith("https:")) return "invalid"
        val was = logic.source.data.first()
        val before = was.nightscoutUrl
        if (next.root == before && m.token == null && next.token == null && m.treatments != was.nightscoutTreatments) {
            // the switch alone: no site has to answer for it
            logic.source.update { it.copy(nightscoutTreatments = m.treatments) }
            if (m.treatments) source.retryWrites()
            return null
        }
        val secret = logic.secretAsIs(NightscoutAccount.NAME)
        // the token of the site that is read stays beside the new one until the address changes too
        val (_, said) = account.connect(m.url, m.token.orEmpty(), before.takeIf { it.isNotEmpty() && m.token != "" })
        if (said !is NsConnectResult.Connected) return why(said)
        if (!holds()) {
            // somebody else's history is here by now: what was said was about the one before
            secret()
            account.load()
            return "changed"
        }
        change(next.root, before, m)
        account.settled()
        source.retryWrites()
        return null
    }

    /** [root] is the site from now on. */
    private suspend fun change(
        root: String,
        before: String,
        m: Site,
    ) {
        fun SourceRecord.next() = copy(nightscoutUrl = root, nightscoutTreatments = m.treatments)
        val key = Whom(SourceKind.Nightscout, root).key
        if (root == before) return logic.source.update { it.next() }
        if (!reads()) {
            // whoever's history is here stays; what was said of it and of the site counts whenever that is chosen
            if (m.same != null) logic.people.update { if (m.same) it.joined(key) else it.parted(key) }
            return logic.source.update { it.next() }
        }
        logic.asked {
            val here = logic.people.now().current
            // the same history goes on at another address: said now, or before
            if (before.isNotEmpty() && (m.same == true || m.same == null && key in here.people)) source.moves(before, root, pump = m.same == true)
            logic.people.update { i ->
                val next = i.changed().let { if (m.same == false) it.parted(key) else it }
                // nobody asked now: what was said as Nightscout was chosen still waits for its site
                if (m.same == null) next else next.copy(said = SaidOf(SourceKind.Nightscout.id, m.same))
            }
            // what was said of a pump was said beside the site before
            logic.source.update { r -> r.next().let { if (m.same == true) it else it.anotherShown() } }
        }
    }

    /** The history that is here is theirs too, and nobody else's. */
    private fun HistoryIndex.joined(key: String) =
        copy(all = all.map { it.copy(people = if (it.id == now) it.people + key else it.people - key) })

    /** The history that is here isn't theirs, whatever was said before. */
    private fun HistoryIndex.parted(key: String) = with(current.copy(people = current.people - key))

    /** *Try again*: asked once for the answer, and the source goes on at once. */
    private suspend fun again(): String? {
        val root = logic.source.data.first().nightscoutUrl.ifEmpty { return "unknown" }
        val (_, said) = account.connect(root, "", root, keep = false)
        source.kick()
        return why(said)
    }

    /** The address and the token go; the history stays. */
    private suspend fun signOut(): String? {
        if (reads()) {
            logic.asked {
                logic.people.update { it.changed() }
                logic.source.update { it.copy(nightscoutUrl = "") }
            }
        } else {
            logic.source.update { it.copy(nightscoutUrl = "") }
        }
        account.forget()
        return null
    }

    private suspend fun bringBack(on: Boolean): String? {
        // it is about the history that is here
        if (!reads() || logic.source.data.first().nightscoutUrl.isEmpty()) return "unknown"
        if (on) source.pullHistory() else source.stopPull()
        return null
    }

    companion object {
        private val KIND = SourceKind.Nightscout.id

        /** The window waits a minute for `site`, which takes up to three questions. */
        private val ANSWERS_IN: Duration = Duration.ofSeconds(15)
        private const val STORED_MS = 1_000L

        /** The question is about it, and [act] answers: a site is asked, so nothing else waits for it. */
        fun isOf(m: Question): Boolean =
            KIND ==
                when (m) {
                    is Site -> m.kind
                    is Retry -> m.kind
                    is SignOut -> m.kind
                    is BringBack -> m.kind
                    else -> null
                }

        /** Every site is asked at [at], by its own name: what the person types stays https, as the rule wants it. */
        private fun madeUp(
            http: OkHttpClient,
            at: HttpUrl,
        ) = http
            .newBuilder()
            .addInterceptor { chain ->
                val r = chain.request()
                val url = r.url.newBuilder().scheme(at.scheme).host(at.host).port(at.port).build()
                chain.proceed(r.newBuilder().url(url).header("Host", r.url.host).build())
            }.build()

        private fun why(r: NsConnectResult): String? =
            when (r) {
                is NsConnectResult.Connected -> null
                NsConnectResult.BadAddress, NsConnectResult.NeedsHttps -> "invalid"
                NsConnectResult.Refused -> "refused"
                NsConnectResult.NotNightscout, NsConnectResult.Unreachable -> "unreachable"
                NsConnectResult.Offline -> "offline"
            }

        fun shown(
            v: NsSourceView,
            saved: NightscoutAccount.Saved,
            r: SourceRecord,
            i: HistoryIndex,
            st: NsSourceState,
        ): SourceSetUp {
            val root = v.root.ifEmpty { return SourceSetUp(kind = KIND, held = heldOf(i, "", st.site), treatments = r.nightscoutTreatments) }
            val chosen = r.spec?.kind == SourceKind.Nightscout
            return SourceSetUp(
                kind = KIND,
                account = root,
                state = if (saved == NightscoutAccount.Saved.Readable) v.health.name.replaceFirstChar(Char::lowercase) else "signedOut",
                last = v.newest?.epochSecond,
                reads = root,
                held = heldOf(i, root, st.site),
                trouble = "lost".takeIf { saved == NightscoutAccount.Saved.Unreadable },
                token = saved != NightscoutAccount.Saved.None,
                treatments = r.nightscoutTreatments,
                readOnly = chosen && st.readOnly,
                fill = v.fill.takeIf { chosen && it != FillStatus.None }?.let { Fill(it.name.lowercase(), v.pulling?.epochSecond) },
            )
        }

        /** The site whose readings are here: the one that is read, else the one of this history that was read [last]. */
        private fun heldOf(
            i: HistoryIndex,
            root: String,
            last: String,
        ): String? {
            // before the first start there is no history yet
            val here = i.all.firstOrNull { it.id == i.now }?.people.orEmpty()
            val sites = here.filter { it.startsWith("$KIND:") }.map { it.removePrefix("$KIND:") }
            return listOf(root, last).firstOrNull { it in sites } ?: sites.lastOrNull()
        }
    }
}
