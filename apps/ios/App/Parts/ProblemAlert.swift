// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

extension View {
    /// Something asked for that wasn't done: iOS's alert, for it is unexpected.
    func problemAlert(_ problem: Binding<Problem?>) -> some View {
        alert(
            Text(verbatim: problem.wrappedValue.map(Words.title) ?? ""),
            isPresented: Binding(
                get: { problem.wrappedValue != nil }, set: { if !$0 { problem.wrappedValue = nil } }),
            presenting: problem.wrappedValue
        ) { _ in
            Button("OK") {}
        } message: {
            Text(verbatim: Words.text($0))
        }
    }
}
