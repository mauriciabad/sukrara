// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import MessageUI
import PhotosUI
import SwiftUI

/// *Report a Problem* and *Suggest an Idea*: the person's words, what goes with them (each part opens and shows all of it),
/// what is never in it, what sending agrees to, and the two ways to send.
struct WriteReportPage: View {
    let kind: ReportKind
    @Environment(AppModel.self) private var model
    @State private var desk: ReportDesk?

    var body: some View {
        Group {
            if let desk {
                ReportForm(desk: desk, followed: model.isFollowing ? .some(model.glucose.name) : nil)
            } else {
                Color.clear
            }
        }
        .navigationTitle(Text(kind == .idea ? .settings("Suggest an Idea") : .settings("Report a Problem")))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            guard desk == nil else { return }
            desk = Help.desk(kind, model)
            desk?.readActivity()
        }
    }
}

private struct ReportForm: View {
    @Bindable var desk: ReportDesk
    /// Whom this iPhone follows; the inner nil = no name known.
    let followed: String??
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @State private var chosen: PhotosPickerItem?
    @State private var covering: Covering?
    @State private var isPictureBroken = false
    @State private var sending: Sending?
    @State private var isPreparing = false
    @State private var ending: Ending?

    /// The picture on the cover page; `name`: one of the report's that gets more boxes.
    struct Covering: Identifiable {
        let id = UUID()
        let picture: CGImage
        var name: String?
    }

    struct Sending: Identifiable {
        let id = UUID()
        let message: ReportMessage
        let byMail: Bool
    }

    /// What iOS said of the sending.
    enum Ending: Identifiable {
        case mailSends, handed, failed
        var id: Self { self }
    }

    private var isIdea: Bool { desk.kind == .idea }

