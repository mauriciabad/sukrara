// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.integrations.dexcomapp.DexcomApp
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.omnipod.Omnipod5App
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Which package is the app Sukrara reads: the real one, or a debug build's stand-in. */
@RunWith(RobolectricTestRunner::class)
class ReadAppTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pm = context.packageManager

    private fun install(pkg: String) =
        shadowOf(pm).installPackage(
            PackageInfo().apply {
                packageName = pkg
                versionName = "1.2"
                longVersionCode = 12
            },
        )

    @After
    fun tearDown() {
        MiniMedApp.standIn = null
        Omnipod5App.standIn = null
        DexcomApp.standIn = null
    }

    /** Two Dexcom apps can be here (a G6 and the G7 after it): the person says which one has the sensor. */
    @Test
    fun `every Dexcom app on the phone, in the table's order, and the stand-in last or first`() {
        assertEquals(emptyList<String>(), DexcomApp.allInstalled(pm))
        install("com.dexcom.g6")
        install("com.dexcom.g7")
        install("com.dexcom.stelo")
        assertEquals("Stelo posts no glucose", listOf("com.dexcom.g7", "com.dexcom.g6"), DexcomApp.allInstalled(pm))
        assertEquals("com.dexcom.g7", DexcomApp.installed(pm))
        DexcomApp.standIn = FAKE
        install(FAKE)
        assertEquals(setOf("com.dexcom.g7", "com.dexcom.g6", FAKE), DexcomApp.allInstalled(pm).toSet())
    }

    @Test
    fun `MiniMed Mobile, Europe's before the US one, and the stand-in before both`() {
        assertNull(MiniMedApp.installed(pm))
        install("com.medtronic.diabetes.minimedmobile.us")
        assertEquals("com.medtronic.diabetes.minimedmobile.us", MiniMedApp.installed(pm))
        install("com.medtronic.diabetes.minimedmobile.eu")
        assertEquals("com.medtronic.diabetes.minimedmobile.eu", MiniMedApp.installed(pm))
        MiniMedApp.standIn = FAKE
        assertEquals("not on the phone", "com.medtronic.diabetes.minimedmobile.eu", MiniMedApp.installed(pm))
        install(FAKE)
        assertEquals(FAKE, MiniMedApp.installed(pm))
        assertEquals("1.2", MiniMedApp.versionName(pm, FAKE))
        assertEquals(12L, MiniMedApp.versionCode(pm, FAKE))
    }

    @Test
    fun `Omnipod 5 before its stand-in`() {
        Omnipod5App.standIn = context.packageName
        assertEquals(context.packageName, Omnipod5App.installed(pm))
        install(Omnipod5App.PACKAGE)
        assertEquals(Omnipod5App.PACKAGE, Omnipod5App.installed(pm))
    }

    @Test
    fun `a pinned app must be signed so, an app without a pin and the stand-in needn't`() {
        install("com.medtronic.diabetes.minimedmobile.eu")
        assertFalse(MiniMedApp.trusted(pm, "com.medtronic.diabetes.minimedmobile.eu"))
        assertTrue(Omnipod5App.trusted(pm, Omnipod5App.PACKAGE))
        assertFalse("no stand-in in a release build", MiniMedApp.trusted(pm, FAKE))
        MiniMedApp.standIn = FAKE
        assertTrue(MiniMedApp.trusted(pm, FAKE))
    }

    @Test
    fun `a package's name, the app's for one it doesn't know`() {
        assertEquals("MiniMed Mobile", MiniMedApp.name("com.medtronic.diabetes.minimedmobile.us"))
        assertEquals("MiniMed Mobile", MiniMedApp.name(FAKE))
        assertEquals("Omnipod 5", Omnipod5App.name(null))
    }

    private companion object {
        const val FAKE = "app.mauri.sukrara.fake.minimed"
    }
}
