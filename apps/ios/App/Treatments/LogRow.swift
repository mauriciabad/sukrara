// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// One entry of the log: its mark, what and when, the glucose then. Swipe or touch and hold: *Edit*, *Delete*.
struct LogRow: View {
    let entry: Treatment
    let now: Date
    /// Home says how long ago; the log's days say only the time.
    let showsAge: Bool
    let edit: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var size
    @State private var problem: Problem?

    var body: some View {
        let why = Greyed(model.lock(entry))
        let layout =
            size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 12))
        layout {
            KindMark(kind: entry.k).frame(width: 26)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: words)
                if entry.k != .note, !entry.n.isEmpty {
                    Text(verbatim: entry.n).font(.subheadline).foregroundStyle(.secondary)
                }
                if entry.fromPen { Text(PenWords.from(entry)).font(.subheadline).foregroundStyle(.secondary) }
                Text(verbatim: showsAge ? Words.timeAndAge(entry.t, now: now) : Words.time(entry.t))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .accessibilityLabel(Text(verbatim: Words.spokenTimeAndAge(entry.t, now: now)))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            if let reading = model.reading(at: entry) {
                GlucoseThen(reading: reading, unit: model.look.unit, arrows: model.look.config.drawnArrows)
            }
        }
        .accessibilityElement(children: .combine)
        .swipeActions(edge: .trailing) {
            // touched and held, it says why there are none
            if why == nil {
                Button("Delete", systemImage: "trash", role: .destructive, action: delete)
                Button("Edit", systemImage: "pencil", action: edit).tint(.gray)
            }
        }
        .contextMenu {
            GreyedItems(why: why) {
                Button("Edit", systemImage: "pencil", action: edit)
                Button("Delete", systemImage: "trash", role: .destructive, action: delete)
            }
        }
        .problemAlert($problem)
    }

    /// A set change names its set; a bolus of the pump is said as the pump says it.
    private var words: String {
        if entry.k == .site { return PumpText.change(entry, mine: model.pumpCare?.sets ?? []) }
        return PumpText.bolus(entry, in: model.pump) ?? Words.treatment(entry)
    }

    /// No question first: *Undo* follows.
    private func delete() {
        Task { problem = await model.delete(entry) }
    }
}
