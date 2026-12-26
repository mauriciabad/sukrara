// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.RingtoneManager
import android.net.Uri

/**
 * The phone's own notification or alarm sound, by its default address (`content://settings/system/…`), as a file; null = the phone has
 * none. Android refuses to open that address itself (AOSP `SettingsProvider.openFile`, 13 to 17: *Direct file access no longer
 * supported*), and only `MediaPlayer` knows it. So: the copy that Android keeps of the sound, which is there before the first unlock
 * too, else the sound.
 */
internal fun openPhonesOwnSound(
    ctx: Context,
    default: Uri,
): AssetFileDescriptor? =
    sound { RingtoneManager.openDefaultRingtoneUri(ctx, default) }
        ?: sound {
            RingtoneManager
                .getActualDefaultRingtoneUri(ctx, RingtoneManager.getDefaultType(default))
                ?.let { ctx.contentResolver.openAssetFileDescriptor(it, "r") }
        }

/** What [open]s and has something in it: the copy is empty where the phone was full as its sound was chosen. */
private fun sound(open: () -> AssetFileDescriptor?): AssetFileDescriptor? {
    val file = runCatching(open).getOrNull() ?: return null
    if (file.length != 0L) return file
    file.close()
    return null
}
