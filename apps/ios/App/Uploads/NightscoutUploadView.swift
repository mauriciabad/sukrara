// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// Settings › Share with Apps › Nightscout: the person's own site, what goes there, how it goes, and the ways to begin and to end it.
/// Turned on without a site it asks for one first.
struct NightscoutUploadView: View {
    let source: SourceFacts
    @Environment(AppModel.self) private var model
    @State private var connects = false
    @State private var chooses: ChangeSourceFlow.Start?
    @State private var problem: Problem?
    @State private var work = PageWork()
    /// What the page waits for: its button turns.
    @State private var asked: Question?
    @State private var removes = false
    /// The site answered to *Test Connection*, and took the token.
    @State private var works = false
    @State private var trouble: SiteTrouble?
    /// Another one = something was done.
    @State private var done = 0

    private enum Question { case beside, test, remove }

    private var upload: (any NightscoutUpload)? { model.doors.sending.hub?.uploads.nightscout }

    var body: some View {
        EveryMinute { now in
            List {
                if let facts = model.doors.sending.facts.nightscout {
                    let shown = PlaceFacts(facts, source)
                    if let need = shown.need { needed(need) }
                    theSwitch(facts, shown, now)
                    choices(facts)
                    if let site = facts.site {
                        self.site(site)
                        advanced(facts)
                    }
                }
            }
        }
        .navigationTitle(Text(verbatim: "Nightscout"))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $connects) {
            NightscoutConnectSheet(address: model.doors.sending.facts.nightscout?.site ?? "")
        }
        .sheet(item: $chooses) { ChangeSourceFlow(start: $0) }
        .problemAlert($problem)
        .siteAlert($trouble)
        .sensoryFeedback(.success, trigger: done)
        .ends(work)
    }

    private func needed(_ need: SendNeed) -> some View {
        UploadNeedSection(need: need, place: .nightscout) {
            switch need {
            case .connect, .connectAgain:
                UploadButton(title: need == .connect ? .sending("Connect") : .sending("Connect Again")) {
                    connects = true
                }
            case .beside:
                UploadButton(title: .sending("Upload Anyway"), isAsked: asked == .beside) {
                    ask(.beside) { await $0.goOnBeside() }
                }
            }
        }
    }

    // MARK: On and off

    private func theSwitch(_ facts: NightscoutUploadFacts, _ shown: PlaceFacts, _ now: Date) -> some View {
        // off it can always be turned
        let why = facts.isOn ? nil : Greyed.upload(source.sendLock) { chooses = .whose }
        return Section {
            AskedToggle(isOn: facts.isOn || connects, problem: $problem) { isOn in
                if isOn, facts.site == nil {
                    connects = true
                    return nil
                }
                return await set { await $0.set(on: isOn) }
            } label: {
                Text(.sending("Upload to Nightscout"))
                if facts.isOn { Text(verbatim: Words.underSwitch(shown, now: now)) }
            }
            .greyed(why)
        } footer: {
            GreyedFooter(why) {
                if let note = Words.note(shown, source) { Text(verbatim: note) }
            }
        }
    }

    // MARK: What

    private func choices(_ facts: NightscoutUploadFacts) -> some View {
        Section {
            choice(.sending("Glucose Readings"), .sending("Every one"), facts, \.glucose)
            choice(.sending("Insulin, Carbs and Notes"), .sending("Edits and deletions too"), facts, \.treatments)
            choice(.sending("Sensor Changes"), .sending("For the sensor's age there"), facts, \.sensor)
            choice(.sending("iPhone Battery"), .sending("Nightscout and LoopFollow show it"), facts, \.battery)
        } header: {
            Text(.sending("What Is Sent"))
        }
    }

    private func choice(
        _ title: LocalizedStringResource, _ line: LocalizedStringResource, _ facts: NightscoutUploadFacts,
        _ what: WritableKeyPath<NightscoutUploadFacts.Choice, Bool>
    ) -> some View {
        UploadChoice(
            title: title, line: line, isOn: facts.sends[keyPath: what], why: .bySwitch(facts.isOn), problem: $problem
        ) { isOn in
            var new = facts.sends
            new[keyPath: what] = isOn
            return await set { [new] in await $0.set(sends: new) }
        }
    }

    // MARK: Where

    private func site(_ address: String) -> some View {
        Section {
            LabeledContent {
                Text(verbatim: NightscoutSite.parse(address).host).textSelection(.enabled)
            } label: {
                Text(.sending("Address"))
            }
            UploadButton(title: .sending("Test Connection"), isAsked: asked == .test) { test() }
            UploadButton(title: .sending("Change Address or Token")) { connects = true }
            UploadButton(title: .sending("Remove Nightscout Site"), role: .destructive, isAsked: asked == .remove) {
                removes = true
            }
            .confirmationDialog(
                Text(.sending("Remove this Nightscout site?")), isPresented: $removes, titleVisibility: .visible
            ) {
                Button(.sending("Remove"), role: .destructive) { ask(.remove) { await $0.remove() } }
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(
                    .sending(
                        "Nothing more is sent, and Sukrara forgets the address and the token. What is on the site stays there."
                    ))
            }
        } header: {
            Text(.sending("Nightscout Site"))
        } footer: {
            if works {
                Label {
                    Text(.sending("The Nightscout site answers and lets Sukrara in."))
                } icon: {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                }
            }
        }
    }

    private func advanced(_ facts: NightscoutUploadFacts) -> some View {
        Section {
            Picker(
                selection: Binding {
                    facts.usesV3
                } set: { usesV3 in
                    Task { problem = await set { await $0.set(usesV3: usesV3) } }
                }
            ) {
                Text(.sending("v1 (recommended)")).tag(false)
                Text(verbatim: "v3").tag(true)
            } label: {
                Text(.sending("Nightscout API"))
            }
            .greyed(.unless(facts.hasToken || facts.usesV3, .sending("Needs an access token")))
        } header: {
            Text("Advanced")
        } footer: {
            Text(
                .sending(
                    "v1 sends many readings at once, and every Nightscout site has it. v3 needs one request for each reading."
                ))
        }
    }

    // MARK: Asking

    private func set(_ what: (any NightscoutUpload) async -> Answer) async -> Problem? {
        guard let upload else { return Problem(doing: .uploading, why: .noLogic) }
        guard case .failure(let why) = await what(upload) else { return nil }
        return Problem(doing: .uploading, why: why)
    }

    private func ask(_ question: Question, _ what: @escaping (any NightscoutUpload) async -> Answer) {
        guard !work.isRunning else { return }
        (asked, works) = (question, false)
        work.run {
            await set(what)
        } then: {
            asked = nil
            problem = $0
            if $0 == nil { done += 1 }
        }
    }

    private func test() {
        guard !work.isRunning, let upload else { return }
        (asked, works) = (.test, false)
        work.run {
            await upload.test()
        } then: {
            asked = nil
            switch $0 {
            case .success:
                works = true
                done += 1
                AccessibilityNotification.Announcement(
                    String(localized: .sending("The Nightscout site answers and lets Sukrara in."))
                ).post()
            case .failure(let why): trouble = SiteTrouble(why)
            }
        }
    }
}

