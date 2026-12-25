// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A swipe is named only where Android lets the person do it (#371). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], qualifiers = "en")
class SwipeTextsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val swipes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    @Test fun `the answer to an alert names a swipe from Android 14 on`() {
        assertEquals(swipes, "swipe" in context.getString(SwipeTexts.escalation))
    }

    /** Before 14 only the end countdown, a notification of its own, goes with a swipe. */
    @Test fun `before Android 14 the sensor end page offers the end countdown's swipe alone`() {
        assertEquals(!swipes, "Swipe the end countdown away" in context.getString(SwipeTexts.sensorEnd))
    }
}
