// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SwiftUI

/// A page of Settings.
enum SettingsPage: String, Hashable, CaseIterable {
    case profile, alerts, reliability, source, readings, graph, metrics, report, liveActivity, widgets, sensor, pens,
        pump, set
    case sharing, apps, backup, files, advanced, guides, help, about

    /// Its page is written. `shares`: this version can share your glucose; `uploads`: it can send it to LibreView.
    func isHere(shares: Bool, uploads: Bool) -> Bool {
        switch self {
        case .sharing: shares
        case .apps: uploads
        case .alerts, .reliability, .source, .readings, .graph, .metrics, .liveActivity, .widgets, .sensor, .about,
            .report, .files, .guides:
            true
        case .profile, .pens, .pump, .set, .backup, .advanced, .help: false
        }
    }
}

/// One row of Settings' first page: one of those below, or a package's (`Places.settings`).
struct SettingsRow: Identifiable {
    /// Where a package's row stands.
    enum Place: Equatable {
        /// Instead of the row of this page, which stood there greyed.
        case at(SettingsPage)
        case after(SettingsPage)
    }

    let id: String
    let title: LocalizedStringResource
    let line: LocalizedStringResource
    let mark: IconTile.Mark
    let colour: Color
    /// nil = a package's.
    private(set) var page: SettingsPage?
    private(set) var place: Place?
    /// Its page is written; else the row is greyed with the others of a later version.
    private var isWritten = true
    /// Why its page can't be opened now; nil = it can.
    private(set) var why: Greyed?
    /// The rows of its page, for the search.
    private var inside: [LocalizedStringResource] = []
    private(set) var view: (() -> AnyView)?

    init(
        page: SettingsPage, title: LocalizedStringResource, line: LocalizedStringResource, mark: IconTile.Mark,
        colour: Color
    ) {
        (id, self.title, self.line, self.mark, self.colour) = (page.rawValue, title, line, mark, colour)
        (self.page, inside) = (page, AllPlaces.finds(page))
    }

    /// A package's.
    init(
        _ id: String, _ place: Place, title: LocalizedStringResource, line: LocalizedStringResource,
        mark: IconTile.Mark, colour: Color, isWritten: Bool = true, why: Greyed? = nil,
        inside: [LocalizedStringResource] = [], @ViewBuilder view: @escaping () -> some View
    ) {
        (self.id, self.title, self.line, self.mark, self.colour) = (id, title, line, mark, colour)
        (self.place, self.isWritten, self.why, self.inside) = (place, isWritten, why, inside)
        self.view = { AnyView(view()) }
    }

    /// What the search finds of it: itself, by its title, its line or another word for it, and the rows of its page, each
    /// leading there.
    func found(_ search: String) -> [Found] {
        let has = { (text: LocalizedStringResource) in String(localized: text).localizedStandardContains(search) }
        let words = (page ?? standsAt).flatMap(SettingsFinds.words)
        return (has(title) || has(line) || words.map(has) == true ? [Found(row: self)] : [])
            + inside.filter(has).map { Found(row: self, inside: $0) }
    }

    /// The page of the shared list that a package's row stands for.
    private var standsAt: SettingsPage? {
        if case .at(let page) = place { page } else { nil }
    }

    struct Found: Identifiable {
        let row: SettingsRow
        /// The row of its page; nil = the page itself.
        var inside: LocalizedStringResource?
        var id: String { row.id + (inside.map { " " + $0.key } ?? "") }
    }

    /// The groups of what has a page, as drawn; then, together, what a later version brings: so many greyed rows between the
    /// others would hide what works.
    static func groups(_ facts: SettingsFacts, _ added: [SettingsRow]) -> (here: [[SettingsRow]], later: [SettingsRow])
    {
        let all = all(facts).map { rows in
            rows.flatMap { row -> [SettingsRow] in
                guard let page = row.page else { return [row] }
                let instead = added.filter { $0.place == .at(page) }
                return (instead.isEmpty ? [row] : instead) + added.filter { $0.place == .after(page) }
            }
        }
        func isHere(_ row: SettingsRow) -> Bool {
            row.page?.isHere(shares: facts.shares, uploads: facts.uploads) ?? row.isWritten
        }
        return (all.map { $0.filter(isHere) }.filter { !$0.isEmpty }, all.joined().filter { !isHere($0) })
    }

