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
    @State private var note: [AssistantProgram.Kind: String] = [:]
    @State private var connectsOther = false

    private var assistants: AssistantsModel { model.assistants }

    var body: some View {
        Form {
            Section {
                Toggle(isOn: $model.assistantsAsk) {
                    Text(title)
                    Text(
                        L10n.t(
                            "ChatGPT, Claude and others on this Mac can read the glucose, summaries of up to 90 days, and the insulin and carbs logged. They can't log, change or mute anything."
                        ))
                }
                if assistants.failed {
                    Notice(title: L10n.t("Couldn't start. Quit Sukrara and open it again."), tone: .error) {
                        EmptyView()
                    }
                }
            } footer: {
                Text(footer).formFooter()
            }
            Section(L10n.t("Apps")) {
                known(.claude, "Claude", id: AssistantSetup.claudeID, connect: claude)
                known(.chatGPT, "ChatGPT", id: AssistantSetup.chatGPTID, connect: chatGPT)
                ForEach(assistants.programs.filter { $0.kind == .other }) { program in
                    row(program.name, icon: nil, status: Self.status(program)) { disconnect(program) }
                }
                row(
                    L10n.t("Another app"), icon: nil,
                    status: L10n.t("Any app that takes MCP servers, such as Claude Code")
                ) {
                    Button(L10n.t("Connect…")) { connectsOther = true }
                        .greyed(greyed)
                        .accessibilityLabel(L10n.t("Connect another app"))
                }
            }
            Section(L10n.t("Spotlight and Shortcuts")) {
                Text(
                    L10n.t(
                        "Press ⌘ Space and type “Glucose now”, “Glucose over a period” or “Last treatments”. The Shortcuts app has them too. They need no switch: the answer stays on this Mac, unless you ask through Siri or your shortcut sends it on."
                    ))
            }
        }
        .formStyle(.grouped)
        .sheet(isPresented: $connectsOther) { ConnectAppSheet(assistants: assistants) }
    }

    /// Whose glucose the switch is about, by name.
    private var title: String {
        switch assistants.whose() {
        case .person(let name): L10n.t("AI apps can ask about \(name)'s glucose")
        case .source(let source): L10n.t("AI apps can ask about the glucose from \(source)")
        case nil: L10n.t("AI apps can ask about the glucose")
        }
    }

    private var footer: String {
        var parts = [
            L10n.t(
                "What they read goes to the company behind the app, such as OpenAI or Anthropic, and is kept there: in the chat, and maybe in its memory for other chats. Your settings there say whether it may train their AI. They can get it wrong: look at Sukrara before you treat."
            )
        ]
        if case .person(let name) = assistants.whose() { parts.append(L10n.t("It's \(name)'s glucose: ask first.")) }
        return parts.joined(separator: " ")
    }

    private var greyed: Greyed? {
        .bySwitch(model.assistantsAsk)
            ?? .unless(!AssistantSetup.willMove, L10n.t("Move Sukrara to the Applications folder first"))
    }

    // MARK: rows

    @ViewBuilder private func known(
        _ kind: AssistantProgram.Kind, _ name: String, id: String, connect: @escaping () async -> Void
    ) -> some View {
        let program = assistants.program(kind)
        let app = assistants.installed(id)
        row(
            name, icon: app.map { NSWorkspace.shared.icon(forFile: $0.path) },
            status: program == nil && app == nil
                ? L10n.t("Needs the \(name) app on this Mac")
                : (program?.asked == nil ? note[kind] : nil) ?? program.map(Self.status)
                    ?? (kind == .chatGPT
                        ? L10n.t("Not connected. For Work and Codex tasks on this Mac") : L10n.t("Not connected"))
        ) {
            if let program {
                disconnect(program)
            } else {
                Button(L10n.t("Connect…")) { Task { await connect() } }
                    .greyed(greyed ?? .unless(app != nil, L10n.t("Needs the \(name) app on this Mac")))
                    .accessibilityLabel(L10n.t("Connect \(name)"))
            }
        }
    }

    private func row(_ name: String, icon: NSImage?, status: String, @ViewBuilder button: () -> some View) -> some View
    {
        LabeledContent {
            button()
        } label: {
            HStack(spacing: 10) {
                Group {
                    if let icon {
                        Image(nsImage: icon).resizable()
                    } else {
                        Image(systemName: "app.dashed").resizable().foregroundStyle(.secondary).padding(3)
                    }
                }
                .frame(width: ServiceIconSize.twoLines.rawValue, height: ServiceIconSize.twoLines.rawValue)
                .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name)
                    Text(status).font(.callout).foregroundStyle(.secondary)
                }
            }
        }
    }

    /// Never greyed: what is connected can always be ended, the switch off too.
    private func disconnect(_ program: AssistantProgram) -> some View {
        Button(L10n.t("Disconnect")) {
            assistants.remove(program.id)
            note[program.kind] = nil
        }
        .accessibilityLabel(L10n.t("Disconnect \(program.name)"))
        .help(L10n.t("It can't ask any more. Remove Sukrara in its own settings too."))
    }

    static func status(_ program: AssistantProgram) -> String {
        guard let asked = program.asked else { return L10n.t("Connected, hasn't asked yet") }
        return L10n.t("Last asked \(asked.formatted(.relative(presentation: .named, unitsStyle: .wide)))")
    }

    // MARK: connecting

    private func claude() async {
        let secret = assistants.connect(.claude, name: "Claude")
        if await AssistantSetup.openInClaude(secret: secret) {
            note[.claude] = L10n.t("Click Install in Claude to finish")
        } else {
            assistants.program(.claude).map { assistants.remove($0.id) }
            note[.claude] = L10n.t("Claude didn't open. Try again.")
        }
    }

    private func chatGPT() async {
        switch await AssistantSetup.addToChatGPT(secret: { assistants.connect(.chatGPT, name: "ChatGPT") }) {
        case .done: note[.chatGPT] = L10n.t("Quit ChatGPT, open it again and ask in Work or Codex")
        case .cancelled: break
        case .notThere: note[.chatGPT] = L10n.t("Choose the folder “.codex”. Open ChatGPT once if it isn't there.")
        case .unreadable:
            assistants.program(.chatGPT).map { assistants.remove($0.id) }
            note[.chatGPT] = L10n.t("ChatGPT's settings can't be changed from here. Use “Another app” below.")
        }
    }
}

