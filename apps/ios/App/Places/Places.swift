// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// What a package adds to the screens, in a file of its own: `Places+<Name>.swift`. It writes what it has; the rest is empty.
protocol Places {
    /// Its rows of Settings' first page, as `model` is now.
    static func settings(_ model: AppModel) -> [SettingsRow]
    /// Rows inside pages that aren't its own, for the search. Of its own page: `SettingsRow.inside`.
    static var finds: [SettingsPage: [LocalizedStringResource]] { get }
    /// Its cards on home, now.
    static func home(_ model: AppModel, now: Date) -> [HomeCard]
    /// Its steps in the first start.
    static func start(_ model: AppModel) -> [StartPlace]
    #if DEBUG
        /// More pages that `-page <name>` opens for a picture. Its rows of Settings open by their id.
        static func pictures(_ model: AppModel) -> [String: AnyView]
    #endif
}

extension Places {
    static func settings(_ model: AppModel) -> [SettingsRow] { [] }
    static var finds: [SettingsPage: [LocalizedStringResource]] { [:] }
    static func home(_ model: AppModel, now: Date) -> [HomeCard] { [] }
    static func start(_ model: AppModel) -> [StartPlace] { [] }
    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] { [:] }
    #endif
}

/// All of them, for the screens.
enum AllPlaces {
    private static let all: [any Places.Type] = [
        CareLinkPlaces.self, PumpPlaces.self, LookPlaces.self, WidgetsPlaces.self, SiriPlaces.self, SendingPlaces.self,
        HealthPlaces.self, PensPlaces.self, NearbyPlaces.self, SharingPlaces.self, HistoryPlaces.self,
        SettingsPlaces.self, RunningPlaces.self, SensorsPlaces.self,
    ]

    private static let turns = Turns()

    /// `without`: a package that looks at the others' rows for its own answer leaves itself out.
    static func settings(_ model: AppModel, without itself: (any Places.Type)? = nil) -> [SettingsRow] {
        ask("rows", all.filter { itself == nil || $0 != itself! }) { $0.settings(model) }
    }
    /// One of each: two packages may name the same row.
    static func finds(_ page: SettingsPage) -> [LocalizedStringResource] {
        var known: Set<String> = []
        return all.flatMap { $0.finds[page] ?? [] }.filter { known.insert($0.key).inserted }
    }
    /// A dose that isn't in the log and the alert levels before what was never chosen, an upload under them.
    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        let cards = ask("home", all) { $0.home(model, now: now) }
        let (first, last) = (["penQuestion", "levels"], ["notTried", "upload"])
        return first.flatMap { id in cards.filter { $0.id == id } }
            + cards.filter { !(first + last).contains($0.id) } + cards.filter { last.contains($0.id) }
    }
    static func start(_ model: AppModel) -> [StartPlace] { ask("start", all) { $0.start(model) } }

    private static func ask<Answer>(
        _ what: String, _ places: [any Places.Type], _ answer: (any Places.Type) -> [Answer]
    ) -> [Answer] {
        places.flatMap { place in turns.take("\(place).\(what)") { answer(place) } }
    }

    #if DEBUG
        static func picture(_ name: String, _ model: AppModel) -> AnyView? {
            all.lazy.compactMap { $0.pictures(model)[name] }.first
        }
        static func pictures(_ model: AppModel) -> [String] { all.flatMap { $0.pictures(model).keys }.sorted() }
    #endif
}

/// A page of a package, by the id of its row in Settings: `NavigationLink(value: PlacePage(id: "pens"))`, there and on home.
struct PlacePage: Hashable { let id: String }

struct PlacePageView: View {
    let page: PlacePage
    @Environment(AppModel.self) private var model
    /// Its row may go while the page is open: the page stays.
    @State private var last: (() -> AnyView)?

    var body: some View {
        let view = AllPlaces.settings(model).first { $0.id == page.id }?.view
        (view ?? last)?().onAppear { last = view }
    }
}

/// A card or a banner of home, as its blocks are drawn (`Block`).
struct HomeCard: Identifiable {
    enum Place {
        /// Under what rings or mutes, over the log.
        case afterBlocks
        case afterLog
    }

    let id: String
    let place: Place
    let view: () -> AnyView

    init(_ id: String, _ place: Place = .afterBlocks, @ViewBuilder view: @escaping () -> some View) {
        (self.id, self.place) = (id, place)
        self.view = { AnyView(view()) }
    }
}

struct HomeCards: View {
    let cards: [HomeCard]
    let place: HomeCard.Place

    var body: some View {
        ForEach(cards.filter { $0.place == place }) { card in
            Section {
                card.view()
                    .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                    .listRowBackground(Color.group)
            }
        }
    }
}

/// A step of the first start.
struct StartPlace: Identifiable {
    /// The row on the first page that opens it.
    struct Offer {
        let title: LocalizedStringResource
        let line: LocalizedStringResource
        let symbol: String
    }

    let id: String
    /// nil = everybody is asked, after the alert levels and right before home.
    let offer: Offer?
    /// Its page calls `goOn` once: the next step then, or home.
    let view: (_ goOn: @escaping () -> Void) -> AnyView

    init(_ id: String, offer: Offer? = nil, @ViewBuilder view: @escaping (_ goOn: @escaping () -> Void) -> some View) {
        (self.id, self.offer) = (id, offer)
        self.view = { AnyView(view($0)) }
    }
}
