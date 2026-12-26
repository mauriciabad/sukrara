// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How the way to a new iPhone is worded, and who followed once.
extension Words {
    /// "Copied 3 Dec, 10:05"; nil = there is none.
    static func code(_ kept: Date?, now: Date) -> String? {
        kept.map { String(localized: "Copied \(moment($0, now: now))", table: "Sharing") }
    }

    static func list(_ sent: Date?, now: Date) -> String {
        sent.map { String(localized: "Updated \(moment($0, now: now))", table: "Sharing") }
            ?? String(localized: "Not sent yet", table: "Sharing")
    }

    /// The row of Settings and of Sharing.
    static func backup(_ facts: SharingFacts?) -> String {
        guard let facts, facts.state != .never else {
            return String(localized: "A new phone keeps your followers")
        }
        if facts.backup.isInCloud, !facts.backup.cloudFailed {
            return String(localized: "In iCloud Keychain", table: "Sharing")
        }
        return facts.backup.isSafe
            ? String(localized: "Recovery code", table: "Sharing")
            : String(localized: "None: a new iPhone would lose your followers", table: "Sharing")
    }

    /// Whose followers they are: "Alex", with when it was kept.
    static func title(_ kept: KeptIdentity) -> String {
        kept.name.flatMap(given) ?? String(localized: "Your followers", table: "Sharing")
    }
    static func line(_ kept: KeptIdentity, now: Date) -> String {
        kept.kept.map { String(localized: "In iCloud Keychain since \(moment($0, now: now))", table: "Sharing") }
            ?? String(localized: "In iCloud Keychain", table: "Sharing")
    }

    /// What ends here for them, before another identity takes its place; nil = nobody follows this iPhone.
    static func replacing(_ facts: SharingFacts) -> String? {
        let names = facts.followers.map { name($0.name) }
        return names.isEmpty
            ? nil
            : String(
                localized:
                    "Whoever follows this iPhone now gets nothing more, is told so, and needs a new invite: \(names.formatted(.list(type: .and))).",
                table: "Sharing")
    }

    /// Before what a backup brought back is used: somebody on it may have been removed since.
    static func olderList(_ names: [String]) -> String {
        let all = String(
            localized:
                "Somebody you removed since may get your glucose again, and somebody you allowed since is missing.",
            table: "Sharing")
        return names.isEmpty
            ? all
            : String(localized: "On it: \(names.map { name($0) }.formatted(.list(type: .and))).", table: "Sharing")
                + "\n\n"
                + all
    }

    static func came(_ count: Int) -> String {
        switch count {
        case 0: String(localized: "It came along, and nobody follows it", table: "Sharing")
        case 1: String(localized: "1 follower came along", table: "Sharing")
        default: String(localized: "\(count) followers came along", table: "Sharing")
        }
    }

    static func telling(_ facts: TellingFollowers) -> String {
        String(localized: "Telling your followers… \(facts.told) of \(facts.of)", table: "Sharing")
    }

    /// Why they couldn't be brought, and what helps. Nothing has changed then.
    static func notBrought(_ why: NotBrought) -> String {
        switch why {
        case .needsPassword: String(localized: "This code needs its password.", table: "Sharing")
        case .wrongPassword: String(localized: "Wrong password. Check it and try again.", table: "Sharing")
        case .notACode:
            String(localized: "That isn't a recovery code. Copy it again and paste it here.", table: "Sharing")
        case .offline:
            String(localized: "No connection. Check the internet and try again.", table: "Sharing")
        case .noList:
            String(localized: "Nobody was found for it. Check that it is your recovery code.", table: "Sharing")
        case .unreadable:
            String(localized: "The list of your followers was found, but can't be read.", table: "Sharing")
        case .otherShares:
            String(
                localized:
                    "Another phone still shares as you. Turn sharing off there, wait a minute and try again.",
                table: "Sharing")
        case .same: String(localized: "These followers follow this iPhone already.", table: "Sharing")
        case .cancelled: String(localized: "Cancelled: your followers go on as before.", table: "Sharing")
        case .notAllowed: String(localized: "This iPhone can't share your glucose now.", table: "Sharing")
        case .notStored: String(localized: "This iPhone couldn't keep it. Try again.", table: "Sharing")
        case .notInCloud:
            String(localized: "iCloud Keychain doesn't have it any more. Use your recovery code.", table: "Sharing")
        }
    }

    /// "Stopped following 3 Dec" or "Until 3 Dec".
    static func ended(_ one: PastFollower, now: Date) -> String {
        let at = moment(one.until, now: now)
        return one.hasLeft
            ? String(localized: "Stopped following \(at)", table: "Sharing")
            : String(localized: "You stopped sharing \(at)", table: "Sharing")
    }
}

/// A password for a recovery code, as on Android.
nonisolated enum RecoveryPassword {
    static let least = 12

    static func isEnough(_ typed: String) -> Bool { typed.count >= least }

    /// What was pasted is protected by one.
    static func isNeeded(for code: String) -> Bool {
        code.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().hasPrefix("ncryptsec1")
    }
}
