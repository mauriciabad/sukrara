// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Settings › Share with Apps › Tidepool: the account, what goes there, how it goes, and the ways to begin and to end it. A followed
/// person's data goes there only by a choice of its own. Turned on without an account it asks for one first.
struct TidepoolUploadView: View {
    let source: SourceFacts
    @Environment(AppModel.self) private var model
    @State private var signsIn = false
    @State private var chooses: ChangeSourceFlow.Start?
    @State private var problem: Problem?
    @State private var work = PageWork()
    @State private var signsOut = false
    /// Another one = something was done.
    @State private var done = 0

    private var upload: (any TidepoolUpload)? { model.doors.sending.hub?.uploads.tidepool }

    var body: some View {
        EveryMinute { now in
            List {
                if let facts = model.doors.sending.facts.tidepool {
                    let shown = PlaceFacts(facts, source)
                    if let need = shown.need { needed(need) }
                    theSwitch(facts, shown, now)
                    if TidepoolFacts.isFollowed(source) { followed(facts) }
                    choices(facts)
                    if facts.isSignedIn { account(facts) }
                }
            }
        }
        .navigationTitle(Text(verbatim: "Tidepool"))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $signsIn) {
            TidepoolSignInSheet(email: model.doors.sending.facts.tidepool?.email ?? "")
        }
        .sheet(item: $chooses) { ChangeSourceFlow(start: $0) }
        .problemAlert($problem)
        .sensoryFeedback(.success, trigger: done)
        .ends(work)
    }

    private func needed(_ need: SendNeed) -> some View {
        UploadNeedSection(need: need, place: .tidepool) {
            Button(need == .connect ? "Sign In" : "Sign In Again") { signsIn = true }
        }
    }

    // MARK: On and off

    private func theSwitch(_ facts: TidepoolFacts, _ shown: PlaceFacts, _ now: Date) -> some View {
        // off it can always be turned
        let why = facts.isOn || !shown.isLocked ? nil : Greyed.upload(source.sendLock) { chooses = .whose }
        return Section {
            AskedToggle(isOn: facts.isOn || signsIn, problem: $problem) { isOn in
                if isOn, !facts.isSignedIn {
                    signsIn = true
                    return nil
                }
                return await set { await $0.set(on: isOn) }
            } label: {
                Text(.sending("Upload to Tidepool"))
                if facts.isOn { Text(verbatim: Words.underSwitch(shown, now: now)) }
            }
            .greyed(why)
        } footer: {
            GreyedFooter(why) {
                if let note = Words.note(shown, source) { Text(verbatim: note) }
            }
        }
    }

    /// The follower's own choice: never on by itself, and what is on can always be turned off.
    private func followed(_ facts: TidepoolFacts) -> some View {
        Section {
            UploadChoice(
                title: .sending("Upload the Person You Follow"),
                line: facts.sends.followed
                    ? .sending("Their data goes to the account below") : .sending("Off: nothing of theirs is sent"),
                isOn: facts.sends.followed, why: facts.sends.followed ? nil : .bySwitch(facts.isOn), problem: $problem
            ) { isOn in
                var new = facts.sends
                new.followed = isOn
                return await set { [new] in await $0.set(sends: new) }
            }
        }
    }

    // MARK: What

    private func choices(_ facts: TidepoolFacts) -> some View {
        Section {
            choice(.sending("Glucose Readings"), .sending("One every 5 minutes"), facts, \.glucose)
            choice(.sending("Insulin, Carbs and Notes"), .sending("Edits and deletions too"), facts, \.treatments)
            if let service = facts.service(source) { self.service(service, facts) }
        } header: {
            Text(.sending("What Is Sent"))
        } footer: {
            if source.kind == .sensor {
                Text(
                    .sending(
                        "If Tidepool already gets your glucose from LibreView, turn Glucose Readings off, or each one shows twice."
                    ))
            }
        }
    }

    private func choice(
        _ title: LocalizedStringResource, _ line: LocalizedStringResource, _ facts: TidepoolFacts,
        _ what: WritableKeyPath<TidepoolFacts.Choice, Bool>
    ) -> some View {
        UploadChoice(
            title: title, line: line, isOn: facts.sends[keyPath: what], why: .bySwitch(facts.isOn), problem: $problem
        ) { isOn in
            var new = facts.sends
            new[keyPath: what] = isOn
            return await set { [new] in await $0.set(sends: new) }
        }
    }

    private func service(_ service: TidepoolFacts.Service, _ facts: TidepoolFacts) -> some View {
        let isOn = facts.sends(service)
        return UploadChoice(
            title: Words.title(service), line: Words.line(service, isOn: isOn), isOn: isOn,
            why: isOn && service == .nightscout ? nil : .bySwitch(facts.isOn), problem: $problem
        ) { isOn in
            var new = facts.sends
            new.set(service, isOn)
            return await set { [new] in await $0.set(sends: new) }
        }
    }

    // MARK: Whose

    private func account(_ facts: TidepoolFacts) -> some View {
        Section {
            LabeledContent("Account") {
                Text(verbatim: facts.email ?? String(localized: .sending("Signed in"))).textSelection(.enabled)
            }
            UploadButton(title: "Sign Out", role: .destructive, isAsked: work.isRunning) { signsOut = true }
                .confirmationDialog(
                    Text(.sending("Sign out of Tidepool?")), isPresented: $signsOut, titleVisibility: .visible
                ) {
                    Button("Sign Out", role: .destructive) { signOut() }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(.sending("Nothing more is sent until you sign in again. Tidepool keeps what it has."))
                }
        }
    }

    // MARK: Asking

    private func set(_ what: (any TidepoolUpload) async -> Answer) async -> Problem? {
        guard let upload else { return Problem(doing: .uploading, why: .noLogic) }
        guard case .failure(let why) = await what(upload) else { return nil }
        return Problem(doing: .uploading, why: why)
    }

    private func signOut() {
        work.run {
            await set { await $0.signOut() }
        } then: {
            problem = $0
            if $0 == nil { done += 1 }
        }
    }
}

