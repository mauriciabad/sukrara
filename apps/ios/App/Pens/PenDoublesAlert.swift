// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

extension View {
    /// Nothing is saved before the answer: *Cancel* goes back to the form as it was. `log`: with the doses that were asked about.
    func asksAboutPens(_ doubles: Binding<PenDoubles?>, log: @escaping ([Treatment]) -> Void) -> some View {
        alert(
            Text(
                doubles.wrappedValue?.isMore == true
                    ? .pens("Another Dose Was Just Logged") : .pens("Already Logged by Your Pen?")),
            isPresented: Binding {
                doubles.wrappedValue != nil
            } set: {
                if !$0 { doubles.wrappedValue = nil }
            },
            presenting: doubles.wrappedValue
        ) { asked in
            Button(.pens("Log Anyway")) { log(asked.doses) }
            Button("Cancel", role: .cancel) {}
        } message: { asked in
            Text(
                verbatim: asked.doses.map { "\(Words.treatment($0)), \(Words.time($0.t))" }.joined(separator: "\n")
                    + "\n" + String(localized: .pens("Log what you typed too?")))
        }
    }
}
