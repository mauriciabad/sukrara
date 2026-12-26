// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraCore
import UIKit

/// *Help and Feedback* on this iPhone: where its files are, and what a report is made of.
enum Help {
    static var files: ReportFiles {
        #if DEBUG
            // a made-up scene never touches the real app's files
            if DebugStage.asked != nil { return ReportFiles(root: .temporaryDirectory.appending(path: "support")) }
        #endif
        return ReportFiles(SourcePlaces.atLaunch.paths)
    }

    static func desk(_ kind: ReportKind, _ model: AppModel) -> ReportDesk {
        ReportDesk(
            kind, facts: facts(model), files: files, log: PhoneLog(sensor: Libre3Source.log.text), rules: rules,
            names: names(model))
    }

    private static func info(_ key: String) -> String { Bundle.main.object(forInfoDictionaryKey: key) as? String ?? "" }

    private static func facts(_ model: AppModel) -> ReportFacts {
        ReportFacts(
            version: info("CFBundleShortVersionString"), build: info("CFBundleVersion"), model: machine,
            system: "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion)", source: model.source,
            pump: model.pump.source.map { $0.model ?? $0.id }, alertsAreOn: model.alerts.rules.on, phone: model.phone)
    }

    /// "iPhone18,1": iOS says only "iPhone".
    private static var machine: String {
        var size = 0
        sysctlbyname("hw.machine", nil, &size, nil, 0)
        var name = [CChar](repeating: 0, count: max(size, 1))
        sysctlbyname("hw.machine", &name, &size, nil, 0)
        return String(decoding: name.prefix { $0 != 0 }.map { UInt8(bitPattern: $0) }, as: UTF8.self)
    }

    /// Whom and what this iPhone knows by name: each is taken out of the log wherever it shows.
    private static func names(_ model: AppModel) -> Set<String> {
        var names: [String?] = [model.glucose.name, model.link.name, model.link.me, model.sharing?.name]
        if let sharing = model.sharing {
            names += sharing.followers.map(\.name) + sharing.left.map(\.name) + sharing.lost
            names += sharing.past.map(\.name)
            names += sharing.requests.flatMap { [$0.name, $0.label] } + sharing.invites.map(\.label)
        }
        for account in model.accounts.known.values {
            names += [account.login, URL(string: account.login)?.host()] + account.people.map(\.name)
        }
        // read here before, and still kept
        names += model.accounts.kept.map(\.name)
        return Set(names.compactMap(\.self))
    }

    private static var rules: (any ReportRules)? {
        #if canImport(SukraraKotlin)
            KotlinReport()
        #else
            nil
        #endif
    }
}

/// What Sukrara did: the sensor's own log, which outlives the app, and what iOS noted of this run (alerts, sharing). iOS keeps
/// the values that code didn't mark public out of it.
private nonisolated struct PhoneLog: ActivityLog {
    /// Read here, for the log belongs to the main actor.
    let sensor: String

    func lines() -> [String] {
        ReportLines.merged([sensor.split(separator: "\n").map(String.init), ofThisRun])
    }

    private var ofThisRun: [String] {
        guard let store = try? OSLogStore(scope: .currentProcessIdentifier),
            let entries = try? store.getEntries(
                matching: NSPredicate(format: "subsystem == %@", SukraraIDs.appBundleID))
        else { return [] }
        let stamp = Date.ISO8601FormatStyle(includingFractionalSeconds: true, timeZone: .current)
        return entries.compactMap { $0 as? OSLogEntryLog }.map {
            "\($0.date.formatted(stamp)) \($0.category): \($0.composedMessage.replacing("\n", with: " "))"
        }
    }
}

#if canImport(SukraraKotlin)
    import SukraraKotlin

    /// Android's own rules (Kotlin/sharing `ReportForSwift`).
    private nonisolated struct KotlinReport: ReportRules, @unchecked Sendable {
        private let kotlin = ReportForSwift()

        func scrub(_ lines: [String], without names: Set<String>) -> [String] {
            kotlin.know(names: Array(names))
            return kotlin.scrub(lines: lines)
        }
        func body(words: String, about: [String]) -> String { kotlin.body(words: words, about: about) }
        func file(_ parts: [(title: String, text: String)]) -> String {
            kotlin.file(titles: parts.map(\.title), texts: parts.map(\.text))
        }
        func crash(_ record: String, about: Bool) -> String { kotlin.crash(record: record, about: about) }
    }
#endif
