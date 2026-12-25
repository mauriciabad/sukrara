// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.feature.sharing.FollowAnswer
import app.mauri.sukrara.feature.sharing.Followed
import app.mauri.sukrara.feature.sharing.HistoryAnswer
import app.mauri.sukrara.feature.sharing.setup.SetupMachine
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.random.Random

/**
 * #392: whatever happens, in any order (asked, allowed, taken back, *Follow*, another source picked, Android ending the app in the
 * middle), with a person who answers the truth: nobody's glucose is here as another's, one source is there, and no history goes
 * without a yes to the question about it.
 */
class FollowInvariantsTest {
    /** Whose glucose it really is; [mgdl] marks their readings. */
    private enum class Who(
        val person: Person,
        val mgdl: Int,
    ) {
        Me(Person.Yours, 100),
        Ana(Person.Theirs, 200),
        Ben(Person.Theirs, 300),
    }

    /** The sources of this phone's own, and whom each reads. */
    private val own =
        listOf(
            SourceSpec.YourSensor to Who.Me,
            SourceSpec(Person.Yours, SourceKind.Nightscout) to Who.Me,
            SourceSpec(Person.Theirs, SourceKind.LibreLinkUp) to Who.Ana,
            SourceSpec(Person.Theirs, SourceKind.Nightscout) to Who.Ben,
        )

    private class Cut : Exception()

