// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.notifications

/**
 * The steps past Android's restricted settings to notification access (docs/51 "Restricted settings", #216), in place
 * of the checklist's access line: [tried] Android refused once (*App was denied access*: only then App info's ⋮ has the
 * way past it), [allowed] *Allow restricted settings* done, [access] on. Each step's button shows while it is the one to
 * do ([tryAllow], [appInfo], [allow]).
 */
data class RestrictedSteps(
    val tried: Boolean,
    val allowed: Boolean,
    val access: Boolean,
) {
    val tryAllow: Boolean get() = !tried

    val appInfo: Boolean get() = tried && !allowed

    val allow: Boolean get() = allowed && !access

    companion object {
        /**
         * The steps for [restriction] at [phase], or null for the plain access line: not restricted, already on, or (an
         * installer that may be restricted) not known to be until a return without access. [shown]: the steps were on this
         * screen already (they stay to the end, ticking).
         */
        fun of(
            restriction: AccessRestriction,
            phase: RestrictedPhase,
            access: Boolean,
            shown: Boolean,
        ): RestrictedSteps? {
            val restricted =
                restriction == AccessRestriction.Restricted ||
                    (restriction == AccessRestriction.Unsure && phase != RestrictedPhase.Start)
            if (!shown && (access || !restricted)) return null
            return RestrictedSteps(
                tried = access || phase != RestrictedPhase.Start,
                allowed = access || phase == RestrictedPhase.Allowed,
                access = access,
            )
        }
    }
}
