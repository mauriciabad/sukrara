// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Observation
import SukraraGraph
import SwiftUI

/// The status item: the live title (`MenubarTitle`, from the one renderer) and, on click, the panel; right click or
/// Control-click opens the context menu. NSStatusItem (not MenuBarExtra): the title is a custom live value, the
/// panel opens programmatically and windows stay reliable in an accessory app.
/// Closing the panel by Esc, a click outside or a second click gives the focus back to the app that had it; a row
/// that opens a window keeps Sukrara active (`closePanel(handOff:)`).
final class StatusItemController: NSObject, NSPopoverDelegate {
    private let model: AppModel
    private let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
    private let popover = NSPopover()
    private let menu: ContextMenu
    /// Called each time the panel opens (re-check notification permission).
    var onOpen: (() -> Void)?
    /// The app that was frontmost when the panel opened (not Sukrara): it gets the focus back on close.
    private var previousApp: NSRunningApplication?
    /// The panel is closing because one of its rows opens a window: Sukrara stays active.
    private var handingOff = false

    init(model: AppModel, menu: ContextMenu, links: PanelLinks?) {
        self.model = model
        self.menu = menu
        super.init()
        popover.delegate = self
        popover.behavior = .transient
        popover.animates = !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
        popover.contentViewController = NSHostingController(rootView: PanelView(model: model, links: links))
        if let button = item.button {
            button.target = self
            button.action = #selector(clicked(_:))
            button.sendAction(on: [.leftMouseUp, .rightMouseUp])
            // VoiceOver's actions on the value (VO-Command-Space): say it again, also after moving away
            button.setAccessibilityCustomActions([
                NSAccessibilityCustomAction(name: L10n.t("Read Glucose Aloud")) { [weak self] in
                    self?.readAloud?()
                    return self?.readAloud != nil
                }
            ])
        }
        render()
    }

    /// Says the glucose (`ReadAloud`): the status item's VoiceOver action.
    var readAloud: (() -> Void)?

    /// What VoiceOver's announcement of the glucose comes from: the status item.
    var accessibilityElement: Any? { item.button }

    /// The status item's frame in screen coordinates (nil while it has no window, e.g. hidden by the notch).
    var screenFrame: NSRect? {
        guard let button = item.button, let window = button.window else { return nil }
        return window.convertToScreen(button.convert(button.bounds, to: nil))
    }

    /// Redraws the title whenever what it reads changes (Observation; re-armed after each change).
    private func render() {
        let title = withObservationTracking {
            model.menubarTitle
        } onChange: { [weak self] in
            Task { @MainActor in self?.render() }
        }
        guard let button = item.button else { return }
        button.attributedTitle = Self.buttonTitle(title)
        button.image = Self.image(title)
        button.imagePosition = Self.imagePosition(title)
        button.toolTip = title.tooltip
        button.setAccessibilityLabel(title.accessibilityLabel)
    }

    /// The value's colour: its range's colour on the card, grey when stale or warming up, else the menu bar's own ink
    /// (nil: the button follows light / dark and the selected highlight). Resolved from the appearance it is drawn
    /// in (the button's), so each passes 4.5:1 on a light and on a dark bar (`MenubarInk`, #8).
    static func color(_ tint: MenubarTitle.Tint) -> NSColor? {
        guard let light = MenubarInk.rgb(tint, dark: false), let dark = MenubarInk.rgb(tint, dark: true) else {
            return nil
        }
        return NSColor(name: nil) { appearance in
            let c = isDark(appearance) ? dark : light
            return NSColor(srgbRed: c.r, green: c.g, blue: c.b, alpha: 1)
        }
    }

    static func isDark(_ appearance: NSAppearance) -> Bool {
        appearance.bestMatch(from: [.aqua, .darkAqua, .vibrantLight, .vibrantDark]).map {
            $0 == .darkAqua || $0 == .vibrantDark
        } ?? false
    }

    /// The mute bell before the value, the value (struck when stale) in its range colour; a pill's value is in the
    /// picture instead.
    /// Where the picture goes: before the title when the sparkline is on a text value's left, else after it (alone
    /// when the title has nothing to write).
    static func imagePosition(_ title: MenubarTitle) -> NSControl.ImagePosition {
        if MenubarPicture.leading(title) { return .imageLeading }
        return (title.value.isEmpty || title.pill) && !title.muted ? .imageOnly : .imageTrailing
    }

    /// The button's title: `attributed`, then the arrow right after the value when the picture is on its left
    /// (`MenubarPicture.attachedArrow`), centred on the digits.
    static func buttonTitle(_ title: MenubarTitle) -> NSAttributedString {
        let text = attributed(title)
        let arrow = MenubarPicture.arrowImage(title)
        let iob = iobText(title)
        guard arrow != nil || iob != nil else { return text }
        let out = NSMutableAttributedString(attributedString: text)
        let font = NSFont.monospacedDigitSystemFont(ofSize: NSFont.systemFontSize, weight: .medium)
        if let arrow {
            let attachment = NSTextAttachment()
            attachment.image = arrow
            let s = MenubarPicture.arrowSize
            attachment.bounds = CGRect(x: 0, y: (font.capHeight - s) / 2, width: s, height: s)
            out.append(NSAttributedString(string: "\u{2009}", attributes: [.font: font]))
            out.append(NSAttributedString(attachment: attachment))
        }
        if let iob { out.append(iob) }
        return out
    }

