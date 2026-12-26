// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AVFAudio
@preconcurrency import ActivityKit
import SukraraCore
import SukraraGraph
import UIKit
import WidgetKit

/// The widgets, the Live Activity and the reminders of the sensor's end, told by the hub with every reading, on the screen or not.
///
/// - Away from the screen all of it comes after the alerts: iOS may give the app only seconds, and what must ring goes first.
/// - The widgets read one file. iOS draws a widget again only some 40 to 70 times a day while Sukrara isn't on the screen,
///   so in the background it is asked at once for what matters (another range, an alert, a mute) and every 20 minutes
///   otherwise, every 10 in a car with CarPlay; in between the widget ages by itself (`WidgetTimeline`).
/// - iOS lets a Live Activity start only with Sukrara on the screen and ends it after 8 hours. So each time Sukrara comes
///   to the front an old one is replaced, and shortly before the 8 hours it is ended here, with what to do in the place of
///   the number (`ActivityLife`, also for one that was swiped away). The alerts don't depend on it.
final class OutsideTheApp: Outside {
    static let shared = OutsideTheApp()

    static let reloadsEvery: TimeInterval = 20 * 60
    /// The day's few drives may take more of iOS's count: nobody can open Sukrara at the wheel.
    static let reloadsInCar: TimeInterval = 10 * 60
    /// How long iOS may take with one of them before the next thing is asked.
    static let patience: TimeInterval = 3

    /// The reminders of the sensor's end.
    private let notices: SensorNotices = {
        let notices = SensorNotices(
            system: IPhoneRings.shared, clock: PhoneClock(), paths: SourcePlaces.atLaunch.paths)
        notices.hold = { ThisApp.time.take("sensor end") }
        return notices
    }()
    /// The set's reminders, a new reservoir, the pump's clock.
    let pumpNotices: PumpNotices = {
        let notices = PumpNotices(system: IPhoneRings.shared, clock: PhoneClock(), paths: SourcePlaces.atLaunch.paths)
        notices.hold = { ThisApp.time.take("pump care") }
        return notices
    }()
    private var last: OutsideFacts?
    private var reloaded: (at: Date, state: String) = (.distantPast, "")
    /// The widgets' file: iOS can take seconds to say where it is.
    private var place: URL?
    private var line: Task<Void, Never>?
    /// What of iOS's may keep whoever calls it waiting.
    private static let widgets = IOSLine("widgets")
    private static let route = IOSLine("route")
    private static let activities = IOSLine("activities")
    /// Whether the person lets Sukrara have Live Activities, as iOS said it last.
    private(set) var areActivitiesAllowed = true
    private var newest = 0
    private static let lifeKey = "activity.life"
    private var life: ActivityLife {
        get {
            UserDefaults.standard.data(forKey: Self.lifeKey)
                .flatMap { try? JSONDecoder().decode(ActivityLife.self, from: $0) } ?? ActivityLife()
        }
        set {
            if newValue != life { UserDefaults.standard.set(try? JSONEncoder().encode(newValue), forKey: Self.lifeKey) }
        }
    }
    private static let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""

    func show(_ facts: OutsideFacts) {
        last = facts
        // nobody's glucose any more: another person's doesn't stay in the widgets for whatever is being done
        if !hasGlucose(facts) { handToWidgets(facts, nil, isInFront: false, isInCar: false) }
        tell(facts)
    }

    /// Sukrara is on the screen.
    func cameToFront() {
        if let last { tell(last, cameToFront: true) }
    }

    /// The Live Activity was swiped away: until when it stays away. nil = it wasn't.
    func activityStaysAway() async -> Date? {
        await line?.value
        _ = await lookAtActivities()
        return life.staysAway(at: .now)
    }

    /// The person wants it back now.
    func bringActivityBack() async {
        life.broughtBack()
        if let last { tell(last, cameToFront: true) }
        await line?.value
    }

    /// Those there are; nil = iOS doesn't say.
    private func lookAtActivities() async -> [Activity<GlucoseActivity>]? {
        guard let (all, isAllowed) = await Self.allActivities() else { return nil }
        areActivitiesAllowed = isAllowed
        life.look(
            dismissed: all.filter { $0.activityState == .dismissed }.map(\.id), isAllowed: isAllowed, build: Self.build,
            at: .now)
        return all
    }

    static func allActivities() async -> (all: [Activity<GlucoseActivity>], isAllowed: Bool)? {
        let said = await atMost(patience) {
            await activities.ask {
                TheirOwn((Activity<GlucoseActivity>.activities, ActivityAuthorizationInfo().areActivitiesEnabled))
            }
        }
        return said.map { ($0.value.0, $0.value.1) }
    }

    /// ActivityKit's own, which any thread may ask.
    private nonisolated struct TheirOwn<T>: @unchecked Sendable {
        let value: T
        init(_ value: T) { self.value = value }
    }

    /// All that was asked of iOS is done.
    func settled() async {
        await line?.value
        await notices.settled()
    }

    /// A new sensor's warm-up has no reading yet, and the card says it.
    private func hasGlucose(_ facts: OutsideFacts) -> Bool {
        facts.card.map { !$0.readings.isEmpty || $0.sensor != nil } ?? false
    }

