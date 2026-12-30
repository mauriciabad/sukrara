// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// Settings › Backup: what a new phone needs so that your followers come along, and the way to bring them to this one.
struct BackupView: View {
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?
    @State private var work = PageWork()
    @State private var makesCode = false
    @State private var isStartingAnew = false

    var body: some View {
        if let facts = model.sharing {
            EveryMinute { now in
                List {
                    inCloud(facts)
                    code(facts, now)
                    Section {
                        LabeledContent {
                            Text(verbatim: Words.list(facts.backup.list, now: now))
                        } label: {
                            Text(.sharing("List of Followers"))
                        }
                    } footer: {
                        Text(
                            .sharing(
                                "The relays keep it encrypted, for your next phone. Without iCloud Keychain or a recovery code nobody can read it, not even you."
                            ))
                    }
                    Section {
                        NavigationLink(value: SharingView.Page.bring) { Text(.sharing("Bring Followers Here")) }
                    } footer: {
                        Text(.sharing("From your last phone, also an Android one."))
                    }
                    if facts.state == .sharing { anew(facts) }
                }
            }
            .navigationTitle("Backup")
            .navigationBarTitleDisplayMode(.inline)
            .sharingPages()
            .sheet(isPresented: $makesCode) { RecoveryCodeSheet() }
            .problemAlert($problem)
            .ends(work)
        }
    }

    private func inCloud(_ facts: SharingFacts) -> some View {
        Section {
            AskedToggle(isOn: facts.backup.isInCloud, problem: $problem) {
                await model.set(inCloud: $0)
            } label: {
                Text(.sharing("iCloud Keychain"))
            }
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                if facts.backup.cloudFailed {
                    Text(.sharing("iPhone didn't let Sukrara keep it there. Turn this off and on again."))
                        .foregroundStyle(.low)
                }
                Text(
                    .sharing(
                        "A new iPhone of yours can then bring your followers along with one tap. Nobody but you can read it, not even Apple. It needs Passwords & Keychain on in your iCloud settings."
                    ))
            }
        }
    }

    private func code(_ facts: SharingFacts, _ now: Date) -> some View {
        Section {
            Button {
                makesCode = true
            } label: {
                LabeledContent {
                    if let kept = Words.code(facts.backup.codeKept, now: now) { Text(verbatim: kept) }
                } label: {
                    Text(.sharing("Make a Recovery Code"))
                }
            }
            .greyedInList(needsIdentity(facts))
        } footer: {
            Text(
                .sharing(
                    "A text protected by a password of yours, to keep somewhere safe. An Android phone takes it too."))
        }
    }

    private func needsIdentity(_ facts: SharingFacts) -> Greyed? {
        switch facts.state {
        case .never:
            Greyed(reason: LocalizedStringResource.sharing("Needs somebody you invited"))
        case .sharing, .notYours, .elsewhere: nil
        case .starting, .unreadable, .older: Greyed(facts.lock) {}
        }
    }

    private func anew(_ facts: SharingFacts) -> some View {
        Section {
            if let telling = facts.telling {
                TellingRow(telling: telling)
            } else {
                Button(role: .destructive) {
                    isStartingAnew = true
                } label: {
                    Text(.sharing("New Sharing Identity"))
                }
                .confirmationDialog(
                    Text(.sharing("Start with a new sharing identity?")), isPresented: $isStartingAnew,
                    titleVisibility: .visible
                ) {
                    Button(role: .destructive) {
                        work.run {
                            await model.startSharingAnew()
                        } then: {
                            problem = $0
                        }
                    } label: {
                        Text(.sharing("Start Anew"))
                    }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(verbatim: Words.replacing(facts) ?? "")
                }
            }
        } footer: {
            Text(.sharing("If somebody else may have your recovery code and its password."))
        }
    }
}

/// How many heard that it ends, and the way to keep everything as it was.
struct TellingRow: View {
    let telling: TellingFollowers
    @Environment(AppModel.self) private var model

