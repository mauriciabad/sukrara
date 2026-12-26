// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

nonisolated extension LocalizedStringResource {
    static func careLink(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "CareLink")
    }
}
