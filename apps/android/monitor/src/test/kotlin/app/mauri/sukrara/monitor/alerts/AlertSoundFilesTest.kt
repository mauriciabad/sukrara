// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.UserManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.SoundSettings
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.monitor.AlertSoundProvider
import app.mauri.sukrara.monitor.lockedboot.LockedBootPlan
import app.mauri.sukrara.monitor.lockedboot.LockedBootStore
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException

/**
 * #44: every alert sound is a direct `R.raw` reference, and System UI's player can only read them. The table holds
 * exactly the contract's files, and every name the picker can return opens (or is the system sound).
 */
@RunWith(RobolectricTestRunner::class)
class AlertSoundFilesTest {
    @Test fun theTableIsTheContractsFiles() {
        val files =
            Contracts.root
                .resolve("alerts/sounds/android/raw")
                .listFiles { f -> f.name.endsWith(".ogg") }
                .orEmpty()
                .map { it.name.removeSuffix(".ogg") }
                .toSet()
        assertEquals(files, AlertSoundFiles.names)
    }

    @Test fun everyPickHasAFile() {
        val picker = AlertSoundPicker(random = { it.first })
        var t = 0L
        for (pack in AlertSoundPicker.PACKS + AlertSoundPicker.NONE + "unknown") {
            for (kind in AlertKind.entries) {
                for (shuffle in listOf(true, false)) {
                    t += AlertSoundPicker.HOLD_MS
                    val name = picker.pick(kind, SoundSettings(pack = pack, shuffle = shuffle), t)
                    assertNotNull("$pack / $kind → $name", AlertSoundFiles.of(name))
                }
            }
        }
        assertEquals(null, AlertSoundFiles.of(AlertSoundPicker.SYSTEM))
        assertEquals(null, AlertSoundFiles.of("config_statusBarIcons"))
    }

    /** #372: whoever else opens an alert's sound says nothing about whether Android plays it, and stops nothing. */
    @Test fun onlyAndroidsOwnPlayerIsTheSignThatAnAlertSounds() {
        val provider = Robolectric.setupContentProvider(AlertSoundProvider::class.java, "test.alertsound")
        val uri = Uri.parse("content://test.alertsound/${AlertKind.LOW.wire}")
        val asked = mutableListOf<AlertKind>()
        provider.asked = {
            asked += it
            false
        }
        for (other in listOf(null, "android", "com.android.soundpicker", "com.example.watch", "app.mauri.sukrara")) {
            shadowOf(provider).setCallingPackage(other)
            assertNotNull("$other gets the sound", provider.openAssetFile(uri, "r"))
        }
        assertEquals(emptyList<AlertKind>(), asked)
        shadowOf(provider).setCallingPackage("com.android.systemui")
        assertNull("RingProof says no", provider.openAssetFile(uri, "r"))
        assertEquals(listOf(AlertKind.LOW), asked)
    }

    /** #431: nothing about the phone has to be remembered or read for it, so the first ring after a restart is told apart as any. */
    @Test fun beforeTheFirstUnlockTheFirstRingIsKnownByTheAskingToo() =
        runTest {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            shadowOf(ctx.getSystemService(UserManager::class.java)).setUserUnlocked(false)
            val provider = Robolectric.setupContentProvider(AlertSoundProvider::class.java, "test.alertsound")
            shadowOf(provider).setCallingPackage(AlertSoundProvider.ANDROIDS_PLAYER)
            for (alert in listOf(DueRing("level", AlertKind.LOW, alarm = false), DueRing("no_data", AlertKind.NO_DATA, alarm = true))) {
                for (androidPlays in listOf(true, false)) {
                    val phone = FakeRingPhone()
                    val proof = RingProof(phone, clock = { currentTime })
                    provider.asked = proof::asked
                    proof.expect(alert.slot, "channel", alert.kind, alert.alarm)
                    // another app's beep, which is all that sounds where Android withholds the alert's
                    phone.sounds = 1
                    if (androidPlays) assertNotNull(provider.openAssetFile(Uri.parse("content://test.alertsound/${alert.kind.wire}"), "r"))
                    assertEquals(if (androidPlays) Rang.By.ANDROID else Rang.By.SUKRARA, proof.prove(listOf(alert)).single().by)
                    assertEquals(if (androidPlays) 0 else 1, phone.played.size)
                }
            }
        }

    /** The phone's settings as Android has them: they open a kept copy of the phone's sound, never the sound's own address. */
    class PhonesSettings : ContentProvider() {
        var kept: File? = null

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            opened += uri.lastPathSegment.orEmpty()
            val file = kept.takeIf { uri.lastPathSegment == "notification_sound_cache" } ?: throw FileNotFoundException("Direct file access")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        val opened = mutableListOf<String>()

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?) = null

        override fun getType(uri: Uri) = null

        override fun insert(uri: Uri, values: ContentValues?) = null

        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    /** *System sound*: Android opens no default sound by its address, and the alerts only vibrated while they counted as rung. */
    @Test fun systemSoundIsThePhonesOwnAndSukrarasWhereThePhoneHasNone() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(ctx.getSystemService(UserManager::class.java)).setUserUnlocked(false)
        LockedBootStore.of(ctx).write(LockedBootPlan(monitoring = true, sound = AlertSoundPicker.SYSTEM))
        val settings = PhonesSettings()
        for (authority in listOf("settings", "0@settings")) ShadowContentResolver.registerProviderInternal(authority, settings)
        val provider = Robolectric.setupContentProvider(AlertSoundProvider::class.java, "test.alertsound")
        val uri = Uri.parse("content://test.alertsound/${AlertKind.LOW.wire}")
        shadowOf(provider).setCallingPackage(AlertSoundProvider.ANDROIDS_PLAYER)
        val steps = mutableListOf<String>()
        provider.asked = {
            steps += settings.opened + "asked"
            true
        }
        val sound = File(ctx.cacheDir, "phone.ogg").apply { writeText("the phone's own") }

        settings.kept = sound
        assertEquals("the phone's own", provider.openAssetFile(uri, "r")!!.createInputStream().use { it.readBytes().decodeToString() })
        assertEquals("said once the sound is there", listOf("notification_sound_cache", "asked"), steps)

        settings.kept = null
        val own = ctx.resources.openRawResourceFd(AlertSoundFiles.of(AlertSoundPicker.first(AlertKind.LOW))!!)
        assertEquals("Sukrara's own", own.length, provider.openAssetFile(uri, "r")!!.length)
        assertThrows("as Android does", FileNotFoundException::class.java) {
            ctx.contentResolver.openAssetFileDescriptor(Settings.System.DEFAULT_NOTIFICATION_URI, "r")
        }
    }

    @Test fun everyAlertHasASoundOfSukrarasOwn() {
        for (kind in AlertKind.entries) assertNotNull("$kind", AlertSoundFiles.of(AlertSoundPicker.first(kind)))
    }

    @Test fun theProviderOnlyReads() {
        val provider = Robolectric.setupContentProvider(AlertSoundProvider::class.java, "test.alertsound")
        val uri = Uri.parse("content://test.alertsound/${AlertKind.LOW.wire}")
        for (mode in listOf("w", "rw", "wa", "rwt")) {
            assertThrows(mode, SecurityException::class.java) { provider.openAssetFile(uri, mode) }
        }
        assertTrue(runCatching { provider.openAssetFile(uri, "r") }.isSuccess)
    }
}
