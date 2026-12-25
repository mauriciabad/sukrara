// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.feature.settings.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** #392: Settings › Source says that the source stays, with its alerts, only while there is one that reads. */
class AskedToFollowTest {
    private fun goesOn(
        answer: Link.Answer,
        reads: Boolean,
    ) = AskedToFollow("Ana", answer, reads = reads).goesOn

    @Test fun `what goes on while the request waits, until Follow is tapped, or once it ended`() {
        for (open in listOf(Link.Answer.None, Link.Answer.Compare)) {
            assertEquals(R.string.st_source_asked_goes_on, goesOn(open, reads = true))
            assertEquals(R.string.st_source_asked_nothing_until, goesOn(open, reads = false))
        }
        for (ended in listOf(Link.Answer.Declined, Link.Answer.InviteUsed, Link.Answer.Expired, Link.Answer.Removed)) {
            assertEquals(R.string.st_source_asked_stays, goesOn(ended, reads = true))
            assertEquals(R.string.st_source_asked_nothing, goesOn(ended, reads = false))
        }
        assertEquals(R.string.st_source_asked_until_follow, goesOn(Link.Answer.Allowed, reads = true))
        assertEquals(R.string.st_source_asked_nothing_follow, goesOn(Link.Answer.Allowed, reads = false))
    }
}
