// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.probe

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.service.media.MediaBrowserService
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object Pictures {
    /**
     * A picture that tells which it is and how it was cut: its name in the middle, lines at every 10 % numbered from the
     * top left, and in the lower half eight grey steps from black to white, to measure how the car dims it.
     */
    fun test(
        label: String,
        color: Int,
        w: Int,
        h: Int,
        alpha: Int,
    ): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val small = minOf(w, h)
        for (i in 0..10) {
            val x = w * i / 10f
            val y = h * i / 10f
            p.color = if (i == 5) Color.WHITE else 0x99FFFFFF.toInt()
            p.strokeWidth = small / 200f
            c.drawLine(x, 0f, x, h.toFloat(), p)
            c.drawLine(0f, y, w.toFloat(), y, p)
            p.textSize = small / 18f
            p.color = Color.WHITE
            if (i in 1..9) {
                p.textAlign = Paint.Align.CENTER
                for (row in listOf(0.06f, 0.54f, 0.98f)) c.drawText("${i * 10}", x, h * row, p)
                p.textAlign = Paint.Align.LEFT
                for (col in listOf(0.005f, 0.52f, 0.93f)) c.drawText("${i * 10}", w * col, y - 2, p)
            }
        }
        for (i in 0..7) {
            val g = 255 * i / 7
            p.color = Color.rgb(g, g, g)
            c.drawRect(w * (.22f + i * .07f), h * .60f, w * (.22f + (i + 1) * .07f), h * .68f, p)
        }
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        p.textSize = small * .13f
        p.color = Color.WHITE
        for ((i, word) in label.split("_").withIndex()) c.drawText(word, w / 2f, h * (.26f + i * .13f), p)
        return b
    }
}

/** Serves the pictures by address and says who opened them, how, and how many times. The answer carries its number. */
class ProbeArt : ContentProvider() {
    private val opened = ConcurrentHashMap<String, AtomicInteger>()

    override fun onCreate(): Boolean {
        Probe.app = requireNotNull(context).applicationContext
        return true
    }

    override fun getType(uri: Uri): String {
        Log.i(TAG, "art: type of ${uri.path} by $callingPackage pid=${Binder.getCallingPid()}")
        return "image/png"
    }

    override fun getStreamTypes(
        uri: Uri,
        mimeTypeFilter: String,
    ): Array<String> {
        Log.i(TAG, "art: stream types of ${uri.path} $mimeTypeFilter by $callingPackage")
        return arrayOf("image/png")
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ) = answer(uri, "openFile", null)

    override fun openTypedAssetFile(
        uri: Uri,
        mimeTypeFilter: String,
        opts: Bundle?,
        signal: CancellationSignal?,
    ): AssetFileDescriptor = AssetFileDescriptor(answer(uri, "openTypedAssetFile $mimeTypeFilter", opts), 0, -1)

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle? {
        Log.i(TAG, "art: call $method $arg ${extras.dump()} by $callingPackage")
        return null
    }

    private fun answer(
        uri: Uri,
        how: String,
        opts: Bundle?,
    ): ParcelFileDescriptor {
        val n = opened.getOrPut(uri.toString()) { AtomicInteger() }.incrementAndGet()
        Log.i(TAG, "art: $how ${uri.path} #$n by $callingPackage pid=${Binder.getCallingPid()} opts=${opts.dump()}")
        val name = uri.pathSegments[0]
        val slot = Slot.entries.find { it.name == name }
        val b =
            if (slot != null) {
                Probe.picture(slot, Probe.pics[slot] ?: "test", "${name}_#$n")
            } else {
                Pictures.test("${name}_#$n", 0xFF2E7D32.toInt(), 320, 320, 255)
            }
        val f = File.createTempFile("art", ".png", requireNotNull(context).cacheDir)
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).also { f.delete() }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        Log.i(TAG, "art: query ${uri.path} ${projection?.toList()} by $callingPackage")
        return null
    }

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    companion object {
        val ROOT: Uri = Uri.parse("content://dev.spike.auto.probe.art")
    }
}

/** What a media host tells: the hints of its root request, and every list it asks for. */
class ProbeBrowser : MediaBrowserService() {
    override fun onCreate() {
        super.onCreate()
        sessionToken = Probe.token()
        Log.i(TAG, "browser: created")
    }

    override fun onDestroy() {
        Log.i(TAG, "browser: destroyed")
        super.onDestroy()
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?,
    ): BrowserRoot {
        val who = currentBrowserInfo
        Log.i(TAG, "browser: root for $clientPackageName pid=${who.pid} hints=${rootHints.dump()}")
        return BrowserRoot("root", null)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowser.MediaItem>>,
        options: Bundle,
    ) {
        Log.i(TAG, "browser: children of $parentId options=${options.dump()} hints=${browserRootHints.dump()}")
        list(parentId, result)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowser.MediaItem>>,
    ) {
        Log.i(TAG, "browser: children of $parentId")
        list(parentId, result)
    }

    private fun list(
        parentId: String,
        result: Result<List<MediaBrowser.MediaItem>>,
    ) {
        val items =
            if (parentId == "root") {
                listOf(item("tab", "Pictures", MediaBrowser.MediaItem.FLAG_BROWSABLE) {})
            } else {
                listOf(
                    item("by-address", "Icon by address", MediaBrowser.MediaItem.FLAG_PLAYABLE) {
                        setIconUri(Uri.parse("${ProbeArt.ROOT}/ROW_URI/1"))
                    },
                    item("by-bitmap", "Icon as bitmap", MediaBrowser.MediaItem.FLAG_PLAYABLE) {
                        setIconBitmap(Pictures.test("ROW", 0xFF455A64.toInt(), 320, 320, 255))
                    },
                )
            }
        result.sendResult(items)
    }

    private fun item(
        id: String,
        title: String,
        flag: Int,
        more: MediaDescription.Builder.() -> Unit,
    ) = MediaBrowser.MediaItem(
        MediaDescription
            .Builder()
            .setMediaId(id)
            .setTitle(title)
            .apply(more)
            .build(),
        flag,
    )
}
