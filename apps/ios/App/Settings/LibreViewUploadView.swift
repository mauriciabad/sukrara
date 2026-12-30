// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Settings › Share with Apps › LibreView: whether the glucose, insulin, carbs and notes go up, what keeps them, and the ways to begin
/// and to end it. Turned on without an account it asks for one first.
struct LibreViewUploadView: View {
    @Environment(AppModel.self) private var model
    @State private var signsIn = false
    @State private var source: ChangeSourceFlow.Start?
    @State private var problem: Problem?
    @State private var work = PageWork()
    /// What the page waits for: its button turns.
    @State private var asked: Question?
    @State private var asks: Question?
    /// Another one = something was done.
    @State private var done = 0

    private enum Question { case takeOver, earlier, sendAgain, signOut }

    var body: some View {
        EveryMinute { now in
            List {
                if let facts = model.libreView {
                    if let need = facts.need { needed(need, facts.beside) }
                    if let from = facts.offer { earlier(from, now) }
                    theSwitch(facts, now)
                    choice(facts)
                        .greyed(why(facts.lock(model.source)))
                    if let email = facts.email { account(facts, email) }
                }
            }
        }
        .navigationTitle(Text(verbatim: "LibreView"))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $signsIn) { LibreViewSignInSheet(email: model.libreView?.email ?? "") }
        .sheet(item: $source) { ChangeSourceFlow(start: $0) }
        .problemAlert($problem)
        .sensoryFeedback(.success, trigger: done)
        .ends(work)
    }

    // MARK: What only the person can put right

    private func needed(_ need: UploadNeed, _ beside: String?) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: Words.title(need, beside: beside)).font(.headline)
                Text(verbatim: Words.text(need, beside: beside))
            }
            .accessibilityElement(children: .combine)
            switch need {
            case .signIn, .signInAgain:
                Button(need == .signIn ? "Sign In" : "Sign In Again") { signsIn = true }
            case .takeOver:
                button(String(localized: "Take Over"), .takeOver)
                    .confirmationDialog(
                        "Upload from this iPhone?", isPresented: isAsking(.takeOver), titleVisibility: .visible
                    ) {
                        Button("Take Over") { ask(.takeOver) { await model.takeOverUpload() } }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text(verbatim: Words.takesOver(beside: beside))
                    }
            case .sendAgain:
                button(String(localized: .sending("Send Again")), .sendAgain)
                    .confirmationDialog(
                        Text(.sending("Send to LibreView again?")), isPresented: isAsking(.sendAgain),
                        titleVisibility: .visible
                    ) {
                        Button(.sending("Send Again")) { ask(.sendAgain) { await model.sendAgain() } }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text(
                            .sending(
                                "Only once you are signed in to the Libre app again. If it stops another time, Sukrara stops too."
                            ))
                    }
            }
        }
    }

    // MARK: On and off

    private func theSwitch(_ facts: LibreViewFacts, _ now: Date) -> some View {
        Section {
            AskedToggle(isOn: facts.isOn || signsIn, problem: $problem) { isOn in
                if isOn, facts.email == nil {
                    signsIn = true
                    return nil
                }
                return await model.set(uploading: isOn)
            } label: {
                Text("Upload to LibreView")
                if facts.isOn { Text(verbatim: Words.underSwitch(facts, now: now)) }
            }
            // off it can always be turned
            .greyed(facts.isOn ? nil : why(facts.lock(model.source)))
            interval(facts).greyed(why(facts.lock(model.source)))
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                if let note = Words.uploadNote(facts, model.source, now: now) { Text(verbatim: note) }
                if facts.isOn || facts.email != nil {
                    Text(
                        "Switch off to stop uploads. Sign out to remove the saved login. Neither stops sensor readings."
                    )
                }
            }
        }
    }

    private func why(_ lock: UploadLock?) -> Greyed? {
        guard let lock else { return nil }
        let fix: Greyed.Fix? =
            switch lock {
            case .noSensor: .init(label: "Scan Your Sensor") { source = .sensor }
            case .otherSource where model.source.kind == nil: .init(label: "Choose Source") { source = .whose }
            case .theirs, .libreApp, .otherSource: nil
            }
        return Greyed(reason: Words.lock(lock), fix: fix)
    }

    private func interval(_ facts: LibreViewFacts) -> some View {
        let presets = SettingsSpec.libreViewInterval.presets
        return Picker(
            "Upload Every",
            selection: Binding {
                facts.minutes
            } set: { minutes in
                Task { problem = await model.set(uploadMinutes: minutes) }
            }
        ) {
            ForEach(presets.contains(facts.minutes) ? presets : (presets + [facts.minutes]).sorted(), id: \.self) {
                Text(verbatim: Durations.text(Int($0))).tag($0)
            }
        }
    }

    // MARK: What goes up

    private func choice(_ facts: LibreViewFacts) -> some View {
        Section {
            AskedToggle(isOn: facts.sends.glucose, problem: $problem) { isOn in
                await model.set(sends: .init(glucose: isOn, treatments: facts.sends.treatments))
            } label: {
                Text("Glucose")
                if !facts.readsSensor { Text(.sending("The Libre app sends it")) }
            }
            .greyed(facts.readsSensor ? nil : Greyed(reason: .sending("The Libre app sends it")))
            AskedToggle(isOn: facts.sends.treatments, problem: $problem) { isOn in
                await model.set(sends: .init(glucose: facts.sends.glucose, treatments: isOn))
            } label: {
                Text(.sending("Insulin, Carbs and Notes"))
                if let line = Words.treatmentsLine(facts) { Text(verbatim: line) }
            }
        } header: {
            Text(.sending("What Is Sent"))
        } footer: {
            Text(verbatim: Words.choiceNote(facts))
        }
    }

    // MARK: What waits for a word

    /// It isn't sent by itself, for LibreView may have it from another phone. Where *Take Over* was a moment ago, on top: with large
    /// text a row under the switch would be out of sight.
    private func earlier(_ from: Date, _ now: Date) -> some View {
        Section {
            button(String(localized: "Send Earlier Glucose"), .earlier)
                .confirmationDialog("Send earlier glucose?", isPresented: isAsking(.earlier), titleVisibility: .visible)
            {
                Button("Send") { ask(.earlier) { await model.sendEarlier() } }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(verbatim: Words.earlier(from, now: now))
            }
        } footer: {
            Text(
                verbatim: String(
                    localized:
                        "From \(Words.dayAndTime(from, now: now)). Another phone or app may have sent it already, so it waits for you."
                ).oneStop)
        }
    }

    // MARK: Whose

    private func account(_ facts: LibreViewFacts, _ email: String) -> some View {
        Section {
            LabeledContent("Account") { Text(verbatim: email).textSelection(.enabled) }
            Button(role: .destructive) {
                asks = .signOut
            } label: {
                label(String(localized: "Sign Out"), .signOut)
            }
            .confirmationDialog("Sign out of LibreView?", isPresented: isAsking(.signOut), titleVisibility: .visible) {
                Button("Sign Out", role: .destructive) { ask(.signOut) { await model.signOutOfUpload() } }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text("Nothing more is sent. LibreView keeps what it has.")
            }
        }
    }

    // MARK: Asking

    private func button(_ title: String, _ question: Question) -> some View {
        Button {
            asks = question
        } label: {
            label(title, question)
        }
    }

    private func label(_ title: String, _ question: Question) -> some View {
        HStack {
            Text(verbatim: title)
            Spacer()
            if asked == question { ProgressView() }
        }
    }

    private func isAsking(_ question: Question) -> Binding<Bool> {
        Binding(get: { asks == question }, set: { if !$0, asks == question { asks = nil } })
    }

    private func ask(_ question: Question, _ what: @escaping () async -> Problem?) {
        guard !work.isRunning else { return }
        asked = question
        work.run(what) {
            asked = nil
            problem = $0
            if $0 == nil { done += 1 }
        }
    }
}