    /// Active insulin written after the value's arrow when the picture is before the title (`MenubarPicture.leading`;
    /// else the picture draws it last): " 2.4u" in the bar's ink, struck while old.
    static func iobText(_ title: MenubarTitle) -> NSAttributedString? {
        guard let iob = title.iob, MenubarPicture.leading(title) else { return nil }
        var attributes: [NSAttributedString.Key: Any] = [
            .font: NSFont.monospacedDigitSystemFont(ofSize: NSFont.systemFontSize, weight: .medium)
        ]
        if title.iobStruck { attributes[.strikethroughStyle] = NSUnderlineStyle.single.rawValue }
        let out = NSMutableAttributedString(string: " ", attributes: [.font: attributes[.font]!])
        out.append(NSAttributedString(string: iob, attributes: attributes))
        return out
    }

    static func attributed(_ title: MenubarTitle) -> NSAttributedString {
        var attributes: [NSAttributedString.Key: Any] = [
            .font: NSFont.monospacedDigitSystemFont(ofSize: NSFont.systemFontSize, weight: .medium)
        ]
        if let color = color(title.tint) { attributes[.foregroundColor] = color }
        if title.strike { attributes[.strikethroughStyle] = NSUnderlineStyle.single.rawValue }
        let out = NSMutableAttributedString()
        if title.muted {
            let bell = NSTextAttachment()
            let img = NSImage(systemSymbolName: "bell.slash", accessibilityDescription: nil)?
                .withSymbolConfiguration(.init(pointSize: NSFont.systemFontSize - 1, weight: .medium))
            img?.isTemplate = true
            bell.image = img
            out.append(NSAttributedString(attachment: bell))
            out.addAttribute(
                .foregroundColor, value: NSColor.secondaryLabelColor, range: NSRange(location: 0, length: out.length))
            if !title.value.isEmpty && !title.pill {
                out.append(NSAttributedString(string: "\u{2009}", attributes: attributes))
            }
        }
        // a pill carries the value in the picture
        if !title.pill { out.append(NSAttributedString(string: title.value, attributes: attributes)) }
        return out
    }

    /// The picture beside the title (`MenubarPicture`): the value's pill, the trend arrow or ring, the sparkline, or
    /// the symbol that stands for no readings / the sensor's end.
    static func image(_ title: MenubarTitle) -> NSImage? { MenubarPicture.image(title) }

    @objc private func clicked(_ sender: NSStatusBarButton) {
        let event = NSApp.currentEvent
        if event?.type == .rightMouseUp || event?.modifierFlags.contains(.control) == true {
            item.menu = menu.menu
            sender.performClick(nil)
            item.menu = nil
        } else {
            togglePanel()
        }
    }

    func togglePanel() {
        guard let button = item.button else { return }
        if popover.isShown {
            popover.performClose(nil)
        } else {
            showPanel(from: button)
        }
    }

    /// Closes the panel; `handOff` = a window opens next, so the previous app doesn't get the focus back.
    func closePanel(handOff: Bool = true) {
        guard popover.isShown else { return }
        handingOff = handOff
        popover.performClose(nil)
    }

    func popoverDidClose(_ notification: Notification) {
        defer {
            handingOff = false
            previousApp = nil
        }
        // a click on another app already moved the focus there; a Sukrara window that's key keeps it
        guard !handingOff, NSApp.isActive, let previousApp, !previousApp.isTerminated else { return }
        let panelWindow = popover.contentViewController?.view.window
        if NSApp.windows.contains(where: { $0 !== panelWindow && $0.isVisible && $0.isKeyWindow }) { return }
        previousApp.activate()
    }

    /// Puts Sukrara in front as the panel opens: macOS sends trackpad gestures only to the app in front, so without it
    /// a pinch over the chart goes to the app behind (#181, 2026-11-14: "I cannot pinch to zoom"). The cooperative
    /// `NSApp.activate()` leaves an accessory app behind even on a click on its own status item (tried with a real
    /// click, 2026-11-14); `ignoringOtherApps` is what brings it forward. Closing gives the front back
    /// (`popoverDidClose`).
    static func bringToFront() {
        NSApp.activate(ignoringOtherApps: true)
    }

    func showPanel() {
        guard let button = item.button, !popover.isShown else { return }
        showPanel(from: button)
    }

    private func showPanel(from button: NSStatusBarButton) {
        model.alerts?.refreshUI()
        onOpen?()
        let front = NSWorkspace.shared.frontmostApplication
        previousApp = front?.processIdentifier == ProcessInfo.processInfo.processIdentifier ? nil : front
        handingOff = false
        Self.bringToFront()
        popover.show(relativeTo: button.bounds, of: button, preferredEdge: .minY)
        popover.contentViewController?.view.window?.makeKey()
    }
}
