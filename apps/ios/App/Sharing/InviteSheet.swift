// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// An invite, from making it to the answer, or only the answer to somebody who asked. With the other person beside you it
/// goes on by itself: they scan, the question comes, *Allow*. Closed at any point, what waits is in Settings › Sharing.
struct InviteSheet: View {
    enum Start: Equatable, Identifiable {
        case invite
        /// One that was sent and nobody used yet.
        case again(SentInvite)
        case request(FollowRequest)

        var id: String {
            switch self {
            case .invite: "new"
            case .again(let invite): "invite " + invite.id
            case .request(let request): "request " + request.id
            }
        }
    }

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var invite: SentInvite?
    /// The request that is shown: it stays on the page while its answer is on the way.
    @State private var seen: FollowRequest?
    @State private var given: InviteStep.Given?
    @State private var work = PageWork()

    init(start: Start) {
        switch start {
        case .invite: break
        case .again(let sent): _invite = State(initialValue: sent)
        case .request(let request): _seen = State(initialValue: request)
        }
    }

    var body: some View {
        NavigationStack {
            EveryMinute { now in
                let step = InviteStep.of(
                    model.sharing ?? SharingFacts(), invite: invite, seen: seen, isAnswering: work.isRunning,
                    given: given, now: max(now, model.now))
                page(step, now)
                    .transition(.opacity)
                    .animation(reduceMotion ? nil : .smooth, value: step.place)
                    .onChange(of: step, initial: true) { old, new in
                        guard case .asks(let request) = new else { return }
                        seen = request
                        // it came by itself: nobody touched anything
                        if case .waits = old {
                            AccessibilityNotification.ScreenChanged().post()
                        }
                    }
                    .sensoryFeedback(.success, trigger: step.place) { _, new in new == .asks || new == .allowed }
            }
            .navigationBarTitleDisplayMode(.inline)
        }
        // left open behind another app, where the link is sent, it shows nobody anything; nor who used another invite
        .onChange(
            of: phase == .active ? AsksInFront(invite: invite?.id, request: seen?.id) : AsksInFront(),
            initial: true
        ) {
            model.asksInFront = $1
        }
        .onDisappear { model.asksInFront = AsksInFront() }
        .ends(work)
        .takesFiles()
    }

    @ViewBuilder private func page(_ step: InviteStep, _ now: Date) -> some View {
        switch step {
        case .form:
            InviteForm(made: { invite = $0 }, asks: { seen = $0 }).toolbar { close }
        case .waits(let sent):
            InviteCodePage(invite: sent, now: now, another: another)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(role: .confirm) { dismiss() }.tint(.prominent)
                    }
                }
        case .asks(let request):
            RequestPage(request: request, now: now, work: work) { given = $0 }.toolbar { close }
        case .allowed(let request):
            let name = Words.name(request.name)
            EndPage(
                title: "\(name) Follows You Now",
                line: model.sharing?.reach == .connected
                    ? "Your glucose is on their phone in a moment. Ask them to look: then you both know that it works."
                    : "Your glucose is on their phone as soon as this iPhone is connected.",
                symbol: "checkmark.circle.fill", colour: .good, again: "Invite Someone Else", another: another)
        case .denied(let request):
            let name = Words.name(request.name)
            EndPage(
                title: "You Didn't Allow \(name)",
                line: "They see nothing, and nobody can use that invite any more.",
                symbol: "person.crop.circle.badge.xmark", again: "New Invite", another: another)
        case .tooOld:
            EndPage(
                title: "This Invite Is Too Old", line: "Nobody used it within a day.",
                symbol: "clock.badge.xmark", again: "New Invite", another: another)
        case .gone:
            EndPage(
                title: "This Request Is Gone",
                line: "It was taken back, answered or is too old. If they should follow you, send them a new invite.",
                symbol: "person.crop.circle.badge.questionmark", again: "New Invite", another: another)
        }
    }

    private var close: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
    }

    private func another() { (invite, seen, given) = (nil, nil, nil) }
}