    private static func all(_ facts: SettingsFacts) -> [[SettingsRow]] {
        [
            [
                SettingsRow(
                    page: .profile, title: "How You Appear", line: "Your name and picture for the others",
                    mark: .symbol("person.crop.circle.fill"), colour: .tileTeal)
            ],
            [
                SettingsRow(
                    page: .alerts, title: "Alerts",
                    line: facts.alertsAreOn ? "On · levels, night, sounds" : "Off · levels, night, sounds",
                    mark: .symbol("bell.fill"), colour: .tileRed),
                SettingsRow(
                    page: .reliability, title: "Alert Reliability",
                    line: facts.reachLine,
                    mark: .symbol(facts.reach == .all ? "checkmark" : "exclamationmark"),
                    colour: facts.reachColour),
            ],
            [
                SettingsRow(
                    page: .source, title: "Source", line: facts.sourceLine, mark: .symbol("drop.fill"),
                    colour: .tileTeal)
            ],
            [
                SettingsRow(
                    page: .readings, title: "Readings",
                    line: LocalizedStringResource("Unit, trend arrow, ranges", table: "Look"),
                    mark: .own("dia-range"),
                    colour: .tileGreen),
                SettingsRow(
                    page: .graph, title: "Graph", line: "Time shown, lines",
                    mark: .symbol("chart.xyaxis.line"), colour: .tileTeal),
                SettingsRow(
                    page: .metrics, title: "Metrics",
                    line: LocalizedStringResource("Which ones, how many, rewards", table: "Look"),
                    mark: .own("metric-main"), colour: .tileNavy),
                SettingsRow(
                    page: .report, title: "Glucose Report", line: "1 to 90 days, to share or print",
                    mark: .symbol("doc.text.fill"), colour: .tileBlue),
            ],
            [
                SettingsRow(
                    page: .liveActivity, title: "Live Activity", line: "Dynamic Island, Lock Screen",
                    mark: .symbol("iphone"), colour: .tileGrey),
                SettingsRow(
                    page: .widgets, title: "Widgets", line: "Home Screen, Lock Screen",
                    mark: .symbol("square.grid.2x2.fill"), colour: .tileBlue),
            ],
            [
                SettingsRow(
                    page: .sensor, title: "Sensor", line: "Its life, reminders", mark: .own("dia-sensor"),
                    colour: .tileNavy),
                SettingsRow(
                    page: .pens, title: "Insulin Pens", line: "Hold a NovoPen to the iPhone", mark: .own("dia-pen"),
                    colour: .tileBlue),
                SettingsRow(
                    page: .pump, title: "Insulin Pump", line: "Its state and alarms", mark: .own("dia-pump"),
                    colour: .tilePurple),
                SettingsRow(
                    page: .set, title: "Infusion Set", line: "Its days and reminders", mark: .own("dia-set"),
                    colour: .tileGrey),
            ],
            [
                SettingsRow(
                    page: .sharing, title: "Sharing", line: "\(facts.sharingLine)", mark: .symbol("person.2.fill"),
                    colour: .tileGreen),
                SettingsRow(
                    page: .apps, title: "Share with Apps", line: "\(facts.uploadLine)",
                    mark: .symbol("square.and.arrow.up"), colour: .tileTeal),
                SettingsRow(
                    page: .backup, title: "Backup", line: "A new phone keeps your followers",
                    mark: .symbol("rectangle.stack.fill"), colour: .tileNavy),
                SettingsRow(
                    page: .files, title: "Import and Export", line: "History, settings file",
                    mark: .symbol("arrow.up.arrow.down"), colour: .tileGrey),
            ],
            [
                SettingsRow(
                    page: .advanced, title: "Advanced", line: "Relays, recent activity, statistics",
                    mark: .symbol("ellipsis"), colour: .tileGrey),
                SettingsRow(
                    page: .guides, title: LocalizedStringResource("Graph and Metrics", table: "Look"),
                    line: LocalizedStringResource(
                        "Your glucose, and everything beside it and on the graph", table: "Look"),
                    mark: .symbol("book.fill"),
                    colour: .tileOrange),
                SettingsRow(
                    page: .help, title: "Help and Feedback", line: "Report a problem, ideas, symbols",
                    mark: .symbol("questionmark.circle.fill"), colour: .tileBlue),
                SettingsRow(
                    page: .about, title: "About", line: "\(facts.version) · links", mark: .symbol("info.circle.fill"),
                    colour: .tileGrey),
            ],
        ]
    }
}

/// What the rows' lines say of now.
struct SettingsFacts: Equatable {
    var alertsAreOn = true
    var reach = PhoneFacts.Reach.all
    var source = SourceFacts()
    var name: String?
    var version = ""
    /// This version can share your glucose.
    var shares = false
    var sharingLine = ""
    /// This version can send your glucose to LibreView.
    var uploads = false
    var uploadLine = ""

    init(_ model: AppModel) {
        alertsAreOn = model.alerts.rules.on
        reach = model.knowsPhone ? model.phone.reach(model.source) : .unknown
        source = model.source
        name = model.glucose.name
        shares = model.sharing != nil
        sharingLine = Words.row(model.sharing)
        uploads = model.libreView != nil
        uploadLine = Words.apps(model.libreView, model.otherUploads, now: model.now)
        version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }

    var reachLine: LocalizedStringResource {
        switch reach {
        case .unknown: "What iPhone lets through"
        case .mayNotRing: "Alerts may not ring"
        case .mayNotShow: "Alerts sound, but don't show"
        case .whileOpen: "Alerts come only while Sukrara is open"
        case .all: "Everything alerts need is on"
        }
    }

    var reachColour: Color {
        switch reach {
        case .unknown, .whileOpen: .tileGrey
        case .mayNotRing, .mayNotShow: .tileOrange
        case .all: .tileGreen
        }
    }

    var sourceLine: LocalizedStringResource {
        // an account may not say whose it is: then only what is read
        if source.person == .theirs, let name {
            return source.isLinked ? "Following \(name)" : "\(name) · \(Words.name(source.kind))"
        }
        return switch source.kind {
        case .sensor: "Sukrara reads your sensor"
        case .libreLinkUp: "LibreLinkUp"
        case .dexcomShare: "Dexcom Share"
        case .careLink: "MiniMed CareLink"
        case .nightscout: "Nightscout"
        case .lanJuggluco: "Juggluco"
        case .sukrara: source.person == .yours ? "Your other phone" : "Another Sukrara"
        case nil: "Not chosen yet"
        }
    }
}
