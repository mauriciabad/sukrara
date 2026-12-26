// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A sensor of another brand that this iPhone reads itself (`OtherSensorSource`), as `OwnSensor` needs it.
protocol OtherSensorReading: LiveSource {
    /// Keeps it instead of the one before and looks for it. A failure has changed nothing.
    func pair(_ family: OtherSensorFamily) async -> Answer
    /// The one that was found is worn by this person, or isn't.
    func isYours(_ yes: Bool)
    func forget() async
}

/// This iPhone's own sensor: a Libre 3 (`Libre3Source`, which knows nothing of this), or one of another brand. One at a time, for
/// one person: a new one takes the place of the other only once it is paired or kept, so nobody is left without both. Each kind has
/// a history of its own (`OwnSensors`), as every other source has.
final class OwnSensor: SensorSource {
    let kind = SourceKind.sensor
    private let libre: any SensorSource
    private let other: (any OtherSensorReading)?
    private let file: URL
    /// The other one that is used; nil = the Libre 3.
    private(set) var family: OtherSensorFamily?
    private var tell: ((SourceNews) -> Void)?
    private var newest: Date?

    private struct Kept: Codable { var family: OtherSensorFamily }

    /// `other`: nil = this build has no driver for one.
    init(libre: any SensorSource, other: (any OtherSensorReading)?, folder: URL) {
        (self.libre, self.other) = (libre, other)
        file = Self.file(in: folder)
        family = nil
        if libre.isPaired {
            // ended halfway from one to the other: the Libre 3 is read, and the other one doesn't come back when that is forgotten
            _ = keep(nil)
        } else if other != nil {
            family = Self.kept(in: folder)
        }
    }

    /// Asked for before anything else at the app's start: whether Bluetooth is opened for one.
    static func kept(in folder: URL) -> OtherSensorFamily? {
        (try? Data(contentsOf: file(in: folder))).flatMap { try? JSONDecoder().decode(Kept.self, from: $0) }?.family
    }

    private static func file(in folder: URL) -> URL {
        folder.appending(path: "other-sensor.json", directoryHint: .notDirectory)
    }

    private func keep(_ family: OtherSensorFamily?) -> Bool {
        // none is none, whatever becomes of its file
        if family == nil { self.family = nil }
        do {
            if let family {
                try FileManager.default.createDirectory(
                    at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
                try JSONEncoder().encode(Kept(family: family)).write(to: file, options: .atomic)
            } else if FileManager.default.fileExists(atPath: file.path) {
                try FileManager.default.removeItem(at: file)
            }
        } catch { return false }
        self.family = family
        return true
    }

    // MARK: LiveSource

    private var used: any LiveSource { if family != nil, let other { other } else { libre } }

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
        newest = since
        self.tell = tell
        used.start(since: since) { [weak self] in self?.pass($0) }
    }

    private func pass(_ news: SourceNews) {
        if case .readings(let new) = news, let last = new.map(\.t).max() { newest = max(newest ?? last, last) }
        tell?(news)
    }

    func stop() async {
        tell = nil
        await used.stop()
    }

    func look() { used.look() }

    // MARK: SensorSource

    var isPaired: Bool { family != nil || libre.isPaired }

    func scan() async -> Result<ScanOutcome, Refusal> {
        guard family != nil else { return await libre.scan() }
        // the other one goes on until a Libre 3 is paired
        var waiting: [SourceNews] = []
        var isUsed = false
        if tell != nil {
            libre.start(since: newest) { [weak self] news in
                if isUsed { self?.pass(news) } else { waiting.append(news) }
            }
        }
        let result = await libre.scan()
        guard libre.isPaired else {
            await libre.stop()
            return result
        }
        await other?.stop()
        await other?.forget()
        _ = keep(nil)
        isUsed = true
        newest = nil
        pass(.history(OwnSensors.history(nil)))
        for news in waiting { pass(news) }
        return result
    }

    func signInToLibreView(email: String, password: String) async -> Answer {
        await libre.signInToLibreView(email: email, password: password)
    }

    func pair(_ family: OtherSensorFamily) async -> Answer {
        guard let other else { return .failure(.noLogic) }
        let before = self.family
        guard keep(family) else { return .failure(.notStored) }
        if case .failure(let why) = await other.pair(family) {
            _ = keep(before)
            return .failure(why)
        }
        if before == nil {
            await libre.stop()
            await libre.forget()
        }
        guard tell != nil else { return .success(()) }
        // none of what the one before said is about this one
        newest = nil
        for news in [SourceNews.history(OwnSensors.history(family)), .scanned, .worn(nil), .sensor(nil)] { pass(news) }
        other.start(since: newest) { [weak self] in self?.pass($0) }
        return .success(())
    }

    func isYours(_ yes: Bool) { if family != nil { other?.isYours(yes) } }

    func forget() async {
        if family != nil {
            await other?.forget()
            _ = keep(nil)
        } else {
            await libre.forget()
        }
    }

    func resend(from minute: Int) { if family == nil { libre.resend(from: minute) } }
}
