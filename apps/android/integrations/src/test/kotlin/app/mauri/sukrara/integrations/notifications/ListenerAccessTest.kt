// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.pm.PackageInstaller
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Restricted settings from the install source (docs/51 "Restricted settings", #216): the system's package installer
 * from a browser's download or a file manager is restricted, a store never, adb or another installer app may be.
 */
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
}
