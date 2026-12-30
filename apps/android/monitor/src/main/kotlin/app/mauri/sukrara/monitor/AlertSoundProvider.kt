// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.annotation.VisibleForTesting
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.SoundSettings
import app.mauri.sukrara.core.data.userUnlocked
import app.mauri.sukrara.monitor.alerts.AlertNotifier
import app.mauri.sukrara.monitor.alerts.AlertSoundFiles
import app.mauri.sukrara.monitor.alerts.AlertSoundPicker
import app.mauri.sukrara.monitor.alerts.openPhonesOwnSound
import app.mauri.sukrara.monitor.lockedboot.LockedBootStore

/**
 * Serves `content://<applicationId>.alertsound/<kind>`, every alert channel's sound. SystemUI's notification player
 * opens the URI for every alert, so the file is decided at play time ([AlertSoundPicker]: the pack chosen in the app,
 * a random variant). **Exported, read-only, nothing secret**: the system's player runs in another process and must
 * open it (a per-URI grant can't be attached to a channel). canonicalize = identity, or a backup / restore resets the
 * channels to the default sound. A sound the person picks in the channel's system settings overrides all of this.
 * Direct-boot aware: before the first unlock after a restart it serves the alerts' sounds when the phone monitors then
 * (#160; the alert settings are device-protected), and otherwise the locked-boot alarm's from [LockedBootStore].
 *
 * It never blocks System UI's binder thread (#44): the sound settings are the module's cached [AlertsModule.sounds]
 * (the defaults until the store first answered), the file is a direct `R.raw` reference ([AlertSoundFiles]; the phone's own
 * sound: one question to Android's settings, and to its media only where they keep no copy), and any mode but `r` is refused.
 */
class AlertSoundProvider : ContentProvider() {
    /** Tells [app.mauri.sukrara.monitor.alerts.RingProof] that Android sounds an alert; false = it gets no sound. */
    @VisibleForTesting
    internal var asked: (AlertKind) -> Boolean = { context?.alertsModuleNow?.rings?.asked(it) != false }

    override fun onCreate() = true

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (mode != "r") throw SecurityException("read-only")
        val ctx = context ?: return null
        val kind = uri.lastPathSegment?.let(AlertKind::fromWire) ?: return null
        val module = ctx.alertsModuleNow
        val sounds =
            module?.sounds?.value
                ?: if (!ctx.userUnlocked) {
                    // before the first unlock on a phone that doesn't monitor then: the sound the plan saved (only the
                    // locked boot's alarm rings)
                    LockedBootStore.of(ctx).read()?.let { SoundSettings(pack = it.sound, shuffle = it.shuffle) } ?: SoundSettings()
                } else {
                    SoundSettings()
                }
        val picker = module?.soundPicker ?: AlertSoundPicker()
        // one that can't be opened, or a phone that has none, falls back to Sukrara's own sound for the alert, never to silence
        val file =
            open(ctx, picker.pick(kind, sounds, System.currentTimeMillis())) ?: open(ctx, AlertSoundPicker.first(kind)) ?: return null
        // Android sounds this alert: said only with the sound in hand, or nobody would sound it (RingProof). And not where Sukrara, which
        // reads its own sound here too, just did
        if (callingPackage != ANDROIDS_PLAYER || asked(kind)) return file
        file.close()
        return null
    }

    private fun open(ctx: Context, name: String): AssetFileDescriptor? =
        if (name == AlertSoundPicker.SYSTEM) {
            openPhonesOwnSound(ctx, Settings.System.DEFAULT_NOTIFICATION_URI)
        } else {
            AlertSoundFiles.of(name)?.let { runCatching { ctx.resources.openRawResourceFd(it) }.getOrNull() }
        }

    override fun getType(uri: Uri) = "audio/ogg"

    override fun canonicalize(url: Uri) = url

    override fun uncanonicalize(url: Uri) = url

    /** The name the channel's settings page shows for the sound: "Sukrara · Low". */
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val ctx = requireNotNull(context)
        val kind = uri.lastPathSegment?.let(AlertKind::fromWire)
        val title = "Sukrara" + (kind?.let { " · " + AlertNotifier.kindLabel(ctx, it) } ?: "")
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, "title")
        return MatrixCursor(cols).apply {
            addRow(
                cols.map { c ->
                    when (c) {
                        OpenableColumns.DISPLAY_NAME, "title" -> title
                        "_id" -> 0
                        else -> null
                    }
                },
            )
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

    companion object {
        /**
         * Who plays the notifications' sounds (AOSP `NotificationPlayer`), so that its request means "it sounds now": System UI, under
         * this name on every phone, and Android vouches for a caller's name. Anybody may open an alert's sound: a sound picker for its
         * preview, an app that reads the other apps' notifications, Android's system process that looks at it. Taken for Android's,
         * that would keep an alert silent. On a phone that plays them in another package, or without asking anew, every alert would sound
         * twice, Android's and some 2 s later Sukrara's (`RingProof`). None is known; Android 13 to 17 all do it like this.
         */
        const val ANDROIDS_PLAYER = "com.android.systemui"
    }
}
