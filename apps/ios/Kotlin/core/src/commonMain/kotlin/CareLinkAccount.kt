// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkRegion
import app.mauri.sukrara.core.data.carelink.CareLinkRole

// The iPhone's one CareLink session is Swift's `CareLinkSource`: Android's reports ask it here, and never see a token of it.

/** As Android's, whose file has the session itself. */
sealed interface CareLinkSession {
    class Ready(val account: CareLinkAccount.Stored) : CareLinkSession

    data object SignedOut : CareLinkSession

    class RateLimited(val retryAfterS: Long?) : CareLinkSession

    data object Retired : CareLinkSession

    data object Failed : CareLinkSession
}

class CareLinkAccount(val api: CareLink, private val ask: suspend (isRefused: Boolean) -> CareLinkSession) {
    /** [access] is no token: whoever carries a question to CareLink puts the session's own on it. */
    class Stored(val region: CareLinkRegion, val access: String, val carePartner: Boolean)

    sealed interface Saved {
        data object None : Saved

        class Readable(val username: String, val role: CareLinkRole, val signedOut: Boolean) : Saved

        data object Unreadable : Saved
    }

    /** [refused]: CareLink answered 401 to the token that was on the last question. */
    suspend fun session(refused: String? = null): CareLinkSession = ask(refused != null)
}
