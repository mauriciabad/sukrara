// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner.requests

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.R
import app.mauri.sukrara.share.owner.FollowerRecord
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.PendingRequest

/** Shows / removes the access-request notification. */
interface RequestNotifications {
    fun show(request: PendingRequest)

    /** Allow didn't work (the invite expired, the request is gone, sharing is paused): replaces the request. */
    fun showNotAllowed()

    fun cancel()

    /** [follower] stopped following (PROTOCOL-v2 "Leave"): its own notification, apart from the requests'. */
    fun showLeft(follower: FollowerRecord) = Unit
}

/**
 * Keeps the access-request notification true to the engine: shown for a new request, removed as soon as that request
 * is no longer pending — answered from the notification, in the app, or the sharing paused by a conflict.
 */
class RequestNotifier(private val notifications: RequestNotifications) {
    private var shown: String? = null

    @Synchronized
    fun onRequest(request: PendingRequest) {
        notifications.show(request)
        shown = request.follower
    }

    @Synchronized
    fun onState(state: OwnerShareState) {
        val follower = shown ?: return
        if (state is OwnerShareState.Loading) return
        if (state is OwnerShareState.Sharing && state.pending.any { it.follower == follower }) return
        notifications.cancel()
        shown = null
    }

    /**
     * [follower]'s request was answered from its notification: the notification goes, also in a process the tap just
     * started (which never showed it, so [onState] can't know). A newer request's notification stays.
     */
    @Synchronized
    fun onAnswered(follower: String) {
        if (shown != null && shown != follower) return
        notifications.cancel()
        shown = null
    }
}

/**
 * The notification on channel [channel] in the app's info group [group] (posted / cancelled by the app's notification
 * table, which owns ids and grouping): "Ana wants to see your glucose · Asked with your invite for Ana · 14:02", Deny
 * and Allow. Allow requires an unlocked phone ([Notification.Action.Builder.setAuthenticationRequired]). When another
 * phone tried the same invite (a leaked link) there are no actions: only the app shows who is who.
 */
class AndroidRequestNotifications(
    private val context: Context,
    private val channel: String,
    private val group: String,
    /** The app's clock format ("14:02" / "2:02 PM", the phone's 24-hour setting) for an epoch second. */
    private val time: (Long) -> String,
    /** Gets what builds the notification: it is built again when the app's language changes. */
    private val post: (() -> Notification.Builder) -> Unit,
    private val remove: () -> Unit,
    /** Posts *Ana stopped following you* (its own id: a request waiting stays). */
    private val postLeft: (() -> Notification.Builder) -> Unit = {},
) : RequestNotifications {
    /** The follower's name, or *Someone* when it has none (an empty or blank name never shows as "?" or nothing). */
    private fun shown(name: String) = Profile.shownName(name).ifEmpty { context.getString(R.string.share_request_someone) }

    override fun show(request: PendingRequest) = post { asked(request) }

    private fun asked(request: PendingRequest): Notification.Builder {
        val time = time(request.at)
        val text =
            when {
                request.nearby -> context.getString(R.string.share_request_nearby)
                request.others > 0 -> context.getString(R.string.share_request_others)
                request.label.isNotBlank() -> context.getString(R.string.share_request_for, request.label, time)
                else -> context.getString(R.string.share_request_from, time)
            }
        val builder =
            base()
                .setContentTitle(context.getString(R.string.share_request_title, shown(request.name)))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
        // a code to type or compare needs the app: no Allow from the notification
        if (request.allowFromNotification) {
            builder.addAction(action(RequestActionReceiver.ACTION_DENY, R.string.share_request_deny, request.follower, auth = false))
            builder.addAction(action(RequestActionReceiver.ACTION_ALLOW, R.string.share_request_allow, request.follower, auth = true))
        }
        return builder
    }

    override fun showNotAllowed() =
        post {
            val text = context.getString(R.string.share_request_failed_text)
            base()
                .setContentTitle(context.getString(R.string.share_request_failed_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
        }

    override fun cancel() = remove()

    override fun showLeft(follower: FollowerRecord) =
        postLeft {
            val text = context.getString(R.string.share_left_text)
            base()
                .setContentTitle(context.getString(R.string.share_left_title, shown(follower.name)))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_STATUS)
        }

    private fun base(): Notification.Builder {
        val builder =
            Notification
                .Builder(context, channel)
                .setSmallIcon(context.applicationInfo.icon)
                .setCategory(Notification.CATEGORY_SOCIAL)
                .setAutoCancel(true)
                .setGroup(group)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            it.putExtra(NavTargets.EXTRA_BY_PERSON, true)
            builder.setContentIntent(PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        return builder
    }

    private fun action(what: String, label: Int, follower: String, auth: Boolean): Notification.Action {
        // one PendingIntent per follower and action: a newer request can never retarget an Allow being unlocked
        val intent =
            Intent(context, RequestActionReceiver::class.java)
                .setAction(what)
                .setIdentifier("$what:$follower")
                .putExtra(RequestActionReceiver.EXTRA_FOLLOWER, follower)
        val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action
            .Builder(null, context.getString(label), pending)
            .setAuthenticationRequired(auth)
            .build()
    }
}
