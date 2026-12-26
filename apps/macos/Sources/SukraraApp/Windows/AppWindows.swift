// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SwiftUI

/// Opens the app's windows (AppKit windows hosting SwiftUI: a SwiftUI `Settings` scene can't be opened reliably
/// from an accessory menu bar app). One window per kind, frames remembered under `app.mauri.sukrara.<kind>`; the
/// app shows in the Dock and the app switcher while one is open, so keyboard users can reach it.
public final class AppWindows: NSObject, NSWindowDelegate {
    public enum Kind: String, Sendable { case settings, setup, treatments, addTreatment, report, about, pump, guide }

    /// Where a new window opens.
    public enum Placement: Equatable, Sendable {
        /// Where it was last (its frame remembered under `app.mauri.sukrara.<kind>`).
        case remembered
        /// Centred under `anchor` (the status item, in screen coordinates), 6 pt under the menu bar; without an anchor
        /// at the top right. Opened from the panel, it takes the panel's place.
        case underMenuBar(anchor: NSRect?)
        /// Centred on the pointer (screen coordinates). Opened by a click elsewhere (a desktop widget, a toolbar
        /// button), it appears where the person is looking (#181: "I'd expect it near my cursor").
        case atPointer(NSPoint)
    }

    private var windows: [Kind: NSWindow] = [:]
    /// The bottom edge of each placed window, before it last moved or grew.
    private var bottoms: [NSWindow: CGFloat] = [:]
    /// Where the cursor was in each window as another one took the keyboard. SwiftUI has one cursor for the whole app: a
    /// field of the other window takes it out of this one, and nothing brings it back.
    private let cursors = NSMapTable<NSWindow, Cursor>.weakToStrongObjects()

    private final class Cursor {
        weak var field: NSView?
        /// Its place in the field's text, or what was selected (nil: no text there).
        let selection: NSRange?

        init(_ field: NSView, _ selection: NSRange?) {
            self.field = field
            self.selection = selection
        }
    }

    /// `placement`: where a new window opens (an open one stays where it is). A placed window is sized to its content
    /// before it is placed, and kept whole on its screen (#181: placed while its size was still unknown, Add Treatment
    /// grew past the top of the screen).
    /// `sizedByWindow`: the window, not the content, decides the size (Settings: each pane's height, the form scrolls).
    /// `configure` finishes a new window (its toolbar, its style) after its frame is restored.
    public func show(
        _ kind: Kind, title: String, placement: Placement = .remembered, sizedByWindow: Bool = false,
        configure: ((NSWindow) -> Void)? = nil, @ViewBuilder content: () -> some View
    ) {
        if let w = windows[kind] {
            w.makeKeyAndOrderFront(nil)
            NSApp.activate()
            return
        }
        let host = NSHostingController(rootView: content())
        if sizedByWindow { host.sizingOptions = [] }
        let w = NSWindow(contentViewController: host)
        w.title = title
        w.styleMask.insert(.closable)
        w.isReleasedWhenClosed = false
        w.delegate = self
        if placement != .remembered {
            // the content's own size first: a new window starts a few points tall and grows on its first layout
            host.view.layoutSubtreeIfNeeded()
            w.setContentSize(host.view.fittingSize)
            w.setFrameOrigin(
                Self.origin(
                    size: w.frame.size, placement, screens: NSScreen.screens.map(\.visibleFrame),
                    main: NSScreen.main?.visibleFrame))
            bottoms[w] = w.frame.minY
        } else if kind != .about {  // About opens centred each time, like the standard panel
            w.setFrameAutosaveName("app.mauri.sukrara.\(kind.rawValue)")
        }
        configure?(w)
        windows[kind] = w
        NSApp.setActivationPolicy(.regular)
        w.makeKeyAndOrderFront(nil)
        NSApp.activate()
    }

    /// The bottom-left corner of a window of `size` placed by `placement` on the screen it points at (`screens`: their
    /// visible frames; `main` when it points at none), kept whole and 12 pt in from that screen's sides and bottom.
    static func origin(size: NSSize, _ placement: Placement, screens: [NSRect], main: NSRect?) -> NSPoint {
        let inset: CGFloat = 12
        // the status item sits in the menu bar, above the visible frame: its screen is the one it stands over
        func screen(_ p: NSPoint) -> NSRect? {
            screens.first { $0.contains(p) } ?? screens.first { p.x >= $0.minX && p.x < $0.maxX && p.y >= $0.maxY }
        }
        let area: NSRect, x: CGFloat, top: CGFloat
        switch placement {
        case .remembered:
            return .zero
        case .underMenuBar(let anchor):
            area = anchor.flatMap { screen(NSPoint(x: $0.midX, y: $0.midY)) } ?? main ?? screens.first ?? .zero
            x = anchor.map { $0.midX - size.width / 2 } ?? (area.maxX - size.width - inset)
            top = area.maxY - 6
        case .atPointer(let p):
            area = screen(p) ?? main ?? screens.first ?? .zero
            x = p.x - size.width / 2
            top = min(p.y + size.height / 2, area.maxY - inset)
        }
        return NSPoint(
            x: min(max(x, area.minX + inset), area.maxX - size.width - inset),
            y: max(top - size.height, area.minY + inset))
    }

