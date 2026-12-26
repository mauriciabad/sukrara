// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// *Report a Problem* and *Suggest an Idea* (docs/FEATURES.md "Help and feedback"): plain values. What never goes in a report is
// Android's rule (`ReportRules`), not written here.

/// A problem (with this iPhone's details and the log) or an idea (the words, pictures and the version).
nonisolated enum ReportKind: String, Codable, CaseIterable, Hashable, Sendable { case problem, idea }

/// Where the person saw it.
nonisolated enum ReportPlace: String, Codable, CaseIterable, Sendable { case app, widget, liveActivity, notification }

/// How much of the log goes.
nonisolated enum ActivitySpan: String, Codable, CaseIterable, Sendable {
    /// What a report starts with is `twoDays`: a problem in the night is often reported the next evening.
    case day, twoDays, all

    var since: TimeInterval? {
        switch self {
        case .day: 24 * 3600
        case .twoDays: 48 * 3600
        case .all: nil
        }
    }
}

/// A report or an idea as the person left it: kept until it is sent or deleted, one of each kind.
nonisolated struct ReportDraft: Codable, Equatable, Sendable {
    var words = ""
    var place = ReportPlace.app
    var about = true
    var activity = true
    var crash = true
    var span = ActivitySpan.twoDays
    /// Files beside it, already covered: the originals are never kept.
    var pictures: [String] = []
    /// When it was last changed.
    var at = Date.distantPast

    /// Something of the person's that would be lost.
    var isWorthKeeping: Bool { !words.allSatisfy(\.isWhitespace) || !pictures.isEmpty }

    /// Five screenshots fit in an email.
    static let mostPictures = 5
}

/// One line of *About This iPhone*: its page shows it as a row, the message as "title: value".
nonisolated struct AboutLine: Equatable, Identifiable, Sendable {
    var title: String
    var value: String
    var id: String { title }
}

/// What *About This iPhone* says: only what decides which code runs. Never a name, a serial number or an amount.
nonisolated struct ReportFacts: Equatable, Sendable {
    var version = ""
    var build = ""
    /// "iPhone18,1"
    var model = ""
    /// "iOS 27.1"
    var system = ""
    var source = SourceFacts()
    /// `contracts/sources` and the pump's family, when one is known.
    var pump: String?
    var alertsAreOn = true
    var phone = PhoneFacts()

    var isFollower: Bool { source.person == .theirs }

    var app: String { "Sukrara \(version)" }

    private var sourceName: String? { source.kind.map { ReportWords.source($0, source.otherSensor) } }

    /// The alerts, and what iOS keeps from them.
    private var alerts: String {
        let missing: [(Bool, String)] = [
            (phone.notifications != .allowed, String(localized: .settings("Notifications"))),
            (phone.alarms != .allowed, String(localized: .settings("Alarms"))),
            (source.readsSensor && phone.bluetooth != .allowed, String(localized: .settings("Bluetooth"))),
            (!phone.sounds, String(localized: .settings("Sounds"))),
            (!phone.banners, String(localized: .settings("Banners"))),
            (!phone.throughFocus, String(localized: .settings("Time Sensitive Notifications"))),
            (!phone.refreshes, String(localized: .settings("Background App Refresh"))),
        ]
        let on = alertsAreOn ? String(localized: .settings("On")) : String(localized: .settings("Off"))
        return
            ([on] + missing.filter(\.0).map { String(localized: .settings("\($0.1): off")) }
            + (phone.lowPower ? [String(localized: .settings("Low Power Mode"))] : [])).joined(separator: " · ")
    }

    func lines(_ kind: ReportKind) -> [AboutLine] {
        let version = AboutLine(title: String(localized: .settings("Version")), value: "\(app) (\(build)), iPhone")
        guard kind == .problem else { return [version] }
        let source = [sourceName, isFollower ? String(localized: .settings("follower")) : nil].compactMap(\.self)
            .joined(separator: " · ")
        return [
            AboutLine(title: "Sukrara", value: "\(self.version) (\(build))"),
            AboutLine(title: "iPhone", value: "\(model) · \(system)"),
            AboutLine(
                title: String(localized: .settings("Source")),
                value: source.isEmpty ? String(localized: .settings("Not chosen yet")) : source),
        ] + (pump.map { [AboutLine(title: String(localized: .settings("Insulin Pump")), value: $0)] } ?? [])
            + [AboutLine(title: String(localized: .settings("Alerts")), value: alerts)]
    }

    /// The row's one line: "Sukrara 0.2.0, iPhone18,1, iOS 27.1, Libre 3".
    func summary(_ kind: ReportKind) -> String {
        kind == .idea
            ? lines(.idea)[0].value
            : [app, model, system, isFollower ? String(localized: .settings("follower")) : sourceName, pump].compactMap(
                \.self
            )
            .joined(separator: ", ")
    }
}

/// What a crash left (`CrashKeeper`): where in the code, never what the app was working on.
nonisolated struct CrashRecord: Codable, Equatable, Sendable {
    var at: Date
    var text: String

    /// An older one says nothing about today's problem.
    static let news: TimeInterval = 7 * 24 * 3600

    func isNews(at now: Date) -> Bool { now.timeIntervalSince(at) < Self.news }
}

