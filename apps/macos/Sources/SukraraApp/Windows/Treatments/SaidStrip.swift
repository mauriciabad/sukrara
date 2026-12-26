// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraVoice
import SwiftUI

/// The microphone of Add Treatment, beside the time: a press listens, another one ends it (⌘D). Its names are the ones
/// of the Mac's own Edit menu. Filled and in the accent colour while the microphone is open.
struct DictateButton: View {
    /// nil = this Mac can't (`greyed` says why).
    let voice: TreatmentDictation?
    let greyed: Greyed?
    let press: () -> Void

    var body: some View {
        let on = voice?.isOn ?? false
        let name = on ? L10n.t("Stop Dictation") : L10n.t("Start Dictation")
        Button(action: press) {
            Image(systemName: on ? "microphone.fill" : "microphone")
                .foregroundStyle(on ? AnyShapeStyle(.tint) : AnyShapeStyle(.primary))
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.capsule)
        .keyboardShortcut("d", modifiers: .command)
        .help("\(name) (⌘D)")
        .accessibilityLabel(name)
        .greyed(greyed)
    }
}

/// What was said, as it is heard (and where it can be typed or put right), the language it is heard in, and what wasn't
/// understood or stands in the way, with its way on. It opens with the microphone and stays until the form is closed, so
/// that nothing moves under the pointer on its way to *Save*.
struct SaidStrip: View {
    let voice: TreatmentDictation
    /// The form on screen, which a sentence typed here goes into.
    let form: SaidForm
    /// Return and Escape in the sentence do what they do in the rest of the form: a field of several lines keeps them.
    let submit: () -> Void
    let escape: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: "waveform")
                    .foregroundStyle(voice.isOn ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                    .symbolEffect(.variableColor.iterative, isActive: voice.state == .listening && !reduceMotion)
                    .accessibilityHidden(true)
                TextField(
                    text: Binding(
                        get: { voice.sentence },
                        set: {
                            let text = $0.replacingOccurrences(of: "\n", with: " ")
                            if text != voice.sentence { voice.type(text, in: form) }
                        }),
                    prompt: Text(L10n.t("Say or type: 4 rapid and 18 long-acting")), axis: .vertical
                ) {
                    EmptyView()
                }
                // all of what was heard, to be compared with the form
                .lineLimit(1...4)
                .fixedSize(horizontal: false, vertical: true)
                .textFieldStyle(.roundedBorder)
                .onKeyPress(.return) {
                    submit()
                    return .handled
                }
                .onKeyPress(.escape) {
                    escape()
                    return .handled
                }
                .accessibilityLabel(L10n.t("What you said"))
                language
            }
            if let progress {
                HStack(spacing: 8) {
                    ProgressView(value: progress).accessibilityLabel(L10n.t("Downloading"))
                    Button(L10n.t("Stop")) { voice.cancel() }
                }
            }
            notice
        }
        .onChange(of: voice.state) { old, new in
            // while it listens VoiceOver would talk into the microphone
            if new == .off, old != .off { AccessibilityNotification.Announcement(Self.spoken(voice)).post() }
        }
    }

    private var progress: Double? {
        if case .downloading(let done) = voice.state { done } else { nil }
    }

    private var language: some View {
        Menu {
            Picker(
                L10n.t("Language you speak"),
                selection: Binding(get: { voice.language }, set: { voice.pick($0) })
            ) {
                ForEach(SpokenLanguage.languages, id: \.self) { Text(verbatim: SpokenLanguage.name($0)).tag($0) }
            }
            .pickerStyle(.inline)
        } label: {
            Text(verbatim: voice.language.uppercased())
        }
        .menuStyle(.borderlessButton)
        .fixedSize()
        .help(L10n.t("Language you speak"))
        .accessibilityLabel(L10n.t("Language you speak"))
        .accessibilityValue(SpokenLanguage.name(voice.language))
    }

    @ViewBuilder private var notice: some View {
        let name = SpokenLanguage.name(voice.language, in: L10n.locale)
        switch voice.problem {
        case .microphoneDenied:
            Notice(
                L10n.t("Sukrara can't use the microphone"), text: L10n.t("You can type the sentence instead.")
            ) {
                Button(L10n.t("Open System Settings…"), action: Self.openMicrophoneSettings)
            }
        case .needsDownload:
            VStack(alignment: .leading, spacing: 6) {
                Label(Self.words(.needsDownload, language: name), systemImage: "arrow.down.circle")
                Text(
                    L10n.t(
                        "From Apple, once: a few minutes and up to 1 GB. After that this Mac understands it by itself.")
                )
                .font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                Button(L10n.t("Download")) { voice.download() }
            }
        case .downloaded: Text(Self.words(.downloaded, language: name)).foregroundStyle(.secondary)
        case .some(let problem): Notice(Self.words(problem, language: name))
        case nil: EmptyView()
        }
        // while somebody still speaks half a sentence is no question yet
        if !voice.isOn { questions }
    }

    @ViewBuilder private var questions: some View {
        Group {
            if let unclear = voice.form?.unclear, unclear.why != .odd { Notice(SaidText.why(unclear)) }
            ForEach(voice.form?.otherTime ?? [], id: \.kind) { Notice(Self.otherTime(SaidText.amount($0))) }
        }
    }

    static func words(_ problem: TreatmentDictation.Problem, language: String) -> String {
        switch problem {
        case .microphoneDenied: L10n.t("Sukrara can't use the microphone")
        case .noMicrophone: L10n.t("No microphone found")
        case .needsDownload: L10n.t("\(language) has to be downloaded first")
        case .downloadFailed: L10n.t("\(language) wasn't downloaded. Try again")
        case .languageUnavailable: L10n.t("This Mac can't understand \(language)")
        case .nothingHeard: L10n.t("Nothing heard. Try again, or type it")
        case .failed: L10n.t("Dictation stopped. Try again, or type it")
        case .interrupted: L10n.t("Dictation was interrupted. Press the microphone to go on")
        case .downloaded: L10n.t("\(language) is on this Mac now. Press the microphone to speak")
        }
    }

    private static func otherTime(_ amount: String) -> String {
        L10n.t("\(amount): another time. Add it after saving this")
    }

    /// VoiceOver, once the microphone is closed: what the form holds now, or what went wrong.
    static func spoken(_ voice: TreatmentDictation) -> String {
        if let problem = voice.problem {
            return words(problem, language: SpokenLanguage.name(voice.language, in: L10n.locale))
        }
        guard let form = voice.form else { return "" }
        let amounts = form.fields.amounts.compactMap { kind, amount -> String? in
            guard case .value(let value) = amount, form.filled.contains(kind) else { return nil }
            return SaidText.amount(.init(kind: kind, amount: value), spoken: true)
        }
        let time = form.when.pick == .now ? [] : [WhenButton.label(form.when, now: .now)]
        let odd = form.odd.values.map(SaidText.odd)
        let left = form.otherTime.map { otherTime(SaidText.amount($0, spoken: true)) }
        return (amounts + time + odd + left + (form.unclear.map { $0.why == .odd ? [] : [SaidText.why($0)] } ?? []))
            .joined(separator: ". ")
    }

    private static func openMicrophoneSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Microphone") {
            NSWorkspace.shared.open(url)
        }
    }
}

