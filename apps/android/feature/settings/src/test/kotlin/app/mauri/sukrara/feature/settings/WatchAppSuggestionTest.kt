// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import android.content.Context
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.WatchApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Settings › Alerts suggests *Separate alert notifications* with a watch's app on the phone: Wear OS, Samsung, Pebble's and Gadgetbridge (#417). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchAppSuggestionTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val pm = shadowOf(ctx.packageManager)

    @Test fun `each of the watch apps is enough, and another app isn't`() {
        pm.installPackage(PackageInfo().apply { packageName = "app.somebody.else" })
        assertFalse(ctx.hasWatchApp())
        for (pkg in WatchApps.ALL) {
            pm.installPackage(PackageInfo().apply { packageName = pkg })
            assertTrue(pkg, ctx.hasWatchApp())
            pm.removePackage(pkg)
        }
        assertFalse(ctx.hasWatchApp())
    }

    /** One missing from `<queries>` would never be seen on a phone. */
    @Test fun `Android lets Sukrara see every one of them`() {
        val seen =
            Regex(
                """<package android:name="([^"]+)"""",
            ).findAll(File("src/main/AndroidManifest.xml").readText()).map { it.groupValues[1] }
        assertEquals(emptyList<String>(), WatchApps.ALL - seen.toSet())
    }
}
