// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Whoever sends a person's glucose, insulin, carbs and notes to LibreView, as the hub hands it over (`LiveLibreView`): Android's uploader
/// (`KotlinLibreView`), or a test's. It never lets anybody wait: only the questions of the page have an answer.
protocol LibreViewEngine: LibreViewUpload {
    /// The sensor that this iPhone reads for its own person, whose log is `history`'s: before anything it said, at every start, and when
    /// something of it changes.
    func reads(_ sensor: WornSensor, in history: String)
    /// The Libre app uploads their glucose, so only `history`'s log goes, as the app that it isn't. At every answer of LibreLinkUp.
    func goesBeside(_ app: LibreApp, in history: String, done: @escaping @Sendable () -> Void)
    /// The glucose comes from somewhere else, or from nowhere. `another`: it is another person's, so what still waited goes too (#402).
    func readsNone(another: Bool)
    /// `done`: all that could be done about it now is.
    func said(_ words: SensorSaid, by serial: String, done: @escaping @Sendable () -> Void)
    /// The sensor sent again all that it keeps from that minute on: what isn't there it hasn't got.
    func resent(from minute: Int)
    /// Something was logged, changed or deleted: it goes at once.
    func logged(done: @escaping @Sendable () -> Void)
    /// What waits goes up: Sukrara was opened, or iOS gave it a moment.
    func look(done: @escaping @Sendable () -> Void)
}
