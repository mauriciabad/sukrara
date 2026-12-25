// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.follower

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.R

/**
 * What the wearer told this follower, as a notification on channel [channel] in the app's info group [group] (posted
 * by the app's notification table, which owns the id): the invite was used by another phone, the request was declined,
 * access was removed. Tapping opens the app, where Settings › Source shows the same state and its way out. One they allow while a
 * source is read here has *Follow*, which opens where it is confirmed (#392), and *Not now*. [post] gets what builds it: it is built
 * again when the app's language changes.
 */
class FollowerNotifications(
    private val context: Context,
    private val channel: String,
    private val group: String,
    /** *Not now*: this notification goes, the offer stays where the request was. */
    private val notNow: () -> PendingIntent? = { null },
    private val post: (() -> Notification.Builder) -> Unit,
) {
    fun show(notice: FollowerNotice, wearer: Profile?) {
        post { built(notice, wearer) }
    }

    private fun built(notice: FollowerNotice, wearer: Profile?): Notification.Builder {
        // nobody is followed yet, or was
        val someone = if (notice in NEVER_FOLLOWED) R.string.share_follow_inviter else R.string.share_follow_someone
        val name = Profile.shownName(wearer?.name.orEmpty()).ifEmpty { context.getString(someone) }
        val (title, text) =
            when (notice) {
                FollowerNotice.InviteUsed -> R.string.share_follow_used_title to R.string.share_follow_used_text
                FollowerNotice.Declined -> R.string.share_follow_declined_title to R.string.share_follow_declined_text
                FollowerNotice.Revoked -> R.string.share_follow_revoked_title to R.string.share_follow_revoked_text
                FollowerNotice.Expired -> R.string.share_follow_expired_title to R.string.share_follow_expired_text
                FollowerNotice.Allowed -> R.string.share_follow_allowed_title to R.string.share_follow_allowed_text
                FollowerNotice.Withdrawn -> R.string.share_follow_withdrawn_title to R.string.share_follow_withdrawn_text
            }
        val body = context.getString(text, name)
        val builder =
            Notification
                .Builder(context, channel)
                .setSmallIcon(context.applicationInfo.icon)
                .setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setGroup(group)
                .setContentTitle(context.getString(title, name))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return builder
        if (notice != FollowerNotice.Allowed) {
            return builder.setContentIntent(PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE))
        }
        // an activity, never a broadcast that opens one: Android 12 blocks those
        val follow = PendingIntent.getActivity(context, 0, launch.setAction(NavTargets.ACTION_FOLLOW), PendingIntent.FLAG_IMMUTABLE)
        builder.setContentIntent(follow)
        builder.addAction(Notification.Action.Builder(null, context.getString(R.string.share_follow_allowed_follow), follow).build())
        notNow()?.let {
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.share_follow_allowed_not_now), it).build())
        }
        return builder
    }

    private companion object {
        val NEVER_FOLLOWED = setOf(FollowerNotice.Allowed, FollowerNotice.Withdrawn)
    }
}
