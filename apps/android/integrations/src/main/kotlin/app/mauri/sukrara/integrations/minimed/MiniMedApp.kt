// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * MiniMed Mobile on this phone (docs/49, docs/51 E6): its two packages, both signed by one Medtronic key whose SHA-256
 * Sukrara pins, so no other app can post a glucose Sukrara would read. A debug build may add one more package without a
 * pin ([extra]: tools/minimed-fake through the `MINIMED` command); a release build never does.
 */
object MiniMedApp {
    const val EU = "com.medtronic.diabetes.minimedmobile.eu"
    const val US = "com.medtronic.diabetes.minimedmobile.us"

    /** Medtronic's signing certificate, SHA-256 (MiniMed Mobile 3.4.0 EU, v3 signer *CN=IT Connected Care, O=Medtronic*). */
    private val CERT: ByteArray =
        "e85752c7cc1ef31fa21fd689556b2e589d98b776921ec7c49b70a60139c0c82c".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** A debug build's stand-in (the `MINIMED` command), read without a pin; null = MiniMed's packages only. */
    @Volatile var extra: String? = null

    /** The packages read, MiniMed's first. */
    val packages: List<String> get() = listOfNotNull(EU, US, extra)

    /** [pkg] is one Sukrara reads, signed as it must be: Medtronic's certificate for MiniMed's, any for [extra]. */
    fun trusted(
        pm: PackageManager,
        pkg: String,
    ): Boolean =
        when (pkg) {
            EU, US -> runCatching { pm.hasSigningCertificate(pkg, CERT, PackageManager.CERT_INPUT_SHA256) }.getOrDefault(false)
            extra -> true
            else -> false
        }

    /** The MiniMed Mobile installed here (the debug stand-in first when set), null = none. */
    fun installed(pm: PackageManager): String? =
        listOfNotNull(extra, EU, US).firstOrNull { p ->
            runCatching { pm.getPackageInfo(p, 0) }.isSuccess
        }

    /** [pkg]'s version code, null when it isn't installed. */
    fun versionCode(
        pm: PackageManager,
        pkg: String,
    ): Long? = runCatching { pm.getPackageInfo(pkg, 0).longVersionCode }.getOrNull()

    /** [pkg]'s version as people see it (*3.4.0*), null when it isn't installed. */
    fun versionName(
        pm: PackageManager,
        pkg: String,
    ): String? = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull()

    /** Opens MiniMed Mobile (*Open MiniMed Mobile*), null when it can't be. */
    fun open(
        context: Context,
        pkg: String,
    ): Intent? = context.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** MiniMed Mobile's notification settings (*Its notifications*): where its status notification can be off. */
    fun notifications(pkg: String): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
