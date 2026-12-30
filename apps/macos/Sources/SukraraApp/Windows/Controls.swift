// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// The Mac's shared input controls: every text field, number field and dialog button row is one of these, so each kind
// of interaction looks and works the same everywhere (#181; `ControlsTests` keeps every other file off the raw
// controls).

/// THE text field of the Mac: no placeholder (the owner, #181: "remove all placeholders"; Apple's Human Interface
/// Guidelines, Text fields: a placeholder is no label, it disappears as soon as someone types). Its name is the label
/// the caller shows beside or above it, and what VoiceOver reads. `secure`: a password-style field. `content`: what it
/// holds for AutoFill (`.username`, `.password`: the Passwords app and password managers offer the saved sign-in).
struct TextInput: View {
    let label: String
    @Binding var text: String
    var secure = false
    var content: NSTextContentType? = nil

    var body: some View {
        Group {
            if secure {
                SecureField(text: $text) { EmptyView() }
            } else {
                TextField(text: $text) { EmptyView() }
            }
        }
        .textContentType(content)
        .textFieldStyle(.roundedBorder)
        .accessibilityLabel(label)
    }
}

/// THE field for a sentence (Add Treatment's *what you said*): it grows with its text, up to four lines, as all of it has to be
/// seen, which the system's bordered field doesn't; so it draws that look itself. Its name stands above it, as every field's.
/// Return and Escape do what they do in the rest of the form (`submit`, `escape`): a field of several lines would keep them.
/// `clear`: the button that empties it, with what that does.
struct SentenceInput: View {
    let label: String
    @Binding var text: String
    var clear: (name: String, act: () -> Void)?
    let submit: () -> Void
    let escape: () -> Void
    @FocusState private var typing: Bool
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        TextField(text: $text, axis: .vertical) { EmptyView() }
            .lineLimit(1...4)
            .textFieldStyle(.plain)
            .focused($typing)
            .onKeyPress(.return) {
                submit()
                return .handled
            }
            .onKeyPress(.escape) {
                escape()
                return .handled
            }
            .accessibilityLabel(label)
            .padding(.leading, 7)
            .padding(.trailing, clear == nil ? 7 : 25)
            .padding(.vertical, 4)
            .background(.white.opacity(scheme == .dark ? 0.12 : 1), in: .rect(cornerRadius: 6))
            .overlay {
                RoundedRectangle(cornerRadius: 6)
                    .strokeBorder(
                        Color(nsColor: typing ? .keyboardFocusIndicatorColor : .separatorColor),
                        lineWidth: typing ? 3 : 1)
            }
            .overlay(alignment: .trailing) {
                if let clear {
                    Button(action: clear.act) {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
                    }
                    .buttonStyle(.borderless)
                    .padding(.trailing, 6)
                    .help(clear.name)
                    .accessibilityLabel(clear.name)
                }
            }
    }
}

/// THE search field of the Mac: Apple's own (its magnifier, its clear button, Escape empties it), which a sheet can have
/// where `.searchable` needs a window's toolbar. `label` says what can be searched, in the empty field (Human Interface
/// Guidelines, Search fields) and to VoiceOver.
struct SearchInput: NSViewRepresentable {
    let label: String
    @Binding var text: String

    func makeNSView(context: Context) -> NSSearchField {
        let field = NSSearchField()
        field.placeholderString = label
        field.setAccessibilityLabel(label)
        field.sendsSearchStringImmediately = true
        field.delegate = context.coordinator
        return field
    }

    func updateNSView(_ field: NSSearchField, context: Context) {
        context.coordinator.text = $text
        if field.stringValue != text { field.stringValue = text }
    }

    func makeCoordinator() -> Coordinator { Coordinator(text: $text) }

    final class Coordinator: NSObject, NSSearchFieldDelegate {
        var text: Binding<String>
        init(text: Binding<String>) { self.text = text }

        func controlTextDidChange(_ note: Notification) {
            if let field = note.object as? NSSearchField { text.wrappedValue = field.stringValue }
        }
        func searchFieldDidEndSearching(_ sender: NSSearchField) { text.wrappedValue = "" }
    }
}

/// THE number field of the Mac (Human Interface Guidelines, Text fields and Steppers): a field that keeps only what a
/// number can hold (`keep`), a stepper beside it and the unit after it; the Up and Down arrow keys step too. `text` is
/// what was typed (the forms check it as it is typed); `step` is what one click up (+1) or down (−1) does (`stepped`
/// for a field whose text is its value). `invalid` outlines it in red. `focus` / `focusValue`: the form's focus.
struct NumberField<Focus: Hashable>: View {
    let label: String
    @Binding var text: String
    let unit: String
    let step: (_ sign: Double) -> Void
    var keep: (String) -> String = { $0 }
    var invalid = false
    var width: CGFloat? = 70
    var submit: () -> Void = {}
    var focus: FocusState<Focus>.Binding?
    var focusValue: Focus?