    var body: some View {
        Form {
            if let followed, !isIdea {
                Section {
                    Label {
                        followed.map {
                            Text(
                                .settings(
                                    "Readings come from \($0)'s phone. If they're wrong there too, send a report from that phone as well."
                                ))
                        }
                            ?? Text(
                                .settings(
                                    "Readings come from the phone of the person you follow. If they're wrong there too, send a report from that phone as well."
                                ))
                    } icon: {
                        Image(systemName: "person.2.fill")
                    }
                }
            }
            Section(isIdea ? .settings("Your Idea") : .settings("What Happened")) {
                TextField(
                    text: words,
                    prompt: Text(
                        isIdea
                            ? .settings("What you'd like to do, and when you'd use it")
                            : .settings("What you saw, and what you expected")), axis: .vertical
                ) {
                    Text(isIdea ? .settings("Your Idea") : .settings("What Happened"))
                }
                .lineLimit(5...)
                if !isIdea {
                    Picker(.settings("Where"), selection: place) {
                        ForEach(ReportPlace.allCases, id: \.self) { Text($0.name).tag($0) }
                    }
                }
            }
            parts
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    Text(consent)
                    Link(destination: SupportContact.handled) { Text(.settings("How Reports Are Handled")) }
                }
                .font(.subheadline)
            }
            send
            if isIdea {
                Section {
                    Link(destination: SupportContact.ideas) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(.settings("Ideas on GitHub"))
                            Text(.settings("Public, and you need an account")).font(.subheadline).foregroundStyle(
                                .secondary)
                        }
                    }
                }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            if desk.draft.isWorthKeeping {
                Button(.settings("Delete Draft"), systemImage: "trash", role: .destructive) { desk.delete() }
            }
        }
        .safeAreaBar(edge: .bottom) { if desk.isDeleted { deleted } }
        .animation(.default, value: desk.isDeleted)
        .task(id: desk.isDeleted) {
            guard desk.isDeleted else { return }
            try? await Task.sleep(for: .seconds(8))
            if !Task.isCancelled { desk.forgetDeleted() }
        }
        .onDisappear { desk.keep() }
        .onChange(of: phase) { if phase != .active { desk.keep() } }
        .onChange(of: chosen) { read() }
        .fullScreenCover(item: $covering) { covering in
            CoverPage(picture: covering.picture) { covered in
                isPictureBroken =
                    !(ReportPicture.file(covered).map { desk.addPicture($0, instead: covering.name) } ?? false)
            }
        }
        .sheet(item: $sending) { sending in
            if sending.byMail {
                MailSheet(message: sending.message) { ended($0) }.ignoresSafeArea()
            } else {
                ShareSheet(message: sending.message) { if $0 { ending = .handed } }
                    .presentationDetents([.medium, .large])
            }
        }
        .alert(
            Text(
                ending == .mailSends
                    ? .settings("Mail Is Sending It")
                    : ending == .handed ? .settings("Check That It Was Sent") : .settings("Not Sent")),
            isPresented: Binding(get: { ending != nil }, set: { if !$0 { ending = nil } }), presenting: ending
        ) { ending in
            switch ending {
            case .mailSends:
                Button(.settings("OK")) { finish() }
            case .handed:
                Button(.settings("Delete Draft"), role: .destructive) { finish() }
                Button(.settings("Keep Draft"), role: .cancel) {}
            case .failed: Button(.settings("OK")) {}
            }
        } message: { ending in
            switch ending {
            case .mailSends: Text(.settings("The answer comes to your email, usually within a few days."))
            case .handed:
                Text(
                    .settings(
                        "Sukrara can't see what happens in the other app. For an answer, say in the message how to reach you."
                    ))
            case .failed: Text(.settings("Mail couldn't take it. The draft is still here."))
            }
        }
    }

    // MARK: What goes with it

    private var parts: some View {
        Section {
            PhotosPicker(selection: $chosen, matching: .any(of: [.screenshots, .images])) {
                HStack(spacing: 16) {
                    IconTile(mark: .symbol("photo"), colour: .tileTeal)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(.settings("Picture")).foregroundStyle(.primary)
                        Text(
                            isPictureBroken
                                ? .settings("This picture can't be read") : .settings("You can cover private parts")
                        )
                        .font(.subheadline).foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Image(systemName: "plus").fontWeight(.semibold).foregroundStyle(.tint).accessibilityHidden(true)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(.settings("Add picture")))
            .greyed(.unless(desk.canAddPicture, .settings("At most \(ReportDraft.mostPictures) pictures")))
            if !desk.draft.pictures.isEmpty { pictures }
            if let crash = desk.crash {
                part(
                    .settings("Last Crash"), Text(verbatim: ReportWords.start(crash.at)), isOn: desk.draft.crash,
                    IconTile(mark: .symbol("exclamationmark.octagon.fill"), colour: .tileRed)
                ) { CrashPart(desk: desk) }
            }
            part(
                isIdea ? .settings("Version") : .settings("About This iPhone"),
                Text(verbatim: desk.facts.summary(desk.kind)),
                isOn: desk.draft.about, IconTile(mark: .symbol("iphone"), colour: .tileGrey)
            ) { AboutPart(desk: desk) }
            if !isIdea {
                if desk.canSendLog {
                    part(
                        .settings("Recent Activity"), Text(desk.draft.span.line), isOn: desk.draft.activity,
                        IconTile(mark: .symbol("list.bullet.rectangle.fill"), colour: .tileNavy)
                    ) { ActivityPart(desk: desk) }
                } else {
                    HelpRow(
                        title: Text(.settings("Recent Activity")), line: Text(.settings("Not in this build")),
                        icon: IconTile(mark: .symbol("list.bullet.rectangle.fill"), colour: .tileNavy)
                    )
                    .opacity(0.45).greyed(Greyed(reason: .settings("Not in this build")))
                }
            }
        } header: {
            Text(.settings("What Goes with It"))
        } footer: {
            if !isIdea {
                Text(
                    .settings(
                        "Never included: glucose values, insulin amounts, names, serial numbers or passwords. A picture shows whatever you don't cover."
                    ))
            }
        }
    }

    private func part(
        _ title: LocalizedStringResource, _ line: Text, isOn: Bool, _ icon: IconTile,
        @ViewBuilder page: @escaping () -> some View
    ) -> some View {
        NavigationLink {
            page()
        } label: {
            HStack {
                HelpRow(title: Text(title), line: line, icon: icon).frame(maxWidth: .infinity, alignment: .leading)
                Text(isOn ? .settings("On") : .settings("Off")).foregroundStyle(.secondary)
            }
            .accessibilityElement(children: .combine)
        }
    }

    /// The pictures as they will go: a tap covers more of one, its × takes it out.
    private var pictures: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 12) {
                ForEach(Array(desk.draft.pictures.enumerated()), id: \.element) { i, name in
                    ReportThumbnail(
                        file: desk.files.picture(desk.kind, name), number: i + 1,
                        cover: { covering = Covering(picture: $0, name: name) },
                        remove: { withAnimation { desk.removePicture(name) } })
                }
            }
            .padding(.vertical, 4)
        }
        .scrollIndicators(.hidden)
    }

    private var consent: LocalizedStringResource {
        if isIdea {
            return .settings(
                "Writing from a glucose app says something about your health. By sending it, you agree that Sukrara's developer uses it, with the help of AI tools, to study your idea and answer you."
            )
        }
        return followed == nil
            ? .settings(
                "A report says something about your health, if only that you use a glucose sensor. By sending it, you agree that Sukrara's developer uses it, with the help of AI tools, to fix the problem and answer you."
            )
            : .settings(
                "A report says something about your health or that of the person you follow. By sending it, you agree that Sukrara's developer uses it, with the help of AI tools, to fix the problem and answer you."
            )
    }

    // MARK: Sending

    private var send: some View {
        let hasMail = MFMailComposeViewController.canSendMail()
        return Section {
            VStack(spacing: 10) {
                Button {
                    prepare(byMail: true)
                } label: {
                    SendLabel(title: .settings("Send by Email"), isWorking: isPreparing)
                }
                .mainButton()
                .greyed(.unless(hasMail, .settings("Needs an account in the Mail app")))
                Button {
                    prepare(byMail: false)
                } label: {
                    Label(.settings("Other App"), systemImage: "square.and.arrow.up").frame(maxWidth: .infinity)
                }
                .blockButton(.accentColor)
            }
            // for the moment it takes to read the log
            .allowsHitTesting(!isPreparing)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                Text(.settings("To \(SupportContact.email)")).textSelection(.enabled)
                if !hasMail {
                    Text(
                        .settings("Mail has no account on this iPhone. Use another app, or write to the address above.")
                    )
                    Button(.settings("Copy Address")) { UIPasteboard.general.string = SupportContact.email }
                        .font(.footnote)
                }
            }
        }
    }

    private var deleted: some View {
        HStack {
            Text(.settings("Draft deleted"))
            Spacer()
            Button(.settings("Undo")) { desk.undoDelete() }.fontWeight(.semibold)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .glassEffect(.regular, in: .capsule)
        .padding(.horizontal)
        .padding(.bottom, 8)
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }

    private var words: Binding<String> {
        Binding(get: { desk.draft.words }, set: { new in desk.edit { $0.words = new } })
    }
    private var place: Binding<ReportPlace> {
        Binding(get: { desk.draft.place }, set: { new in desk.edit { $0.place = new } })
    }

    private func read() {
        guard let item = chosen else { return }
        chosen = nil
        Task {
            let data = try? await item.loadTransferable(type: Data.self)
            let picture = await Task.detached { data.flatMap(ReportPicture.read) }.value
            isPictureBroken = picture == nil
            covering = picture.map { Covering(picture: $0) }
        }
    }

    private func prepare(byMail: Bool) {
        desk.keep()
        isPreparing = true
        Task {
            let message = await desk.message()
            isPreparing = false
            sending = Sending(message: message, byMail: byMail)
        }
    }

    private func ended(_ result: MFMailComposeResult) {
        switch result {
        case .sent: ending = .mailSends
        case .failed: ending = .failed
        // in Mail's drafts, or not at all: the one here stays
        case .saved, .cancelled: break
        @unknown default: break
        }
    }

    private func finish() {
        desk.sent()
        dismiss()
    }
}

