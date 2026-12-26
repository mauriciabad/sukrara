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
        // its name says what it does now: as a switch it would say it twice
        .accessibilityRepresentation { Button(name, action: press) }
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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    HStack(alignment: .firstTextBaseline, spacing: 5) {
                        if voice.state == .listening {
                            Image(systemName: "waveform").accessibilityHidden(true)
                                .symbolEffect(.variableColor.iterative, isActive: !reduceMotion)
                        }
                        Text(title).fixedSize(horizontal: false, vertical: true)
                    }
                    .font(.callout)
                    .foregroundStyle(voice.state == .listening ? .primary : .secondary)
                    Spacer(minLength: 0)
                    language
                }
                sentence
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
        .onChange(of: Told(state: voice.state, unclear: voice.form?.unclear)) { old, new in
            // while it listens VoiceOver would talk into the microphone: a tone says when to speak, as the Mac's own dictation does
            if new.state == .listening, old.state != .listening, NSWorkspace.shared.isVoiceOverEnabled {
                NSSound(named: "Tink")?.play()
            }
            // it ended, or a sentence typed by hand isn't understood
            let asks = new.unclear != nil && new.unclear != old.unclear
            if new.state == .off, old.state != .off || asks, !silent {
                AccessibilityNotification.Announcement(Self.spoken(voice)).post()
            }
        }
    }

    /// What VoiceOver is told about.
    private struct Told: Equatable {
        var state: TreatmentDictation.State
        var unclear: Unclear?
    }

    private var sentence: some View {
        SentenceInput(
            label: L10n.t("What you said"),
            text: Binding(
                get: { voice.sentence },
                set: {
                    let text = $0.replacingOccurrences(of: "\n", with: " ")
                    if text != voice.sentence { voice.type(text, in: form) }
                }),
            clear: voice.canTakeBack ? (L10n.t("Undo what you said"), { voice.type("", in: form) }) : nil,
            submit: submit, escape: escape)
    }

    /// The field's name, and what is going on.
    private var title: String {
        let example = SpokenLanguage.example(voice.language)
        return switch voice.state {
        case .starting: L10n.t("One moment…")
        case .listening where voice.sentence.isEmpty: L10n.t("Listening… Say: “\(example)”")
        case .listening: L10n.t("Listening…")
        case _ where voice.sentence.isEmpty && !hears: L10n.t("Type, for example: “\(example)”")
        case _ where voice.sentence.isEmpty: L10n.t("Say or type: “\(example)”")
        default: L10n.t("What you said")
        }
    }

    /// It can be spoken to now, as far as is known.
    private var hears: Bool {
        if case .downloading = voice.state { return false }
        return switch voice.problem {
        case .microphoneDenied, .noMicrophone, .needsDownload, .downloadFailed, .languageUnavailable: false
        default: true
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
            Text(verbatim: voice.language.uppercased()).foregroundStyle(.secondary)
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
            Notice(L10n.t("Sukrara can't use the microphone")) {
                Button(L10n.t("Open System Settings…"), action: Self.openMicrophoneSettings)
            }
        case .needsDownload:
            VStack(alignment: .leading, spacing: 6) {
                Label(Self.words(.needsDownload, language: name), systemImage: "arrow.down.circle")
                Text(
                    L10n.t(
                        "From Apple, once: a few minutes and up to 1 GB. After that this Mac understands it by itself.")
                )
                .font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                download
            }
        case .downloadFailed: Notice(Self.words(.downloadFailed, language: name)) { download }
        case .downloaded: Text(Self.words(.downloaded, language: name)).foregroundStyle(.secondary)
        case .failed where !voice.sentence.isEmpty: Notice(Self.stopped)
        case .some(let problem): Notice(Self.words(problem, language: name))
        case nil: EmptyView()
        }
        // while somebody still speaks there is no time to read a warning
        if !voice.isOn { questions }
    }

    private var download: some View { Button(L10n.t("Download")) { voice.download() } }

    @ViewBuilder private var questions: some View {
        Group {
            ForEach(odd, id: \.self) { Notice($0) }
            if let unclear = voice.form?.unclear, unclear.why != .odd {
                Notice(SaidText.why(unclear, language: voice.language))
            }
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

    /// Something was understood before: another try adds to it.
    private static var stopped: String { L10n.t("Dictation stopped. Press the microphone to go on") }

    private var odd: [String] { Self.odd(voice, spoken: false) }

    private static func odd(_ voice: TreatmentDictation, spoken: Bool) -> [String] {
        guard let form = voice.form else { return [] }
        return form.fields.amounts.flatMap { kind, amount -> [String] in
            guard case .value(let value) = amount else { return [] }
            return [
                form.odd[kind].map { SaidText.odd($0, kind, value, spoken: spoken) },
                form.cut.contains(kind) ? SaidText.cut(kind, value, spoken: spoken) : nil,
            ].compactMap { $0 }
        }
    }

    /// VoiceOver, once the microphone is closed: what the form holds now, or what went wrong.
    static func spoken(_ voice: TreatmentDictation) -> String {
        let problem = voice.problem.map { problem in
            switch problem {
            case .microphoneDenied:
                words(problem, language: "") + ". " + L10n.t("Open System Settings, or type the sentence")
            case .failed where !voice.sentence.isEmpty: stopped
            default: words(problem, language: SpokenLanguage.name(voice.language, in: L10n.locale))
            }
        }
        // an alert came, or the recogniser failed: what was understood until then is in the form
        guard let form = voice.form, !voice.sentence.isEmpty else { return problem ?? "" }
        let removed = Treatment.Kind.allCases.filter(form.removed.contains)
            .map { L10n.t("Removed: \(TreatmentKindLook.name($0))") }
        let amounts = form.fields.amounts.compactMap { kind, amount -> String? in
            guard case .value(let value) = amount, form.filled.contains(kind) else { return nil }
            let text = SaidText.spoken(kind, value)
            guard !form.times.isEmpty else { return text }
            return "\(text), \(WhenButton.inside(form.times[kind] ?? form.when.pick, now: .now))"
        }
        let isSaid = form.times.isEmpty && (form.when.pick != .now || form.filledTime)
        let time = isSaid ? [WhenButton.label(form.when, now: .now)] : []
        let odd = Self.odd(voice, spoken: true)
        let why = form.isUnderstood ? nil : form.unclear.map { SaidText.why($0, language: voice.language) }
        let unsaved = voice.asksToSave ? L10n.t("Not saved yet. Press Save.") : nil
        let before = [problem].compactMap { $0 }, after = [why, unsaved].compactMap { $0 }
        return (before + removed + amounts + time + odd + after).joined(separator: ". ")
    }

    private static func openMicrophoneSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Microphone") {
            NSWorkspace.shared.open(url)
        }
    }
}

