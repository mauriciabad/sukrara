// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Her infusion sets as picture cards, one chosen (Android's `SetCards`): they share the width, or scroll once there are
/// more than fit. A click on the chosen one is told too, so what opened them can fold. `add`: the + after them; nil
/// where her list isn't (a Mac that follows someone).
struct SetCards: View {
    let sets: [MySet]
    let chosen: String?
    let choose: (String) -> Void
    var add: (() -> Void)?

    private static let least: CGFloat = 92

    var body: some View {
        HStack(spacing: 8) {
            ViewThatFits(in: .horizontal) {
                row
                ScrollViewReader { reader in
                    ScrollView(.horizontal) { row }
                        .scrollIndicators(.never)
                        .onAppear { reader.scrollTo(chosen, anchor: .trailing) }
                }
            }
            if let add {
                Button(action: add) { Image(systemName: "plus") }
                    .buttonBorderShape(.circle)
                    .controlSize(.large)
                    .help(L10n.t("Add a Set…"))
                    .accessibilityLabel(L10n.t("Add a Set…"))
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(L10n.t("Infusion set"))
    }

    private var row: some View {
        HStack(spacing: 8) {
            ForEach(sets) { card($0).id($0.id) }
        }
        // the chosen card's outline stands on its edge
        .padding(1)
    }

    private func card(_ set: MySet) -> some View {
        let on = set.id == chosen
        return Button {
            choose(set.id)
        } label: {
            VStack(spacing: 2) {
                SetPicture(id: set.id, mine: sets, size: 48)
                Text(SetTypeLook.name(set.id, mine: sets)).font(.callout.weight(.medium)).lineLimit(1)
                Text(SetTypeLook.days(set.days)).font(.caption).foregroundStyle(.secondary)
            }
            .padding(8)
            .frame(minWidth: Self.least, maxWidth: .infinity)
            .background(
                on ? AnyShapeStyle(.tint.opacity(0.15)) : AnyShapeStyle(.background.secondary),
                in: .rect(cornerRadius: 8)
            )
            .overlay {
                RoundedRectangle(cornerRadius: 8)
                    .strokeBorder(on ? AnyShapeStyle(.tint) : AnyShapeStyle(.separator), lineWidth: on ? 2 : 1)
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// The set `id`'s drawing; one nobody can name here has the card's own mark.
struct SetPicture: View {
    let id: String?
    let mine: [MySet]
    let size: CGFloat
    var pod = false

    var body: some View {
        Group {
            if let image = SetTypeLook.picture(id, mine: mine) {
                Image(nsImage: image).resizable().scaledToFit()
            } else {
                KindBadge(kind: .site, size: size * 0.75, pod: pod)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
