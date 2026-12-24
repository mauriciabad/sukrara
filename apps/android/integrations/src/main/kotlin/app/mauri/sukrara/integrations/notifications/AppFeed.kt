// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.integrations.dexcomapp.DexcomFeed
import app.mauri.sukrara.integrations.minimed.MiniMedFeed
import app.mauri.sukrara.integrations.omnipod.Omnipod5Feed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/**
 * The hand-off of one app's notifications ([app]) from the listener to the source that reads them: whether the source wants
 * the listener bound ([wanted]; null until it knows) and where posts go ([receiver]). A reader says what a post becomes
 * ([posted]) and what it hears besides. Everything here runs on [AppNotifications]' looper and only hands off, and a post
 * reaches [posted] only from a package signed as it must be: a reader can't forget to look.
 */
abstract class AppFeed<R : Any>(
    val app: ReadApp,
) {
    val wanted = MutableStateFlow<Boolean?>(null)

    @Volatile var receiver: R? = null

    /** The listener was bound: what it hands next was posted before, nobody knows when it changed. */
    protected open fun connected(receiver: R) = Unit

    /** A post of a trusted package, for [receiver]; [context] is the listener. */
    protected abstract fun posted(
        context: Context,
        receiver: R,
        sbn: StatusBarNotification,
    )

    /** A post of one of the app's package names that isn't signed as it must be: never read. */
    protected open fun untrusted(
        receiver: R,
        sbn: StatusBarNotification,
    ) = Unit

    /** A post went away (dismissed on the phone or by its app). */
    protected abstract fun removed(
        receiver: R,
        sbn: StatusBarNotification,
    )

    /** The app's posts showing now, after the listener handed each of them again at its connect. */
    protected open fun showing(
        receiver: R,
        posts: List<StatusBarNotification>,
    ) = Unit

    /** The app was updated or installed ([pkg]). */
    protected open fun updated(
        receiver: R,
        pkg: String,
    ) = Unit

    internal fun onConnected() = tell(::connected)

    internal fun onPosted(
        context: Context,
        sbn: StatusBarNotification,
    ) = tell { if (app.trusted(context.packageManager, sbn.packageName)) posted(context, it, sbn) else untrusted(it, sbn) }

    internal fun onRemoved(sbn: StatusBarNotification) = tell { removed(it, sbn) }

    internal fun onShowing(posts: List<StatusBarNotification>) = tell { showing(it, posts) }

    internal fun onUpdated(pkg: String) = tell { updated(it, pkg) }

    private fun tell(what: (R) -> Unit) = AppNotifications.post { receiver?.let(what) }
}

/**
 * Every app whose notifications Sukrara reads. A list in the code, not one the sources join as they start: the listener may
 * be bound before any of them exists, and an empty list would tell it that nobody wants it.
 */
object AppFeeds {
    val all: List<AppFeed<*>> = listOf(MiniMedFeed, Omnipod5Feed, DexcomFeed)

    /** The feed [sbn] is for, null = another app's: never looked at. */
    fun of(sbn: StatusBarNotification): AppFeed<*>? = all.firstOrNull { it.app.reads(sbn) }

    /** The apps read now by name, and [app] (its installed [pkg]) whether it is or not. */
    fun names(
        app: ReadApp,
        pkg: String?,
    ): List<String> = all.filter { it.app === app || it.wanted.value == true }.map { if (it.app === app) app.name(pkg) else it.app.name }

    /** Every source has said that it doesn't want the listener. */
    val unwanted: Flow<Boolean> = combine(all.map { it.wanted }) { w -> w.all { it == false } }
}