/// *Another app*: what it is called here and how it takes a server; *Copy* makes its secret and puts the text on the
/// clipboard.
struct ConnectAppSheet: View {
    let assistants: AssistantsModel
    @Environment(\.dismiss) private var dismiss
    @State private var name = "Claude Code"
    @State private var terminal = true
    @State private var copied = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(L10n.t("Connect another app")).font(.headline)
            Form {
                TextField(L10n.t("Name"), text: $name)
                Picker(L10n.t("Copy"), selection: $terminal) {
                    Text(L10n.t("A command for Claude Code")).tag(true)
                    Text(L10n.t("Settings text (JSON)")).tag(false)
                }
                .pickerStyle(.radioGroup)
            }
            .greyed(.unless(!copied, L10n.t("Already copied")))
            Text(
                copied
                    ? terminal
                        ? L10n.t("Copied. Paste it in Terminal and press Return, then start Claude Code again.")
                        : L10n.t("Copied. Paste it in the app's MCP settings, then open the app again.")
                    : L10n.t("It has a secret that is only for this app. Don't share it.")
            )
            .font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            HStack {
                Spacer()
                if copied {
                    Button(L10n.t("Done")) { dismiss() }.keyboardShortcut(.defaultAction)
                } else {
                    Button(L10n.t("Cancel"), role: .cancel) { dismiss() }.keyboardShortcut(.cancelAction)
                    Button(L10n.t("Copy"), action: copy).keyboardShortcut(.defaultAction)
                        .greyed(.unless(!trimmed.isEmpty, L10n.t("Type a name")))
                }
            }
        }
        .padding(20)
        .frame(width: 420)
    }

    private var trimmed: String { name.trimmingCharacters(in: .whitespaces) }

    private func copy() {
        let secret = assistants.connect(.other, name: String(trimmed.prefix(40)))
        let helper = AssistantSetup.helper
        // not to the person's other devices (Universal Clipboard)
        NSPasteboard.general.prepareForNewContents(with: .currentHostOnly)
        // clipboard managers leave out what is marked as a secret (nspasteboard.org)
        NSPasteboard.general.setString("", forType: NSPasteboard.PasteboardType("org.nspasteboard.ConcealedType"))
        NSPasteboard.general.setString(
            terminal
                ? AssistantSetup.claudeCode(helper: helper, secret: secret)
                : AssistantSetup.json(helper: helper, secret: secret), forType: .string)
        copied = true
    }
}
