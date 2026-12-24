// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.integrations.notifications.ReadApp
import app.mauri.sukrara.integrations.notifications.ReadPackage

/** Medtronic's signing certificate, SHA-256 (MiniMed Mobile 3.4.0 EU, v3 signer *CN=IT Connected Care, O=Medtronic*). */
private const val MEDTRONIC = "e85752c7cc1ef31fa21fd689556b2e589d98b776921ec7c49b70a60139c0c82c"

/**
 * MiniMed Mobile on this phone (docs/49, docs/51 E6): its two packages, both signed by one Medtronic key whose SHA-256
 * Sukrara pins, so no other app can post a glucose Sukrara would read. A debug build's stand-in (tools/minimed-fake through
 * the `MINIMED` command) is read instead of the real one while it is installed.
 */
object MiniMedApp : ReadApp(
    known =
        listOf("eu", "us").map {
            ReadPackage(
                "com.medtronic.diabetes.minimedmobile.$it",
                "MiniMed Mobile",
                listOf(MEDTRONIC),
            )
        },
    standInFirst = true,
)
