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
        @Bindable var model = model
        NavigationStack {
            switch model.read {
            case .message(let m):
                if let card = model.card {
                    TabView(selection: $model.page) {
                        OverviewPage(card: card).tag(WatchPage.overview)
                        ReportPage(report: m.report, card: card).tag(WatchPage.report)
                        TreatmentsPage(card: card).tag(WatchPage.treatments)
                    }
                    .tabViewStyle(.verticalPage)
                    .navigationDestination(isPresented: $model.looksBack) { GraphPage(card: card) }
                    .navigationDestination(isPresented: $model.showsBell) { BellPage(name: card.name) }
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
            switch sheet {
            case .lengths(let side): MuteLengths(side: side)
            case .answer(let id, let what): AnswerPage(id: id, what: what)
            }
        }
        .onOpenURL { url in
            model.showsBell = false
            model.looksBack = false
            model.page = url.absoluteString == WatchPage.treatmentsLink ? .treatments : .overview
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
                Image(systemName: symbol).font(.system(size: 34)).foregroundStyle(.tint).accessibilityHidden(true)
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
    }
}
