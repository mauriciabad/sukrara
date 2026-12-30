// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Whose watch would miss a ring that is for this phone only, because Sukrara on the Pebble says it (docs/68 "One ring, one way", 13). */
@RunWith(RobolectricTestRunner::class)
class OtherWatchesTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun access(vararg apps: String) =
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", apps.joinToString(":") { "$it/.Listener" })

    @Test
    fun aBandOfAnotherMakerBesideThePebbleCounts() {
        val missed =
            listOf(
                "com.garmin.android.apps.connectmobile",
                "com.fitbit.FitbitMobile",
                "com.huami.watch.hmwatchmanager",
                "com.xiaomi.wearable",
                "com.huawei.health",
                "nodomain.freeyourgadget.gadgetbridge",
            ).filterNot {
                access(PebblePhoneApp.Pebble.pkg, it)
                OtherWatches.on(context)
            }
        assertEquals("they read the notifications too", emptyList<String>(), missed)
    }

    @Test
    fun thePebbleAppsAndWhatIsNoWatchDont() {
        access(*PebblePhoneApp.entries.map { it.pkg }.toTypedArray(), "com.google.android.projection.gearhead", "com.example.launcher")
        assertFalse(OtherWatches.on(context))
        assertTrue(OtherWatches.reads(context, PebblePhoneApp.Gravel.pkg))
        access()
        assertFalse(OtherWatches.on(context))
    }
}
