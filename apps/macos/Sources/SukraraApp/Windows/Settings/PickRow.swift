// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SwiftUI

/// One thing to pick in a list that acts on click (a pump, a source; Android's `PickRow`): its picture, its name with a tag
/// (*Recommended*), what it brings; the one in use says so with a check. Greyed, the reason is on the row or (`says`
/// false) under the group's title. VoiceOver: a button with its state; a trackpad tap confirms; Space presses.
struct PickRow<Picture: View>: View {
    let title: String
    var detail: String? = nil
    var tag: String? = nil
    var inUse = false
    var greyed: Greyed? = nil
    var says = true
    let pick: () -> Void
    @ViewBuilder var picture: () -> Picture
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button {
            NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .now)
            pick()
        } label: {
            HStack(spacing: 10) {
                picture()
                    .frame(width: 34, height: 34)
                    .opacity(greyed == nil ? 1 : 0.45)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text(title)
                            if let tag { RecommendedMark(text: tag) }
                        }
                        if let detail { Text(detail).font(.callout).foregroundStyle(.secondary) }
                    }
                    .opacity(greyed == nil ? 1 : 0.45)
                    if says, let greyed { Text(greyed.reason).font(.callout).foregroundStyle(.secondary) }
                }
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                if inUse {
                    Label(L10n.t("In use"), systemImage: "checkmark")
                        .font(.callout)
                        .transition(reduceMotion ? .opacity : .scale(scale: 0.4).combined(with: .opacity))
                }
            }
            .frame(minHeight: 34)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .animation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.35), value: inUse)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(inUse ? [.isButton, .isSelected] : .isButton)
        .greyed(greyed)
    }
}

/// A pump, a set or a sensor by its own drawing.
struct DrawnPicture: View {
    let image: NSImage?
    var side: CGFloat = 34
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    var body: some View {
        ZStack {
            if let image { Image(nsImage: image).resizable().interpolation(.high).scaledToFit() }
        }
        .frame(width: side * scale, height: side * scale)
        .accessibilityHidden(true)
    }
}

/// A row that leads to a list to choose from: what is chosen there, one line about it, and the button that opens it. The
/// same on every page that needs a pump (`ChoosePumpSection`) and on Settings › Source.
struct ChooserRow<Trailing: View>: View {
    let title: String
    let detail: String
    let button: String
    var greyed: Greyed? = nil
    let open: () -> Void
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 10) {
            RowLabel(title, detail, reason: greyed?.reason, dimmed: greyed != nil)
            Spacer(minLength: 8)
            trailing()
            Button(button, action: open).greyed(greyed)
        }
        .accessibilityElement(children: .contain)
    }
}

extension ChooserRow where Trailing == EmptyView {
    init(title: String, detail: String, button: String, greyed: Greyed? = nil, open: @escaping () -> Void) {
        self.init(title: title, detail: detail, button: button, greyed: greyed, open: open) { EmptyView() }
    }
}
