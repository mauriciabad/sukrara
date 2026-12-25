// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

extension View {
    /// What this control changed and could leave a very low unheard is asked here first, out of the control itself; `isMine`:
    /// the questions that are about it.
    func asksFirst(_ draft: AlertsDraft, about isMine: @escaping (Quieter) -> Bool) -> some View {
        let asked = draft.asked.flatMap { isMine($0.what) ? $0 : nil }
        return confirmationDialog(
            Text(verbatim: asked.map { Words.title($0.what) } ?? ""),
            // closed any other way than by its button: nothing changes
            isPresented: Binding(get: { asked != nil }, set: { if !$0 { draft.cancel() } }),
            titleVisibility: .visible, presenting: asked
        ) { question in
            Button(role: .destructive) {
                draft.goOn(question)
            } label: {
                Text(verbatim: Words.button(question.what))
            }
            Button("Cancel", role: .cancel) { draft.cancel() }
        } message: { question in
            Text(verbatim: Words.text(question.what, draft.rules))
        }
    }
}
