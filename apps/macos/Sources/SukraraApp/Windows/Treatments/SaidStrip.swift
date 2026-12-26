// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraVoice
import SwiftUI

/// The microphone of Add Treatment, at the end of the title line: a press listens, another one ends it (⌘D). Its names are the
/// ones of the Mac's own Edit menu. On (the accent's button) only while the microphone hears; until then it says it is starting.
struct DictateButton: View {
    /// nil = this Mac can't (`greyed` says why).
    let voice: TreatmentDictation?
    let greyed: Greyed?
    let press: () -> Void

    var body: some View {
        let name = voice?.isOn == true ? L10n.t("Stop Dictation") : L10n.t("Start Dictation")
        Toggle(isOn: Binding(get: { voice?.state == .listening }, set: { _ in press() })) {
            Image(systemName: "microphone.fill")
                .opacity(voice?.state == .starting ? 0 : 1)
                .overlay { if voice?.state == .starting { ProgressView().controlSize(.small) } }
        }
        .toggleStyle(.button)
        .buttonBorderShape(.capsule)
        .keyboardShortcut("d", modifiers: .command)
        .help("\(name) (⌘D)")
        .accessibilityLabel(name)
        .greyed(greyed)
    }
}

/// What was said, as it is heard (and where it can be typed or put right), the language it is heard in, and what wasn't
/// understood or stands in the way, with its way on. It opens with the microphone and stays until the form is closed.
struct SaidStrip: View {
    let voice: TreatmentDictation
    /// The form on screen, which a sentence typed here goes into.
    let form: SaidForm
    /// *Save* waits, or the form is being left: what ends then isn't told to VoiceOver from here.
    let silent: Bool
    /// Return and Escape in the sentence do what they do in the rest of the form: a field of several lines keeps them.
    let submit: () -> Void
    let escape: () -> Void
    @FocusState private var typing: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                sentence
                language
            }
            if let progress {
                VStack(alignment: .leading, spacing: 4) {
                    Text(Self.downloading(voice)).font(.callout).foregroundStyle(.secondary)
                    HStack(spacing: 8) {
                        ProgressView(value: progress).accessibilityLabel(Self.downloading(voice))
                        Button(L10n.t("Stop")) { voice.cancel() }
                    }
                }
            }
            notice
        }
        .onChange(of: voice.state) { old, new in
            // while it listens VoiceOver would talk into the microphone: a tone says when to speak, as the Mac's own dictation does
            if new == .listening, NSWorkspace.shared.isVoiceOverEnabled { NSSound(named: "Tink")?.play() }
            if new == .off, old != .off, !silent {
                AccessibilityNotification.Announcement(Self.spoken(voice)).post()
            }
        }
    }

    private var sentence: some View {
        TextField(
            text: Binding(
                get: { voice.sentence },
                set: {
                    let text = $0.replacingOccurrences(of: "\n", with: " ")
                    if text != voice.sentence { voice.type(text, in: form) }
                }), prompt: Text(prompt), axis: .vertical
        ) {
            EmptyView()
        }
        .lineLimit(1...4)
        .focused($typing)
        .onKeyPress(.return) {
            submit()
            return .handled
        }
        .onKeyPress(.escape) {
            escape()
            return .handled
        }
        .accessibilityLabel(L10n.t("What you said"))
        .padding(.trailing, voice.sentence.isEmpty ? 0 : 18)
        .modifier(SentenceBox(focused: typing))
        .overlay(alignment: .trailing) {
            if !voice.sentence.isEmpty, !voice.isOn {
                Button {
                    voice.type("", in: form)
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
                }
                .buttonStyle(.borderless)
                .padding(.trailing, 6)
                .help(L10n.t("Undo what you said"))
                .accessibilityLabel(L10n.t("Undo what you said"))
            }
        }
    }

    private var prompt: String {
        let example = SpokenLanguage.example(voice.language)
        return switch voice.state {
        case .starting: L10n.t("One moment…")
        case .listening: L10n.t("Listening… \(example)")
        default: L10n.t("Say or type: \(example)")
        }
    }

    private var progress: Double? {
        if case .downloading(let done) = voice.state { done } else { nil }
    }

    static func downloading(_ voice: TreatmentDictation) -> String {
        L10n.t("Downloading \(SpokenLanguage.name(voice.language, in: L10n.locale))…")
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
                download
            }
        case .downloadFailed: Notice(Self.words(.downloadFailed, language: name)) { download }
        case .downloaded: Text(Self.words(.downloaded, language: name)).foregroundStyle(.secondary)
        case .some(let problem): Notice(Self.words(problem, language: name))
        case nil: EmptyView()
        }
        // while somebody still speaks half a sentence is no question yet
        if !voice.isOn { questions }
    }

    private var download: some View { Button(L10n.t("Download")) { voice.download() } }

    @ViewBuilder private var questions: some View {
        Group {
            ForEach(odd, id: \.self) { Notice($0) }
            if let unclear = voice.form?.unclear, unclear.why != .odd {
                Notice(SaidText.why(unclear, language: voice.language))
            }
            ForEach(voice.form?.otherTime ?? [], id: \.kind) { Notice(Self.otherTime($0)) }
        }
    }

    static func words(_ problem: TreatmentDictation.Problem, language: String) -> String {
        switch problem {
        case .microphoneDenied: L10n.t("Sukrara can't use the microphone")
        case .noMicrophone: L10n.t("No microphone found. You can type the sentence instead")
        case .needsDownload: L10n.t("\(language) has to be downloaded first")
        case .downloadFailed: L10n.t("\(language) wasn't downloaded. Try again")
        case .languageUnavailable: L10n.t("This Mac can't understand \(language). You can type the sentence instead")
        case .nothingHeard: L10n.t("Nothing heard. Try again, or type it")
        case .failed: L10n.t("Dictation stopped. Try again, or type it")
        case .interrupted: L10n.t("Dictation was interrupted. Press the microphone to go on")
        case .downloaded: L10n.t("\(language) is on this Mac now. Press the microphone to speak")
        }
    }

    private static func otherTime(_ t: SaidTreatment, spoken: Bool = false) -> String {
        let time = WhenButton.label(t.time.map { TreatmentForm.When($0) } ?? .init(), now: .now)
        return L10n.t("\(SaidText.amount(t, spoken: spoken)) · \(time): comes next, once this is saved")
    }

    private var odd: [String] { Self.odd(voice, spoken: false) }

    private static func odd(_ voice: TreatmentDictation, spoken: Bool) -> [String] {
        guard let form = voice.form else { return [] }
        return form.fields.amounts.compactMap { kind, amount in
            guard let odd = form.odd[kind], case .value(let value) = amount else { return nil }
            return SaidText.odd(odd, kind, value, spoken: spoken)
        }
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
        let odd = Self.odd(voice, spoken: true)
        let left = form.otherTime.map { otherTime($0, spoken: true) }
        return
            (amounts + time + odd + left
            + (form.unclear.map { $0.why == .odd ? [] : [SaidText.why($0, language: voice.language)] } ?? []))
            .joined(separator: ". ")
    }

    private static func openMicrophoneSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Microphone") {
            NSWorkspace.shared.open(url)
        }
    }
}