    var body: some View {
        HStack(spacing: 4) {
            field
                .frame(width: width)
                .frame(maxWidth: width == nil ? .infinity : nil)
            Stepper("", onIncrement: { step(1) }, onDecrement: { step(-1) })
                .labelsHidden()
                .accessibilityLabel(L10n.t("Adjust \(label)"))
            if !unit.isEmpty { Text(unit).foregroundStyle(.secondary).accessibilityHidden(true) }
        }
    }

    @ViewBuilder private var field: some View {
        let input = TextInput(label: label, text: Binding(get: { text }, set: { text = keep($0) }))
            .monospacedDigit()
            .multilineTextAlignment(.trailing)
            .onSubmit(submit)
            .onKeyPress(.upArrow) {
                step(1)
                return .handled
            }
            .onKeyPress(.downArrow) {
                step(-1)
                return .handled
            }
            .overlay(RoundedRectangle(cornerRadius: 5).stroke(invalid ? Color.red : .clear))
        if let focus, let focusValue {
            input.focused(focus, equals: focusValue)
        } else {
            input
        }
    }

    /// `text` one step of `by` further (a negative `by` steps down) on the step's grid (4.3 + 0.5 → 4.5), kept in
    /// `range`, from the typed value (`,` or `.` as the decimal mark); from nothing, up gives one step, down the lowest
    /// value. Written with up to `decimals` decimals ("4", "4.5").
    static func stepped(_ text: String, by: Double, in range: ClosedRange<Double>, decimals: Int = 0) -> String {
        let s = abs(by)
        let typed = Double(text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: "."))
        let next: Double =
            if let typed {
                by > 0 ? ((typed / s + 1e-9).rounded(.down) + 1) * s : ((typed / s - 1e-9).rounded(.up) - 1) * s
            } else {
                by > 0 ? s : range.lowerBound
            }
        let k = pow(10, Double(decimals))
        let v = (min(max(next, range.lowerBound), range.upperBound) * k).rounded() / k
        return v.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(v)) : String(format: "%.\(decimals)f", v)
    }
}

extension NumberField where Focus == Bool {
    init(
        label: String, text: Binding<String>, unit: String, step: @escaping (Double) -> Void,
        keep: @escaping (String) -> String = { $0 }, invalid: Bool = false, width: CGFloat? = 70,
        submit: @escaping () -> Void = {}
    ) {
        self.init(
            label: label, text: text, unit: unit, step: step, keep: keep, invalid: invalid, width: width,
            submit: submit, focus: nil, focusValue: nil)
    }
}

/// THE closing row of the Mac's sheets, popovers and small windows (Human Interface Guidelines, Buttons and Sheets):
/// anything `leading` on the left, then Cancel (Escape) and the action (Return: the default button, in the accent
/// colour), at the regular size: style, not size, marks the preferred choice. `returnConfirms` false: an action that a
/// reflex Return must not take (Follow someone) stays a plain button. Without `cancel` the row has only its action
/// (Done on a settings sheet), and Escape does it too; without `action`, only Cancel. `destructive`: the action deletes
/// or ends something (Stop Following): in red, and never the default button. `greyed`: why it can't be pressed yet.
/// `escape`: what Escape does instead while something is open in the form (the time): it closes that first, and the
/// Cancel button still cancels.
struct DialogButtons<Leading: View>: View {
    let action: String?
    var greyed: Greyed? = nil
    var returnConfirms = true
    var destructive = false
    var escape: (() -> Void)?
    let cancel: (() -> Void)?
    let confirm: () -> Void
    @ViewBuilder var leading: () -> Leading

    var body: some View {
        HStack {
            leading()
            Spacer()
            if let cancel {
                Button(L10n.t("Cancel"), role: .cancel, action: cancel)
                    .keyboardShortcut(escape == nil ? .cancelAction : nil)
            }
            if let action {
                Button(action, role: destructive ? .destructive : nil, action: confirm)
                    .keyboardShortcut(returnConfirms && !destructive ? .defaultAction : nil)
                    .greyed(greyed)
            }
        }
        .controlSize(.regular)
        .background {
            // Escape closes a Done-only sheet as Done does
            if let key = escape ?? (cancel == nil ? confirm : nil) {
                Button("", action: key).keyboardShortcut(.cancelAction).opacity(0).frame(width: 0, height: 0)
                    .accessibilityHidden(true)
            }
        }
    }
}

