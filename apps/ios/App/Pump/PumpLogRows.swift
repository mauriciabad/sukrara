// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// What the pump added by itself, or can't confirm: nobody can change it here.
struct PumpAddedRow: View {
    let row: PumpLogRow
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout =
            size.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 12))
        layout {
            Image("dia-pump").resizable().scaledToFit().frame(width: 20, height: 20).frame(width: 26)
                .foregroundStyle(.secondary).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                switch row {
                case .entry: EmptyView()
                case .pile(let pile):
                    Text(.pump("\(Words.units(pile.units))u, not confirmed by the pump"))
                    Text(verbatim: PumpText.time(pile.t)).font(.subheadline).foregroundStyle(.secondary)
                case .run(let run):
                    Text(verbatim: PumpText.run(run))
                    Text(
                        verbatim: run.from == run.to
                            ? PumpText.time(run.to) : "\(PumpText.time(run.from))–\(PumpText.time(run.to))"
                    )
                    .font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}
