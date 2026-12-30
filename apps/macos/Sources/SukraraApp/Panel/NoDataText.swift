// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraGraph
import SukraraShare

/// What is wrong on this Mac with its own online source, whichever it is (#353), for the panel and Settings › Source.
enum SourceTrouble {
    static func keychain(_ service: String) -> String {
        L10n.t("Can't read your \(service) account from the Keychain. Retrying…")
    }

    static func refused(_ service: String) -> String {
        L10n.t("Sukrara isn't allowed to read your \(service) account")
    }

    static var refusedWhy: String { L10n.t("Choose Try Again and allow it when macOS asks.") }

    static func lost(_ service: String) -> String { L10n.t("Sukrara no longer has your \(service) account") }

    static var lostWhy: String { L10n.t("It is missing from the Keychain or damaged. Sign in again.") }

    static func clock(minutes: Int) -> String {
        L10n.t(
            "Readings arrive \(Durations.text(minutes)) ahead of this Mac's time, so Sukrara can't show them and alerts may say there is no data. Set the date and time to automatic."
        )
    }

    static func of(_ s: NightscoutSnapshot) -> NoDataReason? {
        of("Nightscout", unreadable: s.keychainUnreadable, refused: s.keychainRefused, behind: s.clockBehind)
    }

    static func of(_ s: LibreLinkUpSnapshot) -> NoDataReason? {
        of(
            "LibreLinkUp", unreadable: s.keychainUnreadable, refused: s.keychainRefused, lost: s.accountLost,
            behind: s.clockBehind)
    }

    static func of(_ s: DexcomShareSnapshot) -> NoDataReason? {
        of(
            "Dexcom Share", unreadable: s.keychainUnreadable, refused: s.keychainRefused, lost: s.accountLost,
            behind: s.clockBehind)
    }

    static func of(_ s: CareLinkSnapshot) -> NoDataReason? {
        of("CareLink", unreadable: s.keychainUnreadable, refused: s.keychainRefused, lost: s.accountLost)
    }

    private static func of(
        _ service: String, unreadable: Bool, refused: Bool, lost: Bool = false, behind: TimeInterval? = nil
    ) -> NoDataReason? {
        if refused { return .accountRefused(service: service) }
        if unreadable { return .accountUnreadable(service: service) }
        if lost { return .accountLost(service: service) }
        return behind.map { .clockBehind(minutes: Int($0 / 60)) }
    }

    /// The status line of Settings › Source for `trouble`, its symbol and whether *Try Again* helps; nil = nothing wrong on
    /// this Mac.
    static func status(_ trouble: NoDataReason?) -> (text: String, symbol: String, tryAgain: Bool)? {
        guard let trouble, let symbol = trouble.troubleSymbol else { return nil }
        switch trouble {
        case .accountUnreadable(let service): return (keychain(service), symbol, true)
        case .accountRefused(let service): return (refused(service) + ". " + refusedWhy, symbol, true)
        case .accountLost(let service): return (lost(service) + ". " + lostWhy, symbol, false)
        case .clockBehind(let minutes):
            return (L10n.t("This Mac's clock is behind") + ". " + clock(minutes: minutes), symbol, false)
        default: return nil
        }
    }

    /// System Settings › General › Date & Time.
    static func openClockSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.Date-Time-Settings.extension") {
            NSWorkspace.shared.open(url)
        }
    }
}

extension NoDataReason {
    var isClock: Bool { if case .clockBehind = self { true } else { false } }

    /// The symbol of what is wrong on this Mac, the same in the panel and in Settings › Source; nil = another reason.
    var troubleSymbol: String? {
        switch self {
        case .accountUnreadable: "arrow.triangle.2.circlepath"
        case .accountRefused, .accountLost: "lock"
        case .clockBehind: "clock.badge.exclamationmark"
        default: nil
        }
    }
}

