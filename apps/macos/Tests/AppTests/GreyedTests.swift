// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SwiftUI
import Testing

@testable import SukraraApp

/// Greyed means explained (docs/SETTINGS.md §2): a dimmed control carries its reason, and nothing does when it works.
@MainActor @Suite struct GreyedTests {
    @Test func theOuterReasonComesFirst() {
        #expect(Greyed.unless(true, "Needs a pump")?.reason == nil)
        #expect(Greyed.unless(false, "Needs a pump")?.reason == "Needs a pump")
        #expect((Greyed.unless(false, "Needs a pump") ?? .bySwitch(false))?.reason == "Needs a pump")
        #expect(
            (Greyed.unless(true, "Needs a pump") ?? .bySwitch(false))?.reason == L10n.t("Needs the switch above on"))
        #expect(Greyed.bySwitch(true)?.reason == nil)
        #expect(Greyed.during(false)?.reason == nil)
        #expect(Greyed.during(true)?.reason == L10n.t("One moment…"))
        #expect(Greyed.theirs(true)?.reason == L10n.t("Comes from their phone"))
    }

    /// Its line is drawn only where the reason stands under the control, and only while it is greyed.
    @Test func theLineIsThereOnlyWhenGreyed() {
        let why = Greyed(reason: "Needs an insulin pump")
        let plain = height(Text("Row").greyed(nil, reason: .under))
        #expect(height(Text("Row").greyed(why, reason: .under)) > plain + 8)
        #expect(height(Text("Row").greyed(why)) == plain)
        #expect(height(Text("Row").greyed(why, reason: .written)) == plain)
        #expect(height(GreyedNote(why: nil)) == 0)
    }

    /// A menu item that can't be chosen says why in its help tag; one that can has none.
    @Test func aMenuSaysWhy() {
        let menu = ContextMenu()
        let item = menu.menu.items.first { $0.title == L10n.t("Check for Updates…") }
        #expect(item?.isEnabled == false)
        #expect(item?.toolTip == L10n.t("Looking for an update now"))
        menu.openAbout = {}
        #expect(menu.menu.items.first { $0.title == L10n.t("About Sukrara") }?.toolTip == nil)
    }

    private func height(_ view: some View) -> CGFloat {
        NSHostingView(rootView: view.frame(width: 300, alignment: .leading)).fittingSize.height
    }
}
