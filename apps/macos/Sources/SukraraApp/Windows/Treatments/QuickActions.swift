// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraCore
import SukraraGraph
import SwiftUI

/// What the window knows of her set now: her sets, the card's badge (nil = nothing to count from, so no number), what
/// the switch calls it, and when a pump day starts.
public struct SetNow: Equatable {
    public var offer: SetChoice
    public var part: PumpCard.Part?
    public var word: SetWord
    public var dayStartMin: Int
    public var zone: TimeZone

    public init(
        offer: SetChoice, part: PumpCard.Part?, word: SetWord = .set, dayStartMin: Int = 420, zone: TimeZone = .current
    ) {
        self.offer = offer
        self.part = part
        self.word = word
        self.dayStartMin = dayStartMin
        self.zone = zone
    }
}

/// A pump user's quick actions (#315; docs/FEATURES.md "Treatments"): which side of the Add Treatment window shows, and
/// the set change's own form. The set side logs a new change, or corrects the one this Mac logged under 6 h ago
/// (`PumpSets.correct`), never a second one by mistake.
@Observable
public final class QuickActions {
    public var side: QuickSide = .treatment { didSet { if side != oldValue { onSide() } } }
    /// The change being corrected (nil = a new one), and the new reservoir a new one starts at.
    public private(set) var stored: Treatment?
    public private(set) var reservoir: Int64?
    /// The set picked (nil = the one `SetChoice.next` gives a new change).
    public var type: String?
    public var note = ""
    /// When it went in: the logged change's own time, the new reservoir's, or *Now*, until she picks another.
    public var when = TreatmentForm.When()
    private var opened = Typed(type: nil, note: "", when: .now)
    /// The last *Save* or *Delete* couldn't be stored: the window says so, with what she chose still in it.
    public enum Problem: Equatable, Sendable { case notSaved, notDeleted }
    public var problem: Problem?

    /// The side changed (the window's title for VoiceOver and the Window menu follows it).
    @ObservationIgnored var onSide: () -> Void = {}
    /// Her set now, read as the window draws.
    @ObservationIgnored let now: () -> SetNow
    /// Logs the new change, or the stored one changed, and waits for it: false = it couldn't be stored.
    @ObservationIgnored let save: (_ stored: Treatment?, _ entry: Treatment) async -> Bool
    @ObservationIgnored let delete: (_ stored: Treatment) async -> Bool
    /// *Add a Set…*: where her sets are.
    @ObservationIgnored let addSet: () -> Void

    private struct Typed: Equatable {
        var type: String?
        var note: String
        var when: TreatmentForm.When.Pick
    }

    public init(
        now: @escaping () -> SetNow,
        save: @escaping (Treatment?, Treatment) async -> Bool = { _, _ in true },
        delete: @escaping (Treatment) async -> Bool = { _ in true }, addSet: @escaping () -> Void = {}
    ) {
        self.now = now
        self.save = save
        self.delete = delete
        self.addSet = addSet
    }

    /// The set side from the start: `stored` to correct, else a new change at `reservoir`'s time, else now.
    public func start(stored: Treatment? = nil, reservoir: Int64? = nil) {
        self.stored = stored
        self.reservoir = stored == nil ? reservoir : nil
        type = stored?.st
        note = stored?.n ?? ""
        when = TreatmentForm.When(own: stored?.t ?? self.reservoir)
        opened = typed
        problem = nil
    }

    private var typed: Typed { Typed(type: type, note: note, when: when.pick) }

    /// She changed something since it opened (a new reservoir's time alone isn't hers).
    public var touched: Bool { typed != opened }

    /// A new change always saves; the one logged already once something changed.
    public var canSave: Bool { stored == nil || touched }

    /// The set it records: its length as she has it now, the stored one's as recorded until another is picked.
    public var set: (type: String?, days: Int?) {
        if let stored, type == stored.st { return (stored.st, stored.sd) }
        let offer = now().offer
        let t = type ?? offer.next
        return (t, offer.days(t))
    }

