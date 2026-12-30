// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

nonisolated extension String {
    /// A time that ends a sentence brings its own full stop in some languages (*a las 7:51 a. m.*): one is enough. An ellipsis stays.
    var oneStop: String {
        replacingOccurrences(of: #"(?<!\.)\.\.(?!\.)"#, with: ".", options: .regularExpression)
    }
}
