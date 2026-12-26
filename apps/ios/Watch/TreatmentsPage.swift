// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// What was logged in the last 24 hours, the newest first, with what waits on the watch. A tap opens an entry to change it; a swipe
/// to the left edits or deletes it.
struct TreatmentsPage: View {
    let card: WidgetSnapshot
    @Environment(WatchModel.self) private var model

    var body: some View {
        // what waits is said a few seconds later
        TimelineView(.periodic(from: PageClock.began, by: 10)) { time in
            let now = time.date.timeIntervalSince1970
            let late = WatchOutbox.pending(model.late(time.date))
            let marks = card.data.marks.filter { $0.t > now - 86_400 && $0.t <= now + 60 }.sorted { $0.t > $1.t }
            List {
                ForEach(marks, id: \.id) { mark in
                    if let entry = WatchAct.Entry(mark) {
                        Button {
                            model.sheet = .entry(mark.id)
                        } label: {
                            row(mark, now, late.contains(mark.id))
                        }
                        .swipeActions(edge: .trailing) {
                            Button("Delete", systemImage: "trash", role: .destructive) { delete(mark.id, entry) }
                            Button("Edit", systemImage: "pencil") { model.sheet = .entry(mark.id) }
                        }
                    } else {
                        row(mark, now, false)
                    }
                }
                if marks.isEmpty { Text("Nothing logged").foregroundStyle(.secondary) }
            }
        }
        .pageName(Text("Last 24 hours"))
        .containerBackground(.black, for: .tabView)
    }

    /// One that can't be changed here says why, on its page.
    private func delete(_ id: String, _ entry: WatchAct.Entry) {
        if model.lock(id) != nil { return model.sheet = .entry(id) }
        model.sheet = model.delete(id, entry).map(WatchSheet.after) ?? .notKept
    }

    private func row(_ mark: GraphMark, _ now: TimeInterval, _ isLate: Bool) -> some View {
        HStack(spacing: 10) {
            KindBadge(kind: mark.k)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: Self.name(mark)).lineLimit(3)
                Group {
                    Text(verbatim: GlucoseCard.spokenTime(mark.t, now: now))
                    if isLate { Text("Not saved on your iPhone yet") }
                }
                .font(.footnote).foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    /// "40g carbs", "3.5u rapid", a note's own words.
    static func name(_ mark: GraphMark) -> String {
        let amount = GlucoseCard.amount(mark) ?? ""
        return switch mark.k {
        case "carbs": String(localized: "\(amount) carbs")
        case "rapid": String(localized: "\(amount) rapid")
        case "long": String(localized: "\(amount) long-acting")
        default: mark.n.isEmpty ? String(localized: "Note") : mark.n
        }
    }
}
