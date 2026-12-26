// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.Firing
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager

/** What a watch shows of one notification: its words, its buttons, and whether it asks for a typed answer. */
data class OnWatch(
    val title: String,
    val body: String,
    val buttons: List<Notification.Action> = emptyList(),
) {
    /** The buttons for which the watch offers written answers ("Ok", "Yes", "No", "Call me"). */
    val typed get() = buttons.filter { b -> b.remoteInputs?.any { it.allowFreeFormInput } == true }.map { it.title.toString() }

    override fun toString() = "$title: $body"
}

/**
 * An app that has *notification access* and puts the phone's notifications on a watch: told of every post and every removal in
 * Android's order, as a `NotificationListenerService` is.
 */
abstract class MirroringWatch {
    /** Every time the watch vibrated, with what it showed. */
    val buzzes = mutableListOf<OnWatch>()

    /** What is on the watch now, each notification of the phone with every copy it left there. */
    val shown = linkedMapOf<Int, List<OnWatch>>()

    abstract fun posted(id: Int, n: Notification, at: Long)

    abstract fun removed(id: Int, n: Notification)

    protected fun buzz(id: Int, what: OnWatch) {
        buzzes += what
        shown[id] = shown[id].orEmpty() + what
    }

    protected fun Notification.has(flag: Int) = flags and flag != 0

    protected fun Notification.words(key: String) = extras.getCharSequence(key)?.toString()

    /** Both apps take the buttons made for a watch where there are any, else the phone's. */
    protected fun Notification.buttons() = Notification.WearableExtender(this).actions.ifEmpty { actions?.asList().orEmpty() }
}

/**
 * Pebble's own app and Gravel, whose rules here are the same (read on 2026-12-26: `coredevices/mobileapp` e806799, `david-cant-code/
 * pebble-app-degoogled` 3aa9861; `libpebble3/src/androidMain/kotlin/io/rebble/libpebblecommon/notification/`), with their default settings:
 * - `NotificationHandler.processNotification`: an ongoing one is left out ("Don't even check (or persist) ongoing notifications"); a
 *   group's summary is sent only when the group has nothing else half a second later.
 * - `processor/BasicNotificationProcessor.extractNotification`: the body is the long text, else the text.
 * - `NotificationHandler.decideNotification`: not one for this phone only (`isLocalOnly`, `sendLocalOnlyNotifications = false`), not an
 *   empty one, not one that says what one already there says (`LibPebbleNotification.displayDataEquals`: package, title, body);
 *   everything else goes to the watch, where it buzzes. *Alert only once*, a group's silence and the time aren't looked at.
 * - `findPreviousUuids`, `handleNotificationRemoved`: a changed one is one more on the watch; all of them go when it is removed on the phone.
 */
class PebbleWatch : MirroringWatch() {
    private val inflight = linkedMapOf<Int, OnWatch>()

    override fun posted(id: Int, n: Notification, at: Long) {
        if (n.has(Notification.FLAG_ONGOING_EVENT) || n.has(Notification.FLAG_GROUP_SUMMARY)) return
        val now =
            OnWatch(
                n.words(Notification.EXTRA_TITLE).orEmpty(),
                n.words(Notification.EXTRA_BIG_TEXT) ?: n.words(Notification.EXTRA_TEXT).orEmpty(),
                n.buttons(),
            )
        if (n.has(Notification.FLAG_LOCAL_ONLY)) return
        if (now.title.isBlank() && now.body.isBlank()) return
        if (inflight.values.any { it.title == now.title && it.body == now.body }) return
        inflight[id] = now
        buzz(id, now)
    }

    override fun removed(id: Int, n: Notification) {
        inflight.remove(id) ?: return
        shown.remove(id)
    }
}

