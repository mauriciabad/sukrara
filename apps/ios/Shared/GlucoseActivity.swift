// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import Foundation
import SukraraCore
import SukraraGraph

/// The Live Activity (Lock Screen, Dynamic Island, StandBy, CarPlay, Apple Watch): the card's own data, as the widgets have it,
/// so that the renderer draws and decides here too. It is drawn outside the app, which may be asleep: everything it needs is in
/// the state.
nonisolated struct GlucoseActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// A `WidgetSnapshot`, compressed (`ActivityCard`); nil = it has ended and says how to have it back.
        var card: Data?
        /// The reading's time.
        var at: Date
        /// The sensor was scanned and isn't found yet: that needs Sukrara on the screen.
        var needsOpenApp = false
        /// The alerts don't need Sukrara open: said when it has ended. An account or a followed phone can't promise it.
        var alertsGoOn = false

        var snapshot: WidgetSnapshot? {
            card.flatMap { try? ($0 as NSData).decompressed(using: .lzfse) as Data }.flatMap(
                WidgetSnapshot.decode)
        }
    }
}
