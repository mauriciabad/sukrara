// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Her glucose gave way to one's own (#402): what is logged here from then on is one's own, and hers stays hers. Over the process as it
 * ships, tools/relay and a made-up wearer who lets this PC write in her log.
 */
class GivenWayTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun with(block: (FakeLibreLinkUp, LocalRelay, Wearer) -> Unit) =
        FakeLibreLinkUp().use { llu -> LocalRelay().use { relay -> Wearer("Ana", relay).use { ana -> ana.reads(HERS); block(llu, relay, ana) } } }

    private fun process(llu: FakeLibreLinkUp, relay: LocalRelay) = LogicProcess(dir, "--llu", llu.url, "--relay", relay.url)

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    private fun LogicProcess.follows(ana: Wearer) {
        ready()
        assertNull(ask(60) { Invite(it, ana.invite()) })
        assertNull(ask { Join(it, "A PC", history = history) })
        ana.allow()
        await("link following", 60) { it is Link && it.state == "following" }
        ana.writers(true)
        assertTrue("she lets this PC write", within(60) { last<Treatments>().canWrite && last<Link>().canWrite })
        shows(HERS)
    }

    /** Hers was the last one in a history that goes on: for some minutes after it one's own are the same measurement (ReadingRank). */
    private fun LogicProcess.readsOwn(same: Boolean? = null) {
        assertNull(ask { Choose(it, "yours", "libreLinkUp", same = same, history = history) })
        assertNull(ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
        shows(OWN, if (same == true) 260 else 60)
    }

    private fun entry(id: String, grams: Int) =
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

    private fun LogicProcess.logs(grams: Int): String {
        val id = UUID.randomUUID().toString()
        assertNull(ask { LogTreatment(it, entry(id, grams), history) })
        return id
    }

    private fun within(seconds: Long, so: () -> Boolean): Boolean {
        val end = System.nanoTime() + seconds * 1_000_000_000
        while (!so() && System.nanoTime() < end) Thread.sleep(100)
        return so()
    }

    /**
     * A dose that waited for the internet as it changed, one logged after it, and one after a start: none reaches her. A follow that is
     * still there isn't heard beside another source (contracts/sources/link.json `after`); chosen again, it brings her nothing of one's own.
     */
    private fun nothingReachesHer(left: Boolean) =
        with { llu, relay, ana ->
            val waited: String
            val mine: String
            process(llu, relay).use { p ->
                p.follows(ana)
                // else what follows would prove nothing
                val hers = p.logs(11)
                assertTrue("while she is followed it reaches her", within(30) { ana.entry(hers) != null })
                relay.away()
                waited = p.logs(22)
                if (left) assertNull(p.ask { LeaveThem(it, keep = true) })
                p.readsOwn()
                mine = p.logs(33)
                relay.back()
                if (left) assertTrue("her phone hears that this PC left", within(120) { ana.followers() == 0 })
                Thread.sleep(8_000)
            }
            process(llu, relay).use { p ->
                p.ready()
                p.shows(OWN)
                val later = p.logs(44)
                Thread.sleep(8_000)
                assertEquals("what reached her", emptyList<String>(), listOf("waited" to waited, "mine" to mine, "later" to later).filter { ana.entry(it.second) != null }.map { it.first })
                assertTrue("hers aren't among one's own", p.last<Treatments>().entries.none { it["a"]?.jsonPrimitive?.content?.toDouble() == 11.0 })
                if (left) return@use
                assertNull(p.ask { Choose(it, "theirs", "sukrara", history = p.history) })
                ana.reads(HERS)
                p.shows(HERS, 120)
                Thread.sleep(8_000)
                assertEquals("what reached her", emptyList<String>(), listOf("mine" to mine, "later" to later).filter { ana.entry(it.second) != null })
            }
        }

    @Test fun whoStoppedFollowing() = nothingReachesHer(left = true)

    @Test fun whoOnlyChoseAnotherSource() = nothingReachesHer(left = false)

    /**
     * Hers in a history that goes on (*Same person*): shown, but nobody's to send. An entry without a delivery is one that no output
     * of this PC may take, a Nightscout site of one's own included; that itself is tried here once the logic reads Nightscout.
     */
    @Test fun hersInAHistoryThatGoesOn() =
        with { llu, relay, ana ->
            process(llu, relay).use { p ->
                p.follows(ana)
                val now = Instant.now()
                val id = UUID.randomUUID().toString()
                ana.logs(Treatment(id, TreatmentKind.Carbs, 17.0, now, modifiedAt = now, origin = TreatmentOrigin.Phone))
                fun LogicProcess.has() = last<Treatments>().entries.any { it["id"]?.jsonPrimitive?.content == id }
                assertTrue("it comes here", within(30) { p.has() })
                assertNull(p.ask { LeaveThem(it, keep = true) })
                p.readsOwn(same = true)
                assertTrue("it stays", within(10) { p.has() })
                assertTrue(p.last<Treatments>().canWrite)
                assertNull("${p.last<Treatments>().deliveries}", p.last<Treatments>().deliveries[id])
                assertEquals("notAllowed", p.ask { LogTreatment(it, entry(id, 99), p.history) })
                assertNotNull(ana.entry(id))
                assertEquals(17.0, ana.entry(id)!!.amount, 0.0)
            }
        }

    private companion object {
        const val OWN = 120
        const val HERS = 143
    }
}
