// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarNotificationManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/** Experiment 5: the same reading as four kinds of notification, to see which ones the car shows and for how long. */
object Notes {
    const val HOLD = 1
    private const val PLAIN = 11
    private const val CAR = 12
    private const val CHAT = 13
    private const val LIVE = 14
    private const val NAV = 15
    private const val LOUD = "loud"
    private const val QUIET = "quiet"
    private const val SILENT = "silent"
    private const val HELD = "hold"
    private const val SHORTCUT = "glucose"

    private lateinit var draw: Draw
    private val shown = HashMap<Int, String>()
    private val born = System.currentTimeMillis()

    fun init(context: Context) {
        draw = Draw(context)
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannels(
            listOf(
                NotificationChannel(LOUD, "Glucose, popping up", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(QUIET, "Glucose, ongoing", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) },
                NotificationChannel(SILENT, "Glucose, silent", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(HELD, "The lab is running", NotificationManager.IMPORTANCE_MIN),
            ),
        )
    }

    fun hold(
        context: Context,
        text: String,
    ): Notification =
        NotificationCompat
            .Builder(context, HELD)
            .setSmallIcon(R.drawable.ic_drop)
            .setContentTitle("Auto lab")
            .setContentText(text)
            .setContentIntent(open(context))
            .setOngoing(true)
            .build()

    fun refresh(context: Context) {
        val s = Hub.snap
        post(context, Exp.NOTE_PLAIN, PLAIN, s) { plain(context, s) }
        post(context, Exp.NOTE_CAR, CAR, s, car = true) { car(context, s) }
        post(context, Exp.NOTE_CHAT, CHAT, s) { chat(context, s) }
        post(context, Exp.NOTE_LIVE, LIVE, s, car = true) { live(context, s) }
        post(context, Exp.NOTE_NAV, NAV, s, car = true) { live(context, s).setCategory(NotificationCompat.CATEGORY_NAVIGATION) }
    }

    /** [car]: through the car library's own manager, as its documentation asks. */
    private fun post(
        context: Context,
        e: Exp,
        id: Int,
        s: Snap,
        car: Boolean = false,
        make: () -> NotificationCompat.Builder,
    ) {
        val m = NotificationManagerCompat.from(context)
        if (!Lab.has(e)) {
            if (shown.remove(id) != null) m.cancel(id)
            return
        }
        // a redraw without news isn't a new notification
        val key = "${s.source} ${s.now} ${s.line}"
        if (shown.put(id, key) == key) return
        if (!m.areNotificationsEnabled()) {
            Log.w(TAG, "notifications aren't allowed")
            return
        }
        @Suppress("MissingPermission")
        if (car) CarNotificationManager.from(context).notify(id, make()) else m.notify(id, make().build())
    }

    private fun title(s: Snap) = if (s.demo) "${s.line} (demo)" else s.line

    private fun base(
        context: Context,
        channel: String,
        s: Snap,
    ) = NotificationCompat
        .Builder(context, channel)
        .setSmallIcon(R.drawable.ic_drop)
        .setContentTitle(title(s))
        .setContentText("Glucose")
        .setLargeIcon(draw.badge(256, s, Draw.Look(dark = true)))
        .setContentIntent(open(context))
        .setOnlyAlertOnce(!Lab.alert)

    private fun plain(
        context: Context,
        s: Snap,
    ) = base(context, LOUD, s)

    private fun car(
        context: Context,
        s: Snap,
    ) = base(context, LOUD, s).extend(
        CarAppExtender
            .Builder()
            .setContentTitle(title(s))
            .setContentText("Glucose")
            .setLargeIcon(draw.badge(256, s, Draw.Look(dark = true)))
            .setImportance(NotificationManagerCompat.IMPORTANCE_HIGH)
            .build(),
    )

    /** What Android Auto asks of a message: a conversation with a reply and a mark-as-read that open nothing. */
    private fun chat(
        context: Context,
        s: Snap,
    ): NotificationCompat.Builder {
        val face = IconCompat.createWithBitmap(draw.badge(256, s, Draw.Look(dark = true)))
        val glucose =
            Person
                .Builder()
                .setName(title(s))
                .setKey(SHORTCUT)
                .setIcon(face)
                .build()
        ShortcutManagerCompat.pushDynamicShortcut(
            context,
            ShortcutInfoCompat
                .Builder(context, SHORTCUT)
                .setShortLabel(title(s))
                .setLongLived(true)
                .setIcon(face)
                .setPerson(glucose)
                .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
                .build(),
        )
        val reply =
            NotificationCompat.Action
                .Builder(R.drawable.ic_drop, "Reply", action(context, "reply", mutable = true))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .addRemoteInput(RemoteInput.Builder("text").build())
                .build()
        val read =
            NotificationCompat.Action
                .Builder(R.drawable.ic_drop, "Mark as read", action(context, "read", mutable = false))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()
        val style =
            NotificationCompat
                .MessagingStyle(Person.Builder().setName("Me").build())
                .addMessage(
                    if (Lab.sameMessage) "Glucose" else s.line,
                    if (Lab.sameMessage) born else s.now?.t ?: System.currentTimeMillis(),
                    glucose,
                )
        return base(context, if (Lab.quiet) SILENT else LOUD, s)
            .setStyle(style)
            .setShortcutId(SHORTCUT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .addAction(reply)
            .addInvisibleAction(read)
    }

    /** Ongoing, and promoted on Android 16: the status bar's chip on the phone; extended for the car too. */
    private fun live(
        context: Context,
        s: Snap,
    ) = base(context, QUIET, s)
        .setOngoing(true)
        .setRequestPromotedOngoing(true)
        .setShortCriticalText(s.text)
        .extend(
            CarAppExtender
                .Builder()
                .setContentTitle(title(s))
                .setContentText("Glucose")
                .setLargeIcon(draw.badge(256, s, Draw.Look(dark = true)))
                .setImportance(NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .build(),
        )

    /** The conversation was answered or read: it comes back with the next reading. */
    fun answered(context: Context) = NotificationManagerCompat.from(context).cancel(CHAT)

    private fun action(
        context: Context,
        what: String,
        mutable: Boolean,
    ) = PendingIntent.getBroadcast(
        context,
        what.hashCode(),
        Intent(context, ChatActions::class.java).setAction(what),
        PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
    )

    private fun open(context: Context) =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
}

class ChatActions : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        Log.i(TAG, "conversation: ${intent.action}")
        Notes.answered(context)
    }
}
