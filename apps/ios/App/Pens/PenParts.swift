// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// "8.5u", large, with its insulin and its time.
struct InjectionLine: View {
    let injection: PenInjection
    let now: Date
    /// false = a new pen, and nobody said yet what is in it.
    var hasKind = true

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                if hasKind { KindMark(kind: injection.kind) }
                Text(verbatim: PenWords.units(injection.units))
                    .font(.largeTitle.weight(.semibold))
                    .monospacedDigit()
            }
            if hasKind { Text(PenWords.kind(injection.kind)) }
            Text(verbatim: PenWords.when(injection.t, now: now)).font(.subheadline).foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            Text(
                verbatim:
                    "\(hasKind ? PenWords.spoken(injection) : PenWords.units(injection.units)), \(PenWords.when(injection.t, now: now))"
            ))
    }
}

/// One injection of a read. Two injections are two of these: they are never added up.
struct InjectionSection: View {
    let injection: PenInjection
    let now: Date
    let isOnly: Bool

    var body: some View {
        Section {
            InjectionLine(injection: injection, now: now)
            if injection.injected.count > 1 {
                ForEach(injection.injected) { DoseLine(dose: $0, now: now) }
            }
            if let typed = injection.replaced { Replaces(typed: typed) }
        } header: {
            Text(
                injection.before != nil
                    ? .pens("An Injection Already Logged, Now with More")
                    : isOnly ? .pens("New Injection") : .pens("Injection"))
        } footer: {
            VStack(alignment: .leading, spacing: 4) {
                if injection.injected.count > 1 { Text(PenWords.together(injection.injected)) }
                if let before = injection.before { Text(.pens("It was \(PenWords.units(before)) until now.")) }
                if injection.primed > 0 { Text(.pens("\(PenWords.units(injection.primed)) primed, not counted.")) }
            }
        }
    }
}

struct Replaces: View {
    let typed: PenTyped

    var body: some View {
        Label {
            Text(
                .pens(
                    "Takes the place of the \(PenWords.units(typed.units)) you logged by hand at \(Words.time(typed.t))"
                ))
        } icon: {
            Image(systemName: "arrow.triangle.swap").foregroundStyle(.secondary)
        }
        .font(.subheadline)
    }
}

struct DoseLine: View {
    let dose: PenDose
    let now: Date

    var body: some View {
        LabeledContent {
            Text(verbatim: PenWords.when(dose.t, now: now)).monospacedDigit()
        } label: {
            Text(verbatim: PenWords.units(dose.units)).monospacedDigit()
            if dose.isNew { Text(.pens("Since the last read")) }
            if dose.incomplete { Text(.pens("The pen marked it as incomplete")) }
        }
        .accessibilityElement(children: .combine)
    }
}

/// A dose, and whether it was priming.
struct DoseRole: View {
    let dose: PenDose
    @Binding var isPrimed: Bool
    let now: Date

    var body: some View {
        Picker(selection: $isPrimed) {
            Text(.pens("Priming")).tag(true)
            Text(.pens("Injected")).tag(false)
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: PenWords.units(dose.units)).monospacedDigit()
                Text(verbatim: PenWords.when(dose.t, now: now)).font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .pickerStyle(.menu)
    }
}

/// A question's choices as rows, on the read's page and on its own. nil = not answered yet.
struct QuestionRows: View {
    let question: PenQuestion
    @Binding var answer: PenAnswer?
    let now: Date

    var body: some View {
        if question.same {
            LabeledContent {
                Text(verbatim: PenWords.when(question.t, now: now))
            } label: {
                Text(.pens("From the pen: \(PenWords.units(question.units))"))
            }
            Picker(selection: $answer) {
                ForEach(question.candidates) { typed in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(.pens("The \(PenWords.units(typed.units)) of \(Words.time(typed.t))"))
                        Text(PenWords.by(typed)).font(.subheadline).foregroundStyle(.secondary)
                    }
                    .tag(PenAnswer?.some(.same(typed.id)))
                }
                Text(.pens("Another injection")).tag(PenAnswer?.some(.same(nil)))
            } label: {
                EmptyView()
            }
            .pickerStyle(.inline)
            .labelsHidden()
        } else {
            ForEach(question.doses) { DoseLine(dose: $0, now: now) }
            Picker(selection: $answer) {
                if question.units > 0 {
                    Text(suggestion).tag(PenAnswer?.some(.primed(suggested)))
                }
                Text(.pens("All priming, log nothing")).tag(PenAnswer?.some(.primed(Set(question.keys))))
            } label: {
                EmptyView()
            }
            .pickerStyle(.inline)
            .labelsHidden()
        }
    }

    /// Android's rules: the last one was injected, those before it were priming.
    private var suggested: Set<String> { Set(question.doses.filter(\.primed).map(\.key)) }

    private var suggestion: LocalizedStringResource {
        suggested.isEmpty
            ? .pens("Injected: log \(PenWords.units(question.units))")
            : .pens("The last one was injected: log \(PenWords.units(question.units))")
    }
}

/// A model nobody has tried yet is compared with its own display before anything of it counts.
struct PenCheckSection: View {
    let pen: Pen
    let now: Date
    let matches: (Pen) -> Void
    let doesNotMatch: (Pen) -> Void

    var body: some View {
        Section {
            if let dose = pen.shows {
                VStack(alignment: .leading, spacing: 4) {
                    Text(.pens("Its display should show")).foregroundStyle(.secondary)
                    Text(verbatim: PenWords.units(dose.units)).font(.largeTitle.weight(.semibold)).monospacedDigit()
                    Text(verbatim: PenWords.when(dose.t, now: now)).foregroundStyle(.secondary)
                }
                .accessibilityElement(children: .combine)
                Button(.pens("It Matches")) { matches(pen) }
                Button(.pens("It Doesn't"), role: .destructive) { doesNotMatch(pen) }
            } else {
                Text(.pens("This pen has no doses yet. Inject with it, then read it again."))
            }
        } header: {
            Text(.pens("Check This Pen Once"))
        } footer: {
            Text(
                .pens(
                    "Nobody has tried Sukrara with a \(pen.model) yet. A wrong dose in your log is worse than none, so compare it with the pen before anything is logged."
                ))
        }
    }
}

/// A pen as it is drawn everywhere: the one chosen, else a plain one.
struct PenPicture: View {
    let look: PenLook
    @ScaledMetric(relativeTo: .body) private var side: CGFloat = 40

    var body: some View {
        Image("pen-\(look.rawValue)").resizable().scaledToFit().frame(width: side, height: side).accessibilityHidden(
            true)
    }
}
