// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit

/// Shake and three fingers to the left undo the last change too. Once for home and every page it pushes: registered by
/// each page, one shake would undo twice.
struct ShakeToUndo: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.undoManager) private var undoManager
    @State private var problem: Problem?

    func body(content: Content) -> some View {
        content
            .background { UndoListener(change: model.lastChange?.id) }
            .onChange(of: model.lastChange, initial: true) { _, last in
                guard let undoManager else { return }
                undoManager.removeAllActions(withTarget: model)
                guard let last else { return }
                let problem = $problem
                undoManager.registerUndo(withTarget: model) { model in
                    Task { problem.wrappedValue = await model.undo(last) }
                }
                undoManager.setActionName(Words.undoName(last))
            }
            .problemAlert($problem)
    }
}

/// iOS asks *Undo …?* after a shake only when something in the window listens: outside a text field nothing does, so this
/// view does while there is a change to take back.
private struct UndoListener: UIViewRepresentable {
    let change: LogChange.ID?

    func makeUIView(context: Context) -> Listener { Listener() }
    func updateUIView(_ view: Listener, context: Context) { view.change = change }

    final class Listener: UIView {
        var change: LogChange.ID? {
            didSet {
                guard change != oldValue else { return }
                if change == nil { resignFirstResponder() } else { becomeFirstResponder() }
            }
        }

        override var canBecomeFirstResponder: Bool { change != nil }
        /// Without one of its own, a menu opened meanwhile would bring the keyboard with it.
        override var inputView: UIView? { noKeyboard }
        private let noKeyboard = UIView()

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window != nil, change != nil { becomeFirstResponder() }
        }
    }
}
