// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.Context
import android.net.Uri
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.SoundSettings
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.monitor.AlertSoundProvider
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

    @Test fun theProviderOnlyReads() {
        val provider = Robolectric.setupContentProvider(AlertSoundProvider::class.java, "test.alertsound")
        val uri = Uri.parse("content://test.alertsound/${AlertKind.LOW.wire}")
        for (mode in listOf("w", "rw", "wa", "rwt")) {
            assertThrows(mode, SecurityException::class.java) { provider.openAssetFile(uri, mode) }
        }
        assertTrue(runCatching { provider.openAssetFile(uri, "r") }.isSuccess)
    }
}
