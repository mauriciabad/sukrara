// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The first page's foot, the same under both cards: the bell, at one's own low 15g and 20g, and +. In watchOS's own bar at the bottom, so
/// here it takes no room. A lowered wrist has none.
struct Foot: View {
    let card: WidgetSnapshot
    @Environment(WatchModel.self) private var model
    @Environment(\.redactionReasons) private var redaction
    @Environment(\.isLuminanceReduced) private var isDimmed

    var body: some View {
        Color.clear.frame(height: 0).accessibilityHidden(true)
            .toolbar {
                if !isDimmed {
                    ToolbarItemGroup(placement: .bottomBar) {
                        BellButton(name: card.name)
                        Spacer()
                        // while the glucose is hidden they would tell of a low
                        if !redaction.contains(.privacy) {
                            LowCarbs(model: model, isLow: { card.data(at: $0).alerts.status == .needed(.low) }) {
                                if let sheet = model.oneTap($0) { model.sheet = sheet }
                            }
                        }
                        Button("Log", systemImage: "plus") { model.sheet = .log(nil) }.labelStyle(.iconOnly)
                            .tint(model.canLog ? .accentColor : .gray)
                            .opacity(model.canLog ? 1 : 0.5)
                            .accessibilityHint(model.canLog ? "" : "Says why you can't log here")
                    }
                }
            }
    }
}

/// Struck through while anything is muted; a dot while an answer hasn't reached the iPhone.
private struct BellButton: View {
    let name: String?
    @Environment(WatchModel.self) private var model

    var body: some View {
        TimelineView(.periodic(from: PageClock.began, by: 15)) { time in
            let isMuted = model.bell?.isAnyMuted(at: time.date.timeIntervalSince1970) ?? false
            Button {
                model.showsBell = true
            } label: {
                Image(systemName: isMuted ? "bell.slash.fill" : "bell.fill").contentTransition(.symbolEffect(.replace))
                    .overlay(alignment: .topTrailing) {
                        if !model.post.box.answers.isEmpty {
                            Circle().fill(.orange).frame(width: 7, height: 7).offset(x: 4, y: -3)
                        }
                    }
            }
            .accessibilityLabel("Alerts")
            .accessibilityValue(Text(isMuted ? "Muted" : "On"))
        }
    }
}

/// *15g* and *20g* log at once; then *Undo* stands in their place until the carbs work.
struct LowCarbs: View {
    let model: WatchModel
    /// The card asks for carbs at that time.
    let isLow: (Date) -> Bool
    /// Under an alert they have the whole width, and only ask.
    var isInAlert = false
    let log: (Double) -> Void

    var body: some View {
        TimelineView(.periodic(from: PageClock.began, by: 5)) { time in
            switch model.oneTapOffer(isLow: isLow(time.date), at: time.date, inAlert: isInAlert) {
            case .none: EmptyView()
            case .amounts:
                HStack(spacing: isInAlert ? 8 : 4) {
                    ForEach(WatchOneTap.amounts, id: \.self) { grams in
                        capsule {
                            log(grams)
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
                .padding(.horizontal, 6)
                .frame(
                    minWidth: 38, maxWidth: isInAlert ? .infinity : nil, minHeight: isInAlert ? 40 : 34
                )
                .foregroundStyle(WatchWords.colour(.carbs))
                .background(WatchWords.colour(.carbs).opacity(0.25), in: .capsule)
        }
        .buttonStyle(.plain)
        // the foot has one height, and four buttons beside each other on the smallest watch
        .dynamicTypeSize(...(isInAlert ? DynamicTypeSize.accessibility5 : .large))
    }
}

/// What the person has to know about something that was pressed here, over the foot: it isn't saved, or not on the iPhone yet.
struct WaitsHere: View {
    let model: WatchModel
    let now: Date

    var body: some View {
        if model.post.box.hasUnread {
            Button {
                model.sheet = .unread
            } label: {
                Label("Look at your log", systemImage: "exclamationmark.triangle.fill").font(
                    .footnote.weight(.semibold)
                )
                .foregroundStyle(.yellow)
            }
            .buttonStyle(.plain)
        } else if let trouble = model.post.box.logTroubles.first {
            Button {
                model.sheet = .trouble(trouble.id)
            } label: {
                Label(Self.words(trouble.act.what), systemImage: "exclamationmark.triangle.fill").font(
                    .footnote.weight(.semibold)
                )
                .foregroundStyle(.yellow).lineLimit(2).multilineTextAlignment(.leading)
            }
            .buttonStyle(.plain)
        } else if !model.late(now).isEmpty {
            Label("Not saved on your iPhone yet", systemImage: "applewatch").font(.footnote).foregroundStyle(.secondary)
                .lineLimit(2)
        }
    }

    static func words(_ what: WatchAct.What) -> String {
        switch what {
        case .log(let entry, _): String(localized: "Not saved: \(WatchWords.amount(entry.k, entry.a))")
        case .edit: String(localized: "Not changed")
        case .delete: String(localized: "Not deleted")
        case .undo: String(localized: "Not undone")
        case .mute, .unmute, .repeatLess, .repeatAsUsual, .heard: String(localized: "Not changed")
        }
    }
}