    /// The change as it saves at `date`; nil = its time is later than that.
    func entry(at date: Date) -> Treatment? {
        let nowS = Int64(date.timeIntervalSince1970)
        guard let at = when.resolve(now: nowS) else { return nil }
        let (type, days) = set
        var e =
            stored
            ?? Treatment(k: .site, a: 0, t: nowS, u: TreatmentsModel.millis(date), o: .mac, st: type, sd: days)
        e.t = at
        e.n = Treatment.truncated(note.trimmingCharacters(in: .whitespacesAndNewlines))
        e.st = type
        e.sd = days
        return e
    }
}

/// The set change's words.
enum SetChangeText {
    /// The switch's: short, beside the time.
    static func word(_ w: SetWord) -> String {
        switch w {
        case .set: L10n.t("Set")
        case .pod: L10n.t("Pod")
        case .patch: L10n.t("Patch")
        }
    }

    /// The side in full: VoiceOver and the window's title.
    static func title(_ w: SetWord) -> String {
        switch w {
        case .set: L10n.t("Set Change")
        case .pod: L10n.t("Pod Change")
        case .patch: L10n.t("Patch Change")
        }
    }

    /// "Set change not saved. Try again."
    static func problem(_ p: QuickActions.Problem, _ w: SetWord) -> String {
        switch (p, w) {
        case (.notSaved, .set): L10n.t("Set change not saved. Try again.")
        case (.notSaved, .pod): L10n.t("Pod change not saved. Try again.")
        case (.notSaved, .patch): L10n.t("Patch change not saved. Try again.")
        case (.notDeleted, .set): L10n.t("Set change not deleted. Try again.")
        case (.notDeleted, .pod): L10n.t("Pod change not deleted. Try again.")
        case (.notDeleted, .patch): L10n.t("Patch change not deleted. Try again.")
        }
    }

    /// "Set Change, due today" / ", 2 days left" / ", 1 day late".
    static func spoken(_ w: SetWord, left: Int?) -> String {
        guard let left else { return title(w) }
        let days =
            left > 0
            ? (left == 1 ? L10n.t("1 day left") : L10n.t("\(left) days left"))
            : left == 0
                ? L10n.t("due today") : (left == -1 ? L10n.t("1 day late") : L10n.t("\(-left) days late"))
        return "\(title(w)), \(days)"
    }

    /// "Wed 23 Dec" for an epoch day.
    static func day(_ epochDay: Int64) -> String {
        var style = Date.FormatStyle.dateTime.weekday(.abbreviated).day().month(.abbreviated)
        style.timeZone = TimeZone(identifier: "UTC")!
        return Date(timeIntervalSince1970: TimeInterval(epochDay * 86_400)).formatted(style)
    }

    /// Under the set's name: "Next change Wed 23 Dec"; "With the new reservoir · next …" while it stands at that time; a
    /// logged change "Changed today 11:54 · next …". Nil: a set with no days has no next change.
    static func line(_ q: QuickActions, _ set: SetNow, now: Date) -> String? {
        let at = q.when.shown(now: Int64(now.timeIntervalSince1970))
        let next = q.set.days.map {
            day(PumpDays.due(start: at, lifeDays: $0, dayStartMin: set.dayStartMin, zone: set.zone))
        }
        let head: String
        if q.stored != nil {
            head = PumpPageText.changed(at, now: now)
        } else if let r = q.reservoir, r == at {
            head = L10n.t("With the new reservoir")
        } else {
            return next.map { L10n.t("Next change \($0)") }
        }
        return next.map { L10n.t("\(head) · next \($0)") } ?? head
    }
}

