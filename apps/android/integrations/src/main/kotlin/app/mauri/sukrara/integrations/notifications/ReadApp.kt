// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.notification.StatusBarNotification

/** One package of an app Sukrara reads: its name as people see it and the SHA-256 of its signing certificates (empty = not pinned). */
class ReadPackage(
    val id: String,
    val name: String,
    val certificates: List<String> = emptyList(),
)

/**
 * An app on this phone whose notifications Sukrara reads: its [known] packages, whose signing certificate Sukrara pins where
 * a wrong post would be a wrong glucose, and in a debug build a stand-in for it ([standIn], never in a release build).
 */
open class ReadApp(
    val known: List<ReadPackage>,
    /** The stand-in is Sukrara's own package: only its posts on this channel are the app's. Null = all of its posts. */
    private val standInChannel: String? = null,
    /** With both installed the stand-in is the app looked at, not the real one. */
    private val standInFirst: Boolean = false,
) {
    /** A debug build's stand-in (tools/minimed-fake through the `MINIMED` command…), read without a pin; null = none. */
    @Volatile var standIn: String? = null

    /** The app's name when it isn't about one of its packages. */
    open val name: String get() = known.first().name

    /** [pkg]'s name as people see it. */
    fun name(pkg: String?): String = known.firstOrNull { it.id == pkg }?.name ?: name

    /** [pkg] is one of the app's. */
    fun has(pkg: String): Boolean = pkg == standIn || known.any { it.id == pkg }

    /** [sbn] is a post of the app (whether it is signed as it must be is [trusted]'s). */
    fun reads(sbn: StatusBarNotification): Boolean {
        val pkg = sbn.packageName
        if (known.any { it.id == pkg }) return true
        return pkg == standIn && (standInChannel == null || sbn.notification.channelId == standInChannel)
    }

    /** [pkg] is one Sukrara reads, signed as it must be: one of its certificates where they are pinned, any for [standIn]. */
    fun trusted(
        pm: PackageManager,
        pkg: String,
    ): Boolean {
        val app = known.firstOrNull { it.id == pkg } ?: return pkg == standIn
        return app.certificates.isEmpty() ||
            app.certificates.any { c ->
                runCatching { pm.hasSigningCertificate(pkg, bytes(c), PackageManager.CERT_INPUT_SHA256) }.getOrDefault(false)
            }
    }

    /** The package installed here, null = none. */
    fun installed(pm: PackageManager): String? = allInstalled(pm).firstOrNull()

    /** Every package of it installed here, in [known]'s order. */
    fun allInstalled(pm: PackageManager): List<String> {
        val real = known.map { it.id }
        val fake = listOfNotNull(standIn)
        return (if (standInFirst) fake + real else real + fake).filter { versionCode(pm, it) != null }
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

    /** Opens the app, null when it can't be. */
    fun open(
        context: Context,
        pkg: String,
    ): Intent? = context.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The app's notification settings (*Its notifications*): where the one Sukrara reads can be off. */
    fun notifications(pkg: String): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            .addFlags(OWN_TASK)

    private fun bytes(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
