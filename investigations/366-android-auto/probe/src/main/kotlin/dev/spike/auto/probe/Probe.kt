// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.probe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.util.Log
import androidx.car.app.mediaextensions.MetadataExtras
import java.io.File

const val TAG = "AutoProbe"

/** Everything in a bundle, one line, for the log. */
fun Bundle?.dump(): String =
    this?.keySet()?.sorted()?.joinToString(", ", "{", "}") { k ->
        @Suppress("DEPRECATION")
        val v = get(k)
        "$k=${if (v is Bundle) v.dump() else v}"
    } ?: "null"

/** The places a session's metadata has for a picture, each with a colour of its own in the test pictures. */
enum class Slot(
    val key: String,
    val address: Boolean,
    val color: Int,
) {
    ART(MediaMetadata.METADATA_KEY_ART, false, 0xFFC62828.toInt()),
    ALBUM(MediaMetadata.METADATA_KEY_ALBUM_ART, false, 0xFFEF6C00.toInt()),
    ICON(MediaMetadata.METADATA_KEY_DISPLAY_ICON, false, 0xFF9E9D24.toInt()),
    ART_URI(MediaMetadata.METADATA_KEY_ART_URI, true, 0xFF1565C0.toInt()),
    ALBUM_URI(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, true, 0xFF00838F.toInt()),
    ICON_URI(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, true, 0xFF6A1B9A.toInt()),
}

/** What the session says now, changed by adb ([ProbeService]). It outlives the services. */
object Probe {
    lateinit var app: Context
    private var session: MediaSession? = null

    /** The slots in use. */
    var slots = Slot.entries.toSet()

    /** The picture of each slot: `test` (its colour, with a ruler), a file in the app's external files, or `res:name`. */
    val pics = mutableMapOf<Slot, String>()
    var width = 640
    var height = 640
    var alpha = 255
    var title = "Cover probe"
    var artist = "which field, which place"
    var playing = true
    var accent = 0
    var queue = false
    private var version = 1

    fun token(): MediaSession.Token = (session ?: open().also { session = it }).sessionToken

    private fun open() =
        MediaSession(app, "probe").apply {
            setCallback(Buttons(this), Handler(Looper.getMainLooper()))
            isActive = true
        }

    /** The test pictures get a new address, so nothing shown is an old copy. */
    fun fresh() {
        version++
    }

    fun publish() {
        token()
        val s = session ?: return
        val m =
            MediaMetadata
                .Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 214_000)
        for (slot in slots) {
            val pic = pics[slot] ?: "test"
            when {
                !slot.address -> m.putBitmap(slot.key, picture(slot, pic, slot.name))

                pic.startsWith("res:") -> {
                    m.putString(slot.key, "android.resource://${app.packageName}/drawable/${pic.removePrefix("res:")}")
                }

                else -> m.putString(slot.key, "content://dev.spike.auto.probe.art/${slot.name}/$version")
            }
        }
        s.setMetadata(m.build())
        s.setExtras(
            Bundle().apply {
                if (accent != 0) {
                    putLong(MetadataExtras.KEY_MEDIA_ACCENT_COLOR, accent.toLong() and 0xFFFFFFFFL)
                    putLong(MetadataExtras.KEY_MEDIA_ACCENT_COLOR_DARK, accent.toLong() and 0xFFFFFFFFL)
                }
            },
        )
        s.setQueue(if (queue) queued() else null)
        s.setPlaybackState(
            PlaybackState
                .Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM,
                ).addCustomAction("like", "Like", R.drawable.ic_probe)
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    60_000,
                    if (playing) 1f else 0f,
                    SystemClock.elapsedRealtime(),
                ).build(),
        )
        Log.i(TAG, "published v$version slots=$slots pics=$pics ${width}x$height playing=$playing")
    }

    private fun queued() =
        listOf("bitmap", "address").mapIndexed { i, how ->
            val d =
                android.media.MediaDescription
                    .Builder()
                    .setMediaId("queue-$how")
                    .setTitle("Queue, icon as $how")
            if (how == "bitmap") {
                d.setIconBitmap(Pictures.test("QUEUE", 0xFF455A64.toInt(), 320, 320, 255))
            } else {
                d.setIconUri(Uri.parse("content://dev.spike.auto.probe.art/QUEUE_URI/$version"))
            }
            MediaSession.QueueItem(d.build(), i.toLong())
        }

    /** What [slot] shows; [label] is drawn on a test picture. */
    fun picture(
        slot: Slot,
        pic: String,
        label: String,
    ): Bitmap {
        if (pic != "test") {
            BitmapFactory.decodeFile(File(app.getExternalFilesDir(null), pic).path)?.let { return it }
            Log.w(TAG, "no picture $pic")
        }
        return Pictures.test(label, slot.color, width, height, alpha)
    }

    /** Logs whatever the car does to the session, and who does it. */
    private class Buttons(
        private val s: MediaSession,
    ) : MediaSession.Callback() {
        private fun log(what: String) {
            val c = runCatching { s.currentControllerInfo }.getOrNull()
            Log.i(TAG, "session: $what from ${c?.packageName} pid=${c?.pid} uid=${c?.uid}")
        }

        override fun onCommand(
            command: String,
            args: Bundle?,
            cb: ResultReceiver?,
        ) = log("command $command ${args.dump()}")

        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            log("button ${mediaButtonIntent.extras.dump()}")
            return super.onMediaButtonEvent(mediaButtonIntent)
        }

        override fun onPlay() {
            log("play")
            playing = true
            publish()
        }

        override fun onPause() {
            log("pause")
            playing = false
            publish()
        }

        override fun onPrepare() = log("prepare")

        override fun onPlayFromMediaId(
            mediaId: String,
            extras: Bundle?,
        ) = log("play $mediaId ${extras.dump()}")

        override fun onSkipToNext() = log("next")

        override fun onSkipToPrevious() = log("previous")

        override fun onSkipToQueueItem(id: Long) = log("queue item $id")

        override fun onCustomAction(
            action: String,
            extras: Bundle?,
        ) = log("custom $action ${extras.dump()}")
    }
}

