// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.feature.home.banners.AskedFollowTip
import org.junit.Assert.assertEquals
import org.junit.Test

/** #392: home says that the source and its alerts go on only while there is a source that reads. */
class AskedFollowTipTest {
    private fun text(
        answer: Link.Answer,
        reads: Boolean,
    ) = AskedFollowTip("Ana", "0420", answer, reads).text

    @Test fun `what goes on while the request waits, until Follow is tapped, or once it ended`() {
        for (open in listOf(Link.Answer.None, Link.Answer.Compare)) {
            assertEquals(R.string.banner_asked_waiting_text, text(open, reads = true))
            assertEquals(R.string.banner_asked_waiting_nothing, text(open, reads = false))
        }
        assertEquals(R.string.banner_asked_allowed_text, text(Link.Answer.Allowed, reads = true))
        assertEquals(R.string.banner_asked_allowed_nothing, text(Link.Answer.Allowed, reads = false))
        for (ended in listOf(Link.Answer.Declined, Link.Answer.InviteUsed, Link.Answer.Expired, Link.Answer.Removed)) {
            assertEquals(R.string.banner_asked_ended_text, text(ended, reads = true))
            assertEquals(R.string.banner_asked_ended_nothing, text(ended, reads = false))
        }
    }
}