/// The texts of contracts/assistants/sentences/texts.json (`SaidTextTests`).
enum SaidText {
    /// `language`: the one listened to, which its example is in.
    static func why(_ unclear: Unclear, language: String) -> String {
        let sentence = SpokenLanguage.example(language)
        return switch unclear.why {
        case .nothing: L10n.t("No treatment heard. Say, for example: “\(sentence)”")
        case .unknown: L10n.t("Not understood: “\(unclear.words)”. Say, for example: “\(sentence)”")
        case .kind: L10n.t("Of what? Say each amount with its kind: “\(sentence)”")
        case .noAmount: L10n.t("How much? Say each kind with its amount: “\(sentence)”")
        case .twice:
            L10n.t("Two amounts of the same kind. Say the total. To change the one in the form, begin with “no”")
        case .sameAmount:
            L10n.t(
                "The form has that same amount of something else. To change what it is, begin with “no”. If it's both, type it in"
            )
        case .correction: L10n.t("Not clear what to correct. Change it by hand")
        case .limit: L10n.t("That's more than can be saved")
        case .time: L10n.t("Not clear when it was. Say only what it was, “\(sentence)”, and set the time by hand")
        case .odd: L10n.t("Check the amount")
        }
    }

    /// The amount said last, when the sentence may have ended before it did.
    static func cut(_ kind: Treatment.Kind, _ value: Double, spoken: Bool = false) -> String {
        let this = kind == .carbs ? L10n.t("carbs") : kind == .long ? L10n.t("long-acting") : L10n.t("rapid")
        return L10n.t("\(amount(kind, value, spoken: spoken)) of \(this)? The sentence may have been cut off")
    }

    static func odd(_ odd: OddAmount, _ kind: Treatment.Kind, _ value: Double, spoken: Bool = false) -> String {
        let rapid = L10n.t("rapid"), long = L10n.t("long-acting")
        let (this, other) = kind == .carbs ? (L10n.t("carbs"), "") : kind == .long ? (long, rapid) : (rapid, long)
        let amount = amount(kind, value, spoken: spoken)
        return switch odd {
        case .far: L10n.t("\(amount) of \(this)? You haven't logged an amount like that lately")
        case .otherInsulin: L10n.t("\(amount) of \(this)? That's what you usually take of \(other)")
        case .kind: L10n.t("\(amount) of \(this)? Only the amount was said")
        case .amount: L10n.t("Still \(amount)? Only the kind was said")
        case .half: L10n.t("Is it \(amount)? It was heard as a time")
        case .few: L10n.t("Only \(amount)? If you meant portions of 10 g, change it")
        }
    }

    /// "18u", "45g"; VoiceOver: "18 units", "45 grams".
    private static func amount(_ kind: Treatment.Kind, _ value: Double, spoken: Bool) -> String {
        guard kind == .carbs else { return AddTreatmentView.units(value, spoken: spoken) }
        let n = TreatmentsView.amount(value)
        return spoken ? L10n.t("\(n) grams") : "\(n)g"
    }

    /// VoiceOver: "Long: 18 units".
    static func spoken(_ kind: Treatment.Kind, _ value: Double) -> String {
        "\(TreatmentKindLook.name(kind)): \(amount(kind, value, spoken: true))"
    }
}
