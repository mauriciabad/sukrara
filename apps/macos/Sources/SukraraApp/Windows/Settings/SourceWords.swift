// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the rows of Settings › Source say of the glucose and the pump (Android `SourcePage`'s rows), from `SourceNow`.
enum SourceWords {
    /// One line; `broken` = it stopped: in red, and its row opens what fixes it.
    struct Line: Equatable {
        var text: String
        var broken = false
    }

    /// "Ana's Sukrara", "LibreLinkUp".
    static func title(_ now: SourceNow, _ kind: SourceKind) -> String {
        kind == .sukrara
            ? now.name.map { L10n.t("\($0)'s Sukrara") } ?? SourceChoiceModel.title(kind)
            : SourceChoiceModel.title(kind)
    }

    /// "Glucose and pump · 2 min ago", or what stopped. `why`: the source's own reason, when it says one.
    static func glucose(_ now: SourceNow, at: Date, why: String?) -> Line {
        if now.glucose == .broken {
            if let why { return Line(text: why, broken: true) }
            guard let latest = now.latest else { return Line(text: L10n.t("No glucose yet"), broken: true) }
            let last = ago(latest, at)
            return Line(
                text: now.together
                    ? L10n.t("Nothing new: last glucose \(last)") : L10n.t("No new glucose: the last one \(last)"),
                broken: true)
        }
        guard let latest = now.latest, now.glucose == .works else { return Line(text: why ?? L10n.t("No glucose yet")) }
        let both = now.together && now.pumpAt != nil
        return Line(text: "\(both ? L10n.t("Glucose and pump") : L10n.t("Glucose")) · \(ago(latest, at))")
    }

    /// The pump with a way of its own: its age, why it doesn't show (never red: nothing is broken), or what stopped.
    static func pump(_ now: SourceNow, at: Date) -> Line {
        guard let pump = now.pump else { return Line(text: "") }
        let s = Int64(at.timeIntervalSince1970)
        if let held = now.held { return Line(text: Self.held(held, now)) }
        if pump.unread { return Line(text: L10n.t("Sukrara doesn't read it, but counts your infusion set's days")) }
        if pump.phoneOnly { return Line(text: L10n.t("Only on an Android phone")) }
        guard let t = now.pumpAt else { return Line(text: L10n.t("Nothing from the pump yet")) }
        let last = ago(Date(timeIntervalSince1970: TimeInterval(t)), at)
        return now.pumpLink(s) == .fresh
            ? Line(text: "\(L10n.t("Pump")) · \(last)")
            : Line(text: L10n.t("No new pump data: the last \(last)"), broken: true)
    }

    private static func held(_ held: PumpHeld, _ now: SourceNow) -> String {
        switch held {
        case .notSaid:
            now.account == nil
                ? L10n.t("Not shown until you sign in to EasyView") : L10n.t("Not shown until you say whose pump it is")
        case .someoneElses: L10n.t("Not shown: it's someone else's")
        case .cantTell:
            now.kind == .lanJuggluco
                ? L10n.t("Not shown: Juggluco doesn't say whose glucose it sends")
                : L10n.t("Not shown: this Mac shows nobody's glucose yet")
        case .ownGlucose: L10n.t("Not shown: Sukrara reads it only with its own sensor's glucose")
        }
    }

    /// Why the pump doesn't show, under *Not shown* (Settings › Insulin Pump's top); nil = it does.
    static func reason(_ now: SourceNow) -> String? {
        switch now.held {
        case nil: nil
        case .notSaid: now.account == nil ? L10n.t("Sign in to EasyView") : L10n.t("Say whose pump it is")
        case .someoneElses: L10n.t("It's someone else's")
        case .cantTell:
            now.kind == .lanJuggluco
                ? L10n.t("Juggluco doesn't say whose glucose it sends") : L10n.t("This Mac shows nobody's glucose yet")
        case .ownGlucose: L10n.t("Sukrara reads it only with its own sensor's glucose")
        }
    }

    /// The pump in use in one line, its name first, for the pages that need one; nil = no pump.
    static func pumpLine(_ now: SourceNow, at: Date) -> String? {
        now.pump.map { "\($0.title) · \(pump(now, at: at).text)" }
    }

    /// Whose glucose shows, as its source says it: the Mac doesn't ask.
    static func whose(_ now: SourceNow) -> (value: String, detail: String) {
        switch now.kind {
        case nil: (L10n.t("Nobody's yet"), L10n.t("Its source says whose it is"))
        case .sukrara: (now.name ?? L10n.t("Not known yet"), L10n.t("The person whose Sukrara you follow"))
        case .libreLinkUp: (now.name ?? L10n.t("Not known yet"), L10n.t("The person you read on LibreLinkUp"))
        case .dexcomShare: (now.name ?? L10n.t("The account's"), L10n.t("The person whose Dexcom account this is"))
        case .miniMed: (now.name ?? L10n.t("The account's"), L10n.t("The person CareLink shows"))
        case .nightscout: (now.site ?? L10n.t("Not known yet"), L10n.t("The person this site is for"))
        case .lanJuggluco: (L10n.t("Not known"), L10n.t("Juggluco doesn't say whose glucose it sends"))
        }
    }

    private static func ago(_ t: Date, _ now: Date) -> String {
        NightscoutStatus.ago(max(0, Int(now.timeIntervalSince(t) / 60)))
    }
}

extension SettingsModel {
    /// Why the glucose of the source in use doesn't come, in that source's own words; nil = it says nothing.
    func glucoseWhy(_ now: SourceNow) -> String? {
        switch now.kind {
        case nil: nil
        case .sukrara:
            now.otherStopped
                ? StatusWords.rows(follow.wearerStatus)?.state
                : follow.problem ?? Self.followWhy(follow.status, broken: now.glucose == .broken)
        case .lanJuggluco: JugglucoModel.line(juggluco.state()).text
        case .nightscout:
            nightscout.site.isEmpty
                ? L10n.t("Connect your site") : NightscoutStatus.of(nightscout.snapshot(), now: nightscout.now()).text
        case .libreLinkUp:
            libreLinkUp.snapshot().email.isEmpty
                ? L10n.t("Sign in to LibreLinkUp")
                : LibreLinkUpStatus.of(libreLinkUp.snapshot(), now: libreLinkUp.now()).text
        case .dexcomShare:
            dexcomShare.account.isEmpty
                ? L10n.t("Sign in to Dexcom Share")
                : DexcomShareStatus.of(dexcomShare.snapshot(), sensor: dexcomShare.sensor(), now: dexcomShare.now())
                    .text
        case .miniMed:
            careLink.snapshot().username.isEmpty
                ? L10n.t("Sign in to CareLink") : CareLinkStatus.of(careLink.snapshot(), now: careLink.now()).text
        }
    }

    private static func followWhy(_ status: FollowStatus, broken: Bool) -> String? {
        switch status {
        case .notFollowing: L10n.t("Not following anyone")
        case .joining: L10n.t("Looking up the invite…")
        case .waiting, .allowed: L10n.t("Waiting for them to allow this Mac")
        case .following: nil
        case .declined, .inviteUsed, .inviteExpired, .revoked, .broken: FollowingRows.endText(status)
        }
    }
}
