// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The sensor's own words on their way to LibreView. The hub hands them over last, once a reading was judged by the alerts and is on
/// the disk, and only of its own person's sensor; nothing here is waited for.
final class LiveLibreView: LibreViewUpload {
    /// Makes the engine: Android's, or a test's. `lacks`: the sensor is to send its 5-minute values again from that minute on.
    typealias Engine = (
        _ telling: @escaping (LibreViewFacts) -> Void, _ lacks: @escaping (Int) -> Void
    ) -> any LibreViewEngine

    /// All that the Keychain has of it (Android's `SecretName`). Of an app that was deleted it is nobody's any more.
    static let accounts = ["libreview-account", "libreview", "libreview-librelink"]

    private let engine: any LibreViewEngine
    private let hold: (String) -> @Sendable () -> Void
    private let tell: (LibreViewFacts) -> Void
    private(set) var facts = LibreViewFacts()

    /// Whom the engine was told of last.
    private enum Source: Equatable {
        case sensor(WornSensor)
        case none(another: Bool)
    }
    private var source: Source?

    init(
        engine make: Engine, hold: @escaping (String) -> @Sendable () -> Void, resend: @escaping (Int) -> Void,
        telling tell: @escaping (LibreViewFacts) -> Void
    ) {
        (self.hold, self.tell) = (hold, tell)
        let news = News()
        engine = make({ news.tell($0) }, { news.lacks($0) })
        news.tell = { [weak self] in self?.take($0) }
        news.lacks = { [weak self] in if case .sensor = self?.source { resend($0) } }
    }

    private final class News {
        var tell: (LibreViewFacts) -> Void = { _ in }
        var lacks: (Int) -> Void = { _ in }
    }

    private func take(_ now: LibreViewFacts) {
        var now = now
        if case .sensor = source { now.readsSensor = true } else { now.readsSensor = false }
        guard now != facts else { return }
        facts = now
        tell(now)
    }

    // MARK: What the hub hands over

    /// This iPhone reads it, for its own person.
    func reads(_ sensor: WornSensor) {
        guard source != .sensor(sensor) else { return }
        source = .sensor(sensor)
        engine.reads(sensor)
        take(facts)
    }

    func readsNone(another: Bool) {
        guard source != .none(another: another) else { return }
        source = .none(another: another)
        engine.readsNone(another: another)
        take(facts)
    }

    /// `done` gives iOS's time back, whatever becomes of it.
    func said(_ words: SensorSaid, done: @escaping @Sendable () -> Void) {
        guard case .sensor(let sensor) = source else { return done() }
        engine.said(words, by: sensor.serial, done: done)
    }

    func resent(from minute: Int) {
        if case .sensor = source { engine.resent(from: minute) }
    }

    func look() { engine.look(done: hold("libreview")) }

    // MARK: What the page asks

    func signIn(email: String, password: String) async -> Answer {
        await engine.signIn(email: email, password: password)
    }
    func signOut() async -> Answer { await engine.signOut() }
    func set(on: Bool) async -> Answer { await engine.set(on: on) }
    func takeOver() async -> Answer { await engine.takeOver() }
    func sendEarlier() async -> Answer { await engine.sendEarlier() }
    func set(minutes: Double) async -> Answer { await engine.set(minutes: minutes) }
}
