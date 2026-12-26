// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// When the entries happened, at the end of the title line: *Now*, *20 min ago*, *Today 14:05*, *Yesterday 23:10* or
/// *Mon 26 Oct 14:05* (with the year when it is another). A click unfolds the time under the line (`WhenPicker`),
/// another folds it; its arrow says which. Folded on a time later than now it has the error's symbol, red as in a
/// `Notice`: the words stay in the text's colour, as red on the button's grey can't be read in dark mode.
struct WhenButton: View {
    let when: TreatmentForm.When
    let now: Date
    let open: Bool
    let toggle: () -> Void

    var body: some View {
        let label = Self.label(when, now: now)
        let later = !open && when.later(now: Int64(now.timeIntervalSince1970))
        Button(action: toggle) {
            HStack(spacing: 5) {
                if later {
                    Image(systemName: Notice<EmptyView>.Tone.error.symbol)
                        .symbolRenderingMode(.palette)
                        .foregroundStyle(.white, .red)
                } else {
                    Image(systemName: "clock")
                }
                Text(label).lineLimit(1).minimumScaleFactor(0.8)
                Image(systemName: "chevron.down")
                    .font(.caption2.weight(.semibold))
                    .rotationEffect(.degrees(open ? 180 : 0))
            }
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.capsule)
        .layoutPriority(1)
        .help(later ? L10n.t("Can't be in the future") : L10n.t("When it happened"))
        .accessibilityLabel(L10n.t("When: \(label)"))
        .accessibilityValue(open ? L10n.t("expanded") : L10n.t("collapsed"))
        .accessibilityHint(later ? L10n.t("Can't be in the future") : "")
    }

    /// Inside a line: "20 min ago", "hace 20 min", "yesterday 23:10".
    static func inside(_ pick: TreatmentForm.When.Pick, now: Date) -> String {
        let when = TreatmentForm.When(pick), label = label(when, now: now), nowS = Int64(now.timeIntervalSince1970)
        // a day of the week keeps its letter: "Wed, 23 Dec 23:10"
        let isDay = pick != .now && TreatmentForm.When(own: when.shown(now: nowS)).choice(now: nowS) == .other
        return isDay ? label : label.prefix(1).lowercased() + label.dropFirst()
    }

    /// Minutes ago, and any time in the last hour, count from `now`.
    static func label(_ when: TreatmentForm.When, now: Date) -> String {
        if when.pick == .now { return L10n.t("Now") }
        let nowS = Int64(now.timeIntervalSince1970)
        let at = when.shown(now: nowS)
        let ago = (nowS - at) / 60
        if (1..<60).contains(ago) {
            let words = L10n.t("\(Durations.text(Int(ago))) ago")
            return words.prefix(1).uppercased() + words.dropFirst()  // Spanish has it inside sentences: "hace 20 min"
        }
        let d = Date(timeIntervalSince1970: TimeInterval(at))
        switch TreatmentForm.When(own: at).choice(now: nowS) {
        case .today: return L10n.t("Today \(Clock.time(d))")
        case .yesterday: return L10n.t("Yesterday \(Clock.time(d))")
        default:
            let day = Date.FormatStyle(locale: L10n.regionLocale).weekday(.abbreviated).day().month(.abbreviated)
            let thisYear = Calendar.current.isDate(d, equalTo: now, toGranularity: .year)
            return d.formatted(thisYear ? day : day.year()) + " " + Clock.time(d)
        }
    }
}

/// The time unfolded in the window (#315; Android's `MomentPicker`): *Now · Today · Yesterday · Other day*, and under it
/// the minutes ago (*Now*), or the time of that day, with the day's own field for *Other day*. Native controls, two lines
/// in every state, so the window has two sizes: folded and unfolded. A time later than now says so beside its field.
struct WhenPicker: View {
    @Binding var when: TreatmentForm.When
    let now: Date
    /// Amounts have times of their own: nothing is chosen for all of them, so that every choice can be made, the present one too.
    var mixed = false
    /// A choice with nothing more to set (*Now*, *min ago*): the window folds it.
    var done: () -> Void = {}
    /// Return in the day's field, which would open its calendar with it (the time's leaves it to the default button).
    let submit: () -> Void
    /// *Other day* stays chosen while its field passes over today or yesterday.
    @State private var other = false
    @FocusState private var typing: Field?

    private enum Field: Hashable { case day, time }

    private var nowS: Int64 { Int64(now.timeIntervalSince1970) }
    private var choice: TreatmentForm.DayChoice? { other ? .other : when.choice(now: nowS) }