/// The account, asked once: it stays in the Keychain, and the upload signs in with it by itself.
private struct LibreViewSignInSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var email: String

    var body: some View {
        NavigationStack {
            LibreViewSignInPage(email: email) { dismiss() }
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                }
        }
    }
}

struct LibreViewSignInPage: View {
    let signedIn: () -> Void
    @Environment(AppModel.self) private var model
    @State private var email: String
    @State private var password = ""
    @State private var problem: Problem?
    @State private var work = PageWork()

    init(email: String, signedIn: @escaping () -> Void) {
        self.email = email
        self.signedIn = signedIn
    }

    var body: some View {
        StartPage(
            title: Text("Sign in to LibreView"),
            line: Text(
                "Signing in starts uploads to LibreView. The data you selected can be seen by clinics linked to your account."
            )
        ) {
            if let facts = model.libreView {
                Section {
                    if facts.readsSensor && facts.sends.glucose {
                        Label("Glucose", systemImage: "checkmark")
                    }
                    if facts.sends.treatments {
                        Label {
                            Text(.sending("Insulin, Carbs and Notes"))
                        } icon: {
                            Image(systemName: "checkmark")
                        }
                    }
                    if !facts.sendsSomething { Text("No data selected") }
                } header: {
                    Text(.sending("What Is Sent"))
                }
            }
            Section {
                EmailAndPassword(email: $email, password: $password)
            } footer: {
                Text("Sent only to \("LibreView"), and kept on this phone.")
            }
        } buttons: {
            Button(action: signIn) { MainLabel(title: "Sign In and Upload", isWorking: work.isRunning) }
                .mainButton()
                .greyed(.unless(isFilled, "Type the email and the password"))
        }
        .problemAlert($problem)
        .ends(work)
    }

    private var isFilled: Bool { !email.trimmingCharacters(in: .whitespaces).isEmpty && !password.isEmpty }

    private func signIn() {
        guard isFilled else { return }
        work.run {
            await model.signInToUpload(email: email.trimmingCharacters(in: .whitespaces), password: password)
        } then: {
            problem = $0
            if $0 == nil { signedIn() }
        }
    }
}