extension InviteStep {
    /// Which page it is, whatever is on it.
    fileprivate enum Place { case form, waits, asks, allowed, over }
    fileprivate var place: Place {
        switch self {
        case .form: .form
        case .waits: .waits
        case .asks: .asks
        case .allowed: .allowed
        case .denied, .tooOld, .gone: .over
        }
    }
}

/// For whom, and what they may do. Nothing here has to be filled in but your own name, the first time.
private struct InviteForm: View {
    let made: (SentInvite) -> Void
    let asks: (FollowRequest) -> Void
    @Environment(AppModel.self) private var model
    @State private var label = ""
    @State private var name = ""
    @State private var canAdd = false
    @State private var inCloud: Bool?
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        let facts = model.sharing ?? SharingFacts()
        let needsName = facts.name == nil
        List {
            if needsName {
                Section {
                    LabeledContent("Your Name") {
                        TextField("Needed", text: $name)
                            .multilineTextAlignment(.trailing)
                            .textContentType(.givenName)
                            .submitLabel(.done)
                    }
                } footer: {
                    Text("Your followers see it, to know whose glucose it is.")
                }
            }
            BesideYouSection(asks: asks)
            Section {
                LabeledContent("For") {
                    TextField("Optional", text: $label)
                        .multilineTextAlignment(.trailing)
                        .submitLabel(.done)
                        .accessibilityLabel("Who the invite is for")
                }
            } footer: {
                Text("Mom, the school… Only you see it, so you know who asks.")
            }
            Section {
                Toggle("Can Add Treatments", isOn: $canAdd)
            } footer: {
                Text("The carbs, insulin and notes they add appear in your log. You can change it later.")
            }
            if facts.state == .never {
                ComesAlongSection(isOn: $inCloud)
            }
            Section {
            } footer: {
                Text(
                    "An invite is for one person. They see your glucose, treatments, alerts and sensor only after you allow them."
                )
            }
        }
        .navigationTitle("Invite Someone")
        .safeAreaBar(edge: .bottom) {
            Button(action: make) { MainLabel(title: "Create Invite", isWorking: work.isRunning) }
                .mainButton()
                .greyed(
                    Greyed(facts.lockForNew) {
                        work.run {
                            await model.set(sharing: true)
                        } then: {
                            problem = $0
                        }
                    }
                        ?? .unless(!needsName || !SharedName.clean(name).isEmpty, "Needs your name")
                )
                .padding(.horizontal, 28)
                .padding(.bottom, 8)
        }
        .onAppear { if name.isEmpty { name = model.link.me ?? "" } }
        .problemAlert($problem)
        .ends(work)
    }

    private func make() {
        let mine = model.sharing?.name == nil ? SharedName.clean(name) : nil
        let answer = model.sharing.flatMap { $0.state == .never ? inCloud ?? $0.backup.startsInCloud : nil }
        work.run {
            // before there is a key. An answer that can't be kept is none: then nothing goes to iCloud, and Sharing asks
            if let answer { _ = await model.set(inCloud: answer) }
            return await model.inviteSomeone(label: SharedName.clean(label), canAdd: canAdd, name: mine)
        } then: { answer in
            switch answer {
            case .success(let invite): made(invite)
            case .failure(let error): problem = error.problem
            }
        }
    }
}

/// Asked with the first invite, which makes what is kept there: whether a new iPhone brings the followers along. nil = not touched.
struct ComesAlongSection: View {
    @Binding var isOn: Bool?
    @Environment(AppModel.self) private var model

    var body: some View {
        Section {
            Toggle(isOn: Binding(get: { isOn ?? model.sharing?.backup.startsInCloud ?? false }, set: { isOn = $0 })) {
                Text(.sharing("Followers Come to a New iPhone"))
            }
        } footer: {
            Text(
                .sharing(
                    "What they need is then in your iCloud Keychain, which nobody but you can read, not even Apple."))
        }
    }
}