/// *Treatment* | *Set*, where a pen user's window has its title; the set's half carries the card's own badge.
struct QuickSwitch: View {
    @Bindable var quick: QuickActions
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let set = quick.now()
        Picker(L10n.t("Add Treatment"), selection: $quick.side) {
            Text(L10n.t("Treatment")).tag(QuickSide.treatment)
            // a segment holds a text or a picture: the word and its badge are one picture, spoken in full
            Image(nsImage: Self.label(SetChangeText.word(set.word), part: set.part, dark: scheme == .dark))
                .accessibilityLabel(SetChangeText.spoken(set.word, left: set.part?.days))
                .tag(QuickSide.set)
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .fixedSize()
    }

    /// `word` in the control's own font, then the badge as the card draws it.
    static func label(_ word: String, part: PumpCard.Part?, dark: Bool) -> NSImage {
        let text = NSAttributedString(
            string: word,
            attributes: [.font: NSFont.systemFont(ofSize: NSFont.systemFontSize), .foregroundColor: NSColor.labelColor])
        let size = text.size()
        let height: CGFloat = 13
        let badge = part.flatMap { PumpPartLine.of([$0]).first }?.image(height: height, scale: 3, dark: dark)
        let width = badge.map { CGFloat($0.width) / CGFloat($0.height) * height } ?? 0
        let gap: CGFloat = badge == nil ? 0 : 5
        return NSImage(size: NSSize(width: ceil(size.width + gap + width), height: ceil(size.height)), flipped: false) {
            r in
            // the window's look, not the image's: a light label on the dark window
            NSAppearance(named: dark ? .darkAqua : .aqua)?.performAsCurrentDrawingAppearance {
                text.draw(at: .zero)
            }
            if let badge, let ctx = NSGraphicsContext.current?.cgContext {
                ctx.draw(
                    badge, in: CGRect(x: size.width + gap, y: (r.height - height) / 2, width: width, height: height))
            }
            return true
        }
    }
}

/// The set that went in: its name (two or more sets: a pop-up lists them, then *Add a Set…*) and when the next change is.
/// With no set added the change still saves, and the way to add one is here.
struct SetChangeRow: View {
    @Bindable var quick: QuickActions
    let now: Date

    var body: some View {
        let set = quick.now()
        let shown = quick.set.type
        // a stored change's set stays in the list while she no longer uses it
        let mine = set.offer.sets
        let options = (shown.map { s in mine.contains { $0.id == s } ? [] : [s] } ?? []) + mine.map(\.id)
        HStack(spacing: 12) {
            KindBadge(kind: .site, size: 32, pod: set.word != .set)
            VStack(alignment: .leading, spacing: 3) {
                if options.count > 1 {
                    Menu(SetTypeLook.name(shown, mine: mine)) {
                        Picker(
                            L10n.t("Infusion set"), selection: Binding(get: { shown }, set: { quick.type = $0 })
                        ) {
                            ForEach(options, id: \.self) { Text(Self.option($0, set.offer)).tag(String?.some($0)) }
                        }
                        .pickerStyle(.inline)
                        .labelsHidden()
                        Divider()
                        Button(L10n.t("Add a Set…"), action: quick.addSet)
                    }
                    .fixedSize()
                    .accessibilityLabel(L10n.t("Infusion set"))
                    .accessibilityValue(SetTypeLook.name(shown, mine: mine))
                } else if shown == nil, quick.stored == nil {
                    Text(L10n.t("No set added yet")).font(.headline)
                } else {
                    Text(SetTypeLook.name(shown, mine: mine)).font(.headline)
                }
                if options.isEmpty, quick.stored == nil {
                    Button(L10n.t("Add a Set…"), action: quick.addSet).buttonStyle(.link)
                } else if let line = SetChangeText.line(quick, set, now: now) {
                    Text(line).font(.callout).foregroundStyle(.secondary)
                }
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// "Extended, 7 days".
    private static func option(_ type: String, _ offer: SetChoice) -> String {
        SetTypeLook.typeAndLength(type: type, days: offer.days(type), mine: offer.sets)
            ?? SetTypeLook.name(type, mine: offer.sets)
    }
}
