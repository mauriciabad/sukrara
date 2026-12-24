// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.notifications

/**
 * Android's *restricted settings* on Sukrara's notification access (docs/51 "Restricted settings", #216), as far as the
 * app can know it: from how Sukrara was installed. Android blocks notification access for an app installed from a file
 * (a browser's download, a file manager): its switch says *App was denied access*, and only after that refusal App info's
 * ⋮ offers *Allow restricted settings*. Android keeps that state in an app-op apps can't read, so the steps tick from
 * what the person did ([RestrictedPhase]).
 */
enum class AccessRestriction {
    /** A store installed Sukrara (Google Play, F-Droid…): never restricted. */
    None,

    /** Installed from a file: restricted until the person allows restricted settings. */
    Restricted,

    /** Another installer (adb, an app that isn't a store): it may be; the steps after a return without access. */
    Unsure,
}

/**
 * How far the person got past restricted settings on the screen that guides them (the app can't read Android's state):
 * [Start]; [Refused] = back from the access page without it (Android refused: App info's ⋮ has the item now); [Allowed]
 * = back from App info (*Allow restricted settings* done, the access page next). A return from the access page still
 * without access goes back to [Refused] (restricted settings weren't allowed after all).
 */
enum class RestrictedPhase {
    Start,
    Refused,
    Allowed,
    ;

    /** Back from the access page ([access]: granted) or from App info. */
    fun back(
        fromAppInfo: Boolean,
        access: Boolean,
    ): RestrictedPhase =
        when {
            access -> this
            fromAppInfo -> Allowed
            else -> Refused
        }
}
