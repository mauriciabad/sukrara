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
    /// Her list is this Mac's to add to; false while it follows someone.
    public var adds: Bool

    public init(
        offer: SetChoice, part: PumpCard.Part?, word: SetWord = .set, dayStartMin: Int = 420, zone: TimeZone = .current,
        adds: Bool = true
    ) {
        self.offer = offer
        self.part = part
        self.word = word
        self.dayStartMin = dayStartMin
        self.zone = zone
        self.adds = adds
    }
}

/// A pump user's quick actions (#315; docs/FEATURES.md "Treatments"): which side of the Add Treatment window shows, and
/// the set change's own form. The set side logs a new change, or corrects the one this Mac logged under 6 h ago
/// (`PumpSets.correct`), never a second one by mistake.
@Observable
public final class QuickActions {
    public var side: QuickSide = .treatment {
        didSet {
            guard side != oldValue else { return }
            choosing = false
            onSide()
        }
    }
    /// The change being corrected (nil = a new one), and the new reservoir a new one starts at.
    public private(set) var stored: Treatment?
    public private(set) var reservoir: Int64?
    /// The sets are open as cards; one thing is open at a time, so the time or a field closes them.
    public var choosing = false
    /// Her sets when *Add a Set…* was opened from here (`setsChanged`); nil = it wasn't.
    @ObservationIgnored private var before: [String]?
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
        choosing = false
        before = nil
    }

    /// What the cards offer: her sets, and the stored change's own with the days it was logged with, also once it left
    /// her list.
    var options: [MySet] {
        let offer = now().offer
        guard let stored, let st = stored.st, let days = stored.sd ?? offer.days(st) else { return offer.sets }
        guard let i = offer.sets.firstIndex(where: { $0.id == st }) else {
            return [MySet(id: st, days: days)] + offer.sets
        }
        var out = offer.sets
        out[i].days = days
        return out
    }

    /// The + after the cards.
    func add() {
        before = now().offer.sets.map(\.id)
        addSet()
    }

    /// Her list changed under the window: the set that is new since `add` is the one that went in (taken out again, it no
    /// longer is).
    func setsChanged(_ ids: [String]) {
        guard let before else { return }
        if let new = ids.last(where: { !before.contains($0) }) {
            type = new
        } else if let t = type, !ids.contains(t) {
            type = stored?.st
        }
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
        style.locale = L10n.regionLocale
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

/// The set that went in: its drawing, its name and when the next change is, in the amounts' place and height. With two or
/// more sets a click turns it into the cards (`SetCards`, `QuickActions.choosing`). With no set added the change still
/// saves, and the way to add one is here.
struct SetChangeRow: View {
    @Bindable var quick: QuickActions
    let now: Date

    var body: some View {
        let set = quick.now()
        if quick.options.count > 1 {
            Button {
                quick.choosing = true
            } label: {
                row(set, opens: true)
            }
            .buttonStyle(.plain)
            .help(L10n.t("Choose another set"))
            .accessibilityHint(L10n.t("Choose another set"))
        } else {
            row(set, opens: false)
        }
    }

    private func row(_ set: SetNow, opens: Bool) -> some View {
        let shown = quick.set.type
        let none = shown == nil && quick.stored == nil
        return HStack(spacing: 10) {
            SetPicture(id: shown, mine: set.offer.sets, size: 44, pod: set.word != .set)
            VStack(alignment: .leading, spacing: 2) {
                Text(none && set.adds ? L10n.t("No set added yet") : SetTypeLook.name(shown, mine: set.offer.sets))
                    .font(.headline)
                if none, set.adds {
                    Button(L10n.t("Add a Set…")) { quick.add() }.buttonStyle(.link)
                } else if let line = SetChangeText.line(quick, set, now: now) {
                    Text(line).font(.callout).foregroundStyle(.secondary)
                }
            }
            Spacer(minLength: 0)
            if opens {
                Image(systemName: "chevron.down").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(.background.secondary, in: .rect(cornerRadius: 8))
        .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(.separator) }
        .contentShape(.rect)
    }
}
