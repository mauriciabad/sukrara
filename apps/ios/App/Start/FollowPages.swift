// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreImage
import CoreTransferable
import PhotosUI
import SwiftUI

/// *Follow someone*, or your own other phone: three ways to the invite.
struct FollowSomeonePage: View {
    let whose: Whose
    @Binding var path: [StartStep]
    /// The first start asks here for every way to someone else's glucose.
    var showsAccounts = true
    @Environment(AppModel.self) private var model
    @State private var picture: PhotosPickerItem?
    @State private var work = PageWork()
    @State private var problem: Problem?

    var body: some View {
        StartPage(title: Text(title), line: Text(line)) {
            Section {
                NavigationLink(value: StartStep.scanCode(whose)) {
                    ChoiceLabel(title: whose == .theirs ? "Scan Their QR Code" : "Scan the QR Code") {
                        IconTile(mark: .symbol("qrcode.viewfinder"), colour: .tileTeal)
                    }
                }
                LabeledContent {
                    // iOS's own button: it pastes without asking, and is grey while nothing fits
                    PasteButton(payloadType: PastedInvite.self) { pasted in
                        if let text = pasted.first?.text { lookUp(text) }
                    }
                    .buttonBorderShape(.capsule)
                } label: {
                    ChoiceLabel(title: "The Invite's Link", line: "Copy it first") {
                        IconTile(mark: .symbol("link"), colour: .tileNavy)
                    }
                }
                FindNearbyRow(whose: whose)
                PhotosPicker(selection: $picture, matching: .images) {
                    ChoiceLabel(title: "Choose a Picture of the Code") {
                        IconTile(mark: .symbol("photo"), colour: .tilePurple)
                    }
                }
                .tint(.primary)
            }
            if work.isRunning {
                Section { ProgressView("Looking up the invite…") }
            }
            if whose == .theirs, showsAccounts {
                Section("Without Sukrara on Their Phone") {
                    AccountRows { StartStep.account($0, .theirs) }
                }
            }
        } buttons: {
            EmptyView()
        }
        .onChange(of: picture) {
            guard let picked = picture else { return }
            picture = nil
            work.run {
                let data = try? await picked.loadTransferable(type: Data.self)
                return data.flatMap(QRPicture.text)
            } then: { text in
                if let text { lookUp(text) } else { problem = Problem(doing: .picture, why: .notAnInvite) }
            }
        }
        .problemAlert($problem)
        .ends(work)
    }

    /// Nothing is sent: the invite is only read.
    private func lookUp(_ text: String) {
        work.run {
            await model.lookUp(invite: text)
        } then: { found in
            switch found {
            case .success(let invite): path.append(.follow(invite, whose))
            case .failure(let error): problem = error.problem
            }
        }
    }

    private var title: LocalizedStringKey {
        switch whose {
        case .theirs: "Follow someone"
        case .yours: "Follow your other phone"
        }
    }

    private var line: LocalizedStringKey {
        switch whose {
        case .theirs: "Ask them to open Settings › Sharing in their Sukrara and send you an invite."
        case .yours: "On the phone that has your glucose, open Settings › Sharing in Sukrara and create an invite."
        }
    }
}

/// What the clipboard has of an invite: a link, or a message with one.
nonisolated struct PastedInvite: Transferable {
    let text: String

    static var transferRepresentation: some TransferRepresentation {
        ProxyRepresentation(importing: { (link: URL) in PastedInvite(text: link.absoluteString) })
        ProxyRepresentation(importing: { (text: String) in PastedInvite(text: text) })
    }
}

/// The QR code in a picture.
enum QRPicture {
    static func text(in data: Data) -> String? {
        guard let image = CIImage(data: data) else { return nil }
        let detector = CIDetector(
            ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh])
        return detector?.features(in: image).lazy.compactMap { ($0 as? CIQRCodeFeature)?.messageString }.first
    }
}

/// A link was opened: its invite is looked up, and *Follow Ana?* takes this page's place.
struct OpenedInvitePage: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ProgressView("Looking up the invite…")
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .problemAlert(
                Binding(
                    get: { if case .failed(let problem) = model.openedInvite { problem } else { nil } },
                    set: { if $0 == nil { model.closeInviteProblem() } })
            )
    }
}

