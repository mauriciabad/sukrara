// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraVoice
import SwiftUI
import Testing

@testable import SukraraApp

/// The time unfolded inside the treatment window (#315): one thing open at a time, its keys, what is saved, and the
/// window's size. The views in an invisible window, with Reduce Motion (no frames run in a test), clicked and typed in
/// through `NSApplication`'s event dispatch.
///
/// SwiftUI has one cursor for the whole process, so a window with a field that another test opens meanwhile takes it out
/// of these for good. Every test that shows such a window is in this suite, one after another.
@Suite(.serialized) struct TimeInTheWindowTests {
    final class Got {
        var cancelled = 0
        var saved: [[Treatment]] = []
        var edited: [Int64] = []
    }

    final class InvisibleWindow: NSWindow {
        /// The keys go to it without Sukrara coming to the front.
        override var isKeyWindow: Bool { true }
    }

    final class Host {
        let window: NSWindow
        /// The microphone stands at the end of the title line, after the time.
        let hasMicrophone: Bool

        init(_ view: some View) async throws {
            hasMicrophone = view is AddTreatmentView
            _ = TestApp.shared
            window = InvisibleWindow(
                contentViewController: NSHostingController(
                    rootView: view.environment(\._accessibilityReduceMotion, true)))
            window.isReleasedWhenClosed = false
            window.alphaValue = 0
            window.ignoresMouseEvents = true
            window.setFrameOrigin(CGPoint(x: 300, y: 400))
            window.orderFrontRegardless()
            try await settle()
        }

        func settle() async throws { try await Task.sleep(for: .milliseconds(100)) }

        /// `done` came true, waited for 30 s at most (a busy CI Mac draws late; it returns as soon as it is true).
        func becomes(_ done: () -> Bool) async throws -> Bool {
            let end = ContinuousClock.now + .seconds(30)
            while !done() {
                if ContinuousClock.now > end { return false }
                try await Task.sleep(for: .milliseconds(20))
            }
            return true
        }

        func all<V: NSView>(_ type: V.Type) -> [V] {
            func walk(_ v: NSView) -> [V] { ((v as? V).map { [$0] } ?? []) + v.subviews.flatMap(walk) }
            return window.contentView.map(walk) ?? []
        }

        /// The days, then the minutes ago, while the time is open.
        var rows: [NSSegmentedControl] { all(NSSegmentedControl.self) }
        var dates: [NSDatePicker] { all(NSDatePicker.self) }

        func pick(_ row: Int, _ segment: Int) async throws {
            let control = try #require(rows.dropFirst(row).first)
            control.selectedSegment = segment
            control.sendAction(control.action, to: control.target)
            try await settle()
        }

        func key(_ character: String, _ code: UInt16, _ flags: NSEvent.ModifierFlags = []) async throws {
            for type in [NSEvent.EventType.keyDown, .keyUp] {
                NSApp.sendEvent(
                    try #require(
                        NSEvent.keyEvent(
                            with: type, location: .zero, modifierFlags: flags, timestamp: 0,
                            windowNumber: window.windowNumber, context: nil, characters: character,
                            charactersIgnoringModifiers: character, isARepeat: false, keyCode: code)))
            }
            try await settle()
        }

