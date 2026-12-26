// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WatchKit

/// The first page's foot: carbs in one tap at one's own low, and +. The bell has the other corner.
struct OverviewFoot: ToolbarContent {
    let card: WidgetSnapshot
    let model: WatchModel

    var body: some ToolbarContent {
        ToolbarItemGroup(placement: .bottomBar) {
            Spacer()
            LowCarbs(card: card, model: model)
            Button("Log", systemImage: "plus") { model.sheet = .log(nil) }
                .tint(model.canLog ? .accentColor : .gray)
                .opacity(model.canLog ? 1 : 0.5)
                .accessibilityHint(model.canLog ? "" : "Says why you can't log here")
        }
    }
}

/// *15g* and *20g* log at once; then *Undo* stands in their place until the carbs work.
private struct LowCarbs: View {
    let card: WidgetSnapshot
    let model: WatchModel

    var body: some View {
        TimelineView(.periodic(from: .now, by: 5)) { time in
            switch model.oneTapOffer(card, at: time.date) {
            case .none: EmptyView()
            case .amounts:
                HStack(spacing: 4) {
                    ForEach(WatchOneTap.amounts, id: \.self) { grams in
                        capsule {
                            model.oneTap(grams)
                        } label: {
                            Text(verbatim: WatchWords.amount(.carbs, grams))
                        }
                        .accessibilityLabel("Log \(WatchWords.whole(.init(k: .carbs, a: grams, t: 0)))")
                    }
                }
            case .undo(let last):
                capsule {
                    model.undoOneTap(last)
                } label: {
                    Label("Undo \(WatchWords.amount(.carbs, last.a))", systemImage: "arrow.uturn.backward")
                }
            }
        }
    }

    private func capsule(_ action: @escaping () -> Void, @ViewBuilder label: () -> some View) -> some View {
        Button(action: action) {
            label().font(.body.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7).fixedSize()
                .padding(.horizontal, 8).frame(minWidth: 40, minHeight: 40)
                .foregroundStyle(WatchWords.colour(.carbs))
                .background(WatchWords.colour(.carbs).opacity(0.25), in: .capsule)
        }
        .buttonStyle(.plain)
    }
}

/// What the person has to know about something that was pressed here, over the foot: it isn't saved, or not on the iPhone yet.
struct WaitsHere: View {
    let model: WatchModel

    var body: some View {
        if let trouble = model.post.box.troubles.first {
            Button {
                model.sheet = .trouble(trouble.id)
            } label: {
                Label(Self.words(trouble.act.what), systemImage: "exclamationmark.triangle.fill").font(
                    .footnote.weight(.semibold)
                )
                .foregroundStyle(.yellow).lineLimit(2).multilineTextAlignment(.leading)
            }
            .buttonStyle(.plain)
        } else if model.phone != .fine, !model.post.box.waiting.isEmpty {
            Label("Not on your iPhone yet", systemImage: "applewatch").font(.footnote).foregroundStyle(.secondary)
                .lineLimit(2)
        }
    }

    static func words(_ what: WatchAct.What) -> String {
        switch what {
        case .log(let entry, _): String(localized: "Not saved: \(WatchWords.amount(entry.k, entry.a))")
        case .edit: String(localized: "Not changed")
        case .delete: String(localized: "Not deleted")
        case .undo: String(localized: "Not undone")
        }
    }
}