/// The texts of contracts/assistants/sentences/texts.json (`SaidTextTests`).
enum SaidText {
    static func why(_ unclear: Unclear) -> String {
        let words = unclear.words
        return switch unclear.why {
        case .nothing: L10n.t("No treatment heard. Say, for example: 4 rapid and 45 grams of carbs")
        case .question: L10n.t("That sounds like a question. Say what you took")
        case .denied: L10n.t("There was a “no” in it. Say only what you took")
        case .plan: L10n.t("That sounds like something you haven't taken yet. Save it once you have")
        case .correction: L10n.t("Not clear what to correct. Say all of it again, or change it by hand")
        case .kind: L10n.t("“\(words)”: rapid, long-acting or carbs?")
        case .noAmount: L10n.t("“\(words)”: how much?")
        case .foodWeight: L10n.t("“\(words)” is what the food weighs. How many grams of carbs?")
        case .each: L10n.t("“\(words)”: is that each, or all of it?")
        case .twice: L10n.t("Two amounts of the same kind. Say one")
        case .sameAmount: L10n.t("The other insulin has that same amount. Is it one of them, or both?")
        case .limit: L10n.t("“\(words)” is more than can be saved")
        case .time: L10n.t("Not clear when it was. Check the time")
        case .unknown: L10n.t("Not understood: “\(words)”. Check the amounts")
        case .odd: L10n.t("Check the amount")
        }
    }

    static func odd(_ odd: OddAmount) -> String {
        switch odd {
        case .far: L10n.t("Not your usual amount")
        case .otherInsulin: L10n.t("You usually take this amount of the other insulin")
        }
    }

    /// "18u long-acting insulin"; VoiceOver: "18 units, Long".
    static func amount(_ t: SaidTreatment, spoken: Bool = false) -> String {
        guard spoken else {
            return TreatmentsView.title(Treatment(k: t.kind, a: t.amount, t: 0, u: 0, o: .mac), mine: [])
        }
        let n = TreatmentsView.amount(t.amount)
        let amount = t.kind == .carbs ? L10n.t("\(n) grams") : n == "1" ? L10n.t("1 unit") : L10n.t("\(n) units")
        return "\(TreatmentKindLook.name(t.kind)): \(amount)"
    }
}
