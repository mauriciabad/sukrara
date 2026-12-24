// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.notifications

/**
 * The on-phone check of an installed version of an app whose notifications Sukrara reads (docs/49 SelfTest, docs/51
 * MiniMedSelfCheck): [Passed]; [Reduced] = its resource names are gone, only the text path reads (no arrow picture, no
 * states); [Failed] = Sukrara can't read it. [Checking] = the check runs (a new version: nothing is trusted until it ends).
 */
enum class AppCheck(
    val id: String,
) {
    Checking("checking"),
    Passed("passed"),
    Reduced("reduced"),
    Failed("failed"),
}