/// The invite itself: its code for somebody beside you, its link for somebody far away.
private struct InviteCodePage: View {
    let invite: SentInvite
    let now: Date
    let another: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        List {
            Section {
                VStack(spacing: 14) {
                    if let link = model.inviteLinks[invite.id] {
                        QRCode(text: link.absoluteString)
                            .frame(maxWidth: 240)
                            .accessibilityElement()
                            .accessibilityLabel("QR code of the invite")
                            .accessibilityAddTraits(.isImage)
                        Text("Beside you, they scan it with their phone's camera. Far away, send them the link.")
                    } else {
                        Image(systemName: "qrcode").font(.largeTitle).foregroundStyle(.secondary)
                            .accessibilityHidden(true)
                        Text(
                            "Its link can't be shown again since Sukrara was restarted. If you sent it already, it still works."
                        )
                    }
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            if model.sharing?.reach != .connected {
                Section {
                    Label("Works once this iPhone is connected", systemImage: "wifi.exclamationmark")
                        .foregroundStyle(.primary, .orange)
                }
            }
            Section {
                LabeledContent("Good Until") { Text(verbatim: Words.goodUntil(invite.ends, now: now)) }
                LabeledContent("Can Add Treatments") { Text(invite.canAdd ? "Yes" : "No") }
            } footer: {
                VStack(alignment: .leading, spacing: 8) {
                    Text("It works once. Whoever opens it first can ask, and sees nothing before you allow them.")
                    if model.phone.notifications == .denied {
                        Text("Notifications are off: look here or on home to see when they ask.")
                    } else {
                        Text(
                            "You can close this page. Sukrara tells you when they ask; while it sleeps, that can take some minutes."
                        )
                    }
                }
            }
        }
        .navigationTitle(Text(verbatim: Words.invite(for: invite.label)))
        .safeAreaBar(edge: .bottom) {
            Group {
                if let link = model.inviteLinks[invite.id] {
                    ShareLink(
                        item: link, subject: Text("Follow my glucose in Sukrara"),
                        message: Text("Follow my glucose in Sukrara. The link works once, for a day.")
                    ) {
                        MainLabel(title: "Send Link")
                    }
                } else {
                    Button(action: another) { MainLabel(title: "New Invite") }
                }
            }
            .mainButton()
            .padding(.horizontal, 28)
            .padding(.bottom, 8)
        }
    }
}

/// *Pau asks to follow you*: who, with which invite, the code, what they may do.
private struct RequestPage: View {
    let request: FollowRequest
    let now: Date
    let work: PageWork
    let given: (InviteStep.Given) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var canAdd: Bool
    @State private var typed = ""
    @State private var isDenying = false
    /// It may have come by itself under a finger that wanted something else.
    @State private var isReady = false
    @State private var problem: Problem?
    /// What the page needs from its top to the code, with the buttons under it, when a name or an invite takes two lines.
    @ScaledMetric private var room: CGFloat = 470

    init(request: FollowRequest, now: Date, work: PageWork, given: @escaping (InviteStep.Given) -> Void) {
        self.request = request
        self.now = now
        self.work = work
        self.given = given
        canAdd = request.canAdd
    }

    var body: some View {
        GeometryReader { page($0.size.height) }
            .task {
                try? await Task.sleep(for: .seconds(0.7))
                isReady = true
            }
            .problemAlert($problem)
    }

