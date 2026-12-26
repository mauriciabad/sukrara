// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import androidx.compose.runtime.Composable
import app.mauri.sukrara.integrations.garmin.NotLoggedActions
import app.mauri.sukrara.integrations.garmin.NotLoggedOnAPage
import app.mauri.sukrara.integrations.garmin.NotLoggedUi
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** *Not logged from your watch* on the Pebble page: the Garmin page's list, for who has only a Pebble. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
open class PebbleNotLoggedTest : NotLoggedOnAPage() {
    @Composable
    override fun Page(
        on: Boolean,
        late: NotLoggedUi,
        actions: NotLoggedActions,
    ) = PebbleContent(
        PebbleUi(PebbleLinkState(PebbleSettings(on = on), mapOf(PebblePhoneApp.Gravel to PebbleTrust.Known)), late = late),
        now,
        PebbleActions(late = actions),
    )
}

/** The same in Spanish with the largest text: every row, question and button can still be reached. */
@Config(qualifiers = "es-w411dp-h2400dp", fontScale = 2f)
class PebbleNotLoggedLargestSpanishTest : PebbleNotLoggedTest()
