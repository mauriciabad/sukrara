// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileNotFoundException
import java.util.UUID

/** The bench's lines in logcat (debug level): what the car asked for and didn't, never a song or a value. */
internal const val CAR_TAG = "Sukrara.car"

/** An address's random name, short enough to find one cover's lines. */
internal val Uri.short: String get() = lastPathSegment.orEmpty().takeLast(4)

/** [CoverShelf] in memory only: nothing of a cover is ever written to the phone's storage. Any thread. */
internal class MemoryShelf(
    private val authority: String,
) : CoverShelf {
    private class Shelved(
        val picture: Bitmap,
        val of: CoverRequest?,
        val atMs: Long,
        var opened: Boolean = false,
    )

    /** Oldest first. */
    private val pictures = LinkedHashMap<Uri, Shelved>()
    private val taken = MutableStateFlow<HeldCover?>(null)

    override val held: StateFlow<HeldCover?> = taken.asStateFlow()

    /** An address of its own for every picture: the car keeps what it loaded from an old one, and nobody can guess one. */
    override fun put(
        picture: Bitmap,
        of: CoverRequest?,
    ): Uri {
        val address = Uri.parse("content://$authority/${UUID.randomUUID()}")
        synchronized(pictures) {
            pictures[address] = Shelved(picture, of, SystemClock.elapsedRealtime())
            while (pictures.size > KEPT) pictures.remove(pictures.keys.first())
        }
        return address
    }

    fun has(address: Uri): Boolean = synchronized(pictures) { address in pictures }

    /** The picture Android Auto opens now; null = it is gone. */
    fun open(address: Uri): Bitmap? =
        synchronized(pictures) {
            val shelved = pictures[address] ?: return null
            if (!shelved.opened) {
                shelved.opened = true
                val after = (SystemClock.elapsedRealtime() - shelved.atMs) / 1000
                Log.d(CAR_TAG, "cover ${address.short} opened after $after s")
                // one that is opened after a newer one isn't what the car shows
                if (address == pictures.keys.last { pictures.getValue(it).opened }) taken.value = HeldCover(address, shelved.of)
            }
            shelved.picture
        }

    override fun takeGlucose() {
        synchronized(pictures) { pictures.values.removeIf { it.of != null } }
    }

    override fun cardGone() =
        synchronized(pictures) {
            takeGlucose()
            taken.value = null
        }

    override fun clear() =
        synchronized(pictures) {
            pictures.clear()
            taken.value = null
        }

    companion object {
        /** The one on the card, and the one before, which may be loading still. */
        const val KEPT = 2
    }
}

/**
 * Serves [MemoryShelf]'s pictures to Android Auto: read only, by a random name, and to no other app (Android vouches for a
 * caller's name). Exported, because the car's card opens the address from Android Auto's own process and a media session can't grant
 * it one by one. With no car connected it has no glucose, and some seconds later nothing.
 */
class CarCoverProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read-only")
        if (callingPackage != AndroidCarLink.ANDROID_AUTO) {
            Log.d(CAR_TAG, "cover refused to $callingPackage")
            throw SecurityException("only for Android Auto")
        }
        val picture = shelf?.open(uri) ?: throw FileNotFoundException("no such cover")
        return openPipeHelper(uri, TYPE, null, picture) { output, _, _, _, p -> write(output, p) }
    }

    /** On a thread of Android's pool, where a failure would end the process: a car that hangs up in the middle is one. */
    @Suppress("TooGenericExceptionCaught")
    private fun write(
        output: ParcelFileDescriptor,
        picture: Bitmap?,
    ) {
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(output).use { picture?.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Throwable) {
            Survived.report("car cover's way out", e)
        }
    }

    override fun getType(uri: Uri): String? = TYPE.takeIf { shelf?.has(uri) == true }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        args: Array<out String>?,
        sort: String?,
    ): Cursor? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        args: Array<out String>?,
    ) = 0

    override fun delete(
        uri: Uri,
        selection: String?,
        args: Array<out String>?,
    ) = 0

    internal companion object {
        const val TYPE = "image/png"

        /** `${applicationId}` + this = the authority (the manifest's). */
        const val AUTHORITY_SUFFIX = ".carcover"

        /** Android makes the provider, the module the shelf; null = the feature never ran in this process. */
        @Volatile
        var shelf: MemoryShelf? = null
    }
}