/// A `NoDataReason` in the panel's words (String Catalog, en + es; Android's `reason_*` strings): the reason in a
/// line, why in a sentence, and the action's title. The widgets say the same reason in fewer words (`WidgetWords`).
struct NoDataText: Equatable {
    var title: String
    var body: String?
    var action: String?

    /// "LibreView maintenance until 23:00" (the end from Abbott's status page), or without an end when none is known.
    static func maintenanceTitle(until: TimeInterval?) -> String {
        guard let until else { return L10n.t("LibreView maintenance") }
        return L10n.t("LibreView maintenance until \(SukraraCore.Clock.time(Date(timeIntervalSince1970: until)))")
    }

    /// The reason as an assistant is told it: it goes to the company behind it, so an address stays here (a Nightscout site's
    /// lets whoever has it read the site). A new reason with one is added here: `AssistantReasonTests` has them all.
    static func told(_ reason: NoDataReason, now: TimeInterval, lastData: Bool = false, wearer: String? = nil) -> String
    {
        switch reason {
        case .nightscout(.unreachable): L10n.t("No answer from \("Nightscout")")
        case .juggluco(.unreachable), .juggluco(.notHomeNetwork): L10n.t("No answer from \("Juggluco")")
        default: of(reason, now: now, lastData: lastData, wearer: wearer).title
        }
    }

