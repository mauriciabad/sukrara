// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager
import java.security.MessageDigest

/** Android's answer about an app's certificate, which Robolectric doesn't have (always false there): from what [install] signed. */
@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class SignedApps : ShadowApplicationPackageManager() {
    @Implementation
    fun hasSigningCertificate(
        packageName: String,
        certificate: ByteArray,
        type: Int,
    ): Boolean {
        val signatures = getInternalMutablePackageInfo(packageName)?.signingInfo?.apkContentsSigners.orEmpty()
        return type == PackageManager.CERT_INPUT_SHA256 && signatures.any { sha(it).contentEquals(certificate) }
    }

    companion object {
        val REAL: String = "3082010a".repeat(8)
        val FALSE: String = "3082ffff".repeat(8)

        private fun sha(s: Signature): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())

        /** Gravel's maker is the one that signs with [REAL]; [PebblePhoneApp.Pebble] has none here, as one whose certificate isn't known. */
        fun phoneApps(app: Application) =
            PebblePhoneApps(app) { a ->
                sha(Signature(REAL)).joinToString("") { "%02x".format(it) }.takeIf { a == PebblePhoneApp.Gravel }
            }

        fun install(
            app: Application,
            pkg: String,
            certificate: String = REAL,
            uid: Int? = null,
        ) {
            val signing = Shadow.newInstanceOf(SigningInfo::class.java)
            shadowOf(signing).setSignatures(arrayOf(Signature(certificate)))
            shadowOf(app.packageManager).installPackage(
                PackageInfo().apply {
                    packageName = pkg
                    signingInfo = signing
                },
            )
            if (uid != null) shadowOf(app.packageManager).setPackagesForUid(uid, pkg)
        }
    }
}
