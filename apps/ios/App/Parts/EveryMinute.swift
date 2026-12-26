// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Draws its content again with each minute. Whatever says an age, a time left or *just now* lives in one: when a phone
/// goes silent nothing else changes, and the text would stand still too. Never one inside another: with a third clock in a row
/// of a list (the map's, which stands still) SwiftUI lays the page out without end, and it stays white. Hand `now` down.
struct EveryMinute<Content: View>: View {
    @ViewBuilder let content: (Date) -> Content
    @Environment(AppModel.self) private var model

    var body: some View { TimelineView(.everyMinute) { _ in content(model.now) } }
}
