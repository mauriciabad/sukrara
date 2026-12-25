// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertReadinessSource
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.feature.sharing.setup.AlertSettingsAccess
import app.mauri.sukrara.feature.sharing.setup.AskedAbout
import app.mauri.sukrara.feature.sharing.setup.DexcomConnectOutcome
import app.mauri.sukrara.feature.sharing.setup.DexcomConnection
import app.mauri.sukrara.feature.sharing.setup.DexcomCountry
import app.mauri.sukrara.feature.sharing.setup.DexcomSourcePort
import app.mauri.sukrara.feature.sharing.setup.DexcomWhose
import app.mauri.sukrara.feature.sharing.setup.JoinUi
import app.mauri.sukrara.feature.sharing.setup.LluConnectOutcome
import app.mauri.sukrara.feature.sharing.setup.LluConnection
import app.mauri.sukrara.feature.sharing.setup.LluSourcePort
import app.mauri.sukrara.feature.sharing.setup.PendingPump
import app.mauri.sukrara.feature.sharing.setup.RestoreUi
import app.mauri.sukrara.feature.sharing.setup.SetupCard
import app.mauri.sukrara.feature.sharing.setup.SetupRecord
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.feature.sharing.setup.SetupViewModel
import app.mauri.sukrara.feature.sharing.setup.SiteAnswer
import app.mauri.sukrara.feature.sharing.setup.SiteConnectResult
import app.mauri.sukrara.feature.sharing.setup.SiteConnection
import app.mauri.sukrara.feature.sharing.setup.SiteSourcePort
import app.mauri.sukrara.feature.sharing.setup.SiteWhose
import app.mauri.sukrara.feature.sharing.setup.SourceChange
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.usecase.RestoreIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SetupViewModelTest {
    private val clock = FakeClock()
    private val hub = FakeHub()
    private val events = mutableListOf<String>()
    private val roles = FakeRoles(events)
    private val sharing = FakeOwnerSharing()
    private val alerts = FakeAlerts()
    private val record = InMemoryStateStore(SetupRecord())

    /** What is stored now (the in-memory store keeps a StateFlow): for checks inside a non-suspending callback. */
    private fun recorded() = (record.data as kotlinx.coroutines.flow.StateFlow<SetupRecord>).value

    private val settings = InMemorySettingsRepository()
    private val readiness = FakeReadiness()

    private val module by lazy {
        SetupModule(
            ApplicationProvider.getApplicationContext<Application>(),
            record,
            roles,
            hub,
            sharing,
            alerts,
            settings,
            resetAlerts = { events += "reset" },
            startMonitoring = { events += "start" },
            readiness = readiness,
            clock = clock,
            follower = follower,
            systemAccess = FakeSystemAccess(),
            llu = llu,
            dexcom = dexcom,
            site = site,
            directOffer = { direct },
            link = link,
            untoldLeave = untold,
            sourceReads = { reads(it) },
            pump =
                SetupPump(pump) {
                    pump.value = it
                    events += "pump:${it?.id}"
                }.takeIf { asksPump },
        )
    }

    /** Whether a source is set up to read (the starter's rule); false = nobody signed in, no sensor paired, nobody followed. */
    private var reads: (SourceSpec) -> Boolean = { true }

    /** The pump used (`source.pump`). */
    private val pump = MutableStateFlow<PumpSystem?>(null)

    /** Setup has its pump step; the tests of the other steps walk without it. */
    private var asksPump = false

    /** Whether reading the sensor directly is worth recommending on this phone (`MoveRules.recommendDirect`). */
    private var direct = DirectOffer()

    /** A follow left offline whose wearer isn't told yet. */
    private val untold = MutableStateFlow<String?>(null)

    /** The link's leave: records what was left, with which answers, for which next source. */
    private val link =
        object : LinkPort {
            override suspend fun facts(next: SourceSpec?) =
                LeaveFacts(
                    "Ana",
                    yours = false,
                    told = true,
                    Link.leave(true, Link.Theirs.Differ, true, next?.person == Person.Yours),
                    null,
                )

            override suspend fun leave(
                answers: LeaveAnswers,
                next: SourceSpec?,
            ): Boolean {
                events += "leave:${answers.keepSettings}:${answers.keepHistory}:${next?.kind?.id}"
                return true
            }
        }

    /** A site that answers, and asks whose it is while [otherSite]. */
    private var otherSite = false
    private val site =
        object : SiteSourcePort {
            override val connection = MutableStateFlow(SiteConnection(root = "https://ana.example", host = "ana.example", saved = true))

            override suspend fun connect(
                address: String,
                credential: String,
                whose: SiteAnswer?,
            ): SiteConnectResult {
                if (otherSite && whose == null) return SiteConnectResult.Whose("ana.example", "leo.example")
                (whose as? SiteAnswer.Another)?.leave()
                events += "site:$address"
                return SiteConnectResult.Connected
            }
        }

    /** What LibreLinkUp's *Sign in* answers. */
    private var lluOutcome = LluConnectOutcome.Unreachable

    /** LibreLinkUp's Connect step: records each *Try again* (whom the account follows, read again). */
    private val llu =
        object : LluSourcePort {
            override val connection = MutableStateFlow(LluConnection())

            override suspend fun connect(
                email: String,
                password: String,
            ) = lluOutcome

            override suspend fun connectWithLibreView() = LluConnectOutcome.Unreachable

            override suspend fun recheck(): LluConnectOutcome {
                events += "llu:recheck"
                return LluConnectOutcome.Connected
            }

            override suspend fun choose(patient: String) = Unit

            override fun keepPerson() = Unit
        }

    /** What Dexcom Share's *Sign in* answers, then *Try again*. */
    private var dexcomOutcome = DexcomConnectOutcome.Unreachable
    private val dexcom =
        object : DexcomSourcePort {
            override val connection = MutableStateFlow(DexcomConnection())

            override suspend fun connect(
                country: DexcomCountry,
                name: String,
                password: String,
            ): DexcomConnectOutcome {
                events += "dexcom:$country:$name"
                return dexcomOutcome
            }

            override suspend fun recheck() = dexcomOutcome

            override suspend fun useAnyway() = accept(false)

            override suspend fun accept(samePerson: Boolean): DexcomConnectOutcome {
                events += "accept:$samePerson"
                return DexcomConnectOutcome.Connected
            }

            override fun discard() {
                events += "discard"
            }
        }

    private fun vm(
        startAt: SetupStep? = null,
        saved: SavedStateHandle = SavedStateHandle(),
        review: SourceSpec? = null,
    ) = SetupViewModel(module, startAt, saved, review)

    /** The same screen after a process death: a new view model over what the old one saved. */
    private fun SavedStateHandle.restored() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    private var joinedAs: Profile? = null
    private val lookups = mutableListOf<String>()

    private val follower =
        object : FollowerSharing {
            override val state = MutableStateFlow<FollowState>(FollowState.NotFollowing)

            override suspend fun lookUp(link: String): InviteLookup {
                lookups += link
                return when (link) {
                    LINK -> InviteLookup.Found(INVITE)
                    BEN -> InviteLookup.Found(BENS)
                    else -> InviteLookup.Failed(JoinResult.InvalidLink)
                }
            }

            override suspend fun join(
                invite: Invite,
                me: Profile?,
                beside: AskedBeside?,
            ): JoinResult {
                joinedAs = me
                state.value =
                    FollowState.Following(FollowStatus.Requested, Profile("Ana", null), "0420", false, null, emptyMap(), beside = beside)
                return JoinResult.Joined
            }

            override suspend fun cancelRequest(): Boolean {
                events += "cancel"
                state.value = FollowState.NotFollowing
                return true
            }
        }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `whose glucose, then the source - stored at once the first time, the alert runtime reset first`() =
        runTest {
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.continueWelcome()
            assertEquals(SetupStep.Person, vm.ui.first { it != null }!!.step)
            vm.choosePerson(Person.Yours)
            assertEquals(Person.Yours, vm.ui.first { it?.step == SetupStep.Source }!!.person)
            assertTrue("nothing stored before the source", events.isEmpty())
            vm.reviewSource(SourceSpec.YourSensor)
            assertEquals(SetupStep.Permissions, vm.ui.first { it?.step == SetupStep.Permissions }!!.step)
            assertEquals(listOf("reset", "source:yours:sensor", "start"), events)
            assertEquals(null, vm.ui.value!!.sourceChange)
        }

    /**
     * The owner, 2026-12-03: *LibreLinkUp* picked for your own glucose while Sukrara could read the sensor asks *Read
     * your sensor directly?* first; nothing changes until a choice; swiping it away is the picker as it was; *Use
     * LibreLinkUp* goes on and isn't asked again; *Read it directly* picks the sensor.
     */
    @Test
    fun `LibreLinkUp for your glucose recommends reading the sensor directly first, never a dead end`() =
        runTest {
            direct = DirectOffer(recommended = true, libreApp = "com.freestylelibre3.app.es")
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.continueWelcome()
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(llu)
            assertEquals("com.freestylelibre3.app.es", vm.direct.first { it.asking }.libreApp)
            assertTrue("nothing stored while it asks", events.isEmpty())
            vm.dismissDirect()
            assertFalse(vm.direct.value.asking)
            assertTrue(events.isEmpty())
            vm.reviewSource(llu)
            vm.direct.first { it.asking }
            vm.readDirectly()
            vm.ui.first { it?.step == SetupStep.Permissions }
            assertEquals(listOf("reset", "source:yours:sensor", "start"), events)
        }

    @Test
    fun `Use LibreLinkUp goes on and isn't asked again, someone else's glucose or no direct read never asks`() =
        runTest {
            reads = { false }
            direct = DirectOffer(recommended = true)
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.continueWelcome()
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            vm.direct.first { it.asking }
            vm.keepLlu()
            vm.ui.first { it?.step != SetupStep.Source }
            assertEquals(listOf("reset", "source:yours:libreLinkUp", "start"), events)
            assertFalse(vm.direct.value.asking)

            events.clear()
            val theirs = vm()
            theirs.ui.launchIn(backgroundScope)
            theirs.reviewSource(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            theirs.ui.first { "source:theirs:libreLinkUp" in events }
            assertFalse(theirs.direct.value.asking)

            events.clear()
            direct = DirectOffer(recommended = false)
            val none = vm(startAt = SetupStep.Source)
            none.ui.launchIn(backgroundScope)
            none.reviewSource(SourceSpec(Person.Yours, SourceKind.Nightscout))
            none.ui.first { "source:yours:nightscout" in events }
            none.reviewSource(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            none.ui.first { it?.sourceChange != null || "source:yours:libreLinkUp" in events }
            assertFalse(none.direct.value.asking)
        }

    /**
     * One person, one link (link.json `pick`): another source picked while following asks *Keep following?* first;
     * *Keep following* changes nothing; *Stop following* shows the leave questions, and their *Stop following* leaves
     * the link, then stores the source picked.
     */
    @Test
    fun `another source picked while following asks to keep following, then the leave questions`() =
        runTest {
            roles.role.value = SourceSpec.TheirSukrara
            follower.state.value = FollowState.Following(FollowStatus.Active, Profile("Ana", null), "0420", false, null, emptyMap())
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            val llu = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)

            vm.reviewSource(llu)
            val asked = vm.ui.first { it?.sourceChange != null }!!.sourceChange!!
            assertTrue(asked.link!!.keep)
            assertEquals("Ana", asked.link.facts.name)
            vm.cancelSource()
            vm.ui.first { it?.sourceChange == null }
            assertEquals(SourceSpec.TheirSukrara, roles.role.value)
            assertTrue(events.isEmpty())

            vm.reviewSource(llu)
            vm.ui.first { it?.sourceChange?.link?.keep == true }
            vm.stopFollowingFirst()
            assertEquals(
                listOf(Link.Question.Settings, Link.Question.History),
                vm.ui
                    .first {
                        it?.sourceChange?.link?.keep == false
                    }!!
                    .sourceChange!!
                    .link!!
                    .facts.plan.questions,
            )
            vm.leaveAndChoose(LeaveAnswers(keepSettings = false, keepHistory = true))
            vm.ui.first { it?.sourceChange == null }
            assertEquals(listOf("leave:false:true:libreLinkUp", "reset", "source:theirs:libreLinkUp", "start"), events)
        }

    @Test
    fun `a follow left offline says the wearer isn't told yet, until it goes`() =
        runTest {
            val vm = vm(startAt = SetupStep.Person)
            vm.ui.launchIn(backgroundScope)
            assertNull(vm.ui.first { it != null }!!.untold)
            untold.value = "Ana"
            assertEquals("Ana", vm.ui.first { it?.untold != null }!!.untold)
            untold.value = null
            vm.ui.first { it?.untold == null }
        }

    @Test
    fun `a follow that ended goes straight to the leave questions, and the link again asks nothing`() =
        runTest {
            roles.role.value = SourceSpec.TheirSukrara
            follower.state.value = FollowState.Following(FollowStatus.Revoked, Profile("Ana", null), "0420", false, null, emptyMap())
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec(Person.Theirs, SourceKind.Nightscout))
            assertEquals(
                false,
                vm.ui
                    .first { it?.sourceChange != null }!!
                    .sourceChange!!
                    .link!!
                    .keep,
            )
            vm.cancelSource()
            vm.ui.first { it?.sourceChange == null }
            vm.reviewSource(SourceSpec.TheirSukrara)
            assertNull(
                vm.ui
                    .first { it != null }!!
                    .sourceChange
                    ?.link,
            )
        }

    @Test
    fun `Back from the source goes to whose glucose and changes nothing`() =
        runTest {
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.continueWelcome()
            vm.ui.first { it?.step == SetupStep.Person }
            vm.choosePerson(Person.Theirs)
            assertTrue(vm.ui.first { it?.step == SetupStep.Source }!!.canBack)
            vm.back {}
            assertEquals(SetupStep.Person, vm.ui.first { it?.step == SetupStep.Person }!!.step)
            assertTrue(events.isEmpty())
        }

    @Test
    fun `a change of whose glucose that deletes history asks first, and Cancel changes nothing`() =
        runTest {
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it != null }
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            events.clear()
            // the join step's Back to the source, with the followed person's history on the phone by then
            val loss = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))
            roles.loss = loss
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Source }

            vm.reviewSource(SourceSpec.YourSensor)
            assertEquals(
                SourceChange(
                    SourceSpec.YourSensor,
                    loss,
                    replaces = SourceSpec.TheirSukrara,
                    about = AskedAbout("person-1", "theirs/sukrara"),
                ),
                vm.ui.first { it?.sourceChange != null }!!.sourceChange,
            )
            vm.cancelSource()
            val after = vm.ui.first { it?.sourceChange == null }!!
            assertEquals(SetupStep.Source, after.step)
            assertEquals(SourceSpec.TheirSukrara, roles.role.value)
            assertTrue(events.isEmpty())

            // Delete and continue
            vm.reviewSource(SourceSpec.YourSensor)
            vm.ui.first { it?.sourceChange != null }
            vm.chooseSource(SourceSpec.YourSensor)
            assertEquals(listOf("reset", "source:yours:sensor", "start"), events)
            assertEquals(null, vm.ui.first { it?.step != SetupStep.Source }!!.sourceChange)
        }

    @Test
    fun `an install updated from before the question is asked once more, preselected, and keeps its history`() =
        runTest {
            roles.inferred.value = SourceSpec.YourSensor
            record.update { SetupRecord(completed = SetupStep.entries.toSet() - SetupStep.Person - SetupStep.Source) }
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            val u = vm.ui.first { it != null }!!
            assertEquals(SetupStep.Person, u.step)
            assertEquals(SourceSpec.YourSensor, u.facts.running)
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Source }
            // the same person: nothing to delete, no confirmation, the alerts keep running
            vm.reviewSource(SourceSpec.YourSensor)
            vm.ui.first { it?.step != SetupStep.Source }
            assertEquals(listOf("source:yours:sensor", "start"), events)
        }

    @Test
    fun `the checklist follows the live readiness, not a copy taken on resume`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            assertTrue(
                vm.ui
                    .first { it != null }!!
                    .readiness.ready,
            )
            // the monitor answers later (its own dispatcher): setup must show it without another resume
            readiness.readiness.value = AlertReadiness(setOf(AlertRequirement.Bluetooth))
            assertEquals(
                setOf(AlertRequirement.Bluetooth),
                vm.ui
                    .first { it?.readiness?.ready == false }!!
                    .readiness.missing,
            )
        }

    @Test
    fun `a follower joins, sees the waiting code, and moves on with Continue`() =
        runTest {
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it != null }
            vm.chooseSource(SourceSpec.TheirSukrara)
            assertEquals(listOf("reset", "source:theirs:sukrara", "start"), events)
            assertEquals(SetupStep.Join, vm.ui.first { it?.step == SetupStep.Join }!!.step)
            vm.lookUp("https://sukrara.mauri.app/join#bad")
            assertEquals(JoinUi.Failed(JoinResult.InvalidLink), vm.ui.first { it?.join is JoinUi.Failed }!!.join)
            vm.lookUp(LINK)
            // who is inviting, before anything is sent
            assertEquals(JoinUi.Confirm(INVITE), vm.ui.first { it?.join is JoinUi.Confirm }!!.join)
            assertNull(joinedAs)
            assertEquals(FollowState.NotFollowing, follower.state.value)
            vm.join("  Bea ")
            val waiting = vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }!!
            assertEquals(SetupStep.Join, waiting.step)
            assertEquals("Bea", joinedAs?.name)
            vm.completeJoin()
            assertEquals(SetupStep.Permissions, vm.ui.first { it?.step == SetupStep.Permissions }!!.step)
        }

    /** #392: asking to follow someone stopped the source in use at once, with its glucose and alerts. */
    @Test
    fun `a follow asked for while a source reads waits beside it, until they allow it`() =
        runTest {
            roles.role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            roles.loss = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec.TheirSukrara)
            assertTrue(
                vm.ui
                    .first { it?.sourceChange != null }!!
                    .sourceChange!!
                    .waits,
            )
            vm.chooseSource(SourceSpec.TheirSukrara)
            assertEquals(SourceSpec.TheirSukrara, vm.ui.first { it?.step == SetupStep.Join }!!.connecting)
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("Bea")
            val waiting = vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }!!
            assertEquals(SetupStep.Join, waiting.step)
            // the history went with the question's answer before; now both wait for theirs
            assertEquals(AskedBeside("theirs", "person-1", same = false), (waiting.follow as FollowState.Following).beside)
            assertEquals(SourceSpec(Person.Yours, SourceKind.LibreLinkUp), roles.role.value)
            assertTrue("nothing stored, reset or deleted: $events", events.isEmpty())
            vm.completeJoin()
            vm.ui.first { it != null && it.step == null }
            assertTrue(events.isEmpty())
        }

    @Test
    fun `cancelling the request, or Back before it, leaves the source as it was`() =
        runTest {
            val site = SourceSpec(Person.Yours, SourceKind.Nightscout)
            val other = SourceSpec(Person.Yours, SourceKind.Sukrara)
            roles.role.value = site
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.chooseSource(other)
            vm.ui.first { it?.step == SetupStep.Join }
            vm.back {}
            assertNull(vm.ui.first { it?.step == SetupStep.Source }!!.connecting)
            vm.chooseSource(other)
            vm.ui.first { it?.step == SetupStep.Join }
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("")
            // your own second phone: the same person, the history stays
            assertEquals(AskedBeside("yours", "person-1", same = true), (follower.state.value as FollowState.Following).beside)
            vm.cancelRequest()
            vm.ui.first { it?.follow == FollowState.NotFollowing }
            assertEquals(listOf("cancel"), events)
            assertEquals(site, roles.role.value)
            // another link on the page that stays is asked beside the source too, never in its place
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("")
            vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }
            assertEquals(AskedBeside("yours", "person-1", same = true), sent())
            assertEquals(site, roles.role.value)
        }

    /** #392: *Same person* was said of whoever sent the first link. */
    @Test
    fun `a new link after a request that ended - the answer holds for the same person's link only`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.held = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))
            follower.state.value = expired()
            val vm = vm(startAt = SetupStep.Join)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Join }

            suspend fun follow(link: String) {
                vm.lookUp(link)
                vm.ui.first { it?.join is JoinUi.Confirm }
                vm.join("Bea")
            }
            // Ben's: nothing goes out before it is said whose the history is
            follow(BEN)
            testScheduler.advanceUntilIdle()
            assertNull("asked again first", joinedAs)
            assertTrue(
                vm.ui
                    .first { it?.sourceChange != null }!!
                    .sourceChange!!
                    .waits,
            )
            vm.cancelSource()
            vm.cancelInvite()
            // Ana's own new link: said already
            follow(LINK)
            vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }
            assertTrue(sent().same)

            // Ben's again, and it is someone else: it goes on by itself once that is said, and his is no answer for the next
            follower.state.value = expired()
            follow(BEN)
            vm.ui.first { it?.sourceChange != null }
            vm.anotherSomeone()
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }
            assertFalse(sent().same)
        }

    /** #392: *Same person* was said while Ana showed here; someone else shows by now, so it says nothing of them. */
    @Test
    fun `a new link of the same person is asked about again once another person shows here`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.held = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))
            follower.state.value = expired()
            roles.shownNow = "person-2"
            val vm = vm(startAt = SetupStep.Join)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Join }
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("Bea")
            vm.ui.first { it?.sourceChange != null }
            assertNull(joinedAs)
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }
            assertEquals(AskedBeside("theirs", "person-2", same = true), sent())
        }

    /** #392: an answer counts for what was so when it was asked: while the question was open, someone else came to show here. */
    @Test
    fun `an answer given once another person shows here is asked again, and never sent`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.held = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec.TheirSukrara)
            val asked = vm.ui.first { it?.sourceChange != null }!!.sourceChange!!
            roles.shownNow = "person-2"
            vm.chooseSource(SourceSpec.TheirSukrara)
            // *Same person* was said of person-1: nothing goes on, the question is about person-2 now
            val again = vm.ui.first { it?.sourceChange.let { c -> c != null && c.about != asked.about } }!!
            assertEquals(SetupStep.Source, again.step)
            assertEquals("person-2", again.sourceChange!!.about!!.shown)

            // said of person-2, and then person-3 shows before *Follow*: asked before anything is sent
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            roles.shownNow = "person-3"
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("Bea")
            vm.ui.first { it?.sourceChange != null }
            assertNull(joinedAs)
        }

    /** #392: *Same person* was said with Ben's invite open; Ana's opens instead. */
    @Test
    fun `an answer counts for the invite it was said with`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.held = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.sourceChange != null }
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            vm.lookUp(BEN)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.cancelInvite()
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("Bea")
            vm.ui.first { it?.sourceChange != null }
            assertNull(joinedAs)
        }

    /** #392: the follow was allowed while *Switch to Nightscout?* was open: the link is the source now, so leaving it is asked. */
    @Test
    fun `a switch confirmed once the link took the source's place leaves the link alone`() =
        runTest {
            roles.role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            val sensor = SourceSpec(Person.Yours, SourceKind.PhoneApp)
            vm.reviewSource(sensor)
            vm.ui.first { it?.sourceChange != null }
            roles.role.value = SourceSpec.TheirSukrara
            events.clear()
            vm.chooseSource(sensor)
            testScheduler.advanceUntilIdle()
            assertEquals(SourceSpec.TheirSukrara, roles.role.value)
            assertTrue("$events", events.none { it.startsWith("source:") })
        }

    /** The request sent last. */
    private fun sent() = (follower.state.value as FollowState.Following).beside!!

    /** #392: looking at a waiting request from the picker, then asking again there, forgot *Same person*: the history went. */
    @Test
    fun `a request seen from the picker keeps what was said of it`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            follower.state.value = expired().copy(status = FollowStatus.Requested)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            follower.state.value = expired()
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            vm.join("Bea")
            vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }
            assertTrue(sent().same)
        }

    private val history = HistoryLoss(4 * 1440, 12, Instant.parse("2026-10-03T08:00:00Z"), Instant.parse("2026-11-10T07:00:00Z"))

    /** The join step opened by itself, as an invite link opens it. */
    private suspend fun TestScope.joinStep() =
        vm(startAt = SetupStep.Join).also { vm ->
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Join }
        }

    private suspend fun follow(
        vm: SetupViewModel,
        link: String,
    ) {
        vm.lookUp(link)
        vm.ui.first { it?.join is JoinUi.Confirm }
        vm.join("Bea")
    }

    /**
     * #392: Sukrara on your other phone is the source and its follow is over, or never began. Ana's invite was joined with nothing
     * asked: her glucose came into your history as yours.
     */
    @Test
    fun `the link without a follow, someone else's invite - whose the history is is asked, and it stays until they allow it`() =
        runTest {
            val yours = SourceSpec(Person.Yours, SourceKind.Sukrara)
            val over = expired().copy(status = FollowStatus.Revoked, beside = null, identity = BENS.identity.hex)
            for (was in listOf(FollowState.NotFollowing, over)) {
                roles.role.value = yours
                roles.held = history
                follower.state.value = was
                joinedAs = null
                val vm = joinStep()
                follow(vm, LINK)
                testScheduler.advanceUntilIdle()
                assertNull("$was: asked first", joinedAs)
                val asked = vm.ui.first { it?.sourceChange != null }!!.sourceChange!!
                assertEquals(history, asked.whose)
                assertTrue("said to go once they allow it, not now", asked.waits)
                vm.anotherSomeone()
                vm.chooseSource(
                    vm.ui
                        .first { it?.sourceChange?.another == true }!!
                        .sourceChange!!
                        .spec,
                )
                vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }
                assertEquals(AskedBeside("theirs", "person-1", same = false), sent())
                assertEquals("the source changes with the history, when they allow it", yours, roles.role.value)
                assertTrue("$events", events.isEmpty())
            }
        }

    /** #392: she stopped sharing and invites again: months of her history went, unasked. */
    @Test
    fun `the link that ended, a new invite of the same person - nothing is asked and the history stays`() =
        runTest {
            roles.role.value = SourceSpec.TheirSukrara
            roles.held = history
            follower.state.value = expired().copy(status = FollowStatus.Revoked, beside = null)
            val vm = joinStep()
            follow(vm, LINK)
            val sent = vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }!!
            assertNull("the link is the source and the history hers", (sent.follow as FollowState.Following).beside)
            assertNull(sent.sourceChange)
        }

    /** #392: the answer holds for the first invite opened after it, and for no other person's. */
    @Test
    fun `your other phone picked with nothing that reads - its invite asks nothing more, the next person's does`() =
        runTest {
            reads = { false }
            roles.role.value = SourceSpec(Person.Yours, SourceKind.Sensor)
            roles.held = history
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.chooseSource(SourceSpec(Person.Yours, SourceKind.Sukrara))
            vm.ui.first { it?.step == SetupStep.Join }
            follow(vm, LINK)
            val sent = vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }!!
            assertNull((sent.follow as FollowState.Following).beside)

            follower.state.value = expired().copy(beside = null)
            joinedAs = null
            follow(vm, BEN)
            vm.ui.first { it?.sourceChange?.whose != null }
            assertNull(joinedAs)
        }

    /** #392: following someone picked where nothing reads any more: the history was someone else's too, and it went unasked at *Follow*. */
    @Test
    fun `someone else's Sukrara after someone else's dead source - asked whose the history is before anything is sent`() =
        runTest {
            reads = { false }
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.held = history
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            follow(vm, LINK)
            vm.ui.first { it?.sourceChange?.whose != null }
            assertNull(joinedAs)
            vm.chooseSource(SourceSpec.TheirSukrara)
            val sent = vm.ui.first { (it?.follow as? FollowState.Following)?.status == FollowStatus.Requested }!!
            assertNull("the same person: the link is the source", (sent.follow as FollowState.Following).beside)
            assertTrue("$events", events.none { it.startsWith("leave") })
        }

    /** #392: *Stop following* › *Keep it*, then someone else's glucose another way: two people can be someone else. */
    @Test
    fun `a history kept with no source - another source of someone else's asks whose it is`() =
        runTest {
            val llu = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.role.value = null
            roles.keptFor = Person.Theirs
            roles.held = history
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(llu)
            testScheduler.advanceUntilIdle()
            assertTrue("$events", events.none { it.startsWith("source:") })
            assertEquals(
                history,
                vm.ui
                    .first { it?.sourceChange != null }!!
                    .sourceChange!!
                    .whose,
            )
            vm.anotherSomeone()
            vm.chooseSource(llu)
            vm.ui.first { roles.role.value == llu }
            assertTrue("someone else's: it goes first: $events", events.indexOf("leave:${llu.kind.id}") in 0 until events.size)
        }

    /** #392: the key can't be read for a moment: the request behind it is no follow that could be the source at once. */
    @Test
    fun `another Sukrara picked while the follow can't be read - the source in use stays`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            roles.role.value = llu
            follower.state.value = FollowState.Unreadable(true)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            assertEquals(llu, roles.role.value)
            assertTrue("$events", events.isEmpty())
        }

    private fun expired() =
        FollowState.Following(
            FollowStatus.Expired,
            Profile("Ana", null),
            "0420",
            false,
            null,
            emptyMap(),
            beside = AskedBeside("theirs", "person-1", same = true),
            identity = INVITE.identity.hex,
        )

    @Test
    fun `with nothing that reads, another Sukrara is the source at once as before`() =
        runTest {
            reads = { false }
            roles.role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.chooseSource(SourceSpec.TheirSukrara)
            vm.ui.first { it?.step == SetupStep.Join }
            assertEquals(SourceSpec.TheirSukrara, roles.role.value)
        }

    @Test
    fun `an opened invite is looked up once by itself and Cancel or Back sends nothing`() =
        runTest {
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it != null }
            vm.chooseSource(SourceSpec.TheirSukrara)
            assertEquals(SetupStep.Join, vm.ui.first { it?.step == SetupStep.Join }!!.step)
            vm.lookUp(LINK, opened = true)
            // a rotation draws the step again: the same opened link isn't looked up twice
            vm.lookUp(LINK, opened = true)
            assertEquals(listOf(LINK), lookups)
            assertEquals(JoinUi.Confirm(INVITE), vm.ui.first { it?.join is JoinUi.Confirm }!!.join)
            vm.cancelInvite()
            assertEquals(JoinUi.Idle, vm.ui.first { it?.join == JoinUi.Idle }!!.join)
            assertNull(joinedAs)
            // looked up again (by hand): Back is Cancel and the step stays
            vm.lookUp(LINK)
            vm.ui.first { it?.join is JoinUi.Confirm }
            var left = false
            vm.back { left = true }
            assertEquals(JoinUi.Idle, vm.ui.first { it?.join == JoinUi.Idle }!!.join)
            assertEquals(SetupStep.Join, vm.ui.value!!.step)
            assertFalse(left)
            assertNull(joinedAs)
            // Follow without an invite shown does nothing
            vm.join("Bea")
            assertNull(joinedAs)
        }

    @Test
    fun `confirm writes exactly the shown thresholds to the runtime's store`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it != null }
            vm.editThreshold(AlertKind.LOW, 75.0)
            assertEquals(
                70.0,
                alerts.settings.value
                    .rule(AlertKind.LOW)
                    .threshold,
                0.0,
            )
            vm.confirmAlerts()
            assertEquals(
                75.0,
                alerts.settings.value
                    .rule(AlertKind.LOW)
                    .threshold,
                0.0,
            )
            assertTrue(SetupStep.Alerts in record.data.first().completed)
            // the confirmation is recorded where Settings › Alerts reads it
            assertTrue(
                vm.ui
                    .first { it?.facts?.alertsConfirmed == true }!!
                    .facts.alertsConfirmed,
            )
        }

    @Test
    fun `restore is refused while the gate is closed`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it != null }
            vm.restore("nsec1abc", null)
            assertTrue("restore" !in sharing.calls)
        }

    @Test
    fun `with a live reading the restore runs, and a wrong password stays on the step`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            hub.live(clock)
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it != null }
            vm.restore("ncryptsec1abc", "wrong")
            assertEquals(listOf("restore"), sharing.calls)
            assertEquals(RestoreUi.Failed(RestoreIdentity.Result.WrongPassword), vm.ui.first { it?.restore is RestoreUi.Failed }!!.restore)
            assertTrue(SetupStep.Identity !in record.data.first().completed)
            assertTrue(sharing.calls.none { it.startsWith("startFresh") })
        }

    @Test
    fun `opened from Settings › Sharing, setup shows the identity step alone, then leaves`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            // setup finished with the alerts still to confirm and the identity skipped
            record.update {
                SetupRecord(
                    completed = setOf(SetupStep.Welcome, SetupStep.Permissions, SetupStep.Sensor),
                    skipped = setOf(SetupStep.Identity),
                )
            }
            val vm = vm(startAt = SetupStep.Identity)
            vm.ui.launchIn(backgroundScope)
            val u = vm.ui.first { it != null }!!
            assertEquals(SetupStep.Identity, u.step)
            assertTrue(u.single)
            vm.startFresh(Profile("Alex", null))
            assertEquals(null, vm.ui.first { it?.step != SetupStep.Identity }!!.step)
        }

    @Test
    fun `bring your history back records the step before Import history opens, and Back skips it`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            val before = setOf(SetupStep.Welcome, SetupStep.Permissions, SetupStep.Sensor, SetupStep.Alerts, SetupStep.Identity)
            record.update { SetupRecord(completed = before) }
            val vm = vm(startAt = SetupStep.History)
            vm.ui.launchIn(backgroundScope)
            assertEquals(SetupStep.History, vm.ui.first { it?.step != null }!!.step)
            var opened = false
            vm.openHistoryImport { opened = SetupStep.History in recorded().completed }
            vm.ui.first { it?.step == null }
            assertTrue("recorded first", opened)

            record.update { SetupRecord(completed = before) }
            val again = vm(startAt = SetupStep.History)
            again.ui.launchIn(backgroundScope)
            again.ui.first { it?.step == SetupStep.History }
            var left = false
            again.back { left = true }
            record.data.first { SetupStep.History in it.skipped }
            assertTrue(left)
        }

    /** Setup finished with the sensor and the alerts skipped (home's banner: *Alerts not confirmed*). */
    private suspend fun finishedWithTwoSkipped(): Set<SetupStep> {
        roles.role.value = SourceSpec.YourSensor
        sharing.state.value = OwnerShareState.Sharing(1, emptyList(), emptyList(), emptyMap(), 0, 0)
        val skipped = setOf(SetupStep.Sensor, SetupStep.Alerts)
        record.update {
            SetupRecord(
                completed = setOf(SetupStep.Welcome, SetupStep.Permissions, SetupStep.Identity, SetupStep.History),
                skipped = skipped,
            )
        }
        return skipped
    }

    @Test
    fun `Finish setup walks every skipped step, alerts first, and Later keeps each on the card`() =
        runTest {
            val skipped = finishedWithTwoSkipped()
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            val first = vm.ui.first { it != null }!!
            assertEquals(SetupStep.Alerts, first.step)
            assertTrue(first.single && !first.canBack)
            // shown alone, the step is still recorded as skipped: leaving now can't drop it from the card
            assertEquals(skipped, recorded().skipped)
            vm.skip(SetupStep.Alerts)
            assertEquals(SetupStep.Sensor, vm.ui.first { it?.step != SetupStep.Alerts }!!.step)
            // Back on a step shown alone leaves it skipped and opens nothing else
            var left = false
            vm.back { left = true }
            assertTrue(left)
            assertEquals(skipped, recorded().skipped)
        }

    @Test
    fun `Finish setup resumes on the same step after a rotation or a process death, then moves on`() =
        runTest {
            finishedWithTwoSkipped()
            val saved = SavedStateHandle()
            val before = vm(saved = saved)
            before.ui.launchIn(backgroundScope)
            before.ui.first { it?.step == SetupStep.Alerts }
            before.skip(SetupStep.Alerts)
            before.ui.first { it?.step == SetupStep.Sensor }

            val after = vm(saved = saved.restored())
            after.ui.launchIn(backgroundScope)
            val u = after.ui.first { it != null }!!
            assertEquals(SetupStep.Sensor, u.step)
            assertTrue(u.single)
            // Later on the last one: home (the alerts step, already shown in this visit, doesn't come back)
            after.skip(SetupStep.Sensor)
            assertEquals(null, after.ui.first { it?.step != SetupStep.Sensor }!!.step)
        }

    @Test
    fun `opened from home with the walk left half-way, setup resumes the walk exactly there`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            record.update { SetupRecord(completed = setOf(SetupStep.Welcome, SetupStep.Permissions), skipped = setOf(SetupStep.Sensor)) }
            assertEquals(SetupCard.Resume(SetupStep.Alerts), module.card.first())
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            val u = vm.ui.first { it != null }!!
            assertEquals(SetupStep.Alerts, u.step)
            assertEquals(6, u.index)
            assertTrue(!u.single && u.canBack)
        }

    @Test
    fun `Back after the source returns to the picker, then to the first step, which leaves and keeps the banner`() =
        runTest {
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.continueWelcome()
            vm.ui.first { it?.step == SetupStep.Person }
            vm.chooseSource(SourceSpec.YourSensor)
            val u = vm.ui.first { it?.step == SetupStep.Permissions }!!
            // #267: the pick acted on tap, so Back takes it back to the picker, the source in use marked
            assertTrue(u.canBack)
            vm.back {}
            assertEquals(
                SourceSpec.YourSensor,
                vm.ui
                    .first { it?.step == SetupStep.Source }!!
                    .facts.spec,
            )
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Person }
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Welcome }
            var left = false
            vm.back { left = true }
            assertTrue(left)
            assertEquals(SetupRecord(completed = setOf(SetupStep.Welcome)), recorded())
            assertEquals(SetupCard.Resume(SetupStep.Permissions), module.card.first())
            // nothing pops up by itself meanwhile: history waits for its place at the end of the walk
            assertFalse(module.historyDue.first())
        }

    @Test
    fun `Back to the picker and another pick replaces a source that isn't set up, without a question`() =
        runTest {
            reads = { false }
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.continueWelcome()
            vm.ui.first { it?.step == SetupStep.Person }
            vm.reviewSource(SourceSpec.YourSensor)
            vm.ui.first { it?.step == SetupStep.Permissions }
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Source }
            events.clear()
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            vm.reviewSource(llu)
            assertEquals(SetupStep.Permissions, vm.ui.first { it?.step == SetupStep.Permissions }!!.step)
            assertEquals(llu, roles.role.value)
            assertEquals(listOf("source:yours:libreLinkUp", "start"), events)
            // the one in use again: on to the walk, nothing stored
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Source }
            events.clear()
            vm.reviewSource(llu)
            vm.ui.first { it?.step == SetupStep.Permissions }
            assertTrue(events.isEmpty())
        }

    @Test
    fun `a sensor that reads switches to LibreLinkUp only once it connects, and Back from Connect changes nothing`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            hub.live(clock)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)

            // the sensor delivers: *Switch to LibreLinkUp?* first
            vm.reviewSource(llu)
            assertEquals(
                llu,
                vm.ui
                    .first { it?.sourceChange != null }!!
                    .sourceChange!!
                    .spec,
            )
            vm.chooseSource(llu)
            val connect = vm.ui.first { it?.step == SetupStep.Sensor }!!
            assertEquals(llu, connect.connecting)
            // nothing changed yet: the sensor stays the source
            assertEquals(SourceSpec.YourSensor, roles.role.value)
            assertTrue(events.isEmpty())

            // Back: the picker, nothing changed
            var left = false
            vm.back { left = true }
            assertFalse(left)
            assertEquals(null, vm.ui.first { it?.step == SetupStep.Source }!!.connecting)
            assertEquals(SourceSpec.YourSensor, roles.role.value)

            // again, and the sign-in is accepted: LibreLinkUp replaces the sensor now
            vm.reviewSource(llu)
            vm.ui.first { it?.sourceChange != null }
            vm.chooseSource(llu)
            vm.ui.first { it?.connecting == llu }
            lluOutcome = LluConnectOutcome.Connected
            vm.connectLlu("alex@example.com", "secret")
            assertEquals(null, vm.ui.first { it?.connecting == null && roles.role.value == llu }!!.connecting)
            assertEquals(listOf("source:yours:libreLinkUp", "start"), events.take(2))
        }

    private val held = HistoryLoss(60, 2, Instant.EPOCH, Instant.EPOCH.plusSeconds(3600))

    /** Another site: the same person's keeps the history, someone else's deletes it after saying what goes. */
    @Test
    fun `another Nightscout site asks whose it is, and only someone else's deletes the history`() =
        runTest {
            val theirs = SourceSpec(Person.Theirs, SourceKind.Nightscout)
            roles.role.value = theirs
            roles.held = held
            otherSite = true
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Sensor)
            vm.ui.launchIn(backgroundScope)
            vm.connectSite("leo", "token")
            assertEquals(SiteWhose("ana.example", "leo.example", Person.Theirs, held), vm.site.first { it.whose != null }.whose)
            assertTrue(events.isEmpty())

            // *Cancel*: the site read stays
            vm.cancelSiteAnswer()
            vm.site.first { it.whose == null }
            assertTrue(events.isEmpty())

            // the same person's
            vm.connectSite("leo", "token")
            vm.site.first { it.whose != null }
            vm.answerSite(same = true)
            vm.site.first { it.result == SiteConnectResult.Connected }
            assertEquals(listOf("site:leo", "start"), events)
            events.clear()

            // someone else's: what goes is said first
            vm.connectSite("leo", "token")
            vm.site.first { it.whose != null }
            vm.answerSite(same = false)
            assertEquals(
                held,
                vm.site
                    .first { it.whose?.deleting == true }
                    .whose!!
                    .loss,
            )
            assertTrue(events.isEmpty())
            vm.answerSite(same = false)
            vm.site.first { it.result == SiteConnectResult.Connected }
            assertEquals(listOf("reset", "leave:nightscout", "site:leo", "start"), events)
        }

    /** Read as your own, it would be shared and uploaded as yours: someone else's site makes it someone else's glucose. */
    @Test
    fun `someone else's site over your own makes it someone else's glucose`() =
        runTest {
            roles.role.value = SourceSpec(Person.Yours, SourceKind.Nightscout)
            roles.held = held
            otherSite = true
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Sensor)
            vm.ui.launchIn(backgroundScope)
            vm.connectSite("leo", "token")
            vm.site.first { it.whose != null }
            vm.answerSite(same = false)
            vm.answerSite(same = false)
            vm.site.first { it.result == SiteConnectResult.Connected }
            assertEquals(listOf("reset", "source:theirs:nightscout", "site:leo", "start"), events)
        }

    /** [other] tapped while [used] is the source: true = asked first and nothing stored, false = stored at once. */
    private suspend fun TestScope.asks(
        used: SourceSpec,
        other: SourceSpec,
        readings: List<Reading>,
    ): Boolean {
        roles.role.value = used
        record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
        hub.state.value = hub.state.value.copy(spec = used, latest = readings.lastOrNull(), recent = readings)
        val vm = vm(startAt = SetupStep.Source)
        vm.ui.launchIn(backgroundScope)
        vm.ui.first { it?.step == SetupStep.Source }
        vm.reviewSource(other)
        val asked = vm.ui.first { it?.sourceChange != null || roles.role.value == other }!!.sourceChange != null
        assertEquals("nothing stored while it asks", if (asked) used else other, roles.role.value)
        return asked
    }

    /**
     * The walks of Dexcom Share: LibreLinkUp in use, without a reading of its own yet or with the newest one still the
     * source's before, was dropped unasked by a tap on Dexcom Share, signed out: nothing was read any more.
     */
    @Test
    fun `a source set up to read is never replaced unasked, whatever it brought`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            val share = SourceSpec(Person.Yours, SourceKind.DexcomShare)
            val own = Reading(clock.now().minusSeconds(240), 118, null, SourceId.LibreLinkUp)
            val before = Reading(clock.now().minusSeconds(60), 120, null, SourceId.DexcomShare)
            assertTrue("no reading at all", asks(llu, share, emptyList()))
            assertTrue("only the one before's", asks(llu, share, listOf(before)))
            assertTrue("the newest is the one before's", asks(llu, share, listOf(own, before)))
            assertTrue("a sensor paired and silent", asks(SourceSpec.YourSensor, share, emptyList()))
            assertTrue("a Sukrara followed and silent", asks(SourceSpec(Person.Yours, SourceKind.Sukrara), share, emptyList()))
        }

    @Test
    fun `a source that isn't set up has nothing to lose, though the history has its readings`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            val share = SourceSpec(Person.Yours, SourceKind.DexcomShare)
            val old = Reading(clock.now().minusSeconds(60), 120, null, SourceId.DexcomShare)
            reads = { it != share && it != SourceSpec.YourSensor }
            assertFalse("signed out", asks(share, llu, listOf(old)))
            assertFalse("no sensor paired", asks(SourceSpec.YourSensor, llu, emptyList()))
        }

    /** What the question promises: the source in use reads on until the other one connects. */
    @Test
    fun `after the question too, nothing is stored before the other source connects`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            val share = SourceSpec(Person.Yours, SourceKind.DexcomShare)
            roles.role.value = llu
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.reviewSource(share)
            vm.ui.first { it?.sourceChange != null }
            vm.chooseSource(share)
            vm.ui.first { it?.connecting == share }
            assertEquals(llu, roles.role.value)
        }

    /** Dexcom Share picked over the sensor: nothing changes until an account is read, one without glucose too. */
    @Test
    fun `Dexcom Share replaces the source once it is signed in, an account without glucose only when the person says so`() =
        runTest {
            val share = SourceSpec(Person.Yours, SourceKind.DexcomShare)
            roles.role.value = SourceSpec.YourSensor
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            hub.live(clock)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.dexcom.launchIn(backgroundScope)
            vm.reviewSource(share)
            vm.ui.first { it?.sourceChange != null }
            vm.chooseSource(share)
            assertEquals(SetupStep.Sensor, vm.ui.first { it?.connecting == share }!!.step)
            assertTrue(events.isEmpty())

            dexcomOutcome = DexcomConnectOutcome.Refused
            runCurrent()
            vm.connectDexcom(DexcomCountry.Another, "ana", "typo")
            assertEquals(DexcomConnectOutcome.Refused, vm.dexcom.value.result)
            assertFalse(vm.dexcom.value.waiting)

            dexcomOutcome = DexcomConnectOutcome.NoGlucose
            vm.connectDexcom(DexcomCountry.UnitedStates, "ana", "right")
            assertTrue(vm.dexcom.value.waiting)
            // no answer on *Try again*: the step stays, and says it
            dexcomOutcome = DexcomConnectOutcome.Unreachable
            vm.recheckDexcom()
            assertTrue(vm.dexcom.value.waiting)
            assertEquals(DexcomConnectOutcome.Unreachable, vm.dexcom.value.result)
            assertEquals(listOf("dexcom:Another:ana", "dexcom:UnitedStates:ana"), events)
            assertEquals(SourceSpec.YourSensor, roles.role.value)
            vm.changeDexcom()
            assertFalse(vm.dexcom.value.waiting)
            events.clear()

            dexcomOutcome = DexcomConnectOutcome.NoGlucose
            vm.connectDexcom(DexcomCountry.UnitedStates, "ana", "right")
            vm.useDexcomAnyway()
            vm.ui.first { it?.connecting == null && roles.role.value == share }
            assertEquals(listOf("dexcom:UnitedStates:ana", "accept:false", "source:yours:dexcomShare", "start"), events.take(4))
        }

    /** Share never says whose an account is: another one asks, and only someone else's deletes the history. */
    @Test
    fun `another Dexcom account asks whose it is, and only someone else's deletes the history`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.DexcomShare)
            roles.held = held
            dexcomOutcome = DexcomConnectOutcome.Whose
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Sensor)
            vm.ui.launchIn(backgroundScope)
            vm.dexcom.launchIn(backgroundScope)
            val sign = { vm.connectDexcom(DexcomCountry.Japan, "leo", "right") }
            runCurrent()
            sign()
            assertEquals(DexcomWhose(Person.Theirs, held), vm.dexcom.value.whose)
            vm.cancelDexcomAnswer()
            assertEquals(null, vm.dexcom.value.whose)
            assertEquals(listOf("dexcom:Japan:leo", "discard"), events)
            events.clear()

            sign()
            vm.answerDexcom(same = true)
            assertEquals(listOf("dexcom:Japan:leo", "accept:true", "start"), events)
            events.clear()

            sign()
            vm.answerDexcom(same = false)
            assertTrue(
                vm.dexcom.value.whose!!
                    .deleting,
            )
            assertEquals(listOf("dexcom:Japan:leo"), events)
            vm.answerDexcom(same = false)
            assertEquals(listOf("dexcom:Japan:leo", "reset", "leave:null", "accept:false", "start"), events)
            events.clear()

            // over your own: it becomes someone else's glucose, never uploaded nor shared as yours
            roles.role.value = SourceSpec(Person.Yours, SourceKind.DexcomShare)
            roles.held = held
            sign()
            vm.answerDexcom(same = false)
            vm.answerDexcom(same = false)
            assertEquals(listOf("dexcom:Japan:leo", "reset", "source:theirs:dexcomShare", "accept:false", "start"), events)
        }

    /** With nothing here to lose, or while another source is read, another account isn't asked about. */
    @Test
    fun `another Dexcom account with no history here is read at once`() =
        runTest {
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.DexcomShare)
            dexcomOutcome = DexcomConnectOutcome.Whose
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Sensor)
            vm.ui.launchIn(backgroundScope)
            vm.dexcom.launchIn(backgroundScope)
            runCurrent()
            vm.connectDexcom(DexcomCountry.Another, "leo", "right")
            assertEquals(listOf("dexcom:Another:leo", "accept:false", "start"), events)
        }

    /** Ana on LibreLinkUp, then CareLink: two people can be someone else, so the history asks whose it is. */
    @Test
    fun `someone else's glucose from another source asks whether it is the same person`() =
        runTest {
            roles.held = held
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val careLink = SourceSpec(Person.Theirs, SourceKind.MiniMed)
            for (same in listOf(true, false)) {
                events.clear()
                roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
                val vm = vm(startAt = SetupStep.Source)
                vm.ui.launchIn(backgroundScope)
                vm.ui.first { it?.step == SetupStep.Source }
                vm.reviewSource(careLink)
                val change = vm.ui.first { it?.sourceChange != null }!!.sourceChange!!
                assertEquals(held, change.whose)
                assertEquals(null, change.loss)
                if (!same) {
                    vm.anotherSomeone()
                    assertEquals(
                        held,
                        vm.ui
                            .first { it?.sourceChange?.another == true }!!
                            .sourceChange!!
                            .loss,
                    )
                }
                vm.chooseSource(careLink)
                vm.ui.first { roles.role.value == careLink }
                assertEquals("said to be the same one's", same, roles.same)
                assertEquals(
                    if (same) listOf("source:theirs:miniMed") else listOf("reset", "leave:miniMed", "source:theirs:miniMed"),
                    events.filter { it != "start" },
                )
            }
        }

    /** Nothing stored yet, so nothing is asked: nobody said that it is the same person, and what was said of a pump is void. */
    @Test
    fun `someone else's glucose from another source with no history isn't taken for the same person's`() =
        runTest {
            roles.held = null
            reads = { false }
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            roles.role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            roles.same = true
            vm.reviewSource(SourceSpec(Person.Theirs, SourceKind.MiniMed))
            vm.ui.first { roles.role.value?.kind == SourceKind.MiniMed }
            assertFalse(roles.same)
        }

    /** Your own glucose is yours wherever it comes from: whose it is isn't asked. */
    @Test
    fun `your own glucose from another source keeps the history, and nobody asks whose it is`() =
        runTest {
            roles.role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            roles.held = held
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            val miniMed = SourceSpec(Person.Yours, SourceKind.MiniMed)
            vm.reviewSource(miniMed)
            val change = vm.ui.first { it?.sourceChange != null }!!.sourceChange!!
            assertNull(change.whose)
            assertNull(change.loss)
            vm.chooseSource(miniMed)
            vm.ui.first { roles.role.value?.kind == SourceKind.MiniMed }
            assertTrue(events.none { it.startsWith("leave") })
        }

    @Test
    fun `a step reached with Back is where setup resumes after a process death`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            val saved = SavedStateHandle()
            val before = vm(saved = saved)
            before.ui.launchIn(backgroundScope)
            before.ui.first { it?.step == SetupStep.Permissions }
            before.completePermissions()
            before.ui.first { it?.step == SetupStep.Sensor }
            before.back {}
            before.ui.first { it?.step == SetupStep.Permissions }

            val after = vm(saved = saved.restored())
            after.ui.launchIn(backgroundScope)
            assertEquals(SetupStep.Permissions, after.ui.first { it != null }!!.step)
            // its answer is kept: Continue goes on to the first unanswered step
            after.completePermissions()
            assertEquals(SetupStep.Sensor, after.ui.first { it?.step != SetupStep.Permissions }!!.step)
        }

    @Test
    fun `Settings › Source's Whose glucose goes on to the source, Back returns to the cards, no counter`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val vm = vm(startAt = SetupStep.Person)
            vm.ui.launchIn(backgroundScope)
            val person = vm.ui.first { it?.step == SetupStep.Person }!!
            assertTrue(person.single && person.visit)
            // a step opened from Settings is no walk: no "Step 2 of 6"
            assertEquals(0, person.count)
            vm.choosePerson(Person.Theirs)
            assertEquals(Person.Theirs, vm.ui.first { it?.step == SetupStep.Source }!!.person)
            var left = false
            vm.back { left = true }
            assertFalse(left)
            // the cards again, the pick kept; nothing stored
            assertEquals(Person.Theirs, vm.ui.first { it?.step == SetupStep.Person }!!.person)
            assertEquals(SourceSpec.YourSensor, roles.role.value)
            vm.back { left = true }
            assertTrue(left)
        }

    @Test
    fun `Nightscout to Juggluco goes on to Connect Juggluco, the site's last reading proves nothing, Appendix G finding 19`() =
        runTest {
            val site = SourceSpec(Person.Yours, SourceKind.Nightscout)
            roles.role.value = site
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            hub.state.value =
                hub.state.value.copy(
                    spec = site,
                    latest = Reading(clock.now(), 120, null, SourceId.Nightscout),
                    source = SourceStatus.Live(clock.now()),
                )
            val vm = vm(startAt = SetupStep.Source)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Source }
            val juggluco = SourceSpec(Person.Yours, SourceKind.PhoneApp)
            vm.chooseSource(juggluco)
            assertEquals(SetupStep.Sensor, vm.ui.first { it?.step != SetupStep.Source }!!.step)
        }

    @Test
    fun `a change of whose glucose on LibreLinkUp picks again and confirms on the Connect step, Appendix G finding 4`() =
        runTest {
            val theirs = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            roles.role.value = theirs
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            // Ana's glucose arrives live from LibreLinkUp
            hub.state.value =
                hub.state.value.copy(
                    spec = theirs,
                    latest = Reading(clock.now(), 120, null, SourceId.LibreLinkUp),
                    source = SourceStatus.Live(clock.now()),
                )
            val vm = vm(startAt = SetupStep.Person)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Person }
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Source }
            val yours = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            vm.chooseSource(yours)
            // never Ana's live reading taken as yours: the Connect step shows, and LibreLinkUp picks again
            assertEquals(SetupStep.Sensor, vm.ui.first { it?.step != SetupStep.Source }!!.step)
            assertEquals(listOf("reset", "source:yours:libreLinkUp", "start", "llu:recheck"), events.take(4))
        }

    @Test
    fun `pairing a sensor while someone else's glucose shows asks to delete their history first, Appendix G finding 11`() =
        runTest {
            val theirs = SourceSpec(Person.Theirs, SourceKind.PhoneApp)
            roles.role.value = theirs
            record.update { SetupRecord(completed = SetupStep.entries.toSet()) }
            val loss = HistoryLoss(1440, 4, Instant.parse("2026-11-17T08:00:00Z"), Instant.parse("2026-11-18T07:00:00Z"))
            roles.loss = loss
            val saved = SavedStateHandle()
            val vm = vm(startAt = SetupStep.Source, saved = saved, review = SourceSpec.YourSensor)
            vm.ui.launchIn(backgroundScope)
            val asked = vm.ui.first { it?.sourceChange != null }!!
            val about = AskedAbout("person-1", "${theirs.person.id}/${theirs.kind.id}")
            assertEquals(SourceChange(SourceSpec.YourSensor, loss, replaces = theirs, about = about), asked.sourceChange)
            assertEquals(Person.Yours, asked.person)
            // Cancel: still theirs, nothing deleted; a rotation doesn't ask again by itself
            vm.cancelSource()
            vm.ui.first { it?.sourceChange == null }
            assertEquals(theirs, roles.role.value)
            assertTrue(events.isEmpty())
            val again = vm(startAt = SetupStep.Source, saved = saved.restored(), review = SourceSpec.YourSensor)
            again.ui.launchIn(backgroundScope)
            assertNull(again.ui.first { it != null }!!.sourceChange)
            // Delete and continue: yours, then the sensor step (the pairing)
            vm.reviewSource(SourceSpec.YourSensor)
            vm.ui.first { it?.sourceChange != null }
            vm.chooseSource(SourceSpec.YourSensor)
            assertEquals(SourceSpec.YourSensor, roles.role.value)
            assertEquals(SetupStep.Sensor, vm.ui.first { it?.step == SetupStep.Sensor }!!.step)
        }

    @Test
    fun `Settings' Set up sharing shows the identity step alone, and Back changes nothing`() =
        runTest {
            roles.role.value = SourceSpec.YourSensor
            // a walk left on the alert step: the identity step was never reached
            val walk = SetupRecord(completed = setOf(SetupStep.Welcome, SetupStep.Permissions, SetupStep.Sensor))
            record.update { walk }
            val vm = vm(startAt = SetupStep.Identity)
            vm.ui.launchIn(backgroundScope)
            val u = vm.ui.first { it != null }!!
            assertEquals(SetupStep.Identity, u.step)
            assertTrue(u.single)
            var left = false
            vm.back { left = true }
            assertTrue(left)
            assertEquals(walk, recorded())
            assertEquals(SetupCard.Resume(SetupStep.Alerts), module.card.first())
        }

    @Test
    fun `setup asks the pump before the source, and a pump that brings the glucose is the source`() =
        runTest {
            asksPump = true
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Welcome }
            vm.continueWelcome()
            vm.ui.first { it?.step == SetupStep.Person }
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Pump }
            vm.choosePump(PumpSystem.Nightscout)
            vm.ui.first { SetupStep.Pump in it!!.record.completed && it.facts.spec != null }
            assertEquals(SourceSpec(Person.Yours, SourceKind.Nightscout), roles.role.value)
            assertEquals(PumpSystem.Nightscout, pump.value)
            // stored with its source, never before it
            assertTrue(events.indexOf("pump:nightscout") > events.indexOf("source:yours:nightscout"))
        }

    @Test
    fun `no pump goes on to the source, and Back from there returns to the pump, then to whose glucose`() =
        runTest {
            asksPump = true
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Welcome }
            vm.continueWelcome()
            vm.ui.first { it?.step == SetupStep.Person }
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Pump }
            assertTrue("nothing stored before the answer", events.isEmpty())
            vm.choosePump(null)
            assertEquals(Person.Yours, vm.ui.first { it?.step == SetupStep.Source }!!.person)
            assertEquals(listOf("pump:null"), events)
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Pump }
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Person }
            vm.choosePerson(Person.Yours)
            vm.ui.first { it?.step == SetupStep.Pump }
            vm.choosePump(null)
            vm.ui.first { it?.step == SetupStep.Source }
            events.clear()
            vm.reviewSource(SourceSpec.YourSensor)
            vm.ui.first { it?.step == SetupStep.Permissions }
            assertEquals(listOf("reset", "source:yours:sensor", "start"), events.filter { !it.startsWith("pump:") })
        }

    @Test
    fun `someone else's glucose has no pump question, and Back from its source returns to whose glucose`() =
        runTest {
            asksPump = true
            val vm = vm()
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Welcome }
            vm.continueWelcome()
            vm.ui.first { it?.step == SetupStep.Person }
            vm.choosePerson(Person.Theirs)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Person }
            assertTrue(events.isEmpty())
        }

    /** Settings › Source › *Choose pump*: the walk skips it there, the page opens (a parent's phone may run the child's). */
    @Test
    fun `Choose pump opens with someone else's glucose and with another Sukrara's`() =
        runTest {
            asksPump = true
            val sources =
                listOf(
                    SourceSpec(Person.Theirs, SourceKind.PhoneApp),
                    SourceSpec.TheirSukrara,
                    SourceSpec(Person.Yours, SourceKind.Sukrara),
                )
            for (spec in sources) {
                roles.role.value = spec
                val vm = vm(startAt = SetupStep.Pump)
                val ui = vm.ui.first { it != null }!!
                assertEquals("$spec", SetupStep.Pump, ui.step)
                assertTrue(ui.visit)
            }
        }

    @Test
    fun `no pump while the pump brings the glucose asks for the new source, and nothing stops before it is there`() =
        runTest {
            asksPump = true
            roles.role.value = SourceSpec(Person.Yours, SourceKind.MiniMed)
            pump.value = PumpSystem.MiniMed
            val vm = vm(startAt = SetupStep.Pump)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Pump }
            vm.choosePump(null)
            val asked = vm.ui.first { it?.step == SetupStep.Source && it.pending != null }!!
            assertEquals(PendingPump(null, PumpSystem.MiniMed), asked.pending)
            assertEquals(PumpSystem.MiniMed, pump.value)
            // Back keeps the pump
            vm.back {}
            vm.ui.first { it?.step == SetupStep.Pump && it.pending == null }
            assertEquals(PumpSystem.MiniMed, pump.value)
            assertTrue(events.isEmpty())
            // the new source takes the place of both
            vm.choosePump(null)
            vm.ui.first { it?.step == SetupStep.Source }
            vm.chooseSource(SourceSpec.YourSensor)
            vm.ui.first { it?.facts?.spec == SourceSpec.YourSensor }
            assertEquals(listOf("source:yours:sensor", "pump:null"), events.filter { it != "start" })
            assertNull(pump.value)
        }

    @Test
    fun `a pump apart from the glucose is stored at once and the glucose stays as it is`() =
        runTest {
            asksPump = true
            roles.role.value = SourceSpec.YourSensor
            val vm = vm(startAt = SetupStep.Pump)
            vm.ui.launchIn(backgroundScope)
            vm.ui.first { it?.step == SetupStep.Pump }
            vm.choosePump(PumpSystem.Other)
            vm.ui.first { it?.step == null }
            assertEquals(listOf("pump:other"), events)
            assertEquals(SourceSpec.YourSensor, roles.role.value)
        }
}

private const val LINK = "https://sukrara.mauri.app/join#AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
private val INVITE = Invite(PublicKeyHex("ab".repeat(32)), "t".repeat(22), Long.MAX_VALUE, emptyList(), Profile("Ana", null))

/** Another person's invite. */
private const val BEN = "https://sukrara.mauri.app/join#BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"
private val BENS = Invite(PublicKeyHex("cd".repeat(32)), "u".repeat(22), Long.MAX_VALUE, emptyList(), Profile("Ben", null))
