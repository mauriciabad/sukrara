// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SwiftUI

/// The words of the one question about a pump (docs/44 "Whose pump"; Android `WhosePumpDialog`): by the name of the person
/// whose glucose shows, else by the site it comes from, else as *Is it the same person?*. The Mac doesn't ask whose the
/// glucose is, so it never says *yours*.
struct PumpQuestion: Equatable {
    let title: String
    let text: String
    let same: String
    let another: String

    init(_ pump: AccountPump) {
        let follows =
            pump.follows.map { L10n.t("This EasyView account follows \($0).") }
            ?? L10n.t("This EasyView account follows someone.")
        let rule: String
        if let name = pump.shownName {
            title = L10n.t("Is this \(name)'s pump?")
            rule = L10n.t(
                "The pump shows beside \(name)'s glucose only if it's the same person's: another person's active insulin would be dangerous."
            )
            same = L10n.t("It's \(name)'s")
        } else {
            title = L10n.t("Is it the same person?")
            rule =
                pump.site.map {
                    L10n.t(
                        "The pump shows beside the glucose from \($0) only if it's the same person's: another person's active insulin would be dangerous."
                    )
                }
                ?? L10n.t(
                    "The pump shows beside the glucose only if it's the same person's: another person's active insulin would be dangerous."
                )
            same = L10n.t("Same Person")
        }
        another = L10n.t("Someone Else's")
        text = follows + " " + rule
    }

    /// *Ana's*, *Someone else's: not shown*: the *Whose Pump* row's value.
    static func value(_ pump: AccountPump) -> String {
        switch pump.said {
        case true: pump.shownName.map { L10n.t("\($0)'s") } ?? L10n.t("Same person")
        case false: L10n.t("Someone else's")
        default: pump.asks ? L10n.t("Not said yet") : L10n.t("Not known")
        }
    }
}

/// Asks whose pump it is, once by itself while Settings › Source or the pump's page is open (`AccountPump.asks`): again for
/// another person or account, not after *Cancel* (*Whose Pump* on the pump's page asks any time; the pump stays hidden).
/// `asking`: opened by that row. `quiet`: another view of the window asks now. The answer is about the question on screen:
/// one that changed meanwhile takes none.
struct PumpWhoseAlert: ViewModifier {
    let model: SettingsModel
    var quiet = false
    @Binding var asking: Bool

    func body(content: Content) -> some View {
        let asked = quiet ? nil : model.pumpQuestion(asking: asking)
        let words = asked.map(PumpQuestion.init)
        content
            .alert(
                words?.title ?? "", isPresented: Binding(get: { asked != nil }, set: { if !$0 { close(asked) } }),
                presenting: asked
            ) { p in
                let words = PumpQuestion(p)
                Button(words.same) { answer(p, same: true) }
                Button(words.another) { answer(p, same: false) }
                // the safe way out: Return and Escape both leave the pump hidden
                Button(L10n.t("Cancel"), role: .cancel) { close(p) }.keyboardShortcut(.defaultAction)
            } message: { p in
                Text(PumpQuestion(p).text)
            }
    }

    private func answer(_ pump: AccountPump, same: Bool) {
        model.pumpNotNow = pump
        asking = false
        model.answerPump(pump, same)
        NSHapticFeedbackManager.defaultPerformer.perform(.levelChange, performanceTime: .now)
    }

    private func close(_ pump: AccountPump?) {
        if let pump { model.pumpNotNow = pump }
        asking = false
    }
}

extension SettingsModel {
    /// The pump to ask about now: the one in use, when somebody should say whose it is (or wants to: `asking`), nobody
    /// closed this question, and this Mac can tell whose glucose it shows.
    func pumpQuestion(asking: Bool) -> AccountPump? {
        let now = sourceNow()
        guard now.pump == .medtrum, let pump = now.account, let shown = pump.shown else { return nil }
        if asking { return pump }
        return pump.asks && (pumpNotNow?.id != pump.id || pumpNotNow?.shown != shown) ? pump : nil
    }
}

/// On the pump's own page (Android `WhosePumpGroup`): *Not shown* with the whole reason while it isn't, then *Whose Pump*, which
/// asks any time. Nobody signed in: nothing to ask about yet.
struct PumpWhoseSection<Header: View>: View {
    let model: SettingsModel
    @ViewBuilder var header: () -> Header
    @State private var asking = false

    var body: some View {
        let now = model.sourceNow()
        Section {
            if let account = now.account {
                if now.held != nil {
                    Notice(L10n.t("Not shown"), text: Self.reason(account, now.kind), tone: .note)
                }
                LabeledContent {
                    HStack {
                        Text(PumpQuestion.value(account))
                        Button(account.said == nil ? L10n.t("Answer…") : L10n.t("Change…")) { asking = true }
                            .greyed(
                                .unless(account.shown != nil, L10n.t("Sukrara can't tell whose glucose this Mac shows"))
                            )
                    }
                } label: {
                    ServiceLabel(L10n.t("Whose Pump"), symbol: "person.crop.circle")
                }
            } else {
                Text(L10n.t("Sukrara reads it from its EasyView account, and asks whose pump it is before it shows."))
                    .foregroundStyle(.secondary)
            }
        } header: {
            header()
        }
        .modifier(PumpWhoseAlert(model: model, asking: $asking))
    }

    static func reason(_ pump: AccountPump, _ kind: SourceKind?) -> String {
        guard pump.shown != nil else {
            guard kind == .lanJuggluco else {
                return L10n.t("This Mac shows nobody's glucose yet. Once it does, Sukrara asks if this is their pump.")
            }
            return L10n.t(
                "Juggluco on this network doesn't say whose glucose it sends, so Sukrara can't tell if this pump is that person's. Another person's active insulin would be dangerous."
            )
        }
        return pump.said == false
            ? L10n.t(
                "You said it's someone else's: another person's active insulin beside this glucose would be dangerous.")
            : L10n.t(
                "An EasyView account follows someone. Until you say if that's the person whose glucose you see, this pump doesn't show: another person's active insulin would be dangerous."
            )
    }
}
