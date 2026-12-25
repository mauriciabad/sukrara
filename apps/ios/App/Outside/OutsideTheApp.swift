// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@preconcurrency import ActivityKit
import SukraraCore
import SukraraGraph
import UIKit
import WidgetKit

/// The widgets and the Live Activity, told by the hub with every reading, on the screen or not.
///
/// - The widgets read one file. iOS draws a widget again only some 40 to 70 times a day while Sukrara isn't on the screen,
///   so in the background it is asked at once for what matters (another range, an alert, a mute) and every 20 minutes
///   otherwise; in between the widget ages by itself (`WidgetTimeline`).
/// - iOS lets a Live Activity start only with Sukrara on the screen and ends it after 8 hours. So each time Sukrara comes
///   to the front an old one is replaced, and shortly before the 8 hours it is ended here, with what to do in the place of
///   the number. The alerts don't depend on it.
final class OutsideTheApp: Outside {
    static let shared = OutsideTheApp()

    /// Its age at which opening Sukrara replaces it, and at which it is ended before iOS does.
    static let old: TimeInterval = 3600
    static let ends: TimeInterval = 7 * 3600 + 45 * 60
    static let reloadsEvery: TimeInterval = 20 * 60
    /// How long iOS may take with one of them before the next thing is asked.
    static let patience: TimeInterval = 3

    /// The reminders of the sensor's end.
    private let notices: SensorNotices = {
        let notices = SensorNotices(system: IPhoneRings(), clock: PhoneClock(), paths: SourcePlaces.atLaunch.paths)
        notices.hold = { ThisApp.time.take("sensor end") }
        return notices
    }()
    private var last: OutsideFacts?
    private var reloaded: (at: Date, state: String) = (.distantPast, "")
    /// The widgets' file: iOS can take seconds to say where it is.
    private var place: URL?
    private var line: Task<Void, Never>?
    private var newest = 0
    private let started = UserDefaults.standard
    private static let startedKey = "activity.started"
    private static let sweptKey = "activity.swept"

    func show(_ facts: OutsideFacts) {
        last = facts
        notices.look(facts.sensor, newest: facts.newest?.t, facts.sensorEnd, night: facts.night)
        handToWidgets(facts)
        updateActivity(facts)
    }

    /// Sukrara is on the screen.
    func cameToFront() {
        guard let last else { return }
        WidgetCenter.shared.reloadAllTimelines()
        updateActivity(last, mayStart: true)
    }

    /// All that was asked of iOS is done.
    func settled() async {
        await notices.settled()
        await line?.value
    }

    private func snapshot(_ facts: OutsideFacts) -> WidgetSnapshot? {
        guard let card = facts.card, !card.readings.isEmpty else { return nil }
        return WidgetSnapshot(
            writtenAt: card.now, data: card, config: facts.look.config, unit: facts.look.unit)
    }

    // MARK: widgets

    private func handToWidgets(_ facts: OutsideFacts) {
        if place == nil { place = SukraraPaths.appGroupSnapshot() }
        guard let url = place else { return }
        if let snapshot = snapshot(facts), let bytes = try? snapshot.encoded() {
            try? bytes.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        } else {
            try? FileManager.default.removeItem(at: url)
        }
        let edges = facts.look.config.bands
        let band =
            facts.newest.map { r in
                // which range it is in, by how many of their edges it is past
                "\([edges.veryLow, edges.low - 1, edges.high - 1, edges.veryHigh - 1, edges.extremelyHigh - 1].filter { r.mgdl > $0 }.count)"
            } ?? "none"
        let active = facts.alerts.active.map(\.kind.rawValue).joined(separator: ",")
        let state = "\(band) \(active) \(facts.alerts.quiets.count) \(facts.alerts.muteAll != nil) \(facts.why.state)"
        let isInFront = UIApplication.shared.applicationState == .active
        guard state != reloaded.state || isInFront || Date.now.timeIntervalSince(reloaded.at) >= Self.reloadsEvery
        else {
            return
        }
        reloaded = (.now, state)
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: the Live Activity

    private func updateActivity(_ facts: OutsideFacts, mayStart: Bool = false) {
        let inFront = mayStart || UIApplication.shared.applicationState == .active
        let state = snapshot(facts).flatMap { snapshot in
            snapshot.data.latest.flatMap {
                GlucoseActivity.state(snapshot, at: Date(timeIntervalSince1970: $0.t))
            }
        }
        // from then on the value is no longer now's: the widget draws it struck through, with its time
        let stale = facts.card?.latest.map { Date(timeIntervalSince1970: $0.t + ($0.stale ?? 300)) }
        let release = ThisApp.time.take("live activity")
        let before = line
        newest += 1
        let mine = newest
        line = Task {
            await before?.value
            defer { release() }
            // asleep but for a moment, on a busy phone: what must ring goes first
            if !inFront { _ = await atMost(Self.patience) { await PhoneAlerts.shared.settled() } }
            // several at once: only the last one is worth iOS's time, and what may start one
            guard mine == newest || inFront else { return }
            await bring(state, stale: stale, inFront: inFront, alertsGoOn: facts.ownSensor)
        }
    }

    private func bring(
        _ state: GlucoseActivity.ContentState?, stale: Date?, inFront: Bool, alertsGoOn: Bool
    ) async {
        let all = Activity<GlucoseActivity>.activities
        var running = all.filter { $0.activityState == .active || $0.activityState == .stale }
        if running.isEmpty, all.contains(where: { $0.activityState == .dismissed }) {
            // swiped away: not brought back for as long as it would have lived
            if started.object(forKey: Self.sweptKey) == nil { started.set(Date.now, forKey: Self.sweptKey) }
        }
        guard let state else {
            for a in all { await Self.end(a) }
            return
        }
        let age = Date.now.timeIntervalSince(started.object(forKey: Self.startedKey) as? Date ?? .distantPast)
        let content = ActivityContent(state: state, staleDate: stale)
        if inFront, running.isEmpty || age > Self.old, maySweepAgain,
            ActivityAuthorizationInfo().areActivitiesEnabled
        {
            if let new = try? Activity.request(attributes: GlucoseActivity(), content: content) {
                started.set(Date.now, forKey: Self.startedKey)
                started.removeObject(forKey: Self.sweptKey)
                for a in all where a.id != new.id { await Self.end(a) }
                return
            }
        }
        // never two
        for a in running.dropFirst() { await Self.end(a) }
        running = Array(running.prefix(1))
        guard let first = running.first else { return }
        // ActivityKit's own, which any thread may ask
        nonisolated(unsafe) let a = first
        if age > Self.ends {
            let over = GlucoseActivity.ContentState(card: nil, at: state.at, alertsGoOn: alertsGoOn)
            _ = await atMost(Self.patience) {
                await a.end(ActivityContent(state: over, staleDate: nil), dismissalPolicy: .default)
            }
        } else {
            _ = await atMost(Self.patience) { await a.update(content) }
        }
    }

    private static func end(_ activity: Activity<GlucoseActivity>) async {
        nonisolated(unsafe) let activity = activity
        _ = await atMost(patience) { await activity.end(nil, dismissalPolicy: .immediate) }
    }

    private var maySweepAgain: Bool {
        guard let swept = started.object(forKey: Self.sweptKey) as? Date else { return true }
        return Date.now.timeIntervalSince(swept) > 8 * 3600
    }
}