/**
 * Keeps the process, watches what an ordinary app sees of the car, and takes adb's commands:
 *
 * `am start-foreground-service -n dev.spike.auto.probe/.ProbeService` with
 * - `--es slots art,album,icon,art_uri,album_uri,icon_uri|all` the picture fields in use
 * - `--es pics "icon_uri=card.png album=square.png"` files pushed to /sdcard/Android/data/dev.spike.auto.probe/files,
 *   `res:art_vector`, or `test`; `--ez reset true` all back to the test pictures
 * - `--ei w 410 --ei h 700 --ei alpha 255` the test picture's size and opacity
 * - `--es title … --es artist …`, `--ez play true|false`, `--es accent #3DD47A`, `--ez queue true`
 * - `--ez fresh true` new addresses; `--ez notify true` tells observers that the old ones changed
 * - `--ez look true` logs again what this app sees of displays, car mode and connection
 * - `--ez stop true`
 */
class ProbeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val displays =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = see("display $id added")

            override fun onDisplayRemoved(id: Int) = see("display $id removed")

            override fun onDisplayChanged(id: Int) = Unit
        }
    private val modes =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = see("${intent.action} ${intent.extras.dump()}")
        }
    private val connection =
        object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = see("car connection changed")
        }

    override fun onCreate() {
        super.onCreate()
        getSystemService(DisplayManager::class.java).registerDisplayListener(displays, main)
        registerReceiver(
            modes,
            IntentFilter().apply {
                addAction(UiModeManager.ACTION_ENTER_CAR_MODE)
                addAction(UiModeManager.ACTION_EXIT_CAR_MODE)
                addAction("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED")
            },
            RECEIVER_EXPORTED,
        )
        runCatching { contentResolver.registerContentObserver(CAR, true, connection) }
    }

    /** All that an app without any permission sees of the car. */
    private fun see(why: String) {
        val d = getSystemService(DisplayManager::class.java)
        val all = (d.displays + d.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)).distinctBy { it.displayId }
        val ui = getSystemService(UiModeManager::class.java)
        val state =
            runCatching {
                contentResolver.query(CAR, null, null, null, null)?.use { c ->
                    c.moveToFirst()
                    c.columnNames.withIndex().joinToString { (i, n) -> "$n=${c.getString(i)}" } + " extras=${c.extras.dump()}"
                }
            }.getOrElse { "$it" }
        val aa = runCatching { packageManager.getPackageInfo("com.google.android.projection.gearhead", 0).versionName }.getOrNull()
        Log.i(TAG, "seen ($why): displays=${all.map { "${it.displayId} ${it.name}" }} mode=${ui.currentModeType} car=[$state] aa=$aa")
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val channel = NotificationChannel("probe", "Cover probe", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        startForeground(
            1,
            Notification
                .Builder(this, "probe")
                .setSmallIcon(android.R.drawable.ic_menu_gallery)
                .setContentTitle("Cover probe runs")
                .build(),
        )
        if (intent?.getBooleanExtra("stop", false) == true) {
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.let(::command)
        Probe.publish()
        return START_STICKY
    }

    private fun command(i: Intent) {
        fun slot(s: String) = Slot.entries.find { it.name.equals(s.trim(), true) }.also { if (it == null) Log.w(TAG, "unknown: $s") }
        i.getStringExtra("slots")?.let { l ->
            Probe.slots = if (l == "all") Slot.entries.toSet() else l.split(",").mapNotNull(::slot).toSet()
        }
        if (i.getBooleanExtra("reset", false)) Probe.pics.clear()
        i.getStringExtra("pics")?.split(" ")?.forEach { p ->
            slot(p.substringBefore("="))?.let { Probe.pics[it] = p.substringAfter("=") }
        }
        Probe.width = i.getIntExtra("w", Probe.width)
        Probe.height = i.getIntExtra("h", Probe.height)
        Probe.alpha = i.getIntExtra("alpha", Probe.alpha)
        i.getStringExtra("title")?.let { Probe.title = it }
        i.getStringExtra("artist")?.let { Probe.artist = it }
        i.getStringExtra("accent")?.let { Probe.accent = Color.parseColor(it) }
        Probe.playing = i.getBooleanExtra("play", Probe.playing)
        Probe.queue = i.getBooleanExtra("queue", Probe.queue)
        if (i.getBooleanExtra("fresh", false)) Probe.fresh()
        if (i.getBooleanExtra("notify", false)) contentResolver.notifyChange(ProbeArt.ROOT, null)
        if (i.getBooleanExtra("look", false)) see("asked")
    }

    override fun onDestroy() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displays)
        unregisterReceiver(modes)
        contentResolver.unregisterContentObserver(connection)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        val CAR: Uri = Uri.parse("content://androidx.car.app.connection")
    }
}
