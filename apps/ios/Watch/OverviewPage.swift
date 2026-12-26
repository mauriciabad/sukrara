// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The first page, always at now: *am I all right, and why*, or the number alone, as the person chose (`WatchOpensOn`).
struct OverviewPage: View {
    let card: WidgetSnapshot
    @Environment(WatchModel.self) private var model
    @Environment(\.isLuminanceReduced) private var isDimmed
    @Environment(\.redactionReasons) private var redaction

    var body: some View {
        TimelineView(.periodic(from: PageClock.began, by: isDimmed ? 60 : 5)) { time in
            // the watch draws a lowered wrist about once a minute: the value has its time then
            let data = isDimmed ? card.said(at: time.date) : card.data(at: time.date)
            VStack(alignment: .leading, spacing: 4) {
                if redaction.contains(.privacy) {
                    Text("Glucose hidden").font(.headline).foregroundStyle(.secondary)
                    Text("Raise your wrist").font(.footnote).foregroundStyle(.secondary)
                    Spacer()
                } else {
                    // without `openGraph` (`model.looksBack = true`): opened from here, `GraphPage` draws without an end, and why isn't
                    // known. It would empty the battery (#425)
                    FirstCard(opensOn: model.opensOn, card: card, data: data, isDimmed: isDimmed)
                    if !isDimmed, let note = note(time.date) {
                        Text(note).font(.footnote).foregroundStyle(.secondary).fixedSize(
                            horizontal: false, vertical: true)
                    }
                    if !isDimmed { WaitsHere(model: model, now: time.date) }
                }
                Foot(card: card)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .scenePadding(.horizontal)
            .containerBackground(for: .tabView) {
                FirstGround(
                    opensOn: model.opensOn, card: card, data: data,
                    isDimmed: isDimmed || redaction.contains(.privacy))
            }
        }
        // without a name the title's line is free
        .padding(.top, card.name == nil ? -18 : 0)
        .pageName(Text(verbatim: card.name ?? ""))
    }

    /// Why an old value isn't newer, when that is known.
    private func note(_ now: Date) -> LocalizedStringKey? {
        guard card.data.latest.map({ now.timeIntervalSince1970 - $0.t > 300 }) ?? true else { return nil }
        switch model.phone {
        case .fine: return nil
        case .away: return "Your iPhone isn't near"
        case .locked: return "Unlock your iPhone once"
        }
    }
}