    var body: some View {
        let later = when.later(now: nowS)
        VStack(alignment: .leading, spacing: 8) {
            Picker(L10n.t("When?"), selection: Binding(get: { mixed ? nil : choice }, set: { $0.map(pick) })) {
                Text(L10n.t("Now")).tag(TreatmentForm.DayChoice?.some(.now))
                Text(L10n.t("Today")).tag(TreatmentForm.DayChoice?.some(.today))
                Text(L10n.t("Yesterday")).tag(TreatmentForm.DayChoice?.some(.yesterday))
                Text(L10n.t("Other day")).tag(TreatmentForm.DayChoice?.some(.other))
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            HStack(spacing: 8) {
                switch choice {
                case .now, nil: minutesAgo
                case .today, .yesterday: time
                case .other:
                    day
                    time
                }
                if later { Notice(L10n.t("Can't be in the future"), tone: .error) }
            }
            .frame(minHeight: 24)
        }
        .onAppear {
            other = when.choice(now: nowS) == .other
            if case .at = when.pick { typing = .time }
        }
        .onChange(of: later) { _, later in
            if later { AccessibilityNotification.Announcement(L10n.t("Can't be in the future")).post() }
        }
    }

    /// The native fields take the digits being typed only as the cursor leaves them, and neither a click on a button nor
    /// the day's Return does that: before anything is saved.
    static func endTyping() { NSApp.windows.first(where: \.isKeyWindow)?.makeFirstResponder(nil) }

    /// It comes once the fields have made room and leaves before they are back, so the words never cross.
    static func transition(reduceMotion: Bool) -> AnyTransition {
        if reduceMotion { return .identity }
        return .asymmetric(
            insertion: .opacity.animation(.easeOut(duration: 0.2).delay(0.15)),
            removal: .opacity.animation(.easeOut(duration: 0.08)))
    }

    private func pick(_ choice: TreatmentForm.DayChoice) {
        let today = TreatmentForm.Day(now)
        other = choice == .other
        switch choice {
        case .now:
            when.pick = .now
            done()
            return
        case .today: when.move(to: today, now: nowS)
        case .yesterday: when.move(to: today.adding(-1), now: nowS)
        case .other:
            // the entry's own day; a new one starts at the first day without a button
            let own = TreatmentForm.When(own: when.own)
            if own.choice(now: nowS) == .other, case .at(let day, _) = own.pick {
                when.move(to: day, now: nowS)
            } else {
                when.move(to: today.adding(-2), now: nowS)
            }
        }
        typing = choice == .other ? .day : .time
    }

    /// *5 · 10 · 15 · 20 · 30* with their words around them ("… min ago", "Hace … min").
    private var minutesAgo: some View {
        let words = L10n.t("\("…") min ago").components(separatedBy: "…").map {
            $0.trimmingCharacters(in: .whitespaces)
        }
        let chosen: Int? = if !mixed, case .ago(let m) = when.pick { m } else { nil }
        return HStack(spacing: 8) {
            word(words.first)
            Picker(
                L10n.t("\("…") min ago"),
                selection: Binding(
                    get: { chosen },
                    set: {
                        guard let m = $0 else { return }
                        when.pick = .ago(m)
                        done()
                    })
            ) {
                ForEach(TreatmentForm.agoMinutes, id: \.self) { m in
                    Text(verbatim: "\(m)").accessibilityLabel(L10n.t("\(Durations.spoken(m)) ago")).tag(Int?.some(m))
                }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .frame(width: 240)
            word(words.last)
        }
    }

    @ViewBuilder private func word(_ text: String?) -> some View {
        if let text, !text.isEmpty { Text(text).foregroundStyle(.secondary).accessibilityHidden(true) }
    }

    private var time: some View {
        DatePicker(
            L10n.t("Time"),
            selection: Binding(
                get: { Date(timeIntervalSince1970: TimeInterval(when.shown(now: nowS))) },
                set: { picked in
                    guard case .at(let day, _) = when.pick else { return }
                    let c = Calendar.current.dateComponents([.hour, .minute], from: picked)
                    when.pick = .at(day, minute: (c.hour ?? 0) * 60 + (c.minute ?? 0))
                }),
            displayedComponents: .hourAndMinute
        )
        .datePickerStyle(.stepperField)
        .labelsHidden()
        .fixedSize()
        .focused($typing, equals: .time)
        .modifier(TabsOut(parts: Clock.hour24 ? 2 : 3, focused: typing == .time))
    }

    /// Any day up to today, typed or picked on the calendar it opens.
    private var day: some View {
        let today = TreatmentForm.Day(now)
        let shown: TreatmentForm.Day = if case .at(let day, _) = when.pick { day } else { today }
        return DatePicker(
            L10n.t("Day"),
            selection: Binding(
                get: { shown.noon() },
                set: {
                    var day = TreatmentForm.Day($0)
                    if day.year < 100 { day.year += 2000 }  // "26" typed for the year
                    when.move(to: day, now: nowS)
                }),
            in: ...max(today.noon(), shown.noon()), displayedComponents: .date
        )
        .labelsHidden()
        .fixedSize()
        .focused($typing, equals: .day)
        .modifier(TabsOut(parts: 3, focused: typing == .day))
        .onKeyPress(.return) {
            submit()
            return .handled
        }
    }
}

/// The native date field keeps Tab for its own parts (the hour, the minutes) and goes round them for ever: from the last
/// one Tab goes on to the next field, and from the first one ⇧Tab to the one before.
private struct TabsOut: ViewModifier {
    let parts: Int
    let focused: Bool
    /// The part the cursor is in.
    @State private var part = 0

    func body(content: Content) -> some View {
        content
            .onChange(of: focused) { part = 0 }
            .onKeyPress(phases: .down) { press in
                let back = press.key.character == "\u{19}" || (press.key == .tab && press.modifiers.contains(.shift))
                switch press.key {
                case _ where back: part -= 1
                case .tab: part += 1
                case .rightArrow: part = (part + 1) % parts
                case .leftArrow: part = (part + parts - 1) % parts
                default: break
                }
                guard part < 0 || part >= parts, let window = NSApp.windows.first(where: \.isKeyWindow) else {
                    return .ignored
                }
                part = 0
                if back { window.selectPreviousKeyView(nil) } else { window.selectNextKeyView(nil) }
                return .handled
            }
    }
}