extension DialogButtons where Leading == EmptyView {
    init(
        _ action: String?, greyed: Greyed? = nil, returnConfirms: Bool = true, destructive: Bool = false,
        escape: (() -> Void)? = nil, cancel: (() -> Void)?, confirm: @escaping () -> Void
    ) {
        self.init(
            action: action, greyed: greyed, returnConfirms: returnConfirms, destructive: destructive, escape: escape,
            cancel: cancel, confirm: confirm, leading: { EmptyView() })
    }
}

extension DialogButtons {
    init(
        _ action: String?, greyed: Greyed? = nil, returnConfirms: Bool = true, escape: (() -> Void)? = nil,
        cancel: (() -> Void)?, confirm: @escaping () -> Void, @ViewBuilder leading: @escaping () -> Leading
    ) {
        self.init(
            action: action, greyed: greyed, returnConfirms: returnConfirms, escape: escape, cancel: cancel,
            confirm: confirm, leading: leading)
    }
}

/// THE notice of the Mac (the owner, 2026-11-15: warnings that are alike must be one shared component; Android's
/// `NoticeCard`): every warning or error in a form, a window or the panel is a `Notice`, so they read the same
/// everywhere. The tone's symbol in its colour, the words at full contrast beside it (Human Interface Guidelines,
/// Color: never colour alone, text in the label colour), an optional explanation in the secondary colour under the
/// title, then its buttons. `ControlsTests` keeps every other file off the warning symbols.
struct Notice<Actions: View>: View {
    enum Tone {
        /// Something to fix; nothing has failed yet (a blocked feature, notifications off).
        case warning
        /// Something failed (settings that couldn't be read, a follow that didn't work).
        case error
        /// A note on what is shown, not a fault (a report over too little data): the warning's symbol in the text's own
        /// colour, never an accent, so it is only as loud as the words beside it (the report sets their size and colour).
        case note
        /// A suggestion (the card guide's tip): the question mark in the text's own colour, nothing to fix.
        case tip

        var symbol: String {
            switch self {
            case .warning, .note: "exclamationmark.triangle.fill"
            case .error: "exclamationmark.octagon.fill"
            case .tip: "questionmark.circle"
            }
        }

        /// The symbol's colour; nil = the text's.
        var color: Color? {
            switch self {
            case .warning: .orange
            case .error: .red
            case .note, .tip: nil
            }
        }
    }

    let title: String
    var text: String? = nil
    var tone: Tone = .warning
    /// On the notice surface (the panel module's, as `UpdateNotice`): a notice that has to stand out where it sits.
    var boxed = false
    @ViewBuilder var actions: () -> Actions
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        if boxed {
            content
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background { PanelView.module(scheme: scheme, increased: contrast == .increased) }
        } else {
            content
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    if let text {
                        Text(text).font(.caption).foregroundStyle(.secondary)
                    }
                }
            } icon: {
                if let color = tone.color {
                    Image(systemName: tone.symbol).foregroundStyle(color)
                } else {
                    Image(systemName: tone.symbol)
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            actions()
        }
        .accessibilityElement(children: .contain)
    }
}

extension Notice where Actions == EmptyView {
    init(_ title: String, text: String? = nil, tone: Tone = .warning, boxed: Bool = false) {
        self.init(title: title, text: text, tone: tone, boxed: boxed) { EmptyView() }
    }
}

extension Notice {
    init(
        _ title: String, text: String? = nil, tone: Tone = .warning, @ViewBuilder actions: @escaping () -> Actions
    ) {
        self.init(title: title, text: text, tone: tone, actions: actions)
    }
}

