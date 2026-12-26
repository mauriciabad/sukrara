// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Assistants (docs/69): whether AI apps on this Mac may ask, whose glucose that is and who gets it, the apps
/// that are connected, and the same questions in Spotlight and Shortcuts, which need no switch.
struct AssistantsPane: View {
    @Bindable var model: SettingsModel
    /// Why connecting didn't work, on its row until the next try.
    @State private var trouble: [AssistantProgram.Kind: String] = [:]
    @State private var removed: AssistantProgram?
    @State private var connectsOther = false

    private var assistants: AssistantsModel { model.assistants }
    private var name: String? { if case .person(let name) = assistants.whose() { name } else { nil } }

    var body: some View {
        Form {
            Section {
                Toggle(isOn: $model.assistantsAsk) {
                    Text(title)
                    Text(gives)
                }
                if assistants.moved {
                    Notice(title: movedText, tone: .note) { EmptyView() }
                }
                if assistants.failed {
                    Notice(title: L10n.t("Couldn't start. Quit Sukrara and open it again."), tone: .error) {
                        EmptyView()
                    }
                }
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(askFirst).fontWeight(.medium)
                    Text(
                        L10n.t(
                            "What they read goes to the company behind the app, such as OpenAI or Anthropic, which keeps it in the chat and maybe in the AI's memory. In that app's settings you choose whether it trains their AI. The AI can be wrong: look at Sukrara before you treat."
                        ))
                }
                .formFooter()
            }
            Section {
                if AssistantSetup.willMove { GreyedNote(why: greyed) }
                known(
                    .claude, "Claude", id: AssistantSetup.claudeID, get: "https://claude.com/download", connect: claude)
                known(
                    .chatGPT, "ChatGPT", id: AssistantSetup.chatGPTID, get: "https://chatgpt.com/download",
                    connect: chatGPT)
                ForEach(assistants.programs.filter { $0.kind == .other }) { program in
                    row(program.name, icon: nil, symbol: "terminal", status: status(program)) { disconnect(program) }
                }
                row(
                    L10n.t("Another app"), icon: nil,
                    status: L10n.t("Any app that takes MCP servers, such as Claude Code")
                ) {
                    Button(L10n.t("Connect…")) { connectsOther = true }
                        .greyed(greyed)
                        .accessibilityLabel(L10n.t("Connect another app"))
                }
                if let removed {
                    HStack {
                        Label(
                            L10n.t("\(removed.name) can't ask any more. Remove Sukrara in its own settings too."),
                            systemImage: "checkmark.circle")
                        Spacer()
                        Button(L10n.t("Undo")) {
                            assistants.restore(removed)
                            self.removed = nil
                        }
                    }
                }
            } header: {
                Text(L10n.t("Apps"))
            } footer: {
                Text(examples).formFooter()
            }
            Section {
                Text(
                    L10n.t(
                        "The Shortcuts app has “Glucose now”, “Glucose over a period” and “Last treatments”. From macOS 26, Spotlight too: press ⌘ Space and type one. They need no switch: the answer stays on this Mac, unless you ask through Siri or your shortcut sends it on."
                    ))
            } header: {
                Text(L10n.t("Spotlight and Shortcuts"))
            } footer: {
                Text(
                    L10n.t(
                        "Any app on this Mac, AI apps too, can run a shortcut you made and read its answer, even with the switch off."
                    )
                )
                .formFooter()
            }
        }
        .formStyle(.grouped)
        .onAppear { assistants.checkPerson() }
        .sheet(isPresented: $connectsOther) { ConnectAppSheet(assistants: assistants) }
    }

    // MARK: whose, and what

    private var title: String {
        switch assistants.whose() {
        case .person(let name): L10n.t("Allow AI apps to ask about \(name)'s glucose")
        case .source(let source): L10n.t("Allow AI apps to ask about the glucose from \(source)")
        case nil: L10n.t("Allow AI apps to ask about the glucose")
        }
    }

    private var gives: String {
        if let name {
            return L10n.t(
                "The apps you connect below can read the glucose, summaries of up to 90 days, the insulin and carbs logged in the last 3 days, and \(name)'s name. They can't log, change or mute anything."
            )
        }
        return L10n.t(
            "The apps you connect below can read the glucose, summaries of up to 90 days, and the insulin and carbs logged in the last 3 days. They can't log, change or mute anything."
        )
    }

    /// The Mac doesn't ask whose glucose it shows, so it can't tell the person from who follows them.
    private var askFirst: String {
        name.map { L10n.t("If you aren't \($0), ask first.") } ?? L10n.t("If it isn't your glucose, ask first.")
    }

    private var movedText: String {
        name.map { L10n.t("Turned off: this Mac now shows \($0)'s glucose.") }
            ?? L10n.t("Turned off: this Mac now shows another glucose.")
    }

    private var examples: String {
        name.map {
            L10n.t("Ask, for example: “How is \($0)'s glucose?”, “How was last night?”, “What was logged today?”")
        } ?? L10n.t("Ask, for example: “How is the glucose?”, “How was last night?”, “What was logged today?”")
    }

    private var greyed: Greyed? {
        .bySwitch(model.assistantsAsk)
            ?? .unless(!AssistantSetup.willMove, L10n.t("Move Sukrara to the Applications folder first"))
    }

    // MARK: rows

    @ViewBuilder private func known(
        _ kind: AssistantProgram.Kind, _ name: String, id: String, get: String, connect: @escaping () async -> Void
    ) -> some View {
        let program = assistants.programs.first { $0.kind == kind }
        let app = assistants.installed(id)
        let missing = Greyed.unless(
            app != nil, L10n.t("Needs the \(name) app on this Mac"),
            fix: .init(label: L10n.t("Get \(name)…")) { URL(string: get).map { _ = NSWorkspace.shared.open($0) } })
        row(
            name, icon: app.map { NSWorkspace.shared.icon(forFile: $0.path) },
            status: program.map(status) ?? trouble[kind] ?? missing?.reason
                ?? (kind == .chatGPT
                    ? L10n.t("Not connected. For Work and Codex tasks on this Mac")
                    : L10n.t(
                        "Not connected. Claude will warn of access to everything, as for any extension opened from a file; this one only reads from Sukrara"
                    ))
        ) {
            // until it has asked, whoever cancelled there can begin again
            if program?.asked == nil {
                Button(program == nil ? L10n.t("Connect…") : L10n.t("Try Again")) { Task { await connect() } }
                    .greyed(greyed ?? missing)
                    .accessibilityLabel(L10n.t("Connect \(name)"))
            }
            if let program { disconnect(program) }
        }
    }

    private func row(
        _ name: String, icon: NSImage?, symbol: String = "app.dashed", status: String,
        @ViewBuilder button: () -> some View
    ) -> some View {
        LabeledContent {
            HStack { button() }
        } label: {
            HStack(spacing: 10) {
                Group {
                    if let icon {
                        Image(nsImage: icon).resizable()
                    } else {
                        Image(systemName: symbol).resizable().scaledToFit().foregroundStyle(.secondary).padding(3)
                    }
                }
                .frame(width: ServiceIconSize.twoLines.rawValue, height: ServiceIconSize.twoLines.rawValue)
                .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name)
                    Text(status).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .onChange(of: status) { _, new in AccessibilityNotification.Announcement("\(name): \(new)").post() }
    }

    /// Never greyed: what is connected can always be ended, the switch off too.
    private func disconnect(_ program: AssistantProgram) -> some View {
        Button(L10n.t("Disconnect")) {
            assistants.remove(program.id)
            removed = program
        }
        .accessibilityLabel(L10n.t("Disconnect \(program.name)"))
    }

    /// Until it asks, Sukrara can't know whether the other side was finished: its last step stays on the row.
    private func status(_ program: AssistantProgram) -> String {
        if !model.assistantsAsk { return L10n.t("Connected, can't ask while this is off") }
        if let asked = program.asked {
            return L10n.t("Last asked \(asked.formatted(.relative(presentation: .named, unitsStyle: .wide)))")
        }
        return switch program.kind {
        case .claude:
            L10n.t(
                "In Claude, click Install. Its warning about access to everything appears for any extension opened from a file; this one only reads from Sukrara."
            )
        case .chatGPT: L10n.t("Quit ChatGPT (⌘Q), open it again and ask in Work or Codex")
        case .other: L10n.t("Connected, hasn't asked yet")
        }
    }

    // MARK: connecting

    private func claude() async {
        (removed, trouble[.claude]) = (nil, nil)
        let secret = assistants.connect(.claude, name: "Claude")
        guard await !AssistantSetup.openInClaude(secret: secret) else { return }
        end(.claude, L10n.t("Claude didn't open. Try again."))
    }

    private func chatGPT() async {
        (removed, trouble[.chatGPT]) = (nil, nil)
        switch await AssistantSetup.addToChatGPT(secret: { assistants.connect(.chatGPT, name: "ChatGPT") }) {
        case .done, .cancelled: break
        case .notThere:
            trouble[.chatGPT] = L10n.t("ChatGPT's settings aren't there yet. Open ChatGPT once and try again.")
        case .unreadable:
            end(.chatGPT, L10n.t("ChatGPT's settings can't be changed from here. Use “Another app” below."))
        }
    }

    private func end(_ kind: AssistantProgram.Kind, _ why: String) {
        assistants.programs.filter { $0.kind == kind }.forEach { assistants.remove($0.id) }
        trouble[kind] = why
    }
}

