// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The two rows of an account that has an email: *Next* goes from one to the other, *Go* asks.
struct EmailAndPassword: View {
    @Binding var email: String
    @Binding var password: String
    var done: (() -> Void)? = nil
    @FocusState private var focus: Field?

    private enum Field { case email, password }

    var body: some View {
        TextField("Email", text: $email)
            .textContentType(.username)
            .keyboardType(.emailAddress)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .focused($focus, equals: .email)
            .submitLabel(.next)
            .onSubmit { focus = .password }
            // known already: only the password is asked again
            .onAppear { if !email.isEmpty { focus = .password } }
        SecureField("Password", text: $password)
            .textContentType(.password)
            .focused($focus, equals: .password)
            .submitLabel(done == nil ? .done : .go)
            .onSubmit { if let done { done() } else { focus = nil } }
    }
}