/// THE update notice of the Mac (docs/48 "When versions differ"; Android's `updateBanner` / `UpdateNotice`): another
/// Sukrara speaks another version. One card wherever it shows (the panel under the glucose, the Follow window), one step
/// off what is behind it (the panel card's module: 12 pt corners, an outline with Increase Contrast): the update symbol
/// in the warning colour beside the title that names the app to update, the text that says what happens until then,
/// and one *Update…* at the trailing edge, where a dialog's action sits (`update` nil: another person updates, nothing
/// to press; it ends by itself). VoiceOver reads the title and text as one element, then the button. It appears and
/// leaves with `UpdateNotice.transition`; no haptic (the Mac's are for what a finger moves on the trackpad).
struct UpdateNotice: View {
    let title: String
    let text: String
    var update: (() -> Void)?
    /// A quieter way out before *Update…* where the notice stands for a whole choice (a nearby offer's *Not now*).
    var secondary: (label: String, action: () -> Void)?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Image(systemName: Self.symbol)
                    .imageScale(.large)
                    .foregroundStyle(.orange)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text(title)
                        .font(.headline)
                    Text(text)
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            if update != nil || secondary != nil {
                HStack {
                    Spacer(minLength: 0)
                    if let secondary { Button(secondary.label, action: secondary.action) }
                    if let update { Button(L10n.t("Update…"), action: update) }
                }
            }
        }
        .padding(12)
        .background { PanelView.module(scheme: scheme, increased: contrast == .increased) }
        .accessibilityElement(children: .contain)
    }

    /// The update symbol (Android's `ds_ic_update`: a clock with an arrow around it).
    static let symbol = "clock.arrow.circlepath"

    /// In and out: it grows from its top edge as it fades in (reduced motion: the fade alone).
    static func transition(reduceMotion: Bool) -> AnyTransition {
        reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.96, anchor: .top))
    }
}

/// A question with an answer that joins, overwrites or ends something for good, or counts insulin twice, where a reflex
/// Return must not give it:
/// Return and Escape both take `cancel`. A system dialog can't do that (seen on macOS 27): its first plain button is the
/// default wherever *Cancel* stands, and once *Cancel* is the default, Escape does nothing. A dialog whose answer has the
/// destructive role is fine as it is: Return does nothing there.
struct Question {
    struct Answer {
        let title: String
        var destructive = false
        let act: () -> Void
    }

    let title: String
    let text: String
    /// What VoiceOver says for `text`, when that differs (amounts in words).
    var spoken: String?
    let answers: [Answer]
    var cancel = L10n.t("Cancel")
    /// What cancelling does before the sheet closes (never run when its window is closed from elsewhere).
    var cancelled: () -> Void = {}

    /// *Is it the same person?*, before another site or account is read (`text`: which): joining two people's histories
    /// can't be undone.
    static func whose(
        _ text: String, same: @escaping () -> Void, another: @escaping () -> Void, cancelled: @escaping () -> Void = {}
    ) -> Question {
        Question(
            title: L10n.t("Is it the same person?"), text: text,
            answers: [
                .init(title: L10n.t("Same Person"), act: same), .init(title: L10n.t("Someone Else"), act: another),
            ], cancelled: cancelled)
    }
}

extension View {
    /// Asks `question` in a sheet while `isPresented`. An answer, or `cancelled`, acts, then closes it; `onDismiss` runs once
    /// the sheet has gone.
    func question(_ question: Question?, isPresented: Binding<Bool>, onDismiss: (() -> Void)? = nil) -> some View {
        sheet(isPresented: isPresented, onDismiss: onDismiss) {
            QuestionSheet(question: question) { isPresented.wrappedValue = false }
        }
    }
}

struct QuestionSheet: View {
    /// The question as it was when it opened: its words stay while the sheet closes, and its answers are about it.
    @State private var question: Question?
    @State private var closed = false
    let close: () -> Void

    init(question: Question?, close: @escaping () -> Void) {
        _question = State(initialValue: question)
        self.close = close
    }

    var body: some View {
        if let question {
            VStack(alignment: .leading, spacing: 12) {
                Text(question.title).font(.headline).accessibilityAddTraits(.isHeader)
                Text(question.text).fixedSize(horizontal: false, vertical: true)
                    .accessibilityLabel(question.spoken ?? question.text)
                ViewThatFits(in: .horizontal) {
                    buttons(question) { answers(question) }
                    // long names: the answers one under the other
                    VStack(alignment: .leading, spacing: 8) {
                        answers(question)
                        buttons(question) { EmptyView() }
                    }
                }
                .padding(.top, 4)
            }
            .padding(20)
            .frame(width: 440)
        }
    }

    private func buttons(_ question: Question, @ViewBuilder leading: @escaping () -> some View) -> some View {
        DialogButtons(
            action: question.cancel, cancel: nil, confirm: { finish(question.cancelled) }, leading: leading)
    }

    private func answers(_ question: Question) -> some View {
        ForEach(question.answers, id: \.title) { answer in
            Button(answer.title, role: answer.destructive ? .destructive : nil) { finish(answer.act) }
        }
    }

    /// Once: a second click while the sheet closes answers nothing.
    private func finish(_ act: () -> Void) {
        guard !closed else { return }
        closed = true
        act()
        close()
    }
}
