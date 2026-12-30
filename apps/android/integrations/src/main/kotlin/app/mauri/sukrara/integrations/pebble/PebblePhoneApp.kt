// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.Context
import android.content.pm.PackageManager

/**
 * The phone apps a Pebble is paired to that Sukrara gives glucose to, contracts/watchface/payload/pebble.json `phoneApps`
 * (PebblePhoneAppsTest holds them to it): by package **and** signing certificate. Any app can say that it is a Pebble app
 * (PebbleKit's own choice takes the first one that does), so nothing is sent to, or taken from, one that isn't here.
 */
enum class PebblePhoneApp(
    val key: String,
    val pkg: String,
    /** The SHA-256 of the certificate it is signed with; null = not known from a source that is sure: never trusted. */
    val cert: String?,
) {
    Pebble("pebble", "coredevices.coreapp", cert = "e16246184f6fc8f7a3f27314a43c300854556d11acf5956008a4df4ffe61c39d"),
    Gravel("gravel", "com.anopticlabs.gravel", cert = "ffb5bd16b212b0223051df349b36502f481756d45922a8e0ef00cd3ce108d5d2"),
}

/** What Android says of one of them. */
enum class PebbleTrust {
    /** Installed, signed as its maker signs it. */
    Known,

    /** Installed, and Sukrara doesn't know its maker's certificate yet: nothing is sent to it. */
    Unchecked,

    /** Something else under its name: nothing is sent to it. */
    Foreign,
}

/** Which Pebble apps are on this phone, asked of Android each time: an app can be replaced at any moment. */
class PebblePhoneApps(
    context: Context,
    private val cert: (PebblePhoneApp) -> String? = { it.cert },
) {
    private val pm: PackageManager = context.applicationContext.packageManager

    /** [app] as it is installed now; null = it isn't (or not in this profile). */
    fun trust(app: PebblePhoneApp): PebbleTrust? {
        if (runCatching { pm.getPackageInfo(app.pkg, PackageManager.PackageInfoFlags.of(0)) }.isFailure) return null
        val known = cert(app) ?: return PebbleTrust.Unchecked
        val sha = known.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val ok = runCatching { pm.hasSigningCertificate(app.pkg, sha, PackageManager.CERT_INPUT_SHA256) }.getOrDefault(false)
        return if (ok) PebbleTrust.Known else PebbleTrust.Foreign
    }

    fun installed(): Map<PebblePhoneApp, PebbleTrust> =
        PebblePhoneApp.entries.mapNotNull { a -> trust(a)?.let { a to it } }.toMap()

    /** The app that the process [uid] belongs to, if it is a known one: Android names it, never the message. */
    fun caller(uid: Int): PebblePhoneApp? {
        val packages = runCatching { pm.getPackagesForUid(uid) }.getOrNull()?.toSet() ?: return null
        return PebblePhoneApp.entries.firstOrNull { it.pkg in packages && trust(it) == PebbleTrust.Known }
    }

    companion object {
        /** The one Sukrara talks to: the person's [wanted] one, or the only known one here. Two and no word: neither. */
        fun choose(
            installed: Map<PebblePhoneApp, PebbleTrust>,
            wanted: String,
        ): PebblePhoneApp? {
            val known = installed.filterValues { it == PebbleTrust.Known }.keys
            return known.firstOrNull { it.key == wanted } ?: known.singleOrNull()
        }
    }
}
