// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import app.mauri.sukrara.core.model.notifications.AppCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A self-check's cases and the records the sources keep of them. */
class SelfChecksTest {
    private fun case(
        name: String,
        passes: () -> Boolean,
    ) = SelfCheckCase(name, passes)

    @Test
    fun `every case passes, one fails, one throws, none at all`() {
        val progress = ArrayList<Pair<Int, Int>>()
        val good = listOf(case("a") { true }, case("b") { true })
        assertEquals(AppCheckResult(AppCheck.Passed, 2, 2), runSelfCheck(good) { d, t -> progress += d to t })
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertEquals(AppCheckResult(AppCheck.Reduced, 2, 2), runSelfCheck(good, reduced = true))
        val bad = good + case("c") { false } + case("d") { error("a view is gone") }
        assertEquals(AppCheckResult(AppCheck.Failed, 2, 4, listOf("c", "d")), runSelfCheck(bad, reduced = true))
        assertEquals("nothing tried proves nothing", AppCheck.Failed, runSelfCheck(emptyList()).check)
    }

    @Test
    fun `a version has one record, the newest three stay`() {
        fun rec(
            code: Long,
            check: AppCheck = AppCheck.Passed,
        ) = AppCheckRecord("pkg", code, check = check.id)
        var all = emptyList<AppCheckRecord>()
        for (code in 1L..4L) all = all.keeping(rec(code))
        assertEquals(listOf(2L, 3L, 4L), all.map { it.versionCode })
        all = all.keeping(rec(3, AppCheck.Failed))
        assertEquals(listOf(2L, 4L, 3L), all.map { it.versionCode })
        assertEquals("failed", all.recordOf("pkg", 3)?.check)
        assertNull(all.recordOf("pkg", 9))
        assertNull(all.recordOf(null, null))
    }
}