/// *Another app*: how it takes a server and what it is called here. *Copy* makes its secret and puts the text on the
/// clipboard; again, it makes another in its place.
struct ConnectAppSheet: View {
    let assistants: AssistantsModel
    @Environment(\.dismiss) private var dismiss
    @State private var terminal = true
    @State private var name = "Claude Code"
    @State private var made: AssistantProgram.ID?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(L10n.t("Connect another app")).font(.headline)
            Form {
                Picker(L10n.t("For"), selection: $terminal) {
                    Text(L10n.t("Claude Code (a command)")).tag(true)
                    Text(L10n.t("Another app (JSON)")).tag(false)
                }
                .pickerStyle(.radioGroup)
                LabeledContent(L10n.t("Name")) { TextInput(label: L10n.t("Name"), text: $name) }
            }
            .onChange(of: terminal) { _, isTerminal in name = isTerminal ? "Claude Code" : "" }
            Text(steps).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            if made == nil {
                DialogButtons(L10n.t("Copy"), greyed: nameless, cancel: { dismiss() }, confirm: copy)
            } else {
                // Return ends it now: a second copy would make the first one's secret open nothing
                DialogButtons(L10n.t("Done"), cancel: nil, confirm: { dismiss() }) {
                    Button(L10n.t("Copy Again"), action: copy).greyed(nameless)
                }
            }
        }
        .padding(20)
        .frame(width: 440)
    }

    private var steps: String {
        let how =
            terminal
            ? L10n.t("Copy it, paste it in Terminal and press Return, then start Claude Code again.")
            : L10n.t("Copy it, paste it in the app's MCP settings, then open the app again.")
        let secret = L10n.t("It works like a password: don't share it.")
        return (made == nil ? "" : L10n.t("Copied.") + " ") + how + " " + secret
    }

    private var nameless: Greyed? { .unless(!trimmed.isEmpty, L10n.t("Type a name")) }

    private var trimmed: String { name.trimmingCharacters(in: .whitespaces) }

    private func copy() {
        if let made { assistants.remove(made) }
        let name = String(trimmed.prefix(40))
        let secret = assistants.connect(.other, name: name)
        made = assistants.programs.first { $0.kind == .other && $0.name == name }?.id
        let helper = AssistantSetup.helper
        // not to the person's other devices (Universal Clipboard)
        NSPasteboard.general.prepareForNewContents(with: .currentHostOnly)
        // clipboard managers leave out what is marked as a secret (nspasteboard.org)
        NSPasteboard.general.setString("", forType: NSPasteboard.PasteboardType("org.nspasteboard.ConcealedType"))
        NSPasteboard.general.setString(
            terminal
                ? AssistantSetup.claudeCode(helper: helper, secret: secret)
                : AssistantSetup.json(helper: helper, secret: secret), forType: .string)
        AccessibilityNotification.Announcement(L10n.t("Copied.")).post()
    }
}
