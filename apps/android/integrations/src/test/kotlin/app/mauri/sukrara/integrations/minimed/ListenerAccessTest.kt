// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Process
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Restricted settings from the install source (docs/51 "Restricted settings", #216): the system's package installer
 * from a browser's download or a file manager is restricted, a store never, adb or another installer app may be.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class ListenerAccessTest {
    private fun of(
        source: Int?,
        installer: String?,
    ) = ListenerAccess.restrictionOf(source, installer)

    @Test
    fun `a file install is restricted, whoever installed it`() {
        // the emulator walk: Files › the APK › Install → LOCAL_FILE by com.google.android.packageinstaller
        assertEquals(AccessRestriction.Restricted, of(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE, "com.google.android.packageinstaller"))
        // a browser's download (the friend's Chrome, #216)
        assertEquals(AccessRestriction.Restricted, of(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE, "com.android.packageinstaller"))
        // the source decides, whatever the installer is called
        assertEquals(AccessRestriction.Restricted, of(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE, "org.fdroid.fdroid"))
    }

    @Test
    fun `a store's install never is`() {
        assertEquals(AccessRestriction.None, of(PackageInstaller.PACKAGE_SOURCE_STORE, "com.android.vending"))
        assertEquals(AccessRestriction.None, of(PackageInstaller.PACKAGE_SOURCE_STORE, "com.machiav3lli.fdroid"))
        assertEquals(AccessRestriction.None, of(PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED, "com.android.vending"))
    }

    @Test
    fun `adb and other installers may be, after a return without access`() {
        // adb install: PACKAGE_SOURCE_OTHER, no installer
        assertEquals(AccessRestriction.Unsure, of(PackageInstaller.PACKAGE_SOURCE_OTHER, null))
        assertEquals(AccessRestriction.Unsure, of(PackageInstaller.PACKAGE_SOURCE_UNSPECIFIED, "dev.imranr.obtainium"))
        // the install source can't be read
        assertEquals(AccessRestriction.Unsure, of(null, null))
    }

    /** #371: Settings on Android 13 and 14 offers *Allow restricted settings* only to the uid in this extra. */
    @Test
    fun `App info is told whose block it is`() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val page = ListenerAccess(ctx).appInfo()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, page.action)
        assertEquals("package:${ctx.packageName}", page.dataString)
        assertEquals(Process.myUid(), page.getIntExtra("uId", -1))
    }
}
