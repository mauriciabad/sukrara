// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraVoice
import SwiftUI

/// The microphone of *Add Treatment*: above the keyboard, or at the sheet's foot without one, where the thumb is and where
/// iOS's keyboards have theirs (the one for numbers has none). A tap listens, another one ends it. Its names are the ones of the
/// Mac's *Edit* menu.
struct MicrophoneButton: View {
    let voice: PhoneVoice
    let press: () -> Void

    var body: some View {
        let on = voice.dictation.isOn
        Group {
            if on { button(on).buttonStyle(.glassProminent).tint(.prominent) } else { button(on).buttonStyle(.glass) }
        }
        .buttonBorderShape(.circle)
        .controlSize(.large)
        .greyed(why)
    }

    private func button(_ on: Bool) -> some View {
        Button(action: press) {
            Image(systemName: on ? "microphone.fill" : "microphone")
                .font(.title2)
                .contentTransition(.symbolEffect(.replace))
                .frame(width: 32, height: 32)
        }
        .accessibilityLabel(Text(on ? .voice("Stop Dictation") : .voice("Start Dictation")))
        // VoiceOver doesn't talk into it
        .accessibilityAddTraits(.startsMediaSession)
        .accessibilityIdentifier("microphone")
    }

    private var why: Greyed? {
        if voice.isAlertSounding { return Greyed(reason: .voice("An alert is sounding now")) }
        if case .downloading = voice.dictation.state { return Greyed(reason: .voice("Downloading")) }
        return nil
    }
}

/// What was said, as it is heard and where it can be typed or put right, the language it is heard in, and what wasn't understood or
/// stands in the way, with its way on. It opens with the microphone and stays until the form is closed.
struct SaidRow: View {
    let voice: PhoneVoice
    /// The form on screen, which a sentence typed here goes into.
    let form: SaidForm
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
    @FocusState private var isTyping: Bool

    private var dictation: TreatmentDictation { voice.dictation }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Image(systemName: "waveform")
                    .foregroundStyle(dictation.state == .listening ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                    .symbolEffect(
                        .variableColor.iterative, isActive: dictation.state == .listening && !reduceMotion
                    )
                    .accessibilityHidden(true)
                sentence
                language
            }
            notice
        }
        .onChange(of: dictation.state) { old, new in
            // while it listens VoiceOver would talk into the microphone
            if new == .off, old != .off { AccessibilityNotification.Announcement(SaidWords.spoken(voice)).post() }
        }
    }

    private var sentence: some View {
        TextField(
            text: Binding {
                dictation.sentence
            } set: { text in
                // a field of more than one line takes the keyboard's *Done* for a new one
                let line = text.replacing("\n", with: "")
                if line != text { isTyping = false }
                if line != dictation.sentence { dictation.type(line, in: form) }
            },
            prompt: Text(.voice("Say or type: \(SpokenLanguage.example(dictation.language))")), axis: .vertical
        ) {
            Text(.voice("What you said"))
        }
        .lineLimit(1...4)
        .submitLabel(.done)
        .focused($isTyping)
    }

    private var language: some View {
        Menu {
            Picker(selection: Binding(get: { dictation.language }, set: { voice.pick($0) })) {
                ForEach(SpokenLanguage.languages, id: \.self) { Text(verbatim: SpokenLanguage.name($0)).tag($0) }
            } label: {
                Text(.voice("Language you speak"))
            }
            .pickerStyle(.inline)
        } label: {
            HStack(spacing: 4) {
                Text(verbatim: dictation.language.uppercased())
                Image(systemName: "chevron.up.chevron.down").imageScale(.small)
            }
            .padding(.vertical, 6)
            .contentShape(.rect)
        }
        .accessibilityLabel(Text(.voice("Language you speak")))
        .accessibilityValue(Text(verbatim: SpokenLanguage.name(dictation.language)))
    }

    @ViewBuilder private var notice: some View {
        if case .downloading(let done) = dictation.state {
            HStack(spacing: 12) {
                ProgressView(value: done).accessibilityLabel(Text(.voice("Downloading")))
                Button(.voice("Stop")) { dictation.cancel() }.buttonStyle(.borderless)
            }
        }
        switch dictation.problem {
        case .microphoneDenied:
            Said(.microphoneDenied, dictation.language, more: .voice("You can type the sentence instead."))
            Button(.voice("Open Settings")) {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            }
            .buttonStyle(.borderless)
        case .needsDownload:
            Said(
                .needsDownload, dictation.language,
                more: .voice(
                    "From Apple, once: a few minutes and up to 1 GB. After that this iPhone understands it by itself."))
            Button(.voice("Download")) { dictation.download() }.buttonStyle(.borderless)
        case .some(let problem): Said(problem, dictation.language)
        case nil: EmptyView()
        }
        // while somebody speaks the rest of the sentence may still answer it
        if !dictation.isOn {
            if let unclear = dictation.form?.unclear, unclear.why != .odd {
                SaidLine(text: SaidWords.why(unclear.why, unclear.words, in: dictation.language))
            }
            ForEach(dictation.form?.otherTime ?? [], id: \.kind) { SaidLine(text: SaidWords.otherTime($0)) }
        }
    }
}

/// One thing to know about what was said.
private struct SaidLine: View {
    let text: String
    var more: String?
    var isProblem = true

    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: text)
                if let more { Text(verbatim: more).foregroundStyle(.secondary) }
            }
            .fixedSize(horizontal: false, vertical: true)
        } icon: {
            Image(systemName: isProblem ? "exclamationmark.triangle.fill" : "checkmark")
                .foregroundStyle(isProblem ? AnyShapeStyle(.caution) : AnyShapeStyle(.secondary))
                .accessibilityHidden(true)
        }
        .font(.subheadline)
        .accessibilityElement(children: .combine)
    }
}

/// What stands in the way of the microphone.
private struct Said: View {
    let problem: TreatmentDictation.Problem
    let language: String
    let more: LocalizedStringResource?

    init(_ problem: TreatmentDictation.Problem, _ language: String, more: LocalizedStringResource? = nil) {
        self.problem = problem
        self.language = language
        self.more = more
    }

    var body: some View {
        SaidLine(
            text: SaidWords.problem(problem, language: SpokenLanguage.name(language)),
            more: more.map { String(localized: $0) },
            isProblem: problem != .downloaded && problem != .needsDownload)
    }
}
