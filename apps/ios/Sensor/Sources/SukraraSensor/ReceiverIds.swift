// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import RoundWhiteDiscKit

/// The number a Libre 3 is bound to for its whole life when it is started (docs/60 §2). Only the same number takes it
/// over; a wrong one is refused (B1) and changes nothing, so both are tried in one scan. The Libre apps make it of the
/// LibreView account's id, each in its own way. The third way (*Libre by Abbott* 1.4 and later) isn't here: its number
/// comes from a sign-in that accepts Abbott's terms for the person and can sign their Libre app out.
enum ReceiverIds {
    struct Candidate: Equatable {
        var id: UInt32
        /// Which app makes it so, for the log.
        var form: String
    }

    static func forTakeover(account: String) -> [Candidate] {
        [
            Candidate(
                id: Libre3ReceiverID(accountID: account, derivation: .freeStyleLibre3).value, form: "Libre 3 app"),
            Candidate(
                id: Libre3ReceiverID(accountID: account, derivation: .libreByAbbott).value, form: "Libre by Abbott"),
        ]
    }

    /// A new sensor gets the one that the Libre 3 app, Juggluco and Sukrara for Android can take over.
    static func forStart(account: String) -> [Candidate] { [forTakeover(account: account)[0]] }
}
