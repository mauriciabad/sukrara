// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SwiftUI

/// The settings window's frame, after the HIG (Settings, macOS): a noncustomizable preference-style toolbar of panes in
/// the unified title bar (the traffic lights in the same bar, no tab view inside the window), always showing the active
/// pane; the window's title is the pane's name; minimize and zoom dimmed; the window takes each pane's height keeping
/// its top edge (animated, not with Reduce Motion); the last pane shown comes back (`SettingsModel.pane`).
@MainActor final class SettingsWindowChrome: NSObject, NSToolbarDelegate {
    let model: SettingsModel
    private weak var window: NSWindow?
    /// Whether the window takes the pane's height (false for a render that sizes the window to the whole form).
    private let fitsPane: Bool

    /// Sets `window` up as the settings window; keep the result as long as the window lives (the toolbar's delegate).
    init(window: NSWindow, model: SettingsModel, fitsPane: Bool = true) {
        self.model = model
        self.window = window
        self.fitsPane = fitsPane
        super.init()
        window.styleMask = [.titled, .closable]  // HIG: dim the minimize and zoom buttons
        let toolbar = NSToolbar(identifier: "app.mauri.sukrara.settings")
        toolbar.delegate = self
        toolbar.allowsUserCustomization = false
        toolbar.displayMode = .iconAndLabel
        window.toolbar = toolbar
        window.toolbarStyle = .preference
        apply(animated: false)
        observe()
    }

    /// Follows `model.pane` (a toolbar click, a pane's *Change…*, a no-data reason's way out).
    private func observe() {
        withObservationTracking {
            _ = model.pane
        } onChange: { [weak self] in
            Task { @MainActor [weak self] in
                guard let self else { return }
                apply(animated: true)
                observe()
            }
        }
    }

    private func apply(animated: Bool) {
        guard let window else { return }
        let pane = model.pane
        window.contentViewController?.title = pane.title  // a hosting window takes its controller's title
        window.title = pane.title
        window.toolbar?.selectedItemIdentifier = pane.id
        guard fitsPane else { return }
        let area = (window.screen ?? NSScreen.main)?.visibleFrame.height ?? 900
        let height = min(pane.height, area - 80)
        var frame = window.frameRect(forContentRect: NSRect(x: 0, y: 0, width: Self.width, height: height))
        frame.origin = NSPoint(x: window.frame.minX, y: window.frame.maxY - frame.height)  // the top edge stays
        guard frame != window.frame else { return }
        let motion = animated && window.isVisible && !NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
        window.setFrame(frame, display: true, animate: motion)
    }

    /// Every pane's button fits in Spanish too: one that doesn't is behind a » nobody opens.
    static let width: CGFloat = 680

    // MARK: NSToolbarDelegate

    func toolbar(
        _ toolbar: NSToolbar, itemForItemIdentifier id: NSToolbarItem.Identifier, willBeInsertedIntoToolbar flag: Bool
    ) -> NSToolbarItem? {
        guard let pane = SettingsModel.Pane(rawValue: id.rawValue) else { return nil }
        let item = NSToolbarItem(itemIdentifier: id)
        item.label = pane.title
        item.toolTip = pane.help
        item.image = pane.image
        item.target = self
        item.action = #selector(select(_:))
        return item
    }

    @objc private func select(_ sender: NSToolbarItem) {
        guard let pane = SettingsModel.Pane(rawValue: sender.itemIdentifier.rawValue), pane != model.pane else {
            return
        }
        model.pane = pane
    }

    func toolbarDefaultItemIdentifiers(_ toolbar: NSToolbar) -> [NSToolbarItem.Identifier] {
        SettingsModel.Pane.shown.map(\.id)
    }
    func toolbarAllowedItemIdentifiers(_ toolbar: NSToolbar) -> [NSToolbarItem.Identifier] {
        SettingsModel.Pane.shown.map(\.id)
    }
    func toolbarSelectableItemIdentifiers(_ toolbar: NSToolbar) -> [NSToolbarItem.Identifier] {
        SettingsModel.Pane.shown.map(\.id)
    }
}

extension SettingsModel.Pane {
    var id: NSToolbarItem.Identifier { .init(rawValue) }

    /// The toolbar button's label and the window's title while the pane shows.
    var title: String {
        switch self {
        case .general: L10n.t("General")
        case .source: L10n.t("Source")
        case .alerts: L10n.t("Alerts")
        case .readings: L10n.t("Readings")
        case .graph: L10n.t("Graph")
        case .metrics: L10n.t("Metrics")
        case .pump: L10n.t("Insulin Pump")
        case .infusionSet: L10n.t("Infusion Set")
        case .assistants: L10n.t("Assistants")
        }
    }

    /// The toolbar button's SF Symbol.
    var symbol: String {
        switch self {
        case .general: "gearshape"
        case .source: "dot.radiowaves.left.and.right"
        case .alerts: "bell.badge"
        case .readings: "drop"
        case .graph: "chart.xyaxis.line"
        case .metrics: "gauge.with.dots.needle.33percent"
        case .pump: "drop.circle"
        case .infusionSet: "bandage"
        case .assistants: "sparkles"
        }
    }

    /// The toolbar button's picture: its symbol, or the thing's own icon where SF Symbols has none (`symbol` stands for it).
    var image: NSImage? {
        switch self {
        case .pump: PaneIcon.pump.toolbar
        case .infusionSet: PaneIcon.set.toolbar
        default: NSImage(systemSymbolName: symbol, accessibilityDescription: nil)
        }
    }

    /// The toolbar button's tooltip: what the pane holds.
    var help: String {
        switch self {
        case .general: L10n.t("Settings from, reading aloud, open at login and updates")
        case .source:
            L10n.t("Where the glucose comes from: another Sukrara, Juggluco on this network or an online account")
        case .alerts: L10n.t("When to alert, night alerts, automatic mute, sounds and fine-tuning")
        case .readings: L10n.t("The unit, the ranges and the trend arrow")
        case .graph: L10n.t("Time shown, lines, treatments and the sensor on the graph")
        case .metrics: L10n.t("Time in range, GMI, average, variability and the last treatment beside the value")
        case .pump: L10n.t("Your insulin pump, its reservoir and battery, and your names for its modes")
        case .infusionSet: L10n.t("The set you wear, its days and the sets you use")
        case .assistants: L10n.t("Asking for the glucose from ChatGPT, Claude, Spotlight and Shortcuts")
        }
    }

    /// The window's content height on this pane (the grouped form scrolls past it).
    var height: CGFloat {
        switch self {
        case .general: 640
        case .source: 620
        case .alerts: 720
        case .readings: 720
        case .graph: 680
        case .metrics: 720
        case .pump: 640
        case .infusionSet: 700
        case .assistants: 620
        }
    }
}

extension View {
    /// A section footer's explanation as macOS grouped forms show it (System Settings): secondary, leading-aligned
    /// under the section (a grouped form's footer aligns its text to the trailing edge by default).
    func formFooter() -> some View {
        font(.callout).foregroundStyle(.secondary)
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}