/// *Follow Ana?*: nothing is sent before *Follow*.
struct FollowPage: View {
    let invite: InviteFacts
    let whose: Whose
    @Environment(AppModel.self) private var model
    @State private var name = ""
    @State private var work = PageWork()
    @State private var problem: Problem?
    @State private var isLeaving = false
    /// What was answered with *Follow*.
    @State private var answered: InviteQuestion?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        // answered, the question stays as it was until the page goes
        let question = answered ?? model.question(invite)
        List {
            Section {
                VStack(spacing: 8) {
                    PersonPicture(name: invite.by, picture: invite.picture, side: 96).padding(.bottom, 8)
                    Text(title(question)).font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    Text(line(question)).foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            if isNew(question) { answers(question) }
        }
        .scrollIndicatorsFlash(onAppear: true)
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaBar(edge: .bottom) {
            VStack(spacing: 14) {
                if !isNew(question) {
                    Button {
                        dismiss()
                    } label: {
                        MainLabel(title: "Done")
                    }
                    .mainButton()
                } else {
                    if !textSize.isAccessibilitySize { trust }
                    Button {
                        if case .instead(_, isAsked: false) = question { isLeaving = true } else { follow(question) }
                    } label: {
                        MainLabel(title: "Follow", isWorking: work.isRunning)
                    }
                    .mainButton()
                    .confirmationDialog(leavingTitle(question), isPresented: $isLeaving, titleVisibility: .visible) {
                        Button("Follow \(invite.by) Instead", role: .destructive) { follow(question) }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text(leavingLine(question))
                    }
                }
            }
            .padding(.horizontal, 28)
            .padding(.bottom, 8)
        }
        .problemAlert($problem)
        .onDisappear {
            // left without *Follow*, a link that was opened isn't offered again
            if model.openedInvite == .found(invite) { Task { await model.forgetInvite() } }
        }
        .ends(work)
    }

    private func isNew(_ question: InviteQuestion) -> Bool {
        switch question {
        case .follow, .instead: true
        case .following, .asked: false
        }
    }

    /// What goes with *Follow*: the name they see, and what ends here.
    @ViewBuilder private func answers(_ question: InviteQuestion) -> some View {
        Section {
            LabeledContent(whose == .theirs ? "Your Name" : "This iPhone's Name") {
                TextField("Optional", text: $name)
                    .multilineTextAlignment(.trailing)
                    .textContentType(whose == .theirs ? .givenName : nil)
                    .submitLabel(.done)
            }
        } footer: {
            switch whose {
            case .theirs: Text("So \(invite.by) knows who is asking.")
            case .yours: Text("So you know it in the list on your other phone.")
            }
        }
        if let end = end(question) {
            Section {
            } footer: {
                // `.primary` would be the footer's own grey
                Text(end).foregroundStyle(Color.primary)
            }
        }
        LateNote()
        // over the button it would hide half of the page
        if textSize.isAccessibilitySize { Section { trust.listRowBackground(Color.clear) } }
    }

    @ViewBuilder private var trust: some View {
        if whose == .theirs {
            Text("The name and picture come from the invite. Follow only if you know who sent you this link.")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
    }

    private func follow(_ question: InviteQuestion) {
        answered = question
        work.run {
            await model.join(invite, whose: whose, as: name.trimmingCharacters(in: .whitespaces))
        } then: {
            problem = $0
            if $0 != nil { answered = nil }
        }
    }

    private func title(_ question: InviteQuestion) -> LocalizedStringKey {
        switch (question, whose) {
        case (.following, .theirs): "You already follow \(invite.by)"
        case (.following, .yours): "You already follow your other phone"
        case (.asked, .theirs): "You already asked to follow \(invite.by)"
        case (.asked, .yours): "Allow this iPhone on your other phone"
        case (_, .theirs): "Follow \(invite.by)?"
        case (_, .yours): "Follow your other phone?"
        }
    }

    /// What ends here with *Follow*, and when.
    private func end(_ question: InviteQuestion) -> LocalizedStringKey? {
        switch question {
        case .following, .asked: return nil
        case .instead(let now, isAsked: true):
            return "You asked to follow \(Words.person(now)). That request is cancelled if you follow \(invite.by)."
        case .instead(let now, isAsked: false):
            return
                "You follow \(Words.person(now)) now, and this iPhone follows one person at a time. If you follow \(invite.by), that ends: no glucose and no alerts here until they allow this phone."
        case .follow:
            guard let kind = model.source.kind, kind != .sukrara, !model.source.lacksSensor else { return nil }
            let now = SourceView.title(model)
            return switch whose {
            case .theirs:
                "\(now) goes on, with its alerts, until \(invite.by)'s glucose comes. From then on this iPhone shows theirs only, and alerts about theirs."
            case .yours: "\(now) goes on until this one gives glucose."
            }
        }
    }

    private func leavingTitle(_ question: InviteQuestion) -> LocalizedStringKey {
        guard case .instead(let now, _) = question else { return "" }
        return "Stop following \(Words.person(now))?"
    }

    private func leavingLine(_ question: InviteQuestion) -> LocalizedStringKey {
        guard case .instead(let now, _) = question else { return "" }
        return
            "Glucose and alerts stop here until \(invite.by) allows this phone. To follow \(Words.person(now)) again you need a new invite."
    }

    private func line(_ question: InviteQuestion) -> LocalizedStringKey {
        if question == .following { return "This invite is from the same person. Nothing changes." }
        if question == .asked, whose == .theirs { return "Nothing is shared until they allow this phone." }
        return switch whose {
        case .theirs: "\(invite.by) invited you to see their glucose. Nothing is shared until they allow this phone."
        case .yours: "The invite is from \(invite.by). Nothing is shared until you allow this iPhone there."
        }
    }
}