/**
 * Gadgetbridge (`Freeyourgadget/Gadgetbridge` 7ecb66f, 2026-12-25; `externalevents/NotificationListener.java`), with its default settings:
 * - `shouldIgnoreNotification`: not one for this phone only, not an ongoing one or a foreground service's.
 * - `notificationOldRepeatPrevention`: not one whose time isn't later than the last one sent of the same app. The text isn't looked at.
 * - a group's summary isn't sent; `dissectNotificationTo`: the text (the long one only if the person prefers it).
 * - `onNotificationRemoved`: for a removal it doesn't ignore itself (one for this phone only is), every notification no longer on the phone
 *   goes from the watch. It knows them by the time Android took the post.
 */
class GadgetbridgeWatch : MirroringWatch() {
    private var newest = Long.MIN_VALUE

    /** What the phone shows now, and when Android took its last post. */
    private val phone = linkedMapOf<Int, Long>()
    private val sent = linkedMapOf<Int, Long>()

    override fun posted(id: Int, n: Notification, at: Long) {
        phone[id] = at
        if (ignored(n) || n.`when` <= newest || n.has(Notification.FLAG_GROUP_SUMMARY)) return
        newest = n.`when`
        sent[id] = at
        buzz(id, OnWatch(n.words(Notification.EXTRA_TITLE).orEmpty(), n.words(Notification.EXTRA_TEXT).orEmpty(), n.buttons()))
    }

    override fun removed(id: Int, n: Notification) {
        phone.remove(id)
        if (ignored(n)) return
        for ((old, at) in sent.toMap()) {
            if (at in phone.values) continue
            sent.remove(old)
            shown.remove(old)
        }
    }

    private fun ignored(n: Notification) =
        n.has(Notification.FLAG_LOCAL_ONLY) || n.has(Notification.FLAG_ONGOING_EVENT) || n.has(Notification.FLAG_FOREGROUND_SERVICE)
}

/** Android's notifications, each post and removal told in order to [listeners] and kept in [log]. */
@Implements(NotificationManager::class)
class ToldNotifications : ShadowNotificationManager() {
    @Implementation
    public override fun notify(tag: String?, id: Int, notification: Notification) {
        super.notify(tag, id, notification)
        up[id] = notification
        log += Event(id, notification)
        listeners.forEach { it.posted(id, notification, ++posts) }
    }

    @Implementation
    public override fun cancel(tag: String?, id: Int) {
        // one just replied to stays until the app posts it again (Android 15 on, NotificationManagerService)
        if (up[id]?.let { it.flags and AlertNotifier.REPLIED != 0 } == true) return
        super.cancel(tag, id)
        val n = up.remove(id) ?: return
        log += Event(id, null)
        listeners.forEach { it.removed(id, n) }
    }

    /** A post of [n], or a removal (null), in the test's [step]. */
    class Event(val id: Int, val n: Notification?, val step: Int = ToldNotifications.step)

    companion object {
        val listeners = mutableListOf<MirroringWatch>()
        val log = mutableListOf<Event>()

        /** Which reading or look it is: moved by the test. */
        var step = 0
        private val up = linkedMapOf<Int, Notification>()
        private var posts = 0L

        /** The person sent an answer from [id]'s own field, as picking a length of *Mute* does. */
        fun replied(id: Int) = up.getValue(id).let { it.flags = it.flags or AlertNotifier.REPLIED }

        fun reset() {
            listeners.clear()
            log.clear()
            step = 0
            up.clear()
        }
    }
}

/** Pebble's own app. */
internal const val PEBBLE_APP = "coredevices.coreapp"

/** The apps with *notification access* on this phone. */
internal fun readersOn(ctx: Context, vararg packages: String) =
    Settings.Secure.putString(
        ctx.contentResolver,
        "enabled_notification_listeners",
        packages.joinToString(":") { "$it/$it.Listener" },
    )

/** An alert of [kind] on a reading of [t], ringing [at] (epoch s). */
internal fun firingOf(
    kind: AlertKind,
    mgdl: Int,
    t: Long,
    at: Long = t,
) = Firing(kind, "e-${kind.wire}-$at", 1, AlertReading(t = t, mgdl = mgdl, rate = -2.5), threshold = 70.0, at = at)