// MARK: Signing in

private struct TidepoolSignInSheet: View {
    let email: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            TidepoolSignInPage(email: email) { dismiss() }
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                }
        }
    }
}

/// The password goes out once. Signed in, the upload is on: that is what the account was asked for.
struct TidepoolSignInPage: View {
    let signedIn: () -> Void
    @Environment(AppModel.self) private var model
    @State private var email: String
    @State private var password = ""
    @State private var refusal: Refusal?
    @State private var work = PageWork()

    init(email: String, signedIn: @escaping () -> Void) {
        self.email = email
        self.signedIn = signedIn
    }

    var body: some View {
        StartPage(
            title: Text(.sending("Sign in to Tidepool")),
            line: Text(.sending("With the account you use in the Tidepool app or on its website."))
        ) {
            Section {
                EmailAndPassword(email: $email, password: $password, done: signIn)
            } footer: {
                Text(
                    .sending(
                        "The password is sent once, only to Tidepool, and isn't kept. What Tidepool gives back for it stays in this iPhone's Keychain."
                    ))
            }
        } buttons: {
            Button(action: signIn) { MainLabel(title: "Sign In", isWorking: work.isRunning) }
                .mainButton()
                .greyed(.unless(isFilled, "Type the email and the password"))
        }
        .alert(
            Text("Not Signed In"), isPresented: Binding(get: { refusal != nil }, set: { if !$0 { refusal = nil } }),
            presenting: refusal
        ) { _ in
            Button("OK") {}
        } message: {
            Text(verbatim: Words.tidepoolText($0))
        }
        .ends(work)
    }

    private var typed: String { email.trimmingCharacters(in: .whitespaces) }
    private var isFilled: Bool { !typed.isEmpty && !password.isEmpty }

    private func signIn() {
        guard isFilled else { return }
        guard let upload = model.doors.sending.hub?.uploads.tidepool else { return refusal = .noLogic }
        let (email, password) = (typed, password)
        work.run {
            let answer = await upload.signIn(email: email, password: password)
            guard case .success = answer else { return answer }
            return await upload.set(on: true)
        } then: {
            switch $0 {
            case .success: signedIn()
            case .failure(let why): refusal = why
            }
        }
    }
}
