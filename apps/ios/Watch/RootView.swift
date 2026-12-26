// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The three pages, or why there is nothing on them yet.
struct RootView: View {
    @Environment(WatchModel.self) private var model

    var body: some View {
        let _ = Self._logChanges()
        @Bindable var model = model
        NavigationStack {
            switch model.read {
            case .message(let m):
                if let card = model.card {
                    TabView(selection: $model.page) {
                        OverviewPage(card: card).asPictured().tag(WatchPage.overview)
                        ReportPage(report: m.report, card: card).asPictured().tag(WatchPage.report)
                        TreatmentsPage(card: card).asPictured().tag(WatchPage.treatments)
                    }
                    .tabViewStyle(.verticalPage)
                    .navigationDestination(isPresented: $model.looksBack) {
                        if TryCrown.without == "page" {
                            Text(verbatim: "pushed")
                        } else {
                            GraphPage(card: card).asPictured()
                        }
                    }
                    .navigationDestination(isPresented: $model.showsBell) { BellPage(name: card.name).asPictured() }
                } else {
                    NothingYet(
                        symbol: "drop", title: "No glucose yet",
                        text: "Choose where your glucose comes from in Sukrara on your iPhone")
                }
            case .other(let version):
                NothingYet(
                    symbol: "arrow.down.circle",
                    title: version > WatchMessage.version
                        ? "Update Sukrara on your watch" : "Update Sukrara on your iPhone",
                    text: "They need the same version to talk to each other")
            case .unreadable, nil:
                switch model.phone {
                case .locked:
                    NothingYet(
                        symbol: "lock.iphone", title: "Unlock your iPhone once",
                        text: "It was restarted, and Sukrara can't run before")
                case .away, .fine:
                    NothingYet(
                        symbol: "iphone.slash", title: "Waiting for your iPhone",
                        text: "Sukrara on your iPhone sends your glucose here")
                }
            }
        }
        .sheet(item: $model.sheet) { sheet in
            Group {
                switch sheet {
                case .lengths(let side): MuteLengths(side: side).asPictured()
                case .answer(let id, let what): AnswerPage(id: id, what: what).asPictured()
                default: LogSheet(sheet: sheet).asPictured()
                }
            }
            // the page under it would shine through its buttons
            .presentationBackground(.black)
        }
        .onOpenURL { url in
            model.showsBell = false
            model.looksBack = false
            model.page = .overview
            // without a word from the iPhone the page says what it waits for
            model.sheet =
                url.absoluteString == SukraraIDs.Link.newTreatment && model.message != nil ? .log(nil) : nil
        }
    }
}

private struct NothingYet: View {
    let symbol: String
    let title: LocalizedStringKey
    let text: LocalizedStringKey

    var body: some View {
        ScrollView {
            VStack(spacing: 6) {
                Image(systemName: symbol).font(.system(size: 34)).foregroundStyle(Color("Bright")).accessibilityHidden(
                    true
                )
                .padding(.bottom, 4)
                Text(title).font(.headline)
                Text(text).font(.footnote).foregroundStyle(.secondary)
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .scenePadding(.horizontal)
            .accessibilityElement(children: .combine)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .asPictured()
    }
}

extension View {
    /// How a debug build's picture is asked for (`-dim`, `-text`); in a release build nothing.
    func asPictured() -> some View {
        #if DEBUG
            modifier(DebugLook())
        #else
            self
        #endif
    }

    /// The page's name in white: the accent colour, which is made for buttons, is too dark to read on black.
    func pageName(_ name: Text) -> some View {
        navigationTitle { name.foregroundStyle(.white) }.navigationBarTitleDisplayMode(.inline)
    }
}

/// When the pages' clocks began. The same each time they are drawn: a schedule that begins anew at each drawing is a new one,
/// which asks for the next drawing.
enum PageClock { static let began = Date.now }
