// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The followers of the last phone come to this one: from iCloud Keychain, or with a recovery code. That phone stops reaching them,
/// so it is asked first; and whoever follows this iPhone now is told that it ends.
struct BringFollowersView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var code = ""
    @State private var password = ""
    @State private var work = PageWork()
    @State private var asked: BringWith?
    @State private var isAsking = false
    @State private var why: NotBrought?
    @State private var came: Int?

    var body: some View {
        if let facts = model.sharing {
            EveryMinute { now in
                Group {
                    if let came { done(came, facts) } else { page(facts, now) }
                }
            }
            .navigationTitle(Text(sharing: "Bring Followers Here"))
            .navigationBarTitleDisplayMode(.inline)
            .sensoryFeedback(.success, trigger: came) { $1 != nil }
            .ends(work)
            .onDisappear { if facts.telling != nil { model.cancelReplace() } }
        }
    }

    private func page(_ facts: SharingFacts, _ now: Date) -> some View {
        let lock = lock(facts, now)
        return List {
            if work.isRunning {
                Section {
                    if let telling = facts.telling {
                        TellingRow(telling: telling)
                    } else {
                        HStack(spacing: 12) {
                            ProgressView()
                            Text(sharing: "Looking for your followers…")
                        }
                    }
                }
            } else if let why {
                Section { Text(verbatim: Words.notBrought(why)).foregroundStyle(.low) }
            }
            if let lock { Section { Text(lock.reason) } }
            if !facts.backup.others.isEmpty {
                Section {
                    ForEach(facts.backup.others) { one in
                        Button {
                            ask(.cloud(one.id))
                        } label: {
                            PersonRow(
                                name: one.name ?? "", title: Words.title(one), line: Words.line(one, now: now))
                        }
                        .tint(.primary)
                        .greyedInList(lock)
                    }
                } header: {
                    Text(sharing: "Your iCloud Keychain")
                }
            }
            Section {
                SecureField(text: $code) { Text(sharing: "Recovery code") }
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                if RecoveryPassword.isNeeded(for: code) {
                    SecureField(text: $password) { Text("Password") }.submitLabel(.done)
                }
                Button {
                    ask(.code(code, password: password.isEmpty ? nil : password))
                } label: {
                    Text(sharing: "Bring Them Here")
                }
                .greyedInList(lock ?? needs)
            } header: {
                Text(sharing: "Recovery Code")
            } footer: {
                Text(
                    sharing:
                        "From Backup on your last phone. What an Android phone keeps in its password manager works too."
                )
            }
        }
        .confirmationDialog(
            Text(sharing: "Bring your followers to this iPhone?"), isPresented: $isAsking, titleVisibility: .visible,
            presenting: asked
        ) { with in
            Button {
                bring(with, facts)
            } label: {
                Text(sharing: "Bring Them Here")
            }
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text(verbatim: message(facts))
        }
    }

    private func message(_ facts: SharingFacts) -> String {
        let moves = String(
            localized: "The phone that shared with them until now stops reaching them.", table: "Sharing")
        return [moves, Words.replacing(facts)].compactMap(\.self).joined(separator: "\n\n")
    }

    /// What follows comes from this iPhone, so it needs glucose first.
    private func lock(_ facts: SharingFacts, _ now: Date) -> Greyed? {
        if let lock = facts.lock, lock != .unreadable { return Greyed(lock) {} }
        return .unless(
            model.hasNewReading(at: now),
            LocalizedStringResource("Needs a new reading of yours here first", table: "Sharing"))
    }

    private var needs: Greyed? {
        if code.isEmpty { return Greyed(reason: LocalizedStringResource("Paste the code", table: "Sharing")) }
        return .unless(
            !RecoveryPassword.isNeeded(for: code) || !password.isEmpty,
            LocalizedStringResource("Needs the code's password", table: "Sharing"))
    }

    private func ask(_ with: BringWith) {
        guard !work.isRunning else { return }
        (asked, isAsking) = (with, true)
    }

    private func bring(_ with: BringWith, _ facts: SharingFacts) {
        why = nil
        work.run {
            await model.bring(with, replaces: facts.state == .sharing)
        } then: {
            switch $0 {
            case .success(let count):
                (came, code, password) = (count, "", "")
            case .failure(let no): why = no
            }
        }
    }

    private func done(_ count: Int, _ facts: SharingFacts) -> some View {
        ContentUnavailableView {
            Label {
                Text(verbatim: Words.came(count))
            } icon: {
                Image(systemName: "checkmark.circle.fill").foregroundStyle(.good)
            }
        } description: {
            if !facts.followers.isEmpty {
                Text(verbatim: facts.followers.map { Words.name($0.name) }.formatted(.list(type: .and)))
                Text(sharing: "They get your glucose from this iPhone now, and don't have to do anything.")
            }
        } actions: {
            Button {
                dismiss()
            } label: {
                Text("Done").fontWeight(.semibold)
            }
            .mainButton()
        }
    }
}

/// Who followed once: only to know it. To see the glucose again each of them needs a new invite.
struct PastFollowersView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        EveryMinute { now in
            List {
                Section {
                    ForEach(model.sharing?.past ?? []) { one in
                        PersonRow(
                            name: one.name, picture: one.picture, title: Words.name(one.name),
                            line: Words.ended(one, now: now))
                    }
                } footer: {
                    Text(
                        sharing:
                            "They see nothing of yours any more. To share with one of them again, send a new invite.")
                }
            }
        }
        .navigationTitle(Text(sharing: "Past Followers"))
        .navigationBarTitleDisplayMode(.inline)
    }
}
