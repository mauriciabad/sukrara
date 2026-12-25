// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalTime
import java.time.ZoneOffset

/** docs/67 "The source while a follow waits", over the process as it ships, tools/relay and a made-up wearer in this one. */
class FollowingTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun with(block: (FakeLibreLinkUp, LocalRelay, Wearer) -> Unit) =
        FakeLibreLinkUp().use { llu -> LocalRelay().use { relay -> Wearer("Ana", relay).use { ana -> ana.reads(HERS); block(llu, relay, ana) } } }

    private fun process(llu: FakeLibreLinkUp, relay: LocalRelay) = LogicProcess(dir, "--llu", llu.url, "--relay", relay.url)

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    private fun LogicProcess.values() =
        got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[1].jsonPrimitive.int }.toSet()

    private fun LogicProcess.own() {
        ready()
        assertNull(ask { Choose(it, "yours", "libreLinkUp", history = history) })
        assertNull(ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
        shows(OWN)
    }

    private fun LogicProcess.joins(ana: Wearer, same: Boolean? = null) {
        assertNull(ask(60) { Invite(it, ana.invite()) })
        val says = got.map { it.m }.filterIsInstance<Ok>().last().result!!
        assertEquals("Ana", says.getValue("by").jsonPrimitive.content)
        assertNull(ask { Join(it, "A PC", same = same, history = history) })
        assertTrue("${last<Link>()}", last<Link>().state in setOf("joining", "requested"))
        ana.request()
    }

    private fun LogicProcess.link(state: String) = await("link $state", 60) { it is Link && it.state == state }

    private fun chosen(kind: String, person: String = "yours") = Chosen(person, kind)

    /** Ana's yes: everything changes at once, in the order the page says, and only then. */
    @Test fun theSourceGoesOnUntilSheSaysYes() =
        with { llu, relay, ana ->
            process(llu, relay).use { p ->
                p.own()
                val history = p.history!!
                p.joins(ana)
                assertEquals("following", p.ask(60) { Invite(it, ana.invite()) })
                assertEquals("noInvite", p.ask { Join(it, "A PC", history = p.history) })
                // a low while it waits rings
                llu.mgdl = 60
                // LibreLinkUp is asked again up to 105 s after an answer: once a reading, never sooner than 45 s (LluPoll.timedS)
                p.await("the ring") { it is Ring && it.kind == "low" && it.sound }
                assertEquals(chosen("libreLinkUp"), p.last<Sources>().chosen)
                assertEquals(history, p.history)
                assertTrue(p.got.none { (it.m as? Glucose)?.reading?.mgdl == HERS })
                llu.mgdl = OWN
                ana.reads(HERS)
                ana.allow()
                val link = p.link("following")
                val since = p.got.filter { it.at <= link.at }.dropWhile { (it.m as? Sources)?.chosen != chosen("sukrara", "theirs") }.map { it.m }
                val order = since.filter { it is Sources || it is Readings && it.history != history || it is Glucose || it is Link }.map { it.javaClass.simpleName }.distinct()
                assertEquals(listOf("Sources", "Readings", "Glucose", "Link"), order)
                p.shows(HERS)
                val theirs = p.got.map { it.m }.dropWhile { it !in since }.filterIsInstance<Glucose>()
                assertTrue("${theirs.map { it.reading?.mgdl to it.whose }}", theirs.none { it.whose == "theirs" && it.reading != null && it.reading.mgdl != HERS })
                Thread.sleep(3_000)
                assertEquals(setOf(HERS), p.values())
                assertEquals("internet", p.last<Link>().path)
                assertEquals("A PC", p.last<Link>().me?.name)
                assertNull(p.ask { ProfileIs(it, "The PC") })
                assertEquals("The PC", p.last<Link>().me?.name)
                // left, and what she sent goes: what was here before is still there
                assertNull(p.ask { LeaveThem(it, keep = false) })
                assertNull(p.last<Sources>().chosen)
                assertEquals("notFollowing", p.last<Link>().state)
                val end = System.nanoTime() + 30_000_000_000
                while (ana.followers() > 0 && System.nanoTime() < end) Thread.sleep(100)
                assertEquals("she isn't told", 0, ana.followers())
                llu.mgdl = OWN
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                assertTrue("${p.values()}", p.values().isNotEmpty() && p.values().all { it == OWN || it == 60 })
            }
        }

    /** No, and taken back: nothing changes. */
    @Test fun aRequestThatEnds() =
        with { llu, relay, ana ->
            process(llu, relay).use { p ->
                p.own()
                val history = p.history!!
                p.joins(ana)
                ana.deny()
                p.link("declined")
                assertNull(p.ask { CancelJoin(it) })
                assertEquals("notFollowing", p.last<Link>().state)
                p.joins(ana, same = true)
                assertNull(p.ask { CancelJoin(it) })
                assertEquals("notFollowing", p.last<Link>().state)
                Thread.sleep(3_000)
                assertEquals(0, ana.waiting())
                assertEquals(history, p.history)
                assertEquals(chosen("libreLinkUp"), p.last<Sources>().chosen)
                assertEquals(setOf(OWN), p.values())
            }
        }

    /** Killed while it waits, and she says yes meanwhile: the answer *same person* still counts, nothing is lost or doubled. */
    @Test fun aRestartInBetween() =
        with { llu, relay, ana ->
            process(llu, relay).use { p ->
                p.own()
                p.joins(ana, same = true)
            }
            ana.allow()
            process(llu, relay).use { p ->
                p.ready()
                p.link("following")
                assertEquals(chosen("sukrara", "theirs"), p.last<Sources>().chosen)
                // the last one here stays, and up to two minutes after it hers are the same measurement (ReadingRank)
                val end = System.nanoTime() + 260_000_000_000
                while (p.last<Glucose>().reading?.mgdl != HERS && System.nanoTime() < end) {
                    ana.reads(HERS)
                    Thread.sleep(3_000)
                }
                assertEquals(HERS, p.last<Glucose>().reading?.mgdl)
                Thread.sleep(3_000)
                assertEquals(setOf(OWN, HERS), p.values())
                assertEquals(emptyList<KeptHistory>(), p.last<Sources>().kept)
                assertEquals(1, File(dir, "histories").list()?.size)
                assertNull(p.ask { LeaveThem(it, keep = false) })
                Thread.sleep(2_000)
                assertEquals("what was here before stays", setOf(OWN), p.values())
            }
        }

    /** The person that was read changed while it waited: *same person* was said of the one before, and is void. */
    @Test fun voidOnceAnotherIsRead() =
        with { llu, relay, ana ->
            llu.two = true
            process(llu, relay).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                assertNull(p.ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                p.shows(OWN)
                p.joins(ana, same = true)
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, history = p.history) })
                p.shows(FakeLibreLinkUp.BEAS)
                ana.allow()
                p.link("following")
                p.shows(HERS)
                Thread.sleep(2_000)
                assertEquals(setOf(HERS), p.values())
                assertEquals(1, p.last<Sources>().kept.size)
            }
        }

    /** With nothing chosen the link is the source at once. */
    @Test fun nothingChosen() =
        with { llu, relay, ana ->
            process(llu, relay).use { p ->
                p.ready()
                p.joins(ana)
                assertEquals(chosen("sukrara", "theirs"), p.last<Sources>().chosen)
                assertNull(p.ask { CancelJoin(it) })
                assertNull(p.last<Sources>().chosen)
                p.joins(ana)
                ana.allow()
                p.link("following")
                p.shows(HERS)
            }
        }

    /** She stopped sharing, and lets this PC follow her again by another invite: her yes is heard, without a restart. */
    @Test fun removedAndFollowedAgain() =
        with { llu, relay, ana ->
            process(llu, relay).use { p ->
                p.ready()
                p.joins(ana)
                ana.allow()
                p.link("following")
                p.shows(HERS)
                p.noDataCounts(true)
                ana.remove()
                p.link("revoked")
                // nothing comes any more, and nobody is woken for it
                p.noDataCounts(false)
                p.joins(ana)
                val asked = p.got.size
                ana.reads(HERS + 1)
                ana.allow()
                val end = System.nanoTime() + 60_000_000_000
                while (p.last<Link>().state != "following" && System.nanoTime() < end) Thread.sleep(100)
                assertEquals("${p.got.drop(asked).map { it.m }.filterIsInstance<Link>()}", "following", p.last<Link>().state)
                p.shows(HERS + 1)
                p.noDataCounts(true)
            }
        }

    /** Signed out, nothing may ring, also not what Windows keeps for when Sukrara is gone; signed in again it counts anew. */
    @Test fun signedOutNothingRings() = signedOut(night = false)

    /** The night's rules have a no data of their own: with nobody read that one is off too. */
    @Test fun signedOutNothingRingsAtNight() = signedOut(night = true)

    private fun signedOut(night: Boolean) =
        with { llu, relay, _ ->
            process(llu, relay).use { p ->
                p.own()
                // the night is now: it began an hour ago (the process is told that it is in UTC)
                val now = LocalTime.now(ZoneOffset.UTC).let { it.hour * 60 + it.minute }
                val hours = """{"on":$night,"from":${(now + 23 * 60) % (24 * 60)},"to":${(now + 3 * 60) % (24 * 60)}}"""
                assertNull(p.ask { SetSettings(it, Json.parseToJsonElement("""{"alerts":{"v":1,"on":true,"night":$hours}}""").jsonObject) })
                p.noDataCounts(true)
                assertNull(p.ask { SignOut(it, "libreLinkUp") })
                p.noDataCounts(false)
                assertNull(p.ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
                p.noDataCounts(true)
            }
        }

    private companion object {
        const val OWN = 120
        const val HERS = 143
    }
}
