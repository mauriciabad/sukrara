// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.StateFlow

/** What the phone tells a source that reads an app's notifications: the app and Sukrara's access (Android's; a fake in tests). */
interface ReaderPhone {
    /** The app's package installed (or a debug build's stand-in), null = none. */
    fun installed(): String?

    fun versionCode(pkg: String): Long?

    fun versionName(pkg: String): String?

    /** Sukrara's notification access. */
    fun accessGranted(): Boolean

    /** Android's restricted settings on the access (an install from a file): the steps past them show. */
    fun restriction(): AccessRestriction

    /** The listener is bound. */
    val connected: StateFlow<Boolean>

    /** Where the readers' work runs: their looper. */
    val worker: CoroutineDispatcher

    fun rebind()

    fun toggle()
}

/** [ReaderPhone] on Android for [app]: the package manager, Sukrara's notification access, the listener. */
abstract class AndroidReaderPhone(
    protected val context: Context,
    private val app: ReadApp,
    val access: ListenerAccess,
) : ReaderPhone {
    override fun installed(): String? = app.installed(context.packageManager)

    override fun versionCode(pkg: String): Long? = app.versionCode(context.packageManager, pkg)

    override fun versionName(pkg: String): String? = app.versionName(context.packageManager, pkg)

    override fun accessGranted(): Boolean = access.granted()

    override fun restriction(): AccessRestriction = access.restriction()

    override val connected: StateFlow<Boolean> = AppNotifications.connected

    override val worker: CoroutineDispatcher get() = AppNotifications.dispatcher

    override fun rebind() = access.rebind()

    override fun toggle() = access.toggle()
}
