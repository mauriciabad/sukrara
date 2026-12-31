// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraApp

/// About › Sukrara on other devices (#179): each row opens that app's page on the website, never a
/// download.
@Suite struct OtherDevicesTests {
    @Test func appStoreShowsOnlyThePhoneThisMacCanFollow() {
        let devices = OtherDevice.devices(for: .appStore)
        #expect(devices.map(\.url.absoluteString) == ["https://sukrara.mauri.app/android/"])
        #expect(devices.map(\.name) == [L10n.t("Sukrara for Android")])
    }

    @Test func gitHubShowsEveryOtherPublicPlatformOnce() throws {
        let data = try Data(contentsOf: Contracts.url("apps/pages.json"))
        let pages = try JSONDecoder().decode([String: String].self, from: data)
        let devices = OtherDevice.devices(for: .github)
        #expect(devices.count == pages.count - 1)
        for (id, name) in pages where id != "mac" {
            let device = try #require(devices.first { $0.url.absoluteString == "https://sukrara.mauri.app/\(id)/" })
            #expect(device.name == L10n.raw("Sukrara for \(name)"))
        }
    }
}
