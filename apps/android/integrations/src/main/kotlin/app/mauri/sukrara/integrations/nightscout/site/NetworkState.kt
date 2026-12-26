// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

package app.mauri.sukrara.integrations.nightscout.site

import kotlinx.coroutines.flow.Flow

/** Whether this phone has a network now, and the moments one comes back (the source asks again then). */
interface NetworkState {
    fun online(): Boolean

    val back: Flow<Unit>

    companion object {
        /** Always online, no news (tests, previews). */
        val Always =
            object : NetworkState {
                override fun online() = true

                override val back: Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()
            }
    }
}