extension View {
    /// Why a Nightscout site wasn't connected, or doesn't answer.
    fileprivate func siteAlert(_ trouble: Binding<SiteTrouble?>) -> some View {
        alert(
            Text(verbatim: trouble.wrappedValue.map(Words.title) ?? ""),
            isPresented: Binding(get: { trouble.wrappedValue != nil }, set: { if !$0 { trouble.wrappedValue = nil } }),
            presenting: trouble.wrappedValue
        ) { _ in
            Button("OK") {}
        } message: {
            Text(verbatim: Words.text($0))
        }
    }
}

// MARK: Connecting

/// The site and its token, asked once: the token stays in the Keychain, and only this site ever gets it.
private struct NightscoutConnectSheet: View {
    let address: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            NightscoutConnectPage(address: address) { dismiss() }
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                }
        }
    }
}

struct NightscoutConnectPage: View {
    /// The one that is connected; "" = none yet.
    private let known: String
    let connected: () -> Void
    @Environment(AppModel.self) private var model
    @State private var address: String
    @State private var secret = ""
    @State private var trouble: SiteTrouble?
    @State private var work = PageWork()
    @FocusState private var focus: Field?

    private enum Field { case address, secret }

    init(address: String, connected: @escaping () -> Void) {
        known = address
        self.address = address
        self.connected = connected
    }

    var body: some View {
        StartPage(
            title: Text(.sending("Connect your Nightscout")),
            line: Text(.sending("Your own Nightscout site, and a token that may write to it."))
        ) {
            Section {
                TextField(String(localized: .sending("Address")), text: $address)
                    .textContentType(.URL)
                    .keyboardType(.URL)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($focus, equals: .address)
                    .submitLabel(.next)
                    .onSubmit { focus = .secret }
                SecureField("Token or API Secret", text: $secret)
                    .textContentType(.password)
                    .focused($focus, equals: .secret)
                    .submitLabel(.go)
                    .onSubmit(connect)
            } footer: {
                VStack(alignment: .leading, spacing: 8) {
                    if isKept { Text(.sending("Leave the token empty to keep the saved one.")) }
                    Text(
                        .sending(
                            "Best is an access token that may only upload: make it in Nightscout › Admin Tools › Subjects. The API secret works too, but it can change everything on the site. Either is kept in this iPhone's Keychain and sent only to your site."
                        ))
                }
            }
        } buttons: {
            Button(action: connect) {
                MainLabel(title: "Connect", table: "Sending", isWorking: work.isRunning)
            }
            .mainButton()
            .greyed(
                .unless(isFilled, isAddressMissing ? "Type the address" : .sending("Type the token or the API secret")))
        }
        .siteAlert($trouble)
        .onAppear { if !known.isEmpty { focus = .secret } }
        .ends(work)
    }

    private var isAddressMissing: Bool { address.trimmingCharacters(in: .whitespaces).isEmpty }
    /// Of the same site the saved one goes on; another site never gets it.
    private var isKept: Bool { !known.isEmpty && NightscoutSite.same(known, address) }
    /// A link with `?token=` brings its own.
    private var token: String {
        let typed = secret.trimmingCharacters(in: .whitespacesAndNewlines)
        return typed.isEmpty ? NightscoutSite.parse(address).token ?? "" : typed
    }
    private var isFilled: Bool { !isAddressMissing && (!token.isEmpty || isKept) }

    private func connect() {
        guard isFilled else { return }
        if let why = SiteTrouble(address) { return trouble = why }
        guard let upload = model.doors.sending.hub?.uploads.nightscout else { return trouble = .noAnswer }
        let (site, token) = (NightscoutSite.parse(address).root, token)
        work.run {
            await upload.connect(site: site, secret: token)
        } then: {
            switch $0 {
            case .success: connected()
            case .failure(let why): trouble = SiteTrouble(why)
            }
        }
    }
}
