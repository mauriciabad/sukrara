// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

extension AlertsDraft {
    /// `rules` for `control`, which has the question too (`asksFirst(_:at:)`).
    func rules(by control: AlertControl) -> Binding<AlertSettings> {
        Binding {
            self.rules
        } set: {
            self.change(to: $0, by: control)
        }
    }

    /// The same for a wheel, whose popover says when it is closed (`closeWheel`).
    func turned(by control: AlertControl) -> Binding<AlertSettings> {
        Binding {
            self.rules
        } set: {
            self.turn(to: $0, by: control)
        }
    }
}

extension View {
    /// What this control changes and makes a very low or no readings quieter is asked here first, out of the control itself.
    /// Its changes come through `AlertsDraft.rules(by:)` with the same `control`. `isHere`: of several that are the same
    /// control, the one that was touched.
    func asksFirst(_ draft: AlertsDraft, at control: AlertControl, isHere: Bool = true) -> some View {
        modifier(AsksFirst(draft: draft, control: control, isHere: isHere))
    }

    /// The page of `draft`: what couldn't be kept, and the question about a change whose control has none, so that no change
    /// waits for an answer nobody was asked for.
    func changesAlerts(_ draft: AlertsDraft) -> some View { modifier(ChangesAlerts(draft: draft)) }
}

private struct ChangesAlerts: ViewModifier {
    @Bindable var draft: AlertsDraft
    /// The pages of one draft lie over each other: the one that shows asks.
    @State private var isInSight = false

    func body(content: Content) -> some View {
        content
            .modifier(AsksFirst(draft: draft, control: nil, isHere: isInSight))
            .problemAlert($draft.problem)
            .onAppear { isInSight = true }
            .onDisappear { isInSight = false }
    }
}

private struct AsksFirst: ViewModifier {
    let draft: AlertsDraft
    let control: AlertControl?
    let isHere: Bool

    func body(content: Content) -> some View {
        let asked = draft.asked.flatMap { isHere && $0.by == control ? $0 : nil }
        content.confirmationDialog(
            Text(verbatim: asked.map { Words.title($0) } ?? ""),
            // closed any other way than by its button: nothing changes
            isPresented: Binding(get: { asked != nil }, set: { if !$0 { draft.cancel() } }),
            titleVisibility: .visible, presenting: asked
        ) { question in
            Button(role: .destructive) {
                draft.goOn(question)
            } label: {
                Text(verbatim: Words.button(question))
            }
            Button("Cancel", role: .cancel) { draft.cancel() }
        } message: { question in
            Text(verbatim: Words.text(question))
        }
    }
}