    /// *Allow* never shows before the code does: where both don't fit in `height` (large text, a small iPhone), the buttons are the end
    /// of the page, as in Apple's own, and whoever gets there has passed the code. One that is typed opens *Allow* by itself.
    private func page(_ height: CGFloat) -> some View {
        let isLong = textSize.isAccessibilitySize || (!request.needsCode && height < room)
        return List {
            Section {
                VStack(spacing: 8) {
                    PersonPicture(name: Words.given(request.name), picture: request.picture, side: 84)
                    Text(verbatim: Words.asks(request)).font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    Text(verbatim: Words.used(request, now: now)).foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            code
            Section {
                Toggle("Can Add Treatments", isOn: $canAdd)
            } footer: {
                Text("The carbs, insulin and notes they add appear in your log. You can change it later.")
            }
            Section {
            } footer: {
                Text(
                    "If you allow them, they see your glucose, treatments, notes, sensor, alerts and their levels until you stop it. They also get what was before: your glucose of the last day, or of up to 7 days if someone followed you already, and your log of the last 30 days, with its notes."
                )
            }
            if isLong {
                Section { buttons.listRowBackground(Color.clear).listRowInsets(EdgeInsets()) }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .safeAreaBar(edge: .bottom) {
            if !isLong { buttons.padding(.horizontal, 28).padding(.bottom, 8) }
        }
    }

    private var buttons: some View {
        VStack(spacing: 4) {
            Button(action: allow) {
                MainLabel(title: "Allow", isWorking: work.isRunning && !isDenying)
            }
            .mainButton()
            .greyed(
                Greyed(model.sharing?.lockForNew) {
                    Task { problem = await model.set(sharing: true) }
                } ?? .unless(!request.needsCode || typed.count == 4, "Needs the code on their phone"))
            deny.quietButton()
        }
        .allowsHitTesting(isReady)
    }

    @ViewBuilder private var code: some View {
        if request.isNearby {
            NearbyCodeSection(request: request)
        } else if request.needsCode {
            Section {
                LabeledContent("Their Code") {
                    TextField("4 digits", text: $typed)
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                        .monospacedDigit()
                        .onChange(of: typed) {
                            typed = String(typed.filter(\.isNumber).prefix(4))
                        }
                }
            } footer: {
                Text("Other phones tried this invite too. Ask the person you invited for the code on their screen.")
            }
        } else {
            Section {
                LabeledContent("Code") {
                    Text(verbatim: request.code)
                        .font(.title2.monospacedDigit().weight(.semibold))
                        .foregroundStyle(.primary)
                        .speechSpellsOutCharacters()
                }
            } footer: {
                Text("The person you invited has the same code on their screen. If they are far away, call them.")
            }
        }
    }

    private var deny: some View {
        Button("Don't Allow") {
            isDenying = true
            work.run {
                await model.deny(request)
            } then: { answer in
                isDenying = false
                if answer == nil { given(.denied) } else { problem = answer }
            }
        }
    }

    private func allow() {
        work.run {
            await model.allow(request, canAdd: canAdd, code: request.needsCode ? typed : nil)
        } then: { answer in
            // an alert, also for a wrong code: under the field the keyboard and the buttons would hide it
            if answer?.why == .otherCode { typed = "" }
            if answer == nil { given(.allowed) } else { problem = answer }
        }
    }
}

/// How it ended, and the two ways on.
private struct EndPage: View {
    let title: LocalizedStringKey
    let line: LocalizedStringKey
    let symbol: String
    var colour: Color = .secondary
    let again: LocalizedStringKey
    let another: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ContentUnavailableView {
            Label {
                Text(title)
            } icon: {
                Image(systemName: symbol).foregroundStyle(colour).accessibilityHidden(true)
            }
        } description: {
            Text(line)
        }
        // the pages before it are lists: the sheet stays one place
        .background(Color(uiColor: .systemGroupedBackground))
        .safeAreaBar(edge: .bottom) {
            VStack(spacing: 4) {
                Button {
                    dismiss()
                } label: {
                    MainLabel(title: "Done")
                }
                .mainButton()
                Button(again, action: another).quietButton()
            }
            .padding(.horizontal, 28)
            .padding(.bottom, 8)
        }
    }
}
