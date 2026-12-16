// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import app.mauri.sukrara.feature.settings.PRIVACY_URL

/**
 * Where reports go. tools/release/support.json is THE place of the address (the website's privacy page and this are held
 * to it: tools/release/test_release.py `SupportTest`), and no release with this file goes out until a mail to it was seen to arrive.
 */
object SupportContact {
    const val EMAIL = "sukrara-support@a.mauri.app"

    /** What happens with a report: the privacy page's section. */
    const val HANDLED_URL = "$PRIVACY_URL#reports"
}