/// Android's rules for a report (`ReportForSwift`): what is taken out of a log, and how the parts are put together.
nonisolated protocol ReportRules: Sendable {
    /// `names`: whom and what this iPhone knows by name. Slow for a long log.
    func scrub(_ lines: [String], without names: Set<String>) -> [String]
    func body(words: String, about: [String]) -> String
    func file(_ parts: [(title: String, text: String)]) -> String
    func crash(_ record: String, about: Bool) -> String
}

/// The lines of what Sukrara did, each beginning with its time (ISO 8601).
nonisolated protocol ActivityLog: Sendable {
    func lines() -> [String]
}

nonisolated enum ReportLines {
    private static let read = Date.ISO8601FormatStyle(includingFractionalSeconds: true)

    static func time(_ line: String) -> Date? {
        let word = String(line.prefix { $0 != " " })
        return (try? read.parse(word)) ?? (try? Date.ISO8601FormatStyle().parse(word))
    }

    /// The lines since `from` (nil = all), oldest first, with the time as the person remembers it: this iPhone's own. A line
    /// without a time goes with the one before it.
    static func since(_ from: Date?, in lines: [String], zone: TimeZone = .current) -> [String] {
        let start =
            from.map { from in lines.firstIndex { time($0).map { $0 >= from } ?? false } ?? lines.endIndex } ?? 0
        let clock = Date.VerbatimFormatStyle(
            format:
                "\(year: .defaultDigits)-\(month: .twoDigits)-\(day: .twoDigits) \(hour: .twoDigits(clock: .twentyFourHour, hourCycle: .zeroBased)):\(minute: .twoDigits):\(second: .twoDigits)",
            timeZone: zone, calendar: Calendar(identifier: .gregorian))
        return lines[start...].filter { !$0.allSatisfy(\.isWhitespace) }.map { line in
            guard let at = time(line) else { return line }
            return "\(at.formatted(clock))\(line.drop { $0 != " " })"
        }
    }

    /// Two logs as one, by time.
    static func merged(_ logs: [[String]]) -> [String] {
        logs.flatMap { log in
            var last = Date.distantPast
            return log.map { line in
                last = time(line) ?? last
                return (last, line)
            }
        }
        // `sorted` keeps no order of equals: the place in the list does
        .enumerated().sorted { ($0.element.0, $0.offset) < ($1.element.0, $1.offset) }.map(\.element.1)
    }

    /// "UTC+1": whose time the lines say, for whoever reads the report.
    static func zone(_ zone: TimeZone = .current, at now: Date = .now) -> String {
        let minutes = zone.secondsFromGMT(for: now) / 60
        let rest = abs(minutes) % 60
        return minutes == 0
            ? "UTC"
            : "UTC\(minutes < 0 ? "-" : "+")\(abs(minutes) / 60)\(rest == 0 ? "" : ":" + String(rest))"
    }
}

/// A finished report, for Mail or another app.
nonisolated struct ReportMessage: Equatable, Sendable {
    struct File: Equatable, Sendable {
        var name: String
        var type: String
        var data: Data
    }

    var subject: String
    var body: String
    var files: [File] = []
}

/// Where reports go. tools/release/support.json is THE place of the address: this copy is held to it
/// (tools/release/test_release.py `SupportTest`).
nonisolated enum SupportContact {
    static let email = "sukrara-support@a.mauri.app"
    /// What happens with a report: the privacy page's section.
    static let handled = URL(string: "https://sukrara.mauri.app/privacy/#reports")!
    static let ideas = URL(string: "https://github.com/mauriciabad/sukrara/issues")!
}

nonisolated enum ReportWords {
    static func source(_ kind: SourceKind, _ other: OtherSensorFamily? = nil) -> String {
        switch kind {
        case .sensor: other?.name ?? "Libre 3"
        case .libreLinkUp: "LibreLinkUp"
        case .dexcomShare: "Dexcom Share"
        case .careLink: "MiniMed CareLink"
        case .nightscout: "Nightscout"
        case .lanJuggluco: "Juggluco"
        case .sukrara: String(localized: .settings("Another Sukrara"))
        }
    }

    /// "Draft from today at 3:20 AM", "Draft from Dec 12 at 3:20 AM".
    static func draft(_ at: Date) -> String { String(localized: .settings("Draft from \(moment(at))")) }

    /// "today at 3:20 AM", in the middle of a sentence.
    static func moment(_ at: Date) -> String {
        let day = DateFormatter()
        day.locale = AppLanguage.current.locale
        day.dateStyle = .medium
        day.doesRelativeDateFormatting = true
        day.formattingContext = .middleOfSentence
        return String(localized: .settings("\(day.string(from: at)) at \(Clock.time(at))"))
    }

    /// The same at the start of a line.
    static func start(_ at: Date) -> String {
        let words = moment(at)
        return words.prefix(1).localizedUppercase + words.dropFirst()
    }
}
