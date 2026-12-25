// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * MiniMed over the process as it ships and tools/carelink-probe/fake.py on this machine: what would hurt somebody without a word if it
 * went wrong. A care partner follows Alex (`wearer_a`) and Leo (`wearer_e`); every own account has Alex's pump.
 */
class MiniMedProcessTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun with(block: (FakeCareLink) -> Unit) = FakeCareLink().use(block)

    private fun process(
        cl: FakeCareLink,
        vararg more: String,
    ) = LogicProcess(dir, "--carelink", cl.url, *more)

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    private val LogicProcess.account get() = last<Sources>().list.single { it.kind == KIND }

    private fun LogicProcess.until(
        what: String,
        s: Long = PATIENCE_S,
        so: () -> Boolean,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000
        while (!so()) {
            check(System.nanoTime() < end) { "not $what in $s s; $account; ${last<Glucose>()}; ${last<Pump>().let { it.modes to it.unheard }}" }
            Thread.sleep(50)
        }
    }

    private fun LogicProcess.choose(kind: String = KIND) = assertNull(ask { Choose(it, "yours", kind, history = history) })

    private fun LogicProcess.signIn(
        cl: FakeCareLink,
        who: String,
    ): String? {
        assertNull(ask { SignInPage(it, KIND, "ES") })
        val page = got.map { it.m }.filterIsInstance<Ok>().last { it.result != null }.result!!
        val at = cl.signsIn(Wire.decodeFromJsonElement(PageToSignIn.serializer(), page), who)
        return ask { SignIn(it, KIND, redirectedTo = at) }
    }

    private fun LogicProcess.live(who: String) = until("live") { account.state == "live" && account.reads == who && last<Glucose>().reading != null }

    private fun LogicProcess.picks(
        who: String,
        same: Boolean? = null,
    ) {
        assertNull(ask { Patient(it, KIND, who, same, history) })
        live(who)
    }

    /** *Try again*, and CareLink has answered about the glucose since. */
    private fun LogicProcess.asksAgain(cl: FakeCareLink) {
        val asked = cl.asked("/display/message")
        assertNull(ask { Retry(it, KIND) })
        until("asked again") { cl.asked("/display/message") > asked }
    }

    /** When each pause of the pump that shows ended; null = it lasts. */
    private fun LogicProcess.pauses(): List<Long?> =
        last<Pump>().modes.filter { it.getValue("kind").jsonPrimitive.content == "pause" }.map { it.getValue("end").jsonPrimitive.longOrNull }

    private fun LogicProcess.isPaused() = until("one pause, which lasts") { pauses().let { it.size == 1 && it.single() == null } }

    private fun LogicProcess.isPausedNoMore() = until("one pause, which ended") { pauses().let { it.size == 1 && it.single() != null } }

    /**
     * His pump is paused as another person is picked, and goes on meanwhile. Read again, the pause has its end: one that never had would
     * say so for good, and *Take insulin* on top of the pump's own corrections.
     */
    @Test fun aPauseEndsWhoeverIsReadMeanwhile() =
        with { cl ->
            cl.set("role=carepartner&pump=suspend")
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "sam"))
                p.picks(ALEX)
                p.isPaused()
                p.picks(LEO)
                p.isPaused()
                cl.set("pump=auto")
                p.picks(ALEX)
                p.isPausedNoMore()
                p.picks(LEO)
                p.isPausedNoMore()
            }
        }

    /** The same pump, read through her own account and then through one that follows her: it is the same pause, and has its end. */
    @Test fun aPauseEndsWhicheverAccountReadsIt() =
        with { cl ->
            cl.set("pump=suspend")
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "ana"))
                p.live("ana")
                p.isPaused()
                cl.set("role=carepartner&patients=one")
                assertNull(p.signIn(cl, "sam"))
                assertEquals(ALEX, p.account.waits?.id)
                val history = p.history
                p.picks(ALEX, same = true)
                assertEquals(history, p.history)
                p.isPaused()
                cl.set("pump=auto")
                p.asksAgain(cl)
                p.isPausedNoMore()
            }
        }

    /** Nobody uploads as the first sign-in is made: it brings glucose, and nothing of the pump. That is said, so nothing says *Take insulin*. */
    @Test fun aPumpNobodyHears() =
        with { cl ->
            cl.set("offline=1")
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "ana"))
                p.until("its glucose") { p.last<Glucose>().reading != null }
                Thread.sleep(2_000)
                assertEquals(null to true, p.last<Pump>().let { it.status to it.unheard })
                cl.set("offline=0")
                p.asksAgain(cl)
                p.until("its pump") { p.last<Pump>().let { it.status != null && !it.unheard } }
            }
        }

    /** What says nothing about the glucose is no answer of the source: it would keep *No data* quiet past the sensor's end. */
    @Test fun whatIsNoAnswer() =
        with { cl ->
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "ana"))
                p.live("ana")
                p.until("answered") { p.last<Glucose>().answered != null }
                for (how in listOf("empty", "page")) {
                    cl.set("display=$how")
                    Thread.sleep(2_000)
                    val answered = p.last<Glucose>().answered
                    p.asksAgain(cl)
                    Thread.sleep(1_500)
                    assertEquals(how, answered, p.last<Glucose>().answered)
                }
                val before = p.last<Glucose>().answered!!
                cl.set("display=ok")
                p.asksAgain(cl)
                p.until("answered again") { p.last<Glucose>().answered!! > before }
            }
        }

    /** Another account takes her place as her token is being renewed, and is taken back: hers goes on, by the new token and not by the used one. */
    @Test fun aSignInTakenBackAsTheTokenIsRenewed() =
        with { cl ->
            // so short that each call renews it
            cl.set("ttl=200")
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "ana"))
                p.live("ana")
                cl.set("role=carepartner&slow=4")
                val renewals = cl.renewals
                p.send(Retry(900, KIND))
                p.until("her token is being renewed") { cl.renewals > renewals }
                assertNull(p.signIn(cl, "sam"))
                assertEquals("sam" to null, p.account.let { it.account to it.reads })
                cl.set("slow=0")
                assertNull(p.ask { CancelSignIn(it, KIND) })
                assertEquals("ana" to "ana", p.account.let { it.account to it.reads })
                assertNull(p.ask { Retry(it, KIND) })
                p.live("ana")
                assertEquals(listOf(true), cl.alive("ana"))
                p.until("the other session's end") { cl.alive("sam") == listOf(false) }
            }
        }

    /** Sukrara ends as her token is being renewed: the new one is on the disk before it does, and the next start reads on. */
    @Test fun theEndWaitsForTheToken() =
        with { cl ->
            cl.set("ttl=200")
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "ana"))
                p.live("ana")
                cl.set("slow=0.7")
                val renewals = cl.renewals
                p.send(Retry(900, KIND))
                p.until("her token is being renewed") { cl.renewals > renewals }
                assertNull(p.ask { Quit(it) })
                assertEquals(0, p.ended(5))
            }
            cl.set("slow=0")
            process(cl).use { p ->
                p.ready()
                p.until("read on") { p.account.state == "live" }
                assertEquals(listOf(true), cl.alive("ana"))
            }
        }

    private fun LogicProcess.logs(grams: Int): String {
        val id = UUID.randomUUID().toString()
        val entry =
            buildJsonObject {
                put("id", id)
                put("k", "carbs")
                put("a", grams)
                put("t", Instant.now().epochSecond)
                put("n", "")
                put("u", Instant.now().toEpochMilli())
                put("del", false)
                put("o", "mac")
            }
        assertNull(ask { LogTreatment(it, entry, history) })
        return id
    }

    private fun LogicProcess.logged() = last<Treatments>().entries.map { it.getValue("id").jsonPrimitive.content }

    /**
     * Logged before anybody was read; then a sign-in that is taken back as it had just succeeded. What was logged is still there, and of
     * whom it read nothing, neither here nor kept.
     */
    private fun whatWasLoggedStays(kind: String) =
        FakeLibreLinkUp().use { llu ->
            with { cl ->
                val mine: String
                process(cl, "--llu", llu.url).use { p ->
                    p.ready()
                    p.choose(kind)
                    mine = p.logs(15)
                    assertEquals(listOf(mine), p.logged())
                    assertNull(if (kind == KIND) p.signIn(cl, "ana") else p.ask { SignIn(it, kind, "made-up@example.com", "right") })
                    p.until("read") { p.last<Glucose>().reading != null }
                    assertNull(p.ask { CancelSignIn(it, kind) })
                    assertNull(p.last<Sources>().list.single { it.kind == kind }.account)
                    p.until("what was logged, and that alone") { p.logged() == listOf(mine) && p.last<Glucose>().reading == null }
                    p.until("nobody else's is kept") { p.last<Sources>().kept.isEmpty() && File(dir, "histories").list()?.size == 1 }
                }
                process(cl, "--llu", llu.url).use { p ->
                    p.ready()
                    assertEquals("kept: ${p.last<Sources>().kept}; its log: ${p.log()}", listOf(mine), p.logged())
                    assertNull(p.last<Glucose>().reading)
                }
            }
        }

    /**
     * The same with the note of which history is the one here refused by Windows (another program has it open), and Sukrara killed at once:
     * the one the disk still names was never deleted, so what was logged is in it.
     */
    @Test fun whatWasLoggedStaysThoughTheDiskRefusedToNoteIt() =
        FakeLibreLinkUp().use { llu ->
            with { cl ->
                val mine: String
                process(cl, "--llu", llu.url).use { p ->
                    p.ready()
                    p.choose("libreLinkUp")
                    mine = p.logs(15)
                    assertNull(p.ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
                    p.until("read") { p.last<Glucose>().reading != null }
                    val held = LogicProcess.hold(dir, "histories")
                    assertNull(p.ask { CancelSignIn(it, "libreLinkUp") })
                    p.until("what was logged, and that alone") { p.logged() == listOf(mine) && p.last<Glucose>().reading == null }
                    Thread.sleep(3_000)
                    p.close()
                    held.forEach { it.close() }
                }
                process(cl, "--llu", llu.url).use { p ->
                    p.ready()
                    assertEquals(listOf(mine), p.logged())
                }
            }
        }

    @Test fun whatWasLoggedStaysWithMiniMed() = whatWasLoggedStays(KIND)

    @Test fun whatWasLoggedStaysWithLibreLinkUp() = whatWasLoggedStays("libreLinkUp")

    /** Whether No data rings if nothing comes, as Windows is told, and whether a stop of Sukrara may cost an alert. */
    private fun LogicProcess.noDataCounts(counts: Boolean) {
        val end = System.nanoTime() + 30_000_000_000

        fun now() = (got.mapNotNull { it.m as? Plan }.lastOrNull()?.noData != null) to last<Glucose>().awaits
        while (now() != (counts to counts) && System.nanoTime() < end) Thread.sleep(100)
        assertEquals(counts to counts, now())
    }

    /** With nobody to read nothing may ring, also not what Windows keeps for when Sukrara is gone: signed out, or several and none picked. */
    @Test fun nobodyToReadNothingRings() =
        with { cl ->
            process(cl).use { p ->
                p.ready()
                p.choose()
                assertNull(p.signIn(cl, "ana"))
                p.live("ana")
                p.noDataCounts(true)
                assertNull(p.ask { SignOut(it, KIND) })
                p.noDataCounts(false)
                // and it stays so, whatever the source does meanwhile
                Thread.sleep(3_000)
                p.noDataCounts(false)
                cl.set("role=carepartner")
                assertNull(p.signIn(cl, "sam"))
                assertNotNull(p.account.account)
                Thread.sleep(3_000)
                p.noDataCounts(false)
                p.picks(LEO)
                p.noDataCounts(true)
            }
        }

    private companion object {
        const val KIND = "miniMed"
        const val ALEX = "wearer_a"
        const val LEO = "wearer_e"
    }
}
