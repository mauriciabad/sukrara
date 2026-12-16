// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.time.Instant

class CrashCountTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val at = Instant.parse("2026-12-16T02:12:00Z")

    @Test
    fun `crashes close together count, an old one doesn't`() {
        val count = CrashCount(tmp.root)
        assertEquals(1, count.add(at))
        assertEquals(2, count.add(at.plusSeconds(30)))
        assertEquals(3, count.add(at.plusSeconds(90)))
        // the first two are more than a quarter of an hour ago by then
        assertEquals(2, count.add(at.plusSeconds(60 + 15 * 60)))
    }

    @Test
    fun `Sukrara working again starts the count over`() {
        val count = CrashCount(tmp.root)
        count.add(at)
        count.add(at.plusSeconds(1))
        assertEquals(0, count.workedAt)
        count.clear()
        assertTrue(count.workedAt > 0)
        assertEquals(emptyList<Instant>(), count.recent(at.plusSeconds(2)))
        assertEquals(1, count.add(at.plusSeconds(3)))
    }

    @Test
    fun `a clock set back or a damaged file counts nothing`() {
        val count = CrashCount(tmp.root)
        count.add(at)
        assertEquals(1, count.add(at.minus(Duration.ofDays(1))))
        File(tmp.root, "count.txt").writeText("\u0000\u0000 x 12 99999999999999999999")
        assertEquals(1, count.add(at))
    }

    /** It must be written with the phone's storage full: never bigger or smaller than it was made. */
    @Test
    fun `the file never changes its size`() {
        val count = CrashCount(tmp.root)
        count.clear()
        val size = File(tmp.root, "count.txt").length()
        repeat(20) { count.add(at.plusSeconds(it.toLong())) }
        assertEquals(size, File(tmp.root, "count.txt").length())
    }

    @Test
    fun `Sukrara tries again for as long as it takes, soon first`() {
        assertEquals(listOf(1L, 2L, 4L, 8L, 8L, 8L), listOf(1, 2, 3, 4, 5, 60).map { StartGuard.again(it).toMinutes() })
    }
}
