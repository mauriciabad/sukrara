// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How the way to a new iPhone is worded, and who followed once.
extension Words {
    /// "Copied 3 Dec, 10:05"; nil = there is none.
    static func code(_ kept: Date?, now: Date) -> String? {
        kept.map { String(localized: .sharing("Copied \(moment($0, now: now))")) }
    }

    static func list(_ sent: Date?, now: Date) -> String {
        sent.map { String(localized: .sharing("Updated \(moment($0, now: now))")) }
            ?? String(localized: .sharing("Not sent yet"))
    }

    /// The row of Settings and of Sharing.
    static func backup(_ facts: SharingFacts?) -> String {
        guard let facts, facts.state != .never else {
            return String(localized: "A new phone keeps your followers")
        }
        if facts.backup.isInCloud, !facts.backup.cloudFailed {
            return String(localized: .sharing("In iCloud Keychain"))
        }
        return facts.backup.isSafe
            ? String(localized: .sharing("Recovery code"))
            : String(localized: .sharing("None: a new iPhone would lose your followers"))
    }

    /// Whose followers they are: "Alex", with when it was kept.
    static func title(_ kept: KeptIdentity) -> String {
        kept.name.flatMap(given) ?? String(localized: .sharing("Your followers"))
    }
    static func line(_ kept: KeptIdentity, now: Date) -> String {
        kept.kept.map { String(localized: .sharing("In iCloud Keychain since \(moment($0, now: now))")) }
            ?? String(localized: .sharing("In iCloud Keychain"))
    }

    /// What ends here for them, before another identity takes its place; nil = nobody follows this iPhone.
    static func replacing(_ facts: SharingFacts) -> String? {
        let names = facts.followers.map { name($0.name) }
        return names.isEmpty
            ? nil
            : String(
                localized: .sharing(
                    "Whoever follows this iPhone now gets nothing more, is told so, and needs a new invite: \(names.formatted(.list(type: .and)))."
                ))
    }

    /// Before what a backup brought back is used: somebody on it may have been removed since.
    static func olderList(_ names: [String]) -> String {
        let all = String(
            localized: .sharing(
                "Somebody you removed since may get your glucose again, and somebody you allowed since is missing."))
        return names.isEmpty
            ? all
            : String(localized: .sharing("On it: \(names.map { name($0) }.formatted(.list(type: .and)))."))
                + "\n\n"
                + all
    }

    static func came(_ count: Int) -> String {
        switch count {
        case 0: String(localized: .sharing("It came along, and nobody follows it"))
        case 1: String(localized: .sharing("1 follower came along"))
        default: String(localized: .sharing("\(count) followers came along"))
        }
    }

    static func telling(_ facts: TellingFollowers) -> String {
        String(localized: .sharing("Telling your followers… \(facts.told) of \(facts.of)"))
    }

    /// Why they couldn't be brought, and what helps. Nothing has changed then.
    static func notBrought(_ why: NotBrought) -> String {
        switch why {
        case .needsPassword: String(localized: .sharing("This code needs its password."))
        case .wrongPassword: String(localized: .sharing("Wrong password. Check it and try again."))
        case .notACode:
            String(localized: .sharing("That isn't a recovery code. Copy it again and paste it here."))
        case .offline:
            String(localized: .sharing("No connection. Check the internet and try again."))
        case .noList:
            String(localized: .sharing("Nobody was found for it. Check that it is your recovery code."))
        case .unreadable:
            String(localized: .sharing("The list of your followers was found, but can't be read."))
        case .otherShares:
            String(
                localized: .sharing(
                    "Another phone still shares as you. Turn sharing off there, wait a minute and try again."))
        case .same: String(localized: .sharing("These followers follow this iPhone already."))
        case .cancelled: String(localized: .sharing("Cancelled: your followers go on as before."))
        case .notAllowed: String(localized: .sharing("This iPhone can't share your glucose now."))
        case .notStored: String(localized: .sharing("This iPhone couldn't keep it. Try again."))
        case .notInCloud:
            String(localized: .sharing("iCloud Keychain doesn't have it any more. Use your recovery code."))
        }
    }

    /// "Stopped following 3 Dec" or "Until 3 Dec".
    static func ended(_ one: PastFollower, now: Date) -> String {
        let at = moment(one.until, now: now)
        return one.hasLeft
            ? String(localized: .sharing("Stopped following \(at)"))
            : String(localized: .sharing("You stopped sharing \(at)"))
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
