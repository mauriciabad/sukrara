// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/** What keeps Sukrara from saving on this phone now. */
enum class StorageTrouble {
    /** No space left: freeing some ends it. */
    Full,

    /** The phone's storage refuses or fails for another reason. */
    Failing,
}
