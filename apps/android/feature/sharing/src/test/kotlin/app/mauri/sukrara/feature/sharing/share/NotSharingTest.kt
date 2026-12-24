// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.share

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.sharing.FakeOwnerSharing
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.backup.BackupViewModel
import app.mauri.sukrara.share.owner.OwnerShareState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings › Sharing, *How you appear* and Backup on a phone that never shared (setup's *Your followers* left for later): they
 * say what sharing is, not that there are followers to restore.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotSharingTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a phone that never shared is told what sharing gives, on each page`() {
        val none = FakeOwnerSharing(OwnerShareState.NoIdentity)
        val sharing = SharingViewModel(none)
        val backup = BackupViewModel(none)
        var page by mutableIntStateOf(0)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                when (page) {
                    0 -> SharingScreen(sharing, {}, {}, {}, {}, {}, {}, {})
                    1 -> ProfilePage(sharing, {}, {})
                    else -> BackupPage(backup, {})
                }
            }
        }
        for (n in 0..2) {
            compose.runOnIdle { page = n }
            compose.onNodeWithText("Invite someone and they can see your glucose", substring = true).assertExists()
            compose.onNodeWithText("Set up sharing").assertExists()
        }
    }

    @Test fun `an identity that can't be read is still to be restored`() =
        assertEquals(R.string.sh_identity_unreadable, notSharingReason(OwnerShareState.IdentityUnreadable(transient = false)))
}
