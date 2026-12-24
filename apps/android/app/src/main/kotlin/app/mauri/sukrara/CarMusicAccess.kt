// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.ComponentName
import android.content.Context
import app.mauri.sukrara.car.MusicAccess
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.integrations.minimed.ListenerAccess

/**
 * Sukrara's one notification access, as the car needs it: Android tells what plays only to an app that has it. The one file of the
 * car's code that names [ListenerAccess]; the listener itself is never bound for it, and reads nothing for it.
 */
internal class CarMusicAccess(
    private val context: Context,
    private val access: ListenerAccess = ListenerAccess(context),
) : MusicAccess {
    override val listener: ComponentName get() = access.component

    override fun granted(): Boolean = access.granted()

    override fun restriction(): AccessRestriction = access.restriction()

    override fun openPage() {
        context.openPage(access.page(), access.list())
    }

    override fun openAppInfo() {
        context.openPage(access.appInfo())
    }
}