/// The main button's words, or a spinner in their place.
private struct SendLabel: View {
    let title: LocalizedStringResource
    let isWorking: Bool

    var body: some View {
        ZStack {
            Text(title).fontWeight(.semibold).opacity(isWorking ? 0 : 1)
            if isWorking { ProgressView().tint(.white) }
        }
        .frame(maxWidth: .infinity)
    }
}

private struct ReportThumbnail: View {
    let file: URL
    let number: Int
    let cover: (CGImage) -> Void
    let remove: () -> Void
    @State private var picture: CGImage?

    var body: some View {
        Button {
            if let picture { cover(picture) }
        } label: {
            Group {
                if let picture {
                    Image(decorative: picture, scale: 1).resizable().scaledToFill()
                } else {
                    Rectangle().fill(.quaternary)
                }
            }
            .frame(width: 84, height: 124)
            .clipShape(.rect(cornerRadius: 10))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(.settings("Cover private parts of picture \(number)")))
        .overlay(alignment: .topTrailing) {
            Button(.settings("Remove picture \(number)"), systemImage: "xmark.circle.fill", action: remove)
                .labelStyle(.iconOnly)
                .font(.title3)
                .symbolRenderingMode(.palette)
                .foregroundStyle(.white, .black.opacity(0.65))
                .frame(width: 44, height: 44, alignment: .topTrailing)
                .padding(4)
                .contentShape(.rect)
                .buttonStyle(.plain)
        }
        .task(id: file) {
            let file = file
            picture = await Task.detached { (try? Data(contentsOf: file)).flatMap(ReportPicture.read) }.value
        }
    }
}

extension ReportPlace {
    var name: LocalizedStringResource {
        switch self {
        case .app: .settings("App")
        case .widget: .settings("Widget")
        case .liveActivity: .settings("Live Activity")
        case .notification: .settings("Notification")
        }
    }
}

extension ActivitySpan {
    var name: LocalizedStringResource {
        switch self {
        case .day: .settings("24 Hours")
        case .twoDays: .settings("2 Days")
        case .all: .settings("All")
        }
    }

    var line: LocalizedStringResource {
        switch self {
        case .day: .settings("What Sukrara did in the last 24 hours")
        case .twoDays: .settings("What Sukrara did in the last 2 days")
        case .all: .settings("Everything Sukrara still has noted")
        }
    }
}