    private class Phone(
        private val test: TestScope,
        private val random: Random,
        private val own: List<Pair<SourceSpec, Who>>,
    ) {
        private val store = SourceStore(InMemoryStateStore(SourceRecord()), InMemoryStateStore(SourceRecord()))
        private val readings = InMemoryReadingsRepository()

        /** How many steps of a change Android still lets through; null = all of them. */
        private var steps: Int? = null

        private fun step() {
            val left = steps ?: return
            steps = if (left == 0) null else left - 1
            if (left == 0) throw Cut()
        }

        private val sources =
            AppSources(
                store,
                store.data.map { it.spec },
                readings,
                InMemoryTreatmentsRepository(),
                leaving = { step() },
                left = { step() },
                setFence = {
                    step()
                    readings.fence = it
                },
            )
        private val follow = MutableStateFlow<FollowState>(FollowState.NotFollowing)
        private val engine = Mutex()
        private val asked =
            AskedFollow(
                follow = follow,
                sources = sources,
                listen = { awaitCancellation() },
                upToDate = { true },
                // `FollowerEngine.take`
                take = { cut, change ->
                    engine.withLock {
                        val f = follow.value as? FollowState.Following
                        val beside = f?.beside
                        if (beside == null || (!cut && f.status != FollowStatus.Active)) {
                            null
                        } else {
                            change(beside).also {
                                step()
                                if (it) follow.value = f.copy(beside = null)
                            }
                        }
                    }
                },
                resetMonitoring = { step() },
                startMonitoring = {},
            )
        private var run: Job? = null
        private var requests = 0
        private var clock = 0L

        /** Whom the source stored reads: the one of this phone's own, or whose link it is. */
        private var linkOf = Who.Ana
        val log = mutableListOf<String>()

        /** Whose history the person said goes, in answer to what is here now. */
        private val agreed = mutableSetOf<Who>()

        private suspend fun spec() = store.data.first().spec

        private suspend fun reads(): Who? = spec()?.let { s -> if (s.stream) linkOf else own.first { it.first == s }.second }

        private suspend fun here(): Set<Who> =
            readings.range(Instant.EPOCH, Instant.MAX).map { r -> Who.entries.single { it.mgdl == r.mgdl } }.toSet()

        private val following get() = follow.value as? FollowState.Following
        private val over get() = following?.status in setOf(FollowStatus.Revoked, FollowStatus.Declined)

        suspend fun start() {
            run?.cancel()
            // AppGraph.ready: the history of the person before goes first, then the request
            if (store.data.first().leaving != null) sources.finish()
            run = test.backgroundScope.launch { asked.run() }
            test.runCurrent()
        }

        /** Android may end the app in the middle of [change]; the next start follows. */
        private suspend fun cuttable(change: suspend () -> Unit) {
            steps = if (random.nextInt(3) == 0) random.nextInt(6) else null
            try {
                change()
            } catch (_: Cut) {
                log += "cut"
            }
            steps = null
            start()
        }

        /** A source of this phone's own, as the picker stores it: what goes was asked just now. */
        suspend fun picks() {
            val (spec, who) = own.random(random)
            // the picker leaves a link first, and says which history stays; an open request waits on
            val link = spec()?.stream == true && following?.beside == null
            if (link) follow.value = FollowState.NotFollowing
            val same = here().all { it == who }
            if (!same) agreed += here()
            log += "picks $spec, $who"
            cuttable {
                if (!same && sources.person() == spec.person) sources.leavePerson(spec.kind)
                sources.set(spec, same = same)
            }
        }

        suspend fun asks() {
            val was = following
            if (was != null && !over) return
            val who = Who.entries.random(random)
            val stored = spec()
            val theirs = stored?.stream == true && was?.identity == who.name && was.beside == null
            val beside =
                if (SetupMachine.startsWithAnswer(stored, here().isNotEmpty(), theirs)) {
                    linkOf = who
                    sources.set(SourceSpec(who.person, SourceKind.Sukrara), same = true)
                    null
                } else {
                    AskedBeside(who.person.id, "request ${++requests}")
                }
            log += "asks $who, beside=$beside"
            follow.value =
                FollowState.Following(
                    FollowStatus.Requested,
                    Profile(who.name, null),
                    "0420",
                    false,
                    null,
                    emptyMap(),
                    beside = beside,
                    identity = who.name,
                )
        }

        /** The other person's word, at any moment. */
        fun hears(
            status: FollowStatus,
            from: FollowStatus,
        ) {
            val f = following?.takeIf { it.status == from } ?: return
            log += "hears $status"
            follow.value = f.copy(status = status)
        }

        fun cancels() {
            if (following?.beside == null) return
            log += "cancels"
            follow.value = FollowState.NotFollowing
        }

        /** *Follow*: the question of today; anything may happen before it is answered. */
        suspend fun follows(meanwhile: suspend () -> Unit) {
            val f = following?.takeIf { it.beside != null && it.status == FollowStatus.Active } ?: return
            val who = Who.valueOf(f.identity!!)
            val shown = sources.shown()
            val here = here()
            val ask = SetupMachine.followAsks(Person.of(f.beside!!.person)!!, sources.person(), here.isNotEmpty())
            val history =
                when (ask) {
                    SetupMachine.FollowAsk.Nothing -> HistoryAnswer.None
                    SetupMachine.FollowAsk.Goes -> HistoryAnswer.Delete
                    SetupMachine.FollowAsk.Whose -> if (here.all { it == who }) HistoryAnswer.Same else HistoryAnswer.Delete
                }
            if (random.nextInt(3) == 0) meanwhile()
            log += "follows $who, $history"
            val before = spec() to here()
            cuttable {
                if (history == HistoryAnswer.Delete) agreed += here
                when (val done = asked.follow(FollowAnswer(who.person, history, shown))) {
                    Followed.Done -> linkOf = who
                    else -> assertEquals("$done changes nothing", before, spec() to here())
                }
            }
            if (spec()?.stream == true && following?.let { it.beside == null && it.identity == who.name } == true) linkOf = who
        }

        /** What the source brings; a link only once it is the source, allowed. */
        suspend fun reading() {
            val s = spec() ?: return
            if (s.stream && following.let { it == null || it.beside != null || it.status != FollowStatus.Active }) return
            val who = reads()!!
            agreed -= who
            val source = if (s.stream) SourceId.Relay else SourceId.LibreLinkUp
            readings.upsert(listOf(Reading(Instant.ofEpochSecond(++clock * 300), who.mgdl, null, source)))
        }

        /** The three invariants, whenever the app runs. */
        suspend fun check(before: Set<Who>) {
            val at = log.takeLast(12).joinToString("\n")
            val here = here()
            assertTrue("two people's glucose: $here\n$at", here.size <= 1)
            val spec = spec()
            assertNotNull("no source\n$at", spec)
            here.singleOrNull()?.let { assertEquals("$it's glucose with the source of ${spec!!.person}\n$at", spec.person, it.person) }
            assertTrue("${before - here} went without a question\n$at", agreed.containsAll(before - here))
        }

        suspend fun held() = here()
    }

    @Test
    fun `nobody's glucose as another's, one source, and nothing deleted without its question`() =
        runTest {
            for (seed in 1..400) {
                val random = Random(seed)
                val phone = Phone(this, random, own)
                phone.start()
                phone.picks()
                repeat(40) {
                    val before = phone.held()
                    val other: suspend () -> Unit = {
                        when (random.nextInt(4)) {
                            0 -> phone.picks()
                            1 -> phone.hears(FollowStatus.Revoked, FollowStatus.Active)
                            2 -> phone.cancels()
                            else -> phone.reading()
                        }
                    }
                    when (random.nextInt(10)) {
                        0 -> phone.asks()
                        1, 2 -> phone.hears(FollowStatus.Active, FollowStatus.Requested)
                        3 -> phone.hears(FollowStatus.Declined, FollowStatus.Requested)
                        4 -> phone.start()
                        5, 6 -> phone.follows(other)
                        7 -> other()
                        else -> phone.reading()
                    }
                    runCurrent()
                    phone.check(before)
                }
            }
        }
}