    /// `lastData`: the Keychain retrying while the alerts go on over the stored readings (`AppModel.alertingOnLastData`).
    static func of(_ reason: NoDataReason, now: TimeInterval, lastData: Bool = false, wearer: String? = nil)
        -> NoDataText
    {
        let follow = L10n.t("Follow Someone…")
        let ask = L10n.t("Ask them for a new invite to follow again.")
        switch reason {
        case .offlineBuild:
            return NoDataText(
                title: L10n.t("Not monitoring: offline development build (no sensor, internet or alerts)"))
        case .noSource:
            return NoDataText(
                title: L10n.t("Not monitoring: no source"),
                body: L10n.t(
                    "Follow Sukrara on a phone, or read Juggluco, Nightscout, LibreLinkUp, Dexcom Share or MiniMed CareLink on this Mac. No alerts ring until a reading arrives."
                ),
                action: L10n.t("Pick a Source…"))
        case .notFollowing:
            return NoDataText(
                title: L10n.t("Not monitoring: not following anyone yet"),
                body: L10n.t(
                    "Open the invite link from the person you follow, or follow their phone nearby. No alerts ring until their first reading arrives."
                ),
                action: follow)
        case .waitingApproval:
            return NoDataText(
                title: L10n.t("Not monitoring: waiting for them to allow this Mac"),
                body: L10n.t("They allow it on their phone. No alerts ring until their first reading arrives."),
                action: L10n.t("Following Settings…"))
        case .declined:
            return NoDataText(title: L10n.t("Not monitoring: they declined"), body: ask, action: follow)
        case .inviteExpired:
            return NoDataText(
                title: L10n.t("Not monitoring: the invite expired before they answered"),
                body: L10n.t("Each invite works for 24 hours. Ask them for a new one."), action: follow)
        case .inviteUsed:
            return NoDataText(
                title: L10n.t("Not monitoring: the invite was used by another device"),
                body: L10n.t("Each invite works once. Ask them for a new one."), action: follow)
        case .revoked:
            return NoDataText(
                title: L10n.t("Not monitoring: they stopped sharing"),
                body: L10n.t("They removed this Mac from their followers. \(ask)"), action: follow)
        case .broken(.keyUnreadable):
            // #109: retrying, and with stored readings still alerting on them (the card stays)
            return NoDataText(
                title: lastData
                    ? L10n.t(
                        "Can't read the key to follow them from the Keychain. Retrying; alerting on the last data.")
                    : L10n.t("Not monitoring: can't read the key to follow them from the Keychain. Retrying…"),
                body: L10n.t("Sukrara keeps trying while the Mac is unlocked."),
                action: L10n.t("Following Settings…"))
        case .broken(let problem):
            return NoDataText(
                title: L10n.t("Not monitoring: \(problem.text)"), action: L10n.t("Following Settings…"))
        case .accountUnreadable(let service):
            return NoDataText(
                title: SourceTrouble.keychain(service), body: L10n.t("Sukrara keeps trying while the Mac is unlocked."))
        case .accountRefused(let service):
            return NoDataText(
                title: SourceTrouble.refused(service), body: SourceTrouble.refusedWhy, action: L10n.t("Try Again"))
        case .accountLost(let service):
            return NoDataText(
                title: SourceTrouble.lost(service), body: SourceTrouble.lostWhy, action: L10n.t("Sign In Again…"))
        case .clockBehind(let minutes):
            return NoDataText(
                title: L10n.t("This Mac's clock is behind"), body: SourceTrouble.clock(minutes: minutes),
                action: L10n.t("Date & Time Settings…"))
        case .updateToFollow(let thisApp):
            let name = wearer
            if thisApp {
                return NoDataText(
                    title: L10n.t("Update Sukrara"),
                    body: name.map { L10n.t("Until then, \($0)'s new readings can't be shown here.") }
                        ?? L10n.t("Until then, new readings can't be shown here."),
                    action: L10n.t("Update…"))
            }
            return NoDataText(
                title: name.map { L10n.t("\($0) needs to update Sukrara") }
                    ?? L10n.t("Their phone needs to update Sukrara"),
                body: L10n.t("Their Sukrara is older than this one. New readings come once they update it."))
        case .wearer(let quiet):
            // which side is quiet: the wearer's phone, or its source (#265, contracts/sources/status.json `reasons`);
            // nothing on this Mac fixes either, so no action
            let words = StatusWords.reason(quiet, now: now)
            return NoDataText(title: words.title, body: words.body)
        case .juggluco(let wait):
            let settings = L10n.t("Juggluco Settings…")
            switch wait {
            case .looking:
                return NoDataText(title: L10n.t("Not monitoring: looking for Juggluco on this network"))
            case .notFound:
                return NoDataText(
                    title: L10n.t("Not monitoring: Juggluco wasn't found on this network"),
                    body: L10n.t("Turn on Juggluco's web server on the phone, on this network, or enter its address."),
                    action: settings)
            case .firstReading:
                return NoDataText(title: L10n.t("Waiting for the first reading from Juggluco"))
            case .another:
                return NoDataText(
                    title: L10n.t("Another Juggluco answers on this network"),
                    body: L10n.t("It has none of the sensors this Mac has read. Say if it's the same person's."),
                    action: L10n.t("Answer…"))
            case .unreachable(let host):
                return NoDataText(
                    title: L10n.t("Not monitoring: can't reach Juggluco at \(host)"),
                    body: L10n.t("The phone may be asleep, off or on another network."), action: settings)
            case .refusedSecret:
                return NoDataText(
                    title: L10n.t("Not monitoring: Juggluco refused the API secret"),
                    body: L10n.t("Enter the API secret set in Juggluco."), action: settings)
            case .localNetworkDenied:
                return NoDataText(
                    title: L10n.t("Not monitoring: macOS doesn't let Sukrara use the local network"), action: settings)
            case .notHomeNetwork(let typed):
                return NoDataText(
                    title: L10n.t("Not monitoring: \(typed) isn't an address on your home network"), action: settings)
            }
        case .nightscout(let wait):
            let upload = L10n.t("Check the app that uploads to it.")
            switch wait {
            case .noSite:
                return NoDataText(
                    title: L10n.t("Not monitoring: no Nightscout site yet"),
                    body: L10n.t("Connect the site the glucose is uploaded to."), action: L10n.t("Connect Nightscout…"))
            case .connecting:
                return NoDataText(title: L10n.t("Connecting to Nightscout…"))
            case .noGlucose:
                return NoDataText(title: L10n.t("Nightscout has no glucose yet"), body: upload)
            case .silent(let since):
                let ago = NightscoutStatus.ago(max(1, Int(now - since) / 60))
                return NoDataText(
                    title: L10n.t("Nothing new from Nightscout"),
                    body: L10n.t("Its last reading was \(ago).") + " " + upload)
            case .offline:
                return NoDataText(title: L10n.t("No internet"), body: L10n.t("Sukrara catches up when you're back."))
            case .unreachable(let host):
                return NoDataText(
                    title: L10n.t("No answer from \(host)"), body: L10n.t("Check the address."),
                    action: L10n.t("Nightscout Settings…"))
            case .signedOut:
                return NoDataText(
                    title: L10n.t("Nightscout refused the token"), action: L10n.t("Sign In Again…"))
            case .rateLimited:
                return NoDataText(
                    title: L10n.t("Nightscout asked Sukrara to wait"), body: L10n.t("It tries again by itself."))
            }
        case .libreLinkUp(let wait):
            let settings = L10n.t("LibreLinkUp Settings…")
            switch wait {
            case .notSignedIn:
                return NoDataText(title: L10n.t("Not signed in to LibreLinkUp"), action: L10n.t("Sign In…"))
            case .connecting:
                return NoDataText(title: L10n.t("Connecting to LibreLinkUp…"))
            case .noGlucose:
                return NoDataText(
                    title: L10n.t("LibreLinkUp has no glucose yet"),
                    body: L10n.t("The Libre app sends it once its sensor runs."))
            case .silent(let since):
                let ago = NightscoutStatus.ago(max(1, Int(now - since) / 60))
                return NoDataText(
                    title: L10n.t("Nothing new from LibreLinkUp"),
                    body: L10n.t("Its last reading was \(ago).") + " "
                        + L10n.t("Open the Libre app: it may have stopped uploading."))
            case .offline:
                return NoDataText(title: L10n.t("No internet"), body: L10n.t("Sukrara catches up when you're back."))
            case .unreachable:
                return NoDataText(
                    title: L10n.t("No answer from LibreLinkUp"), body: L10n.t("It tries again by itself."))
            case .signedOut:
                return NoDataText(title: L10n.t("LibreLinkUp refused the password"), action: L10n.t("Sign In Again…"))
            case .rateLimited:
                return NoDataText(
                    title: L10n.t("LibreLinkUp asked Sukrara to wait"), body: L10n.t("It tries again by itself."))
            case .terms:
                return NoDataText(
                    title: L10n.t("LibreLinkUp needs you"),
                    body: L10n.t("Open the LibreLinkUp app, sign in and accept the new terms."), action: settings)
            case .notShared:
                return NoDataText(
                    title: L10n.t("No one shares glucose with this account now"),
                    body: L10n.t("In the Libre app: Menu › Connected apps › LibreLinkUp, invite this email."),
                    action: settings)
            case .pickedGone:
                return NoDataText(
                    title: L10n.t("The person picked stopped sharing glucose"),
                    body: L10n.t("Others still share with this account: pick again."), action: settings)
            case .stopped:
                return NoDataText(
                    title: L10n.t("LibreLinkUp stopped answering Sukrara"),
                    body: L10n.t("Abbott changed it. An update of Sukrara may bring it back."), action: settings)
            case .maintenance(let until):
                // an expected wait, not an error: what is happening, when it ends, and the other way (another source)
                return NoDataText(
                    title: maintenanceTitle(until: until),
                    body: L10n.t(
                        "Abbott is servicing LibreView, so LibreLinkUp sends no glucose. It comes back by itself when that ends. To get glucose meanwhile, change the source."
                    ), action: L10n.t("Change Source…"))
            }
        case .dexcomShare(let wait):
            let settings = L10n.t("Dexcom Share Settings…")
            switch wait {
            case .notSignedIn:
                return NoDataText(title: L10n.t("Not signed in to Dexcom Share"), action: L10n.t("Sign In…"))
            case .connecting:
                return NoDataText(title: L10n.t("Connecting to Dexcom Share…"))
            case .noGlucose:
                return NoDataText(
                    title: L10n.t("Dexcom Share has no glucose"),
                    body: L10n.t("In the Dexcom app, Connections › Share must be on with at least one follower."),
                    action: settings)
            case .silent(let since):
                let ago = NightscoutStatus.ago(max(1, Int(now - since) / 60))
                return NoDataText(
                    title: L10n.t("Nothing new from Dexcom Share"),
                    body: L10n.t("Its last reading was \(ago).") + " "
                        + L10n.t("Check that the phone with the Dexcom app is on and has internet."))
            case .offline:
                return NoDataText(title: L10n.t("No internet"), body: L10n.t("Sukrara catches up when you're back."))
            case .unreachable:
                return NoDataText(title: L10n.t("Dexcom doesn't answer"), body: L10n.t("It tries again by itself."))
            case .signedOut:
                return NoDataText(title: L10n.t("Dexcom refused the password"), action: L10n.t("Sign In Again…"))
            case .rateLimited:
                return NoDataText(
                    title: L10n.t("Dexcom asked Sukrara to wait after too many sign-ins"),
                    body: L10n.t("It tries again by itself."))
            case .stopped:
                return NoDataText(
                    title: L10n.t("Dexcom Share stopped answering Sukrara"),
                    body: L10n.t("Dexcom changed it. An update of Sukrara may bring it back."), action: settings)
            }
        case .careLink(let wait):
            let settings = L10n.t("CareLink Settings…")
            switch wait {
            case .notSignedIn:
                return NoDataText(title: L10n.t("Not signed in to CareLink"), action: L10n.t("Sign In…"))
            case .connecting:
                return NoDataText(title: L10n.t("Connecting to CareLink…"))
            case .noGlucose:
                return NoDataText(
                    title: L10n.t("CareLink has no glucose yet"),
                    body: L10n.t("MiniMed Mobile sends it once the pump's sensor runs."))
            case .silent(let since):
                let at = SukraraCore.Clock.time(Date(timeIntervalSince1970: since))
                return NoDataText(
                    title: L10n.t("Nothing new from CareLink since \(at)"),
                    body: L10n.t("MiniMed Mobile hasn't uploaded. It catches up when it's online."))
            case .offline:
                return NoDataText(title: L10n.t("No internet"), body: L10n.t("Sukrara catches up when you're back."))
            case .unreachable:
                return NoDataText(title: L10n.t("No answer from CareLink"), body: L10n.t("It tries again by itself."))
            case .signedOut:
                return NoDataText(
                    title: L10n.t("CareLink signed Sukrara out"),
                    body: L10n.t("Another device may have signed in with this login."),
                    action: L10n.t("Sign In Again…"))
            case .rateLimited:
                return NoDataText(
                    title: L10n.t("CareLink asked Sukrara to wait"), body: L10n.t("It tries again by itself."))
            case .notShared:
                return NoDataText(
                    title: L10n.t("No one shares glucose with this care partner account"),
                    body: L10n.t("In MiniMed Mobile: Sync to CareLink › Manage Care Partners, accept it."),
                    action: settings)
            case .pickedGone:
                return NoDataText(
                    title: L10n.t("The person picked stopped sharing glucose"),
                    body: L10n.t("Others still share with this account: pick again."), action: settings)
            case .choose:
                return NoDataText(
                    title: L10n.t("Whose glucose?"),
                    body: L10n.t("This care partner account follows several people: pick one."), action: settings)
            case .stopped:
                return NoDataText(
                    title: L10n.t("CareLink stopped answering Sukrara"),
                    body: L10n.t("Medtronic changed it. An update of Sukrara may bring it back."), action: settings)
            }
        }
    }
}
