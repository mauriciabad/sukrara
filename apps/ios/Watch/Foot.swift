// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

extension View {
    /// The foot of a first page: the bell, at one's own low 15g and 20g, and +. One for every page the app can open on.
    func foot(_ card: WidgetSnapshot, isShown: Bool = true) -> some View {
        modifier(Foot(card: card, isShown: isShown))
    }
}

private struct Foot: ViewModifier {
    let card: WidgetSnapshot
    let isShown: Bool
    @Environment(WatchModel.self) private var model

    func body(content: Content) -> some View {
        content.toolbar {
            if isShown {
                ToolbarItemGroup(placement: .bottomBar) {
                    BellButton(name: card.name)
                    if let whose = model.lowOfOnesOwn {
                        QuickGrams(whose: whose, isWide: false, model: model)
                    } else {
                        Spacer()
                    }
                    if let openForm = model.openForm {
                        Button("Log", systemImage: "plus") { openForm(nil) }.labelStyle(.iconOnly).tint(.accentColor)
                    }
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
        TimelineView(.periodic(from: .now, by: 15)) { time in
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

/// Carbs in one tap, at one's own low only. The alert goes on until the glucose is back, or as long as the iPhone's settings say.
struct QuickGrams: View {
    let whose: String
    /// Under an alert they have the whole width.
    let isWide: Bool
    let model: WatchModel

    var body: some View {
        if let logCarbs = model.logCarbs {
            HStack(spacing: isWide ? 8 : 4) {
                ForEach([15, 20], id: \.self) { grams in
                    Button {
                        logCarbs(Double(grams), whose)
                    } label: {
                        Text("\(grams)g").fontWeight(.semibold).frame(maxWidth: isWide ? .infinity : nil)
                    }
                    .tint(.orange)
                    .accessibilityLabel("Log \(grams) grams of carbs")
                }
            }
        }
    }
}