    /// The open window's title (what VoiceOver and the Window menu call it).
    public func rename(_ kind: Kind, _ title: String) { windows[kind]?.title = title }

    public func isOpen(_ kind: Kind) -> Bool { windows[kind] != nil }

    /// The open window of `kind` (tests).
    func window(_ kind: Kind) -> NSWindow? { windows[kind] }

    public func close(_ kind: Kind) { windows[kind]?.close() }

    public func windowWillClose(_ notification: Notification) {
        guard let w = notification.object as? NSWindow, let kind = windows.first(where: { $0.value === w })?.key else {
            return
        }
        windows[kind] = nil
        bottoms[w] = nil
        if windows.isEmpty { NSApp.setActivationPolicy(.accessory) }
    }

    public func windowDidResignKey(_ notification: Notification) {
        guard let w = notification.object as? NSWindow else { return }
        let first = w.firstResponder
        // a text field types through the window's shared editor
        if let field = (first as? NSTextView)?.delegate as? NSView ?? first as? NSView {
            cursors.setObject(Cursor(field, (first as? NSTextView)?.selectedRange()), forKey: w)
        } else {
            // the person had left the field (setting nil would keep the old one): the cursor must not go back into an amount
            cursors.removeObject(forKey: w)
        }
    }

    /// Back in a window whose cursor another one took: it is where it was, so what is typed isn't lost. A field that gets the
    /// cursor selects its whole text: a "2" typed after the "1" of a dose would replace it instead of making 12.
    public func windowDidBecomeKey(_ notification: Notification) {
        guard let w = notification.object as? NSWindow, w.firstResponder === w,
            let was = cursors.object(forKey: w), let field = was.field, field.window === w, w.makeFirstResponder(field),
            let selection = was.selection, let editor = w.firstResponder as? NSTextView,
            NSMaxRange(selection) <= (editor.string as NSString).length
        else { return }
        editor.setSelectedRange(selection)
    }

    public func windowDidMove(_ notification: Notification) {
        if let w = notification.object as? NSWindow, bottoms[w] != nil { bottoms[w] = w.frame.minY }
    }

    public func windowDidResize(_ notification: Notification) {
        guard let w = notification.object as? NSWindow, let was = bottoms[w] else { return }
        if let area = w.screen?.visibleFrame, let up = Self.keptWhole(w.frame, bottomWas: was, area: area) {
            w.setFrameOrigin(up)
        }
        bottoms[w] = w.frame.minY
    }

    /// A window that grows with its content keeps its top edge and grows down; where it would pass the end of its screen
    /// it goes up as much (nil: it stays). One the person has moved partly off the screen stays where it is.
    static func keptWhole(_ frame: NSRect, bottomWas: CGFloat, area: NSRect) -> NSPoint? {
        guard frame.minY < area.minY, bottomWas >= area.minY else { return nil }
        let y = min(area.minY, area.maxY - frame.height)
        return y > frame.minY ? NSPoint(x: frame.minX, y: y) : nil
    }
}

/// A window (or a sheet) that follows its content's height frame by frame, in step with the content, its top edge still:
/// by itself a window hosting SwiftUI takes the new height in one step, before the content has moved. In one step with
/// Reduce Motion.
struct FollowsHeight: ViewModifier {
    @State private var height: CGFloat = 0
    /// What SwiftUI knows of the height: what the window opened with, or less, so that it leaves the rest to the steps.
    @State private var least: CGFloat?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) {
                $0.size.height.rounded(.up)
            } action: { new in
                least = min(least ?? new, new)
                // no `withAnimation(nil)`: it takes the cursor out of the field it is being put in
                if height == 0 || reduceMotion { height = new } else { withAnimation(.snappy) { height = new } }
            }
            .modifier(Step(height: height))
            .frame(minHeight: least, idealHeight: least)
    }

    /// One step: the window at `height`.
    private struct Step: ViewModifier, Animatable {
        var height: CGFloat
        var animatableData: CGFloat {
            get { height }
            set { height = newValue }
        }

        func body(content: Content) -> some View {
            content.frame(maxHeight: .infinity, alignment: .top).background(Window(height: height))
        }
    }

    private struct Window: NSViewRepresentable {
        let height: CGFloat

        /// The content decides the size, as with a fixed one: nothing to drag.
        final class Anchor: NSView {
            override func viewDidMoveToWindow() { window?.styleMask.remove(.resizable) }
        }

        func makeNSView(context: Context) -> NSView { Anchor() }

        func updateNSView(_ view: NSView, context: Context) {
            guard height > 0 else { return }
            // after this update: a window's size is no part of it
            DispatchQueue.main.async { [height] in
                guard let w = view.window else { return }
                let more = height - w.contentLayoutRect.height
                guard abs(more) >= 0.5 else { return }
                var f = w.frame
                f.origin.y -= more
                f.size.height += more
                w.setFrame(f, display: true)
            }
        }
    }
}
