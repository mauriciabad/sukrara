// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** Nightscout as a source (docs/67 "The sources"), over the process as it ships and made-up sites on this machine. */
class SitesTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun process(
        ns: FakeNightscout,
        vararg more: String,
    ) = LogicProcess(dir, "--nightscout", ns.url, *more)

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    /** The last [T] is [so], now or in [s] s. */
    private inline fun <reified T> LogicProcess.sees(
        what: String,
        s: Long = PATIENCE_S,
        so: (T) -> Boolean,
    ): T {
        val end = System.nanoTime() + s * 1_000_000_000
        while (true) {
            val now = got.mapNotNull { it.m as? T }.lastOrNull()
            if (now != null && so(now)) return now
            check(System.nanoTime() < end) { "no $what in $s s: $now" }
            Thread.sleep(50)
        }
    }

    private fun within(
        seconds: Long,
        so: () -> Boolean,
    ): Boolean {
        val end = System.nanoTime() + maxOf(seconds, PATIENCE_S) * 1_000_000_000
        while (!so() && System.nanoTime() < end) Thread.sleep(100)
        return so()
    }

    private fun Sources.site() = list.first { it.kind == KIND }

    private fun LogicProcess.site() = last<Sources>().site()

    private fun LogicProcess.choose(
        kind: String = KIND,
        same: Boolean? = null,
    ) = ask { Choose(it, "yours", kind, same = same, history = history) }

    private fun LogicProcess.connect(
        site: FakeNightscout.OneSite,
        same: Boolean? = null,
        token: String? = site.token,
    ) = ask(60) { Site(it, KIND, site.url, token, treatments = true, same = same, history = history) }

    /** Nightscout is chosen, and [site] read. */
    private fun LogicProcess.reads(site: FakeNightscout.OneSite) {
        ready()
        assertNull(choose())
        assertNull(connect(site))
        shows(site.mgdl)
    }

    private fun LogicProcess.rows() = got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }

    private fun LogicProcess.values() = rows().map { it[1].jsonPrimitive.int }.toSet()

    /** The rows come a moment after the value. */
    private fun LogicProcess.holds(all: Set<Int>) {
        within(15) { values() == all }
        assertEquals(all, values())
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

    private fun Treatments.amounts() = entries.filter { it["del"]?.jsonPrimitive?.content != "true" }.mapNotNull { it["a"]?.jsonPrimitive?.doubleOrNull }.sorted()

    private fun units(p: Pump) = p.status?.get("iob")?.jsonObject?.get("units")?.jsonPrimitive?.doubleOrNull

    @Test fun aSiteOfOnesOwn() =
        FakeNightscout().use { ns ->
            val a = ns.site("a.example", 118).apply { days = 2 }
            process(ns).use { p ->
                p.ready()
                assertEquals(SourceSetUp(kind = KIND, treatments = true), p.site())
                assertNull(p.choose())
                // no answer to it goes without https, not even on this PC
                for (wrong in listOf("http://a.example", "http://127.0.0.1:8080", "http://localhost", "ftp://a.example", "a b")) {
                    assertEquals(wrong, "invalid", p.ask { Site(it, KIND, wrong, FakeNightscout.TOKEN, true, history = p.history) })
                }
                Thread.sleep(2_000)
                assertEquals("asked before anybody gave a site", 0, ns.asked.get())
                assertEquals("refused", p.connect(a, token = "sukrara-ffffffffffffffff"))
                assertEquals("refused", p.connect(a, token = null))
                assertEquals("refused", p.connect(a, token = ""))
                assertEquals("unreachable", p.ask(60) { Site(it, KIND, "https://nobody.example", FakeNightscout.TOKEN, true, history = p.history) })
                assertEquals(SourceSetUp(kind = KIND, treatments = true), p.site())
                assertEquals("changed", p.ask(60) { Site(it, KIND, a.url, a.token, true, history = 99) })
                // as a person pastes it
                assertNull(p.ask(60) { Site(it, KIND, "A.example/api/v1/?token=${a.token}", null, true, history = p.history) })
                p.shows(118)
                val s = p.sees<Sources>("the site live") { it.site().state == "live" }
                assertEquals(Chosen("yours", KIND), s.chosen)
                assertEquals(listOf(a.url, a.url, a.url), s.site().let { listOf(it.account, it.reads, it.held) })
                assertEquals(listOf(true, true, false), s.site().let { listOf(it.token, it.treatments, it.readOnly) })
                assertEquals("a.example", p.sees<Flow>("the site on the map") { it.site != null }.site)
                assertNotNull(p.sees<Glucose>("the site's answer") { it.answered != null }.answered)
                assertEquals("live", p.last<Why>().state)
                // everything it has comes back by itself
                assertTrue("${p.rows().size} rows", within(60) { p.rows().size > 550 })
                assertEquals("fills", p.sees<Sources>("the end of it") { it.site().fill?.state == "fills" }.site().fill?.state)
                assertNull(p.ask { BringBack(it, KIND, true) })
                assertNull(p.ask { BringBack(it, KIND, false) })
                // another source is read: nothing more is asked of this one
                assertNull(p.choose("libreLinkUp"))
                Thread.sleep(1_000)
                val asked = ns.asked.get()
                assertNull(p.ask { Network(it, online = true, again = true) })
                Thread.sleep(4_000)
                assertEquals("asked although another source is chosen", asked, ns.asked.get())
                assertEquals("unknown", p.ask { BringBack(it, KIND, true) })
                assertEquals(a.url, p.site().account)
                // and it is there again, without its token being typed
                assertNull(p.choose())
                p.shows(118)
            }
            process(ns).use { p ->
                p.ready()
                p.shows(118)
                assertNull(p.ask { SignOut(it, KIND) })
                assertNull(p.site().account)
                assertFalse(p.site().token)
                assertEquals("its readings stay", a.url, p.site().held)
                assertTrue(p.values() == setOf(118))
            }
            val wrote = File(dir, "files/diag").walk().filter { it.isFile }.joinToString("") { it.readText() }
            assertFalse("a token in the log", "0123456789abcdef" in wrote || "ffffffffffffffff" in wrote)
            assertFalse("a site in the log", "a.example" in wrote)
        }

    /** Down for maintenance, asked to wait, a token that counts no more, and back again: the account stays, and so does the history. */
    @Test fun downAndBackAgain() =
        FakeNightscout().use { ns ->
            val a = ns.site("a.example", 118)
            process(ns).use { p ->
                p.reads(a)
                val history = p.history
                a.down = 503
                assertEquals("unreachable", p.ask(60) { Retry(it, KIND) })
                p.sees<Sources>("that it is down") { it.site().state == "unreachable" }
                assertEquals("unreachable", p.sees<Why>("why") { it.problem != null }.problem)
                // the switch asks no site
                assertNull(p.ask { Site(it, KIND, a.url, null, treatments = false, history = p.history) })
                assertEquals(false, p.site().treatments)
                assertNull(p.ask { Site(it, KIND, a.url, null, treatments = true, history = p.history) })
                a.down = 429
                assertEquals("unreachable", p.ask(60) { Retry(it, KIND) })
                p.sees<Sources>("that it asks to wait") { it.site().state == "rateLimited" }
                a.down = null
                assertNull(p.ask(60) { Retry(it, KIND) })
                p.sees<Sources>("that it is back") { it.site().state == "live" }
                a.token = "sukrara-aaaaaaaaaaaaaaaa"
                assertEquals("refused", p.ask(60) { Retry(it, KIND) })
                p.sees<Sources>("that its token counts no more") { it.site().state == "signedOut" }
                assertEquals(a.url, p.site().account)
                a.mgdl = 125
                assertNull(p.connect(a))
                p.shows(125)
                p.sees<Sources>("that it reads again") { it.site().state == "live" }
                assertEquals(history, p.history)

                // it doesn't answer at all: nothing the person does waits for it
                a.slow = 50_000
                assertNull(p.ask { Network(it, online = true, again = true) })
                assertTrue(within(20) { a.asked.get().let { was -> Thread.sleep(1_000); was == a.asked.get() } })
                p.send(Retry(900, KIND))
                val t = System.nanoTime()
                assertNull(p.ask { Mute(it, "low", 30) })
                assertNull(p.choose("libreLinkUp"))
                val ms = (System.nanoTime() - t) / 1_000_000
                println("SILENT site: a mute and another source done after $ms ms")
                assertTrue("$ms ms", ms < 10_000)
                assertEquals(Chosen("yours", "libreLinkUp"), p.last<Sources>().chosen)
            }
        }

    /** Another person's site: nothing of one person's glucose, pump or treatments beside another's, also after an end in the middle of the change. */
    @Test fun anotherPersonsSite() =
        FakeNightscout().use { ns ->
            val a = ns.site("a.example", 118).apply { iob = 2.5; carbs(41.0) }
            val b = ns.site("b.example", 205)
            var dose = ""
            process(ns).use { p ->
                p.reads(a)
                p.sees<Pump>("the site's pump") { units(it) == 2.5 }
                assertEquals(1, p.sees<Treatments>("the site's entry") { it.amounts() == listOf(41.0) }.pulled.size)
                dose = p.logs(22)
                assertTrue("it reaches the site", within(40) { a.ids() == listOf(dose) })
                val history = p.history!!
                assertNull(p.connect(b, same = false))
                assertTrue(p.history!! > history)
                // from the first line on: whoever is shown now is alone
                assertNull(units(p.last<Pump>()))
                assertEquals(emptyList<Double>(), p.last<Treatments>().amounts())
                p.shows(205)
                p.holds(setOf(205))
                assertEquals(b.url, p.site().held)
                assertEquals(listOf(KIND to "a.example"), p.last<Sources>().kept.map { it.kind to it.name })
                val asked = a.asked.get()
                p.logs(33)
                assertTrue(within(40) { b.amounts("carbs") == listOf(33.0) })
                assertEquals("the site before is still asked", asked, a.asked.get())
                assertNull(p.last<Pump>().status)
                p.send(Site(800, KIND, a.url, a.token, treatments = true, history = p.history))
                Thread.sleep(40)
            }
            // killed as it changed: one or the other, never both
            process(ns).use { p ->
                p.ready()
                val now = p.values()
                assertTrue("mixed: $now", now == setOf(205) || now == setOf(118))
                // the change that was cut off may be done only now, behind `ready`: then the window asks anew
                assertTrue("still changing", within(20) { p.connect(a).also { assertTrue(it, it == null || it == "changed") } == null })
                p.shows(118)
                assertTrue("${p.values()}", within(10) { p.values() == setOf(118) })
                p.sees<Treatments>("this person's own log") { it.amounts() == listOf(22.0, 41.0) }
                p.sees<Pump>("their pump") { units(it) == 2.5 }
                Thread.sleep(5_000)
                assertEquals("it went there once", listOf(22.0, 41.0), a.amounts("carbs"))
                assertEquals("nobody else's went anywhere", listOf(33.0), b.amounts("carbs"))
                val kept = p.last<Sources>().kept.single()
                assertEquals("b.example", kept.name)
                assertNull(p.ask { DeleteKept(it, kept.id) })
                // read again it is somebody new: everything the site has comes, once
                assertNull(p.connect(b, same = false))
                p.shows(205)
                p.sees<Treatments>("what the site has") { it.amounts() == listOf(33.0) }
                Thread.sleep(3_000)
                assertEquals(listOf(33.0), b.amounts("carbs"))
            }
        }

    /**
     * The same site, and it is somebody else's: said after a sign-out, while it is read, and in a process that ends as it changes. Nothing
     * of theirs stands in the history before, and nothing of that one beside theirs.
     */
    @Test fun theSameSiteOfSomeoneElse() =
        FakeNightscout().use { ns ->
            val site = ns.site("a.example", 118).apply { has.readOnly = true }
            var anas = ""
            process(ns).use { p ->
                p.reads(site)
                p.logs(22)
                assertNull(p.ask { SignOut(it, KIND) })
            }
            site.has.readOnly = false
            site.mgdl = 205
            site.carbs(41.0)
            process(ns).use { p ->
                p.ready()
                assertEquals(setOf(118) to listOf(22.0), p.values() to p.last<Treatments>().amounts())
                val before = p.history!!
                assertNull(p.connect(site, same = false))
                assertTrue("in the history before", p.history!! > before)
                // from the first line on: whoever is shown now is alone
                assertFalse("${p.values()}", 118 in p.values())
                assertFalse("${p.last<Treatments>().amounts()}", 22.0 in p.last<Treatments>().amounts())
                p.shows(205)
                p.holds(setOf(205))
                p.sees<Treatments>("what the site has") { it.amounts() == listOf(41.0) }
                anas = p.last<Sources>().kept.single().id
                p.logs(33)
                assertTrue(within(40) { site.amounts("carbs") == listOf(33.0, 41.0) })
                // while it is read
                val theirs = p.history!!
                assertNull(p.connect(site, same = false))
                assertTrue("in the history before", p.history!! > theirs)
                p.shows(205)
                p.send(Site(800, KIND, site.url, site.token, treatments = true, same = false, history = p.history))
                Thread.sleep(40)
            }
            process(ns).use { p ->
                p.ready()
                assertTrue("mixed: ${p.values()}", p.values().all { it == 205 })
                // the change that was cut off may be done only now, behind `ready`: then the window asks anew
                assertTrue("still changing", within(20) { p.connect(site).also { assertTrue(it, it == null || it == "changed") } == null })
                p.shows(205)
                p.holds(setOf(205))
                p.sees<Treatments>("what the site has") { it.amounts() == listOf(33.0, 41.0) }
            }
            LogicProcess.opensNext(dir, anas)
            process(ns).use { p ->
                p.ready()
                assertEquals("the history before", setOf(118) to listOf(22.0), p.values() to p.last<Treatments>().amounts())
            }
            assertEquals("a dose of the one before went there", listOf(33.0, 41.0), site.amounts("carbs"))
        }

    /**
     * Rows that nobody can read are no answer, and what one site answered says nothing of the next: either would keep No data quiet past a
     * sensor's known end.
     */
    @Test fun rowsNobodyCanRead() =
        FakeNightscout().use { ns ->
            val a = ns.site("a.example", 118)
            val b = ns.site("b.example", 119).apply { rubbish = true }
            process(ns).use { p ->
                p.reads(a)
                p.answered(true)
                val history = p.history
                assertNull(p.connect(b, same = true))
                assertEquals(history, p.history)
                p.answered(false, 10)
                val from = p.got.size
                repeat(3) {
                    val read = b.read.get()
                    // the answer's own look at it, and the source's
                    assertNull(p.ask(60) { q -> Retry(q, KIND) })
                    assertTrue("asked no more", within(20) { b.read.get() >= read + 2 })
                    Thread.sleep(1_500)
                }
                p.sees<Sources>("that it can't be read") { it.site().state == "unreachable" }
                assertTrue("rows nobody can read count", p.got.drop(from).mapNotNull { it.m as? Glucose }.all { it.answered == null })
                b.rubbish = false
                assertNull(p.ask(60) { Retry(it, KIND) })
                p.answered(true)
                // its last word says nothing of the one that comes next
                assertNull(p.ask { SignOut(it, KIND) })
                p.answered(false, 10)
            }
        }

    /** What counts as a site's answer: to a question of what is new, with entries as the source itself can read them, or none. */
    @Test fun whatCountsAsAnAnswer() {
        fun asksTheNewest(query: String) = Sites.asksTheNewest(Request.Builder().url("https://a.example/api/v1/$query").build())
        assertTrue(asksTheNewest("entries/sgv.json?count=1000&find[date][\$gte]=1766600000000"))
        assertFalse(asksTheNewest("entries/sgv.json?count=1000&find[date][\$gte]=0&find[date][\$lt]=1766600000000"))
        assertFalse(asksTheNewest("treatments.json?count=10"))
        for (answer in listOf("[]", """[{"type":"sgv","sgv":118,"date":1766600000000}]""")) assertTrue(answer, Sites.readable(answer))
        for (rubbish in listOf("", "[", "{}", "[1]", """[{"type":"sgv"}]""", "<html></html>")) assertFalse(rubbish, Sites.readable(rubbish))
    }

    /** Signed out, nothing may ring, also not what Windows keeps for when Sukrara is gone, nor after a start; connected again it counts anew. */
    @Test fun signedOutNothingRings() =
        FakeNightscout().use { ns ->
            val site = ns.site("a.example", 118)
            process(ns).use { p ->
                p.reads(site)
                p.noDataCounts(true)
                assertNull(p.ask { SignOut(it, KIND) })
                p.noDataCounts(false)
            }
            process(ns).use { p ->
                p.ready()
                p.noDataCounts(false)
                assertNull(p.connect(site))
                p.noDataCounts(true)
            }
        }

    /** One person's site at another address, and then at a new one with nothing in it: the history goes on, and each dose is there once. */
    @Test fun aSiteThatMoved() =
        FakeNightscout().use { ns ->
            val a = ns.site("a.example", 118).apply { iob = 2.5; carbs(41.0) }
            val moved = ns.site("moved.example", 118, a.has).apply { iob = 2.5 }
            val new = ns.site("new.example", 118)
            process(ns).use { p ->
                p.reads(a)
                val dose = p.logs(22)
                assertTrue(within(40) { a.ids() == listOf(dose) })
                p.sees<Pump>("the pump") { units(it) == 2.5 }
                val history = p.history
                assertNull(p.connect(moved, same = true))
                assertEquals(history, p.history)
                assertEquals(moved.url, p.site().held)
                assertTrue(within(20) { moved.asked.get() > 4 })
                Thread.sleep(4_000)
                assertEquals(emptyList<KeptHistory>(), p.last<Sources>().kept)
                assertEquals(listOf(22.0, 41.0), a.amounts("carbs"))
                assertEquals(listOf(22.0, 41.0), p.last<Treatments>().amounts())
                p.sees<Pump>("the same pump") { units(it) == 2.5 }
                assertNull(p.connect(new, same = true))
                assertTrue("this PC's own goes there", within(40) { new.ids() == listOf(dose) })
                Thread.sleep(4_000)
                assertEquals("another app's doesn't", listOf(22.0), new.amounts("carbs"))
                assertEquals(listOf(22.0, 41.0), p.last<Treatments>().amounts())
                assertEquals(history, p.history)
                // the first one again: nobody has to say it twice
                assertNull(p.connect(a))
                assertEquals(history, p.history)
                Thread.sleep(4_000)
                assertEquals(listOf(22.0, 41.0), a.amounts("carbs"))
                assertEquals(listOf(22.0, 41.0), p.last<Treatments>().amounts())
            }
        }

    /** A token that can only read: what is logged here stays here, and says so; with one that may, or the switch, it goes, or doesn't. */
    @Test fun aTokenThatOnlyReads() =
        FakeNightscout().use { ns ->
            val a = ns.site("a.example", 118).apply { has.readOnly = true }
            process(ns).use { p ->
                p.reads(a)
                val first = p.logs(22)
                p.sees<Treatments>("that the token only reads") { it.tokenOnlyReads }
                assertTrue(p.sees<Sources>("the same") { it.site().readOnly }.site().token)
                assertEquals(true to listOf(22.0), p.last<Treatments>().let { it.canWrite to it.amounts() })
                a.has.readOnly = false
                assertNull(p.connect(a))
                assertTrue(within(40) { a.ids() == listOf(first) })
                p.sees<Treatments>("that it may") { !it.tokenOnlyReads }
                assertNull(p.ask { Site(it, KIND, a.url, null, treatments = false, history = p.history) })
                p.logs(33)
                Thread.sleep(6_000)
                assertEquals("sent although it was turned off", listOf(22.0), a.amounts("carbs"))
                assertNull(p.ask { Site(it, KIND, a.url, null, treatments = true, history = p.history) })
                assertTrue(within(40) { a.amounts("carbs") == listOf(22.0, 33.0) })
            }
        }

    @Test fun onlyASiteOfThisMachine() {
        for (wrong in listOf("https://a.example", "http://192.168.1.4:80", "http://a.example:80")) {
            LogicProcess(folder.newFolder(), "--nightscout", wrong).use { assertEquals(wrong, 1, it.ended(20)) }
        }
        // none named: the site has nobody to ask
        LogicProcess(dir).use { p ->
            p.ready()
            assertNull(p.choose())
            assertEquals("unreachable", p.ask(60) { Site(it, KIND, "https://a.example", FakeNightscout.TOKEN, true, history = p.history) })
        }
    }

    /** The log as a site has it: a followed person's entries, and what was typed for them, count as a left link's. */
    @Test fun theLogOfASite() =
        runBlocking {
            val all = InMemoryTreatmentsRepository()
            val now = Instant.now()

            fun record(
                id: String,
                creator: String?,
            ) = TreatmentRecord(Treatment(id, TreatmentKind.Carbs, 10.0, now, modifiedAt = now, origin = TreatmentOrigin.Phone), creator = creator)
            all.replace(record("mine", null))
            all.replace(record("hers", "her key"))
            val site = OwnLog(all)
            val day = Duration.ofDays(1)
            for (seen in listOf(site.recent(now - day, 10), site.records(now - day, now + day))) {
                assertEquals(mapOf("mine" to false, "hers" to true), seen.associate { it.treatment.id to it.fromLink })
            }
            assertFalse(all.get("hers")!!.fromLink)
        }

    private companion object {
        const val KIND = "nightscout"
    }
}