    var body: some View {
        HStack(spacing: 12) {
            ProgressView()
            Text(verbatim: Words.telling(telling)).frame(maxWidth: .infinity, alignment: .leading)
            Button("Cancel") { model.cancelReplace() }.buttonStyle(.borderless)
        }
    }
}

/// A password, then the code that works only with it. Neither stays here: the code is copied, or it is no backup.
struct RecoveryCodeSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var password = ""
    @State private var isShown = false
    @State private var code: String?
    @State private var hasFailed = false
    @State private var isCopied = false
    @State private var work = PageWork()
    @FocusState private var isTyping: Bool

    var body: some View {
        NavigationStack {
            Form {
                if let code { made(code) } else { form }
            }
            .navigationTitle(Text(.sharing("Recovery Code")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .close) { dismiss() } }
            }
            .safeAreaBar(edge: .bottom) {
                Group {
                    if let code {
                        Button {
                            copy(code)
                        } label: {
                            MainLabel(title: "Copy", table: "Sharing")
                        }
                        .mainButton()
                    } else {
                        Button(action: make) {
                            MainLabel(title: "Make Code", table: "Sharing", isWorking: work.isRunning)
                        }
                        .mainButton()
                        .greyed(
                            .unless(
                                RecoveryPassword.isEnough(password),
                                LocalizedStringResource.sharing("Needs 12 characters or more")))
                    }
                }
                .padding(.horizontal, 28)
                .padding(.bottom, 8)
            }
            .ends(work)
        }
        .sensoryFeedback(.success, trigger: isCopied) { $1 }
    }

    private var form: some View {
        Section {
            // a secure field: no other maker's keyboard gets it. Shown on request, for with a slip in it the code would open nothing
            HStack {
                Group {
                    if isShown {
                        TextField(text: $password) { Text("Password") }
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    } else {
                        SecureField(text: $password) { Text("Password") }
                    }
                }
                .textContentType(.newPassword)
                .submitLabel(.done)
                .focused($isTyping)
                .onSubmit { if RecoveryPassword.isEnough(password) { make() } }
                .onAppear { isTyping = true }
                Button {
                    isShown.toggle()
                    // another field, with the keyboard still up
                    isTyping = true
                } label: {
                    Image(systemName: isShown ? "eye.slash" : "eye")
                        .foregroundStyle(.secondary)
                        .frame(minWidth: 44, minHeight: 32)
                        .contentShape(.rect)
                }
                .buttonStyle(.borderless)
                .accessibilityLabel(Text(isShown ? .sharing("Hide Password") : .sharing("Show Password")))
            }
        } header: {
            Text(.sharing("Choose a Password"))
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                if hasFailed { Text(.sharing("The code couldn't be made. Try again.")).foregroundStyle(.low) }
                Text(.sharing("12 characters or more. The code works only with it, and Sukrara doesn't keep it."))
            }
        }
    }

    private func made(_ code: String) -> some View {
        Section {
            Text(verbatim: code)
                .font(.footnote.monospaced())
                .privacySensitive()
                .accessibilityLabel(Text(.sharing("Recovery Code")))
        } footer: {
            Text(
                .sharing(
                    "Paste it now where you keep important things, away from its password. Whoever has both can share as you."
                ))
        }
    }

    private func make() {
        isTyping = false
        work.run {
            await model.recoveryCode(password: password)
        } then: {
            (code, hasFailed) = ($0, $0 == nil)
            if $0 != nil { password = "" }
        }
    }

    /// Ten minutes in the clipboard, which the person's other devices share.
    private func copy(_ code: String) {
        UIPasteboard.general.setItems(
            [[UTType.plainText.identifier: code]], options: [.expirationDate: Date.now.addingTimeInterval(600)])
        isCopied = true
        Task {
            await model.codeIsKept()
            dismiss()
        }
    }
}