    private func snapshot(_ facts: OutsideFacts) -> WidgetSnapshot? {
        guard let card = facts.card, hasGlucose(facts) else { return nil }
        return WidgetSnapshot(
            writtenAt: card.now, data: card, config: facts.look.config, unit: facts.look.unit,
            name: facts.glucose.whose == .theirs ? facts.glucose.name : nil, put: HeardClock.shared.put
        ).light()
    }

    // MARK: widgets

    private func handToWidgets(_ facts: OutsideFacts, _ snapshot: WidgetSnapshot?, isInFront: Bool, isInCar: Bool) {
        guard let url = place else { return }
        if let snapshot, let bytes = try? snapshot.encoded() {
            try? bytes.write(
                to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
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
        let state =
            "\(band) \(active) \(facts.alerts.quiets.count) \(facts.alerts.muteAll != nil) \(facts.why.state)"
        guard
            state != reloaded.state || isInFront
                || Date.now.timeIntervalSince(reloaded.at) >= (isInCar ? Self.reloadsInCar : Self.reloadsEvery)
        else {
            return
        }
        reloaded = (.now, state)
        Self.widgets.tell { WidgetCenter.shared.reloadAllTimelines() }
    }

    /// The iPhone's sound would come from the car: CarPlay is connected.
    private static func isInCar() async -> Bool {
        await atMost(patience) {
            await route.ask {
                AVAudioSession.sharedInstance().currentRoute.outputs.contains { $0.portType == .carAudio }
            }
        } ?? false
    }

    /// All of it, in its turn.
    private func tell(_ facts: OutsideFacts, cameToFront: Bool = false) {
        let inFront = cameToFront || UIApplication.shared.applicationState == .active
        let release = ThisApp.time.take("outside")
        let before = line
        newest += 1
        let mine = newest
        line = Task {
            await before?.value
            defer { release() }
            // asleep but for a moment, on a busy phone: what must ring goes first
            if !inFront { _ = await atMost(Self.patience) { await PhoneAlerts.shared.settled() } }
            // several at once: only the last one is worth iOS's time, and what may start a Live Activity
            guard mine == newest || inFront else { return }
            notices.look(facts.sensor, newest: facts.newest?.t, facts.sensorEnd, night: facts.night)
            pumpNotices.look(facts.pumpCare)
            let snapshot = snapshot(facts)
            if place == nil {
                place =
                    await atMost(Self.patience) { await Self.widgets.ask { SukraraPaths.appGroupSnapshot() } } ?? nil
            }
            let isInCar = await Self.isInCar()
            guard mine == newest || inFront else { return }
            handToWidgets(facts, snapshot, isInFront: inFront, isInCar: isInCar)
            let picture = snapshot.flatMap { ActivityPicture($0.data, isFirst: facts.why.isFirst) }
            let state = picture.flatMap { picture in
                snapshot.flatMap { ActivityCard.packed($0, facts.look.place) }.map {
                    GlucoseActivity.ContentState(card: $0, at: picture.at, needsOpenApp: facts.why.needsOpenApp)
                }
            }
            await bring(
                state, stale: picture?.stale, mayStart: inFront && picture?.starts == true, alertsGoOn: facts.ownSensor)
        }
    }

    // MARK: the Live Activity

    private func bring(
        _ state: GlucoseActivity.ContentState?, stale: Date?, mayStart: Bool, alertsGoOn: Bool
    ) async {
        guard let all = await lookAtActivities() else { return }
        var running = all.filter { $0.activityState == .active || $0.activityState == .stale }
        guard let state else {
            life.ended()
            for a in all { await Self.end(a) }
            return
        }
        let age = life.age(at: .now)
        // iOS goes by its own clock (#396)
        let content = ActivityContent(state: state, staleDate: stale?.addingTimeInterval(-HeardClock.shared.put))
        if mayStart, running.isEmpty || age > ActivityLife.old, life.staysAway(at: .now) == nil, areActivitiesAllowed {
            if let new = await Self.request(content) {
                life.started(new.id, at: .now, build: Self.build)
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
        if age > ActivityLife.ends {
            life.ended()
            let over = GlucoseActivity.ContentState(card: nil, at: state.at, alertsGoOn: alertsGoOn)
            _ = await atMost(Self.patience) {
                await a.end(ActivityContent(state: over, staleDate: nil), dismissalPolicy: .default)
            }
        } else {
            _ = await atMost(Self.patience) { await a.update(content) }
        }
    }

    private static func request(_ content: ActivityContent<GlucoseActivity.ContentState>) async -> Activity<
        GlucoseActivity
    >? {
        let new = await atMost(patience) {
            await activities.ask {
                TheirOwn(try? Activity.request(attributes: GlucoseActivity(), content: content))
            }
        }
        return new?.value
    }

    private static func end(_ activity: Activity<GlucoseActivity>) async {
        nonisolated(unsafe) let activity = activity
        _ = await atMost(patience) { await activity.end(nil, dismissalPolicy: .immediate) }
    }
}
