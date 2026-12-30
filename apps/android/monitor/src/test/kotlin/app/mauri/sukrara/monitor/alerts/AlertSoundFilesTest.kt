// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.UserManager
import android.provider.MediaStore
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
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

    /** Android's settings or its media: open the [files] they have by the last part of the address, and refuse any other. */
    class Files : ContentProvider() {
        var files = emptyMap<String, File>()
        val opened = mutableListOf<String>()

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val name = uri.lastPathSegment.orEmpty()
            opened += name
            return ParcelFileDescriptor.open(files[name] ?: throw FileNotFoundException(name), ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?) = null

        override fun getType(uri: Uri) = null

        override fun insert(uri: Uri, values: ContentValues?) = null

        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun file(text: String) = File.createTempFile("sound", ".ogg", ctx.cacheDir).apply { writeText(text) }

    /** Android's settings with these [copies] of the phone's sounds. */
    private fun androidKeeps(copies: Map<String, File>): Files {
        val settings = Robolectric.buildContentProvider(Files::class.java).create(Settings.AUTHORITY).get()
        settings.files = copies
        // a copy's address names the user too
        ShadowContentResolver.registerProviderInternal("0@${Settings.AUTHORITY}", settings)
        return settings
    }

    /**
     * What System UI gets for a low with [pack] chosen, before the first unlock (the one way to choose without the whole app), and in which
     * order Android's settings were asked and [AlertSoundProvider.asked] was. [kept]: the copy of the phone's sound in Android's settings,
     * [sound]: the sound itself.
     */
    private fun given(
        pack: String,
        kept: File? = null,
        sound: File? = null,
        plays: Boolean = true,
    ): Pair<AssetFileDescriptor?, List<String>> {
        shadowOf(ctx.getSystemService(UserManager::class.java)).setUserUnlocked(false)
        LockedBootStore.of(ctx).write(LockedBootPlan(monitoring = true, sound = pack))
        val settings = androidKeeps(listOfNotNull(kept?.let { "notification_sound_cache" to it }).toMap())
        val media = Robolectric.buildContentProvider(Files::class.java).create(MediaStore.AUTHORITY).get()
        media.files = listOfNotNull(sound?.let { "7" to it }).toMap()
        val address = sound?.let { "content://${MediaStore.AUTHORITY}/internal/audio/media/7" }
        Settings.System.putString(ctx.contentResolver, Settings.System.NOTIFICATION_SOUND, address)
        val provider = Robolectric.setupContentProvider(AlertSoundProvider::class.java, "test.alertsound")
        shadowOf(provider).setCallingPackage(AlertSoundProvider.ANDROIDS_PLAYER)
        provider.asked = {
            settings.opened += "asked"
            plays
        }
        return provider.openAssetFile(Uri.parse("content://test.alertsound/${AlertKind.LOW.wire}"), "r") to settings.opened
    }

    private fun AssetFileDescriptor?.text() = this!!.createInputStream().use { it.readBytes().decodeToString() }

    private fun ownSound(name: String) = ctx.resources.openRawResourceFd(AlertSoundFiles.of(name)!!).use { it.length }

    /** #433: Android opens no default sound by its address, so the alerts only vibrated, and counted as rung. */
    @Test fun systemSoundIsThePhonesOwn() {
        val (file, steps) = given(AlertSoundPicker.SYSTEM, kept = file("the copy"), sound = file("the sound"))
        assertEquals("the copy", file.text())
        assertEquals("it counts as played once the sound is there", listOf("notification_sound_cache", "asked"), steps)
        assertNull("RingProof says no", given(AlertSoundPicker.SYSTEM, kept = file("the copy"), plays = false).first)
        assertThrows("as Android does", FileNotFoundException::class.java) {
            ctx.contentResolver.openAssetFileDescriptor(Settings.System.DEFAULT_NOTIFICATION_URI, "r")
        }
    }

    @Test fun withoutACopyOrWithAnEmptyOneItIsTheSoundItself() {
        for (kept in listOf(null, file(""))) {
            val (file, steps) = given(AlertSoundPicker.SYSTEM, kept, sound = file("the sound"))
            assertEquals("the sound", file.text())
            assertEquals("asked", steps.last())
        }
    }

    @Test fun whereThePhoneHasNoSoundSystemSoundIsSukrarasOwn() {
        for (sound in listOf(null, file(""))) {
            val (file, steps) = given(AlertSoundPicker.SYSTEM, sound = sound)
            assertEquals(ownSound(AlertSoundPicker.first(AlertKind.LOW)), file!!.length)
            assertEquals("asked", steps.last())
        }
    }

    @Test fun noSoundStaysSilent() {
        val (file, steps) = given(AlertSoundPicker.NONE, kept = file("the copy"))
        assertEquals(ownSound(AlertSoundPicker.SILENCE), file!!.length)
        assertEquals("the phone's own isn't looked for", listOf("asked"), steps)
    }

    @Test fun everyAlertHasASoundOfSukrarasOwn() {
        for (kind in AlertKind.entries) assertNotNull("$kind", AlertSoundFiles.of(AlertSoundPicker.first(kind)))
    }

    /** Of a file whose text is its length in ms. */
    @Implements(MediaMetadataRetriever::class)
    class Lengths : ShadowMediaMetadataRetriever() {
        private var ms: String? = null

        @Implementation
        protected override fun setDataSource(fd: FileDescriptor, offset: Long, length: Long) {
            ms = FileInputStream(fd).readNBytes(length.toInt()).decodeToString()
        }

        @Implementation
        protected override fun setDataSource(context: Context, uri: Uri) {
            ms = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        }

        @Implementation
        protected override fun extractMetadata(key: Int) = ms.takeIf { key == MediaMetadataRetriever.METADATA_KEY_DURATION }
    }

    /** #431: a chosen sound counts as heard by its length. Unknown, a short one would ring twice; in another unit, a beep pass for it. */
    @Config(shadows = [Lengths::class])
    @Test
    fun theLengthOfASoundChosenInAndroidsSettingsIsRead() {
        val phone = AndroidRingPhone(ctx)

        fun length(sound: Uri) =
            runCatching { phone.length(RingFacts(AlertKind.LOW, alarm = false, sound = sound, asksUs = false)) }.getOrNull()

        val media = Robolectric.buildContentProvider(Files::class.java).create(MediaStore.AUTHORITY).get()
        media.files = mapOf("7" to file("361"), "8" to file("0"))
        val tone = Uri.parse("content://${MediaStore.AUTHORITY}/internal/audio/media/7")
        androidKeeps(mapOf("notification_sound_cache" to file("788"), "alarm_alert_cache" to file("2070")))
        assertEquals("Default notification sound", 788L, length(Settings.System.DEFAULT_NOTIFICATION_URI))
        assertEquals("Default alarm sound", 2_070L, length(Settings.System.DEFAULT_ALARM_ALERT_URI))
        assertEquals("a tone of the phone", 361L, length(tone))
        assertNull("one that doesn't say", length(Uri.parse("content://${MediaStore.AUTHORITY}/internal/audio/media/8")))
        assertNull("one that is gone", length(Uri.parse("content://${MediaStore.AUTHORITY}/internal/audio/media/9")))
        androidKeeps(emptyMap())
        assertNull("the phone's is None", length(Settings.System.DEFAULT_NOTIFICATION_URI))
        Settings.System.putString(ctx.contentResolver, Settings.System.NOTIFICATION_SOUND, tone.toString())
        assertEquals("without Android's copy", 361L, length(Settings.System.DEFAULT_NOTIFICATION_URI))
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