        /// Return or Escape to the window itself: `key` goes through the app, which passes it on once the window was clicked.
        @discardableResult func press(_ character: String, _ code: UInt16) async throws -> Bool {
            let took = window.performKeyEquivalent(
                with: try #require(
                    NSEvent.keyEvent(
                        with: .keyDown, location: .zero, modifierFlags: [], timestamp: 0,
                        windowNumber: window.windowNumber, context: nil, characters: character,
                        charactersIgnoringModifiers: character, isARepeat: false, keyCode: code)))
            try await settle()
            return took
        }

        func escape() async throws { try await key("\u{1b}", 53) }
        func enter() async throws { try await key("\r", 36) }
        func tab() async throws { try await key("\t", 48) }

        /// The window grew from `height` and is done with it: a click in that moment misses what it was for.
        func hasGrown(from height: CGFloat) async throws -> Bool {
            guard try await becomes({ window.frame.height > height }) else { return false }
            var last = CGFloat.zero
            while window.frame.height != last {
                last = window.frame.height
                try await settle()
            }
            return true
        }

        /// `clickTime` beside the switch, which is a row too.
        func unfold() async throws {
            try await clickTime()
            _ = try await becomes { rows.count == 3 }
        }

        /// A click on the time button, at the end of the title line but for the microphone.
        func clickTime() async throws {
            let was = rows.count
            try click(window.contentLayoutRect.maxX - (hasMicrophone ? 95 : 45), window.contentLayoutRect.maxY - 34)
            _ = try await becomes { rows.count != was }
            try await settle()
        }

        /// A click on *Save*, at the bottom right.
        func clickSave() async throws {
            try click(window.contentLayoutRect.maxX - 45, 32)
            try await settle()
        }

        /// A click on *Log Anyway*, at the bottom left of `sheet`.
        func clickLogAnyway(in sheet: NSWindow) async throws {
            try await settle()
            try click(60, 32, in: sheet)
        }

        private func click(_ x: CGFloat, _ y: CGFloat, in sheet: NSWindow? = nil) throws {
            for type in [NSEvent.EventType.leftMouseDown, .leftMouseUp] {
                NSApp.sendEvent(
                    try #require(
                        NSEvent.mouseEvent(
                            with: type, location: CGPoint(x: x, y: y), modifierFlags: [], timestamp: 0,
                            windowNumber: (sheet ?? window).windowNumber, context: nil, eventNumber: 0, clickCount: 1,
                            pressure: 1
                        )))
            }
        }

        /// To the point: a window is whole points tall, its content isn't.
        func isTall(_ height: CGFloat) -> Bool { abs(window.frame.height - height) <= 1 }

        /// The field the cursor is in.
        var field: NSView? { (window.firstResponder as? NSTextView)?.delegate as? NSView }

        func cursorIn(_ date: NSDatePicker) -> Bool { window.firstResponder === date }
        func cursorIn(_ index: Int) -> Bool { field != nil && field === all(NSTextField.self).dropFirst(index).first }

        func close() { window.orderOut(nil) }
    }

    func add(_ got: Got, when: TreatmentForm.When = .init(), quick: QuickActions? = nil) async throws -> Host {
        try await Host(
            AddTreatmentView(
                focus: .carbs, fields: .init(carbs: "45"), when: when, quick: quick,
                save: { entries, _ in got.saved.append(entries) }, cancel: { got.cancelled += 1 }))
    }

    @Test func oneThingIsOpenAtATime() async throws {
        let got = Got()
        let h = try await add(got)
        defer { h.close() }
        #expect(try await h.becomes { h.cursorIn(2) && h.rows.isEmpty })
        let top = h.window.frame.maxY
        let height = h.window.frame.height
        // the time unfolds: the cursor leaves, the window grows down
        try await h.clickTime()
        #expect(try await h.becomes { h.rows.count == 2 && h.field == nil && h.window.frame.height > height + 50 })
        #expect(h.window.frame.maxY == top && !h.window.styleMask.contains(.resizable))
        let open = h.window.frame.height
        // Escape folds it first and the cursor is back; the next one cancels
        try await h.escape()
        #expect(try await h.becomes { h.rows.isEmpty && h.cursorIn(2) && h.isTall(height) })
        #expect(h.window.frame.maxY == top && got.cancelled == 0)
        // minutes ago: chosen and folded
        try await h.clickTime()
        try await h.pick(1, 3)
        #expect(try await h.becomes { h.rows.isEmpty && h.cursorIn(2) })
        // a day shows its time in the same room; a field folds it with its time kept
        try await h.clickTime()
        #expect(h.rows.map(\.selectedSegment) == [-1, 3])
        try await h.pick(0, 2)
        #expect(try await h.becomes { h.rows.count == 1 && h.dates.count == 1 && h.cursorIn(h.dates[0]) })
        #expect(try await h.becomes { h.isTall(open) })
        h.window.makeFirstResponder(h.all(NSTextField.self)[0])
        #expect(try await h.becomes { h.rows.isEmpty && h.cursorIn(0) })
        try await h.clickTime()
        #expect(h.rows.map(\.selectedSegment) == [2])
        // *Now* is the way back
        try await h.pick(0, 0)
        #expect(try await h.becomes { h.rows.isEmpty })
        try await h.escape()
        #expect(try await h.becomes { got.cancelled == 1 } && got.saved.isEmpty)
    }

    @Test func theKeysOfTheTime() async throws {
        let got = Got()
        let h = try await add(got)
        defer { h.close() }
        try await h.clickTime()
        try await h.pick(0, 3)
        // the day's field, the time's, then the first amount, which folds them
        #expect(try await h.becomes { h.dates.count == 2 && h.cursorIn(h.dates[0]) })
        for _ in 0..<3 { try await h.tab() }
        #expect(try await h.becomes { h.cursorIn(h.dates[1]) })
        for _ in 0..<(Clock.hour24 ? 2 : 3) { try await h.tab() }
        #expect(try await h.becomes { h.cursorIn(0) && h.rows.isEmpty })
        // Return saves from the day's field, not opening its calendar
        try await h.clickTime()
        h.window.makeFirstResponder(h.dates[0])
        try await h.settle()
        try await h.enter()
        #expect(try await h.becomes { got.saved.count == 1 })
        let t = try #require(got.saved.first?.first?.t)
        #expect(TreatmentForm.Day(Date(timeIntervalSince1970: TimeInterval(t))) == TreatmentForm.Day(Date()).adding(-2))
    }

    /// Return saves from the time's field too, with the minutes being typed.
    @Test func returnSavesFromTheTime() async throws {
        let got = Got()
        let h = try await add(got, when: .init(.at(TreatmentForm.Day(Date()).adding(-1), minute: 600)))
        defer { h.close() }
        try await h.clickTime()
        #expect(try await h.becomes { h.dates.count == 1 && h.cursorIn(h.dates[0]) })
        try await h.tab()
        try await h.key("5", 23)
        try await h.enter()
        #expect(try await h.becomes { got.saved.count == 1 })
        let c = Calendar.current.dateComponents(
            [.hour, .minute, .second], from: Date(timeIntervalSince1970: TimeInterval(got.saved.first?.first?.t ?? 0)))
        #expect(c.hour == 10 && c.minute == 5 && c.second == 0)
    }

    /// Digits still being typed count, whatever ends the typing: the native field keeps them to itself until it is left.
    @Test(arguments: ["Return", "Save", "Escape, Return"]) func whatIsBeingTypedIsSaved(_ end: String) async throws {
        let got = Got()
        let h = try await add(got, when: .init(.at(.init(year: 2025, month: 8, day: 20), minute: 600)))
        defer { h.close() }
        func finish() async throws {
            switch end {
            case "Return": try await h.enter()
            case "Save": try await h.clickSave()
            default:
                try await h.escape()
                #expect(try await h.becomes { h.rows.isEmpty && h.cursorIn(2) })
                try await h.enter()
            }
        }
        try await h.clickTime()
        // the year is the day's last part in the languages the tests run in
        h.window.makeFirstResponder(h.dates[0])
        for _ in 0..<2 { try await h.tab() }
        for (digit, code) in [("2", 19), ("3", 20)] as [(String, UInt16)] { try await h.key(digit, code) }
        try await finish()
        #expect(try await h.becomes { got.saved.count == 1 })
        let c = Calendar.current.dateComponents(
            [.year, .month, .day, .hour, .minute],
            from: Date(timeIntervalSince1970: TimeInterval(got.saved.first?.first?.t ?? 0)))
        #expect(c.year == 2023 && c.month == 8 && c.day == 20 && c.hour == 10 && c.minute == 0)
    }

    @Test func laterThanNowIsNeverSaved() async throws {
        let got = Got()
        let h = try await add(got, when: .init(.at(TreatmentForm.Day(Date()).adding(1), minute: 600)))
        defer { h.close() }
        try await h.enter()
        try await h.clickTime()
        try await h.enter()
        #expect(got.saved.isEmpty)
        // *Now* is the way out
        try await h.pick(0, 0)
        #expect(try await h.becomes { h.rows.isEmpty && h.cursorIn(2) })
        try await h.enter()
        #expect(try await h.becomes { got.saved.count == 1 })
    }

    /// Two pens logged both doses, and they are typed again (#389). Left without an answer, *Already logged by the pen?* saves
    /// nothing, neither the other insulin nor the carbs, and the form is as it was: Save asks again.
    @Test(arguments: [("\r", 36), ("\u{1b}", 53)] as [(String, UInt16)])
    func leavingThePenQuestionSavesNothing(_ key: String, _ code: UInt16) async throws {
        let got = Got()
        let t = Int64(Date().timeIntervalSince1970)
        let pens = [
            Treatment(id: "p1", k: .rapid, a: 4, t: t - 600, u: 1, o: .phone, pen: "NP1"),
            Treatment(id: "p2", k: .long, a: 14, t: t - 300, u: 1, o: .phone, pen: "NP2"),
        ]
        let model = TreatmentsModel(
            rows: pens.map { .init(treatment: $0, delivery: nil) }, canWrite: true, actions: nil)
        let h = try await Host(
            AddTreatmentView(
                focus: .rapid, fields: .init(rapid: "4", long: "14", carbs: "45"),
                penDuplicates: { model.penDuplicates(of: $0) },
                save: { entries, _ in got.saved.append(entries) }, cancel: { got.cancelled += 1 }))
        defer { h.close() }
        let typed = h.all(NSTextField.self).map(\.stringValue)
        #expect(typed.starts(with: ["4", "14", "45"]))
        for _ in 0..<2 {
            try await h.clickSave()
            #expect(try await h.becomes { h.window.attachedSheet != nil })
            let sheet = try #require(h.window.attachedSheet)
            let press = try #require(
                NSEvent.keyEvent(
                    with: .keyDown, location: .zero, modifierFlags: [], timestamp: 0, windowNumber: sheet.windowNumber,
                    context: nil, characters: key, charactersIgnoringModifiers: key, isARepeat: false, keyCode: code))
            #expect(try await h.becomes { sheet.contentView?.performKeyEquivalent(with: press) == true })
            #expect(try await h.becomes { h.window.attachedSheet == nil })
            #expect(got.saved.isEmpty && got.cancelled == 0)
            #expect(h.all(NSTextField.self).map(\.stringValue) == typed)
        }
    }

    /// A dose that arrives while the question is open isn't in it (#389): *Log Anyway* saves nothing and asks again. The next one
    /// saves everything typed, once.
    @Test func logAnywayLooksOnceMore() async throws {
        let got = Got()
        let t = Int64(Date().timeIntervalSince1970)
        let rapid = Treatment(id: "p1", k: .rapid, a: 4, t: t - 600, u: 1, o: .phone, pen: "NP1")
        let long = Treatment(id: "p2", k: .long, a: 14, t: t - 300, u: 1, o: .phone, pen: "NP2")
        let model = TreatmentsModel(rows: [.init(treatment: rapid, delivery: nil)], canWrite: true, actions: nil)
        var boluses: [(t: Int64, units: Double)] = []
        let h = try await Host(
            AddTreatmentView(
                focus: .rapid, fields: .init(rapid: "4", long: "14", carbs: "45"),
                penDuplicates: { model.penDuplicates(of: $0) }, pumpDuplicates: { _ in boluses },
                save: { entries, _ in got.saved.append(entries) }, cancel: { got.cancelled += 1 }))
        defer { h.close() }
        try await h.clickSave()
        #expect(try await h.becomes { h.window.attachedSheet != nil })
        let arrivals: [() -> Void] = [
            { model.sync([rapid, long], deliveries: [:], canWrite: true) }, { boluses = [(t: t - 60, units: 3)] },
        ]
        for arrives in arrivals {
            let sheet = try #require(h.window.attachedSheet)
            arrives()
            try await h.clickLogAnyway(in: sheet)
            #expect(try await h.becomes { h.window.attachedSheet.map { $0 !== sheet } ?? false })
            #expect(got.saved.isEmpty)
        }
        try await h.clickLogAnyway(in: try #require(h.window.attachedSheet))
        #expect(try await h.becomes { h.window.attachedSheet == nil && !got.saved.isEmpty })
        #expect(got.saved.map { $0.map(\.k) } == [[.rapid, .long, .carbs]])
    }

    /// Each side has its own time, and the other one starts folded.
    @Test func theSetHasItsOwnTime() async throws {
        let got = Got()
        let quick = QuickActions(now: {
            SetNow(
                offer: SetChoice(sets: [MySet(id: "minimed-extended", days: 7)], next: "minimed-extended"), part: nil)
        })
        quick.start()
        let h = try await add(got, quick: quick)
        defer { h.close() }
        // a segmented control of its own: the switch
        try await h.unfold()
        quick.side = .set
        #expect(try await h.becomes { h.rows.count == 1 })
        try await h.unfold()
        try await h.pick(1, 2)
        #expect(quick.when.choice(now: Int64(Date().timeIntervalSince1970)) == .yesterday)
        quick.side = .treatment
        #expect(try await h.becomes { h.rows.count == 1 && h.cursorIn(2) })
        try await h.enter()
        #expect(try await h.becomes { got.saved.count == 1 })
        let t = try #require(got.saved.first?.first?.t)
        #expect(abs(t - Int64(Date().timeIntervalSince1970)) < 10)
    }

    /// An edit opens on the entry's own day; opened and closed untouched, nothing moved.
    @Test func anEditKeepsItsTime() async throws {
        let got = Got()
        let own = Int64(Date().timeIntervalSince1970) - 4 * 86_400 - 17
        let h = try await Host(
            EditTreatmentView(
                treatment: Treatment(id: "e", k: .carbs, a: 30, t: own, u: 1, o: .mac),
                save: { _, _, at, _ in
                    got.edited.append(at)
                    return true
                }, cancel: { got.cancelled += 1 }))
        defer { h.close() }
        try await h.clickTime()
        #expect(h.rows.map(\.selectedSegment) == [3] && h.dates.count == 2)
        try await h.enter()
        try await h.escape()
        #expect(try await h.becomes { h.rows.isEmpty } && got.edited.isEmpty && got.cancelled == 0)
        try await h.clickTime()
        try await h.pick(0, 1)
        try await h.pick(0, 3)
        try await h.enter()
        #expect(got.edited.isEmpty, "its own day and minute again: the same time")
        try await h.pick(0, 0)
        #expect(try await h.becomes { h.rows.isEmpty && h.field != nil })
        try await h.enter()
        #expect(try await h.becomes { got.edited.count == 1 })
        #expect(got.edited[0] > own + 3 * 86_400)
    }

    /// VoiceOver's names: the days, and each button in full.
    @Test func voiceOversNames() async throws {
        let h = try await add(Got())
        defer { h.close() }
        func buttons(_ element: Any) -> [String] {
            guard let e = element as? NSAccessibilityProtocol else { return [] }
            if e.accessibilityRole() == .radioButton { return [e.accessibilityLabel() ?? e.accessibilityTitle() ?? ""] }
            return (e.accessibilityChildren() ?? []).flatMap(buttons)
        }
        // as VoiceOver does it: turned on and the window read, SwiftUI names what it draws from then on
        let on = NSAccessibility.Attribute(rawValue: "AXEnhancedUserInterface")
        NSApp.accessibilitySetValue(true, forAttribute: on)
        defer { NSApp.accessibilitySetValue(false, forAttribute: on) }
        let content = try #require(h.window.contentView)
        try await h.settle()
        #expect(buttons(content).isEmpty)
        try await h.settle()
        try await h.clickTime()
        let want =
            ["Now", "Today", "Yesterday", "Other day"] + TreatmentForm.agoMinutes.map { "\($0) minutes ago" }
        #expect(try await h.becomes { buttons(content) == want }, "\(buttons(content))")
    }

    /// The real window: sized to its content before it is placed, so it stays centred under the status item and its top
    /// 6 pt under the menu bar once it has laid out (#181: it grew from a few points tall to its size after being
    /// placed, past the top of the screen).
    @Test func addTreatmentStaysWhereItWasPlaced() throws {
        _ = TestApp.shared
        let windows = AppWindows()
        let screen = try #require(NSScreen.main).visibleFrame
        let anchor = NSRect(x: screen.midX - 15, y: screen.maxY, width: 30, height: 24)
        windows.show(.addTreatment, title: "Add Treatment", placement: .underMenuBar(anchor: anchor)) {
            AddTreatmentView(focus: .rapid, save: { _, _ in }, cancel: {})
        }
        let w = try #require(windows.window(.addTreatment))
        defer { w.close() }
        for _ in 0..<10 { RunLoop.main.run(until: Date().addingTimeInterval(0.05)) }
        #expect(abs(w.frame.midX - anchor.midX) < 1, "\(w.frame)")
        #expect(w.frame.maxY == screen.maxY - 6, "\(w.frame)")
        #expect(w.frame.width > 300 && w.frame.height > 150, "\(w.frame)")
    }

    /// Another window's field takes the cursor (Settings, opened from here); back in this window it is where it was. AppKit
    /// tells the windows who has the keyboard only while Sukrara is in front: said here by hand.
    @Test func theCursorComesBackWithItsWindow() async throws {
        struct Other: View {
            @State private var text = ""
            @FocusState private var typing: Bool
            var body: some View {
                TextField("", text: $text).focused($typing).frame(width: 300).onAppear { typing = true }
            }
        }
        func hasCursor(_ w: NSWindow) -> Bool { w.firstResponder is NSTextView }
        func becomes(_ done: () -> Bool) async throws -> Bool {
            for _ in 0..<1500 where !done() { try await Task.sleep(for: .milliseconds(20)) }
            return done()
        }
        _ = TestApp.shared
        let windows = AppWindows()
        windows.show(.addTreatment, title: "Add Treatment", placement: .underMenuBar(anchor: nil)) {
            AddTreatmentView(focus: .carbs, save: { _, _ in }, cancel: {})
        }
        let first = try #require(windows.window(.addTreatment))
        defer { first.close() }
        #expect(try await becomes { hasCursor(first) })
        let editor = try #require(first.firstResponder as? NSTextView)
        let field = editor.delegate as? NSView
        editor.insertText("1", replacementRange: NSRange(location: NSNotFound, length: 0))
        windows.windowDidResignKey(Notification(name: NSWindow.didResignKeyNotification, object: first))
        windows.show(.guide, title: "Guide", placement: .underMenuBar(anchor: nil)) { Other() }
        let second = try #require(windows.window(.guide))
        defer { second.close() }
        #expect(try await becomes { hasCursor(second) && !hasCursor(first) })
        windows.windowDidBecomeKey(Notification(name: NSWindow.didBecomeKeyNotification, object: first))
        #expect(try await becomes { hasCursor(first) })
        let back = try #require(first.firstResponder as? NSTextView)
        #expect(field != nil && back.delegate as? NSView === field)
        // at once: no window of a test is really the key one, so SwiftUI soon gives the cursor to the other window again
        back.insertText("2", replacementRange: NSRange(location: NSNotFound, length: 0))
        #expect(back.string == "12")
    }

    /// The amount typed, away and back, the time clicked (the cursor leaves the amount), away and back again: it stays out.
    /// Before that the cursor is after the amount as before, never with the whole of it selected: the next key would replace
    /// the dose.
    @Test func aFieldLeftOnPurposeDoesntGetTheCursorBack() throws {
        _ = TestApp.shared
        let windows = AppWindows()
        let w = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 200, height: 100), styleMask: [.titled], backing: .buffered,
            defer: true)
        w.isReleasedWhenClosed = false
        let amount = NSTextField(string: "4")
        amount.frame = NSRect(x: 0, y: 0, width: 100, height: 22)
        try #require(w.contentView).addSubview(amount)
        func awayAndBack(taken: Bool = false) {
            windows.windowDidResignKey(Notification(name: NSWindow.didResignKeyNotification, object: w))
            if taken { w.makeFirstResponder(nil) }
            windows.windowDidBecomeKey(Notification(name: NSWindow.didBecomeKeyNotification, object: w))
        }
        var inAmount: Bool { (w.firstResponder as? NSTextView)?.delegate === amount }
        w.makeFirstResponder(amount)
        (w.firstResponder as? NSTextView)?.setSelectedRange(NSRange(location: 1, length: 0))
        awayAndBack(taken: true)
        #expect(inAmount, "another window took it")
        #expect((w.firstResponder as? NSTextView)?.selectedRange() == NSRange(location: 1, length: 0))
        w.makeFirstResponder(nil)
        awayAndBack()
        #expect(!inAmount && w.firstResponder === w)
    }

    /// A window that grows keeps its top edge, and goes up only where it would pass the end of its screen.
    @Test func aGrowingWindowStaysWhole() {
        let area = NSRect(x: 0, y: 50, width: 1000, height: 800)
        func up(_ y: CGFloat, _ height: CGFloat, was: CGFloat) -> CGFloat? {
            AppWindows.keptWhole(NSRect(x: 10, y: y, width: 440, height: height), bottomWas: was, area: area)?.y
        }
        #expect(up(60, 300, was: 130) == nil)
        #expect(up(20, 300, was: 90) == 50)
        #expect(up(-20, 300, was: 10) == nil, "moved off the screen by hand")
        #expect(up(-100, 820, was: 60) == 30, "never past the top")
    }

    /// A treatment said (#200): it fills in the form and saves nothing; *Save* takes only what was on screen to be read.
    @Test(arguments: ["Return", "Save"]) func aSpokenAmountIsNeverSavedUnseen(_ press: String) async throws {
        let got = Got()
        let listener = SyntheticListener([["4 de rápida"]], lastWords: ["40 de rápida"])
        let voice = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "en_US"),
            patience: .init(
                first: .seconds(3600), last: .seconds(3600), most: .seconds(3600),
                reading: .milliseconds(300)))
        let host = try await Host(
            AddTreatmentView(
                focus: .carbs, voice: voice, save: { entries, _ in got.saved.append(entries) },
                cancel: { got.cancelled += 1 }))
        defer { host.window.close() }
        voice.start(SaidForm())
        #expect(try await host.becomes { voice.form?.fields.rapid == "4" })
        #expect(got.saved.isEmpty)
        #expect(try await host.becomes { host.all(NSTextField.self).contains { $0.stringValue == "4" } })
        try await Task.sleep(for: .milliseconds(400))
        func save() async throws {
            if press == "Save" { try await host.clickSave() } else { try await host.press("\r", 36) }
        }
        // on the 4: the last words make it 40, which nobody has seen
        try await save()
        #expect(try await host.becomes { voice.state == .off })
        try await host.settle()
        #expect(got.saved.isEmpty)
        #expect(voice.form?.fields.rapid == "40")
        // seen, then a second sentence, and pressed as its 18 appears
        try await Task.sleep(for: .milliseconds(400))
        listener.said = [["18 de lenta"]]
        listener.lastWords = nil
        voice.start(try #require(voice.form))
        #expect(try await host.becomes { host.all(NSTextField.self).contains { $0.stringValue == "18" } })
        try await save()
        #expect(try await host.becomes { voice.state == .off })
        try await host.settle()
        #expect(got.saved.isEmpty)
        // both seen, and pressed again
        try await Task.sleep(for: .milliseconds(400))
        try await save()
        #expect(try await host.becomes { !got.saved.isEmpty })
        #expect(got.saved.map { $0.map(\.a) } == [[40, 18]] && got.cancelled == 0)
    }

    /// Return on 18 of long-acting as *y 4* comes in (#200): more was said than that, so nothing is saved. The window is as it was before
    /// the sentence, which stays in its field with what to say.
    @Test func halfASentenceIsNeverSaved() async throws {
        let got = Got()
        let voice = TreatmentDictation(
            listener: SyntheticListener([["18 de lenta"]], lastWords: ["18 de lenta y 4"]), language: "es",
            numbers: Locale(identifier: "en_US"),
            patience: .init(
                first: .seconds(3600), last: .seconds(3600), most: .seconds(3600),
                reading: .milliseconds(100)))
        let host = try await Host(
            AddTreatmentView(
                focus: .carbs, voice: voice, save: { entries, _ in got.saved.append(entries) },
                cancel: { got.cancelled += 1 }))
        defer { host.window.close() }
        voice.start(SaidForm())
        #expect(try await host.becomes { host.all(NSTextField.self).contains { $0.stringValue == "18" } })
        try await Task.sleep(for: .milliseconds(300))
        #expect(try await host.press("\r", 36))
        #expect(try await host.becomes { !host.all(NSTextField.self).contains { $0.stringValue == "18" } })
        #expect(host.all(NSTextField.self).contains { $0.stringValue == "18 de lenta y 4" })
        try await Task.sleep(for: .milliseconds(300))
        // nothing is in the form, so nothing can be saved
        try await host.press("\r", 36)
        try await host.clickSave()
        try await host.settle()
        #expect(got.saved.isEmpty && got.cancelled == 0)
    }

    /// The window closed (its red button, ⌘W) while *Save* waits for the last words (#200): nothing is saved, then or later, and
    /// opened again it is an empty form.
    @Test func closingStopsASaveThatWaits() async throws {
        let got = Got()
        let listener = SyntheticListener([["4 de rápida"]])
        listener.hangs = true
        let voice = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "en_US"),
            patience: .init(
                first: .seconds(3600), last: .seconds(3600), most: .seconds(3600),
                reading: .milliseconds(100)))
        let windows = AppWindows()
        func open(_ voice: TreatmentDictation) throws -> NSWindow {
            windows.show(.addTreatment, title: "Test") {
                AddTreatmentView(
                    focus: .carbs, voice: voice, save: { entries, _ in got.saved.append(entries) },
                    cancel: { got.cancelled += 1 })
            }
            let window = try #require(windows.window(.addTreatment))
            window.alphaValue = 0
            return window
        }
        var window: NSWindow? = try open(voice)
        voice.start(SaidForm())
        for _ in 0..<500 where voice.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(10)) }
        try await Task.sleep(for: .milliseconds(400))
        let number = window?.windowNumber ?? 0
        let enter = try #require(
            NSEvent.keyEvent(
                with: .keyDown, location: .zero, modifierFlags: [], timestamp: 0, windowNumber: number,
                context: nil, characters: "\r", charactersIgnoringModifiers: "\r", isARepeat: false, keyCode: 36))
        #expect(window?.performKeyEquivalent(with: enter) == true)
        for _ in 0..<500 where voice.state != .finishing { try await Task.sleep(for: .milliseconds(10)) }
        #expect(voice.state == .finishing)
        window?.performClose(nil)
        window = nil
        #expect(!windows.isOpen(.addTreatment))
        try await Task.sleep(for: .milliseconds(200))
        // the last words come after all, and change nothing
        listener.unhang()
        for _ in 0..<500 where voice.state != .off { try await Task.sleep(for: .milliseconds(10)) }
        try await Task.sleep(for: .milliseconds(200))
        #expect(voice.state == .off && !listener.isListening && got.saved.isEmpty)
        let again = try open(
            TreatmentDictation(
                listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "en_US")))
        try await Task.sleep(for: .milliseconds(300))
        _ = again.performKeyEquivalent(with: enter)
        #expect(got.saved.isEmpty)
        windows.close(.addTreatment)
    }

    /// Escape while *Save* waits for the last words (#200): nothing is saved, then or later.
    @Test func escapeStopsASaveThatWaits() async throws {
        let got = Got()
        let listener = SyntheticListener([["4 de rápida"]])
        listener.hangs = true
        let voice = TreatmentDictation(
            listener: listener, language: "es", numbers: Locale(identifier: "en_US"),
            patience: .init(
                first: .seconds(3600), last: .seconds(3600), most: .seconds(3600),
                reading: .milliseconds(100)))
        let host = try await Host(
            AddTreatmentView(
                focus: .carbs, voice: voice, save: { entries, _ in got.saved.append(entries) },
                cancel: { got.cancelled += 1 }))
        defer { host.window.close() }
        voice.start(SaidForm())
        #expect(try await host.becomes { voice.form?.fields.rapid == "4" })
        try await Task.sleep(for: .milliseconds(300))
        #expect(try await host.press("\r", 36))
        #expect(try await host.becomes { voice.state == .finishing })
        #expect(try await host.press("\u{1b}", 53))
        #expect(try await host.becomes { voice.state == .off })
        try await host.settle()
        #expect(got.saved.isEmpty)
        #expect(got.cancelled == 0)
        // the next one leaves the form
        #expect(try await host.press("\u{1b}", 53))
        #expect(try await host.becomes { got.cancelled == 1 })
        #expect(got.saved.isEmpty)
    }

    /// The app's own window (#200): an alert that sounds ends its listening, closing it leaves no microphone open, and opened again it is
    /// an empty form that nothing said before can reach.
    @Test func theAppsOwnForm() async throws {
        _ = TestApp.shared
        let store = InMemorySettingsStore()
        store.set("es", for: MacSettings.voiceLanguage)
        let app = WindowCoordinator(model: AppModelEasyViewTests.model(), store: store) { false }
        var listeners: [SyntheticListener] = []
        app.makeListener = {
            listeners.append(SyntheticListener([["4 de rápida"]]))
            return listeners[listeners.count - 1]
        }
        func speaks() async throws -> TreatmentDictation {
            app.openAddTreatment()
            app.windows.window(.addTreatment)?.alphaValue = 0
            let voice = try #require(app.voice)
            voice.start(SaidForm())
            for _ in 0..<500 where voice.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(10)) }
            try #require(voice.state == .listening)
            return voice
        }
        var voice: TreatmentDictation? = try await speaks()
        app.alertSounded()
        #expect(voice?.state == .off && voice?.problem == .interrupted && voice?.form?.fields.rapid == "4")
        voice?.start(SaidForm())
        #expect(voice?.isOn == true)
        app.windows.close(.addTreatment)
        // not by its own pause, which takes 3 s
        for _ in 0..<100 where voice?.state != .off { try await Task.sleep(for: .milliseconds(10)) }
        #expect(voice?.state == .off && listeners.first?.isListening == false)
        voice = nil
        app.openAddTreatment()
        app.windows.window(.addTreatment)?.alphaValue = 0
        #expect(app.voice?.form == nil && app.voice?.isShown == false && listeners.count == 2)
        app.windows.close(.addTreatment)
    }

    /// The app's own wires, from its alert controller to the microphone that is open (#200): `AppServices` puts its notifications through
    /// `SoundingCenter`, and the windows take the microphone together with what closes it.
    @Test func theAppsOwnAlertClosesTheMicrophone() async throws {
        _ = TestApp.shared
        let name = "app.mauri.sukrara.tests.\(UUID().uuidString)"
        let home = FileManager.default.temporaryDirectory.appending(path: name)
        defer { try? FileManager.default.removeItem(at: home) }
        let store = InMemorySettingsStore()
        store.set("es", for: MacSettings.voiceLanguage)
        // no notifications in this plan: nothing is posted, and nothing sounds
        let services = AppServices(
            plan: LaunchPlan(
                mode: .normal, services: .none,
                data: DataScope(paths: SukraraPaths(home: home), keychainService: name, defaultsSuite: name)))
        services.start(.alerts)
        let alerts = try #require(services.alerts)
        let app = WindowCoordinator(model: AppModelEasyViewTests.model(), store: store) { false }
        app.takeMicrophone(of: services)
        app.makeListener = { SyntheticListener([["4 de rápida"]]) }
        app.openAddTreatment()
        app.windows.window(.addTreatment)?.alphaValue = 0
        defer { app.windows.close(.addTreatment) }
        let voice = try #require(app.voice)
        voice.start(SaidForm())
        for _ in 0..<500 where voice.form?.fields.rapid != "4" { try await Task.sleep(for: .milliseconds(10)) }
        try #require(voice.state == .listening)
        alerts.setMirroring(true)
        let at = Int(Date().timeIntervalSince1970)
        alerts.wearerAlert(
            try AlertPayload.decode(
                #"{"v":5,"type":"alert","k":"low","state":"fire","id":"w1","at":\#(at),"t":\#(at),"sgv":60,"r":-0.5,"th":70,"n":1}"#
            ))
        #expect(voice.state == .off && voice.problem == .interrupted && voice.form?.fields.rapid == "4")
    }

    /// A language's model that is still coming when the window closes: the next window shows the same download, not a second one.
    @Test func aDownloadGoesOnInTheNextWindow() async throws {
        _ = TestApp.shared
        let store = InMemorySettingsStore()
        store.set("ca", for: MacSettings.voiceLanguage)
        let app = WindowCoordinator(model: AppModelEasyViewTests.model(), store: store) { false }
        var made = 0
        app.makeListener = {
            made += 1
            return SyntheticListener([["4 de ràpida"]], ready: ["ca": .needsDownload], pace: .seconds(60))
        }
        func open() throws -> TreatmentDictation {
            app.openAddTreatment()
            app.windows.window(.addTreatment)?.alphaValue = 0
            return try #require(app.voice)
        }
        let voice = try open()
        voice.start(SaidForm())
        for _ in 0..<500 where voice.problem == nil { try await Task.sleep(for: .milliseconds(10)) }
        voice.download()
        func isDownloading() -> Bool { if case .downloading = voice.state { true } else { false } }
        for _ in 0..<500 where !isDownloading() { try await Task.sleep(for: .milliseconds(10)) }
        try #require(isDownloading())
        app.windows.close(.addTreatment)
        #expect(try open() === voice)
        #expect(isDownloading() && made == 1)
        app.windows.close(.addTreatment)
        voice.cancel()
        #expect(try open() !== voice)
        #expect(made == 2)
        app.windows.close(.addTreatment)
    }

    /// A pump user's two sides (#200): something said on *Treatment* that was hidden behind *Set* before it could be read. Save on
    /// *Set*, and the Return held or the second click that goes on to *Treatment*'s Save doesn't save it.
    @Test func aSpokenAmountBehindTheSetIsRead() async throws {
        let got = Got()
        var sets = 0
        let quick = QuickActions(
            now: {
                SetNow(
                    offer: SetChoice(sets: [MySet(id: "minimed-extended", days: 7)], next: "minimed-extended"),
                    part: nil)
            },
            save: { _, _ in
                sets += 1
                return true
            })
        quick.start()
        let voice = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "en_US"),
            patience: .init(reading: .seconds(1)))
        let host = try await Host(
            AddTreatmentView(
                focus: .carbs, quick: quick, voice: voice,
                save: { entries, _ in got.saved.append(entries) }, cancel: { got.cancelled += 1 }))
        defer { host.close() }
        voice.type("4 de rápida", in: SaidForm())
        #expect(try await host.becomes { host.all(NSTextField.self).contains { $0.stringValue == "4" } })
        quick.side = .set
        try await Task.sleep(for: .milliseconds(1300))
        #expect(try await host.press("\r", 36))
        #expect(try await host.becomes { sets == 1 && quick.side == .treatment })
        // Return still held
        #expect(try await host.press("\r", 36))
        #expect(try await host.press("\r", 36))
        #expect(got.saved.isEmpty)
        try await Task.sleep(for: .milliseconds(1200))
        try await host.clickSave()
        #expect(try await host.becomes { got.saved.map { $0.map(\.a) } == [[4]] })
        #expect(sets == 1)
    }

    /// One sentence with two times (#200): one *Save*, one write, each at its own time. The time button is for both.
    @Test(arguments: [nil, "10 min ago", "Now"]) func twoTimesInOneSentence(button: String?) async throws {
        let got = Got()
        let voice = TreatmentDictation(
            listener: SyntheticListener(), language: "es", numbers: Locale(identifier: "en_US"),
            patience: .init(reading: .milliseconds(200)))
        let host = try await Host(
            AddTreatmentView(
                focus: .carbs, voice: voice, save: { entries, _ in got.saved.append(entries) },
                cancel: { got.cancelled += 1 }))
        defer { host.close() }
        let height = host.window.frame.height
        voice.type("45 gramos ahora y 5 de rápida hace 20 minutos", in: SaidForm())
        #expect(try await host.becomes { host.all(NSTextField.self).contains { $0.stringValue == "45" } })
        if let button {
            #expect(try await host.hasGrown(from: height))
            // on a busy Mac it may grow once more
            for _ in 0..<2 where host.rows.isEmpty { try await host.clickTime() }
            #expect(try await host.becomes { host.rows.count == 2 })
            // for all: another time, or *Now*, which it already was for the carbs
            if button == "Now" { try await host.pick(0, 0) } else { try await host.pick(1, 1) }
            #expect(try await host.becomes { voice.form?.times.isEmpty == true })
        }
        try await Task.sleep(for: .milliseconds(400))
        try await host.clickSave()
        try await host.clickSave()
        #expect(try await host.becomes { !got.saved.isEmpty })
        #expect(got.saved.count == 1 && got.saved.first?.map(\.k) == [.rapid, .carbs])
        let now = Int64(Date().timeIntervalSince1970), ago = got.saved.first?.map { now - $0.t } ?? []
        #expect(
            zip(ago, button == nil ? [1200, 0] : button == "Now" ? [0, 0] : [600, 600]).allSatisfy {
                abs($0 - Int64($1)) < 60
            })
    }
}