/// A text field's look around one that grows with its text, which the system's bordered one doesn't: all of what was heard
/// has to be seen, to be compared with the form.
private struct SentenceBox: ViewModifier {
    let focused: Bool
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        content
            .textFieldStyle(.plain)
            .padding(.horizontal, 7)
            .padding(.vertical, 4)
            .background(.white.opacity(scheme == .dark ? 0.12 : 1), in: .rect(cornerRadius: 6))
            .overlay {
                RoundedRectangle(cornerRadius: 6)
                    .strokeBorder(
                        Color(nsColor: focused ? .keyboardFocusIndicatorColor : .separatorColor),
                        lineWidth: focused ? 3 : 1)
            }
    }
}

/// The texts of contracts/assistants/sentences/texts.json (`SaidTextTests`).
enum SaidText {
    /// `language`: the one listened to, which its example is in.
    static func why(_ unclear: Unclear, language: String) -> String {
        let words = unclear.words, sentence = SpokenLanguage.example(language)
        let carbs = SpokenLanguage.example(language, carbs: true)
        return switch unclear.why {
        case .nothing: L10n.t("No treatment heard. Say, for example: “\(sentence)”")
        case .question: L10n.t("That sounds like a question. Say what you took")
        case .denied: L10n.t("There was a “no” in it. Say only what you took")
        case .plan: L10n.t("That sounds like something you haven't taken yet. Save it once you have")
        case .correction: L10n.t("Not clear what to correct. Say all of it again, or change it by hand")
        case .kind: L10n.t("“\(words)” of what? Say the amount and the kind together: “\(sentence)”")
        case .noAmount: L10n.t("“\(words)”: the amount is missing. Say both together: “\(sentence)”")
        case .foodWeight: L10n.t("“\(words)” is what the food weighs. Say its carbs: “\(carbs)”")
        case .each: L10n.t("“\(words)”: each, or all of it? Say the total: “\(carbs)”")
        case .twice: L10n.t("Two amounts of the same kind. Say the total")
        case .sameAmount: L10n.t("The other insulin has that same amount. If you took only one, remove the other")
        case .limit: L10n.t("“\(words)” is more than can be saved")
        case .time: L10n.t("Not clear when it was. Check the time")
        case .unknown: L10n.t("Not understood: “\(words)”. Check the amounts")
        case .odd: L10n.t("Check the amount")
        }
    }

    static func odd(_ odd: OddAmount, _ kind: Treatment.Kind, _ amount: Double, spoken: Bool = false) -> String {
        let names = [L10n.t("rapid"), L10n.t("long-acting")]
        let (this, other) = kind == .long ? (names[1], names[0]) : (names[0], names[1])
        return switch odd {
        case .far: L10n.t("Not your usual amount")
        case .otherInsulin:
            L10n.t(
                "\(AddTreatmentView.units(amount, spoken: spoken)) of \(this)? That's what you usually take of \(other)"
            )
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
