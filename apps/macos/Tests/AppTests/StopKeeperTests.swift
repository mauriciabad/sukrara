// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

/// The panel's news of a stop (#321). The helper itself is proved with a build of its own (docs/QA.md Q37).
@Suite struct StopKeeperTests {
    let now = Date(timeIntervalSince1970: 1_797_000_000)

    @Test func theTextSaysWhetherAlertsMayHaveBeenMissed() {
        Clock.$hour24Source.withValue({ true }) {
            let news = StopNews(stopped: now.addingTimeInterval(-90), back: now)
            #expect(StopText.title(news) == "Sukrara stopped at \(Clock.time(news.stopped))")
            let back = "It has worked again since \(Clock.time(now))."
            #expect(StopText.text(news, missed: false) == back)
            #expect(StopText.text(news, missed: true) == back + " Alerts may have been missed in between.")
            // over midnight both say their day
            let days = StopNews(stopped: now.addingTimeInterval(-2 * 86_400), back: now)
            #expect(StopText.title(days) == "Sukrara stopped on \(Clock.dateTime(days.stopped))")
            #expect(StopText.text(days, missed: false).contains(Clock.dateTime(now)))
        }
    }

    /// Only someone monitored here with an alert on has alerts to miss.
    @Test func noAlertsToMissWithoutASourceOrWithEveryAlertOff() throws {
        let directory = FileManager.default.temporaryDirectory
        func missed(gap: TimeInterval = 90, following: Bool = true, _ change: (inout AlertSettings) -> Void = { _ in })
            -> Bool?
        {
            var settings = AlertSettings()
            change(&settings)
            let model = AppModel(
                plan: LaunchPlan(mode: .normal, services: .none, data: .isolated(root: directory)),
                alerts: AlertController(
                    settings: settings, clock: SystemClock(), store: MemoryAlertState(), notifier: SilentNotifier(),
                    wake: NoWake()))
            if following {
                var snapshot = FollowerSnapshot.empty
                snapshot.link = .following(wearer: "Marta", canWrite: true)
                model.apply(snapshot)
            }
            model.stops = .showing(
                StopNews(stopped: now.addingTimeInterval(-gap), back: now), directory: directory)
            return model.stopNews(at: now)?.missed
        }
        #expect(missed() == true)
        #expect(missed(gap: 3) == false)
        #expect(missed(following: false) == false)
        #expect(missed { $0.on = false } == false)
        #expect(missed { for kind in AlertKind.allCases { $0[kind].on = false } } == false)
    }

    /// Back after a crash with the service down: nothing has answered yet, and the alerts were missed all the same.
    @Test(arguments: NoDataAlarmWorld.Source.allCases)
    func aSourceThatHasNotAnsweredAgainHasAlertsToMiss(_ source: NoDataAlarmWorld.Source) async {
        let w = NoDataAlarmWorld(source)
        await w.working()
        await w.quit()
        w.now.set { $0.service = .down }
        w.open()
        await w.unanswered()
        let back = w.clock.now
        w.model.stops = .showing(StopNews(stopped: back.addingTimeInterval(-90), back: back), directory: w.dir)
        #expect(w.model.stopNews(at: back)?.missed == true)
        // nothing set up any more: nothing to miss
        w.leave()
        #expect(w.model.stopNews(at: back)?.missed == false)
        await w.quit()
    }

    @Test func okClosesItForGood() throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "stops-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: directory) }
        let files = StopFiles(directory: directory)
        files.prepare()
        let news = StopNews(stopped: now.addingTimeInterval(-90), back: now)
        files.save(news)
        let keeper = StopKeeper.showing(news, directory: directory)
        #expect(keeper.news(at: now) == news)
        #expect(keeper.news(at: now.addingTimeInterval(86_400)) == nil)
        keeper.closeNews()
        #expect(keeper.news(at: now) == nil && files.news == nil)
    }
}
