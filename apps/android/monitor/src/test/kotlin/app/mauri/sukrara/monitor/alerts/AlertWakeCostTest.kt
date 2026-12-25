// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.SourceSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What a look costs after a full day of readings: an extension has seconds and 24 MB. A JVM's numbers: a phone's are its own. */
class AlertWakeCostTest {
    private val t0 = 1_760_000_040L

    private fun moment(s: Long) = Moment(t0 + s, s, "1")

    private fun reading(s: Long) = WakeEvent.Given(AlertInput.Reading(AlertReading(t0 + s, 120 + (s / 60 % 200).toInt(), 0.4, 0.4)))

    private fun aDay(): Saved =
        runBlocking {
            val state =
                GlucoseState.Initial.copy(
                    spec = SourceSpec.TheirSukrara,
                    link = LinkState("Nuri", null, active = true),
                    monitoringStartedAt = Instant.ofEpochSecond(t0),
                )
            var saved = wake(Saved(), listOf(WakeEvent.Own(AlertSettings()), WakeEvent.Hub(state)), moment(0)).done()
            for (m in 1L..1440) {
                val log = if (m % 180 == 0L) listOf(WakeEvent.Log(Doses((180..m step 180).map { t0 + it * 60 }))) else emptyList()
                saved = wake(saved, listOf(reading(m * 60)) + log, moment(m * 60)).done()
            }
            saved
        }

    /** What this thread has allocated (bytes): the JVM's own bean, which Android's classes don't have. */
    private fun allocated(): Long {
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        return Class
            .forName(
                "com.sun.management.ThreadMXBean",
            ).getMethod("getThreadAllocatedBytes", Long::class.java)
            .invoke(bean, Thread.currentThread().threadId()) as Long
    }

    @Test fun aLookAfterADay() {
        val day = AlertWakes.encode(aDay())
        println("WAKE cost: ${day.length} bytes saved")
        for ((what, s, ahead) in listOf(
            Triple("a push, 12 h ahead", 86_460L, Ahead()),
            Triple("a push, 2 h ahead", 86_460L, Ahead(7200)),
            Triple("after 12 h asleep", 86_400L + 43_000, Ahead()),
        )) {
            fun once() =
                runBlocking {
                    val saved = checkNotNull(AlertWakes.decode(day))
                    AlertWakes.encode(wake(saved, listOf(reading(s)), moment(s), ahead = ahead).done()).length
                }
            repeat(300) { once() }
            val was = allocated()
            val began = System.nanoTime()
            repeat(200) { once() }
            val ms = (System.nanoTime() - began) / 200 / 1e6
            val kb = (allocated() - was) / 200 / 1024
            println("WAKE cost: %s: %.2f ms, %d KB allocated".format(what, ms, kb))
            assertTrue("$what allocates $kb KB", kb < 8192)
        }
        assertTrue(day.length < 64 * 1024)
    }
}
