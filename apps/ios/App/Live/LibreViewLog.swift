// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The log as LibreView gets it: of the history that is open and no other, while it is one's own (#402). Its glucose comes from the
/// sensor's own words (`LiveLibreView.said`), so no reading is ever asked for here.
@MainActor final class LibreViewLog: UploadHistories {
    private weak var hub: LiveLogic?
    init(_ hub: LiveLogic) { self.hub = hub }

    @MainActor func readings(in history: String, from: Date, to: Date) async -> [Reading] { [] }

    @MainActor func entries(in history: String, since: Date) async -> [SentEntry] {
        guard let hub, hub.goesOut, let open = hub.history, open.id == history else { return [] }
        return hub.parts.sending.entries(of: open.files.log, since: since)
    }
}
