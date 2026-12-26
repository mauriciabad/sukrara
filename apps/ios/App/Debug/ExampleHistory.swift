// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraCore
    import SukraraGraph
    import SukraraShare
    import SwiftUI

    /// Home with the graph on a day of a year that came with a file: `-page importedDay -example live`, made-up data.
    struct ExampleImportedDay: View {
        @Environment(AppModel.self) private var model

        var body: some View { HomeView().task { try? await show() } }

        private func show() async throws {
            while !model.isReady { try await Task.sleep(for: .milliseconds(50)) }
            guard let desk = model.fileDesk else { return }
            await desk.look()
            if desk.imports.isEmpty {
                _ = await desk.add(try await desk.read(try ExampleFiles.libreView()) { _ in })
                await desk.look()
            }
            // home is there, with what came
            try await Task.sleep(for: .seconds(1))
            let now = Date.now, start = now.timeIntervalSince1970
            let first = min(model.graph.first(now: start), start - 400 * 86_400)
            model.graph.show(
                day: now.addingTimeInterval(-365 * 86_400),
                GraphReach(first: first, now: start, usual: CardView.usual(model.look.config), left: 0, width: 1))
        }
    }

    /// CareLink's days by themselves, which stay as `-days running`, `stopped`, `retrying` or `refused` says and ask nobody.
    final class ExampleDays: CareLinkDays {
        init(_ say: @Sendable (FillState) -> Void) {
            let noon = Calendar.current.date(bySettingHour: 12, minute: 0, second: 0, of: .now) ?? .now
            func ago(_ days: Double) -> Date { noon.addingTimeInterval(-86_400 * days) }
            var now = FillState(daysDone: 27, days: 90)
            switch UserDefaults.standard.string(forKey: "days") {
            case "running": (now.stage, now.wait, now.asked) = (.running, .preparing, ago(40)...ago(27))
            case "stopped": now.stage = .stopped
            case "retrying":
                (now.stage, now.why, now.nextTry) = (.retrying, .unavailable(.careLink), noon.addingTimeInterval(3_600))
            case "refused": now.stage = .refused
            default: now = FillState()
            }
            say(now)
        }

        func heard(_ account: String) {}
        func bringBack(_ account: String) {}
        func stop() {}
        func removed() async {}
        func network(isOnline: Bool) {}
    }

    /// A CareLink that nobody asks, with whom `-days` says: `carePartner`, `signedOut`, or the person's own (`-kind careLink`).
    final class ExampleLender: LendsCareLink {
        private struct Nobody: CareLinkHTTP {
            func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
                throw URLError(.notConnectedToInternet)
            }
        }

        private struct Empty: SecretStoring {
            func read(account: String) -> Data? { nil }
            func write(_ data: Data, account: String) {}
            func delete(account: String) {}
        }

        let careLinkReports: CareLinkSource
        var onCareLink: ((CareLinkSnapshot) -> Void)?

        private init(_ folder: URL) {
            careLinkReports = CareLinkSource(
                http: Nobody(), directory: folder, kept: folder.appending(path: "kept"), secrets: Empty())
        }

        static func lend(to desk: FileDesk, _ how: String) {
            let folder = URL.temporaryDirectory.appending(path: "example-days")
            let lender = ExampleLender(folder)
            desk.fill(from: lender, file: folder.appending(path: "days.json"))
            lender.onCareLink?(
                CareLinkSnapshot(
                    username: "example", role: how == "carePartner" ? .carepartner : .patient,
                    signInAgain: how == "signedOut", running: true, outcome: .ok))
        }
    }

    /// CareLink's file or Tandem Source as in a build with Android's import: what they do after their first page is made up,
    /// asks nobody and is in debug builds alone. `-page careLinkFile -example live -import ready`: nothing is greyed.
    final class ExampleEngine: HistoryEngine {
        func isCareLink(_ head: String) -> Bool { false }
        func careLink(_ text: String) -> Fetching { Self.pump(.careLink, days: 90) }
        func tidepool() -> Fetching? { nil }
        func tandem(isUnitedStates: Bool) -> TandemDoor? {
            // no page of Tandem's is imitated: *United States* is back at once, as after a sign-in, and *Elsewhere* finds nobody
            TandemDoor(
                page: URL(string: isUnitedStates ? "about:blank" : "https://tandem.invalid")!,
                isBack: { $0.absoluteString == "about:blank" }
            ) { _ in Self.pump(.tandem, days: 400) }
        }

        func careLinkDays(_ place: FillPlace, state: @escaping @Sendable (FillState) -> Void) -> any CareLinkDays {
            ExampleDays(state)
        }

        static func isReady() -> Bool { UserDefaults.standard.string(forKey: "import") == "ready" }

        /// A made-up pump's `days`: the sensor's readings, a meal and its bolus three times a day, and the pump's own past.
        nonisolated static func pump(_ source: ImportSource, days: Int) -> Fetching {
            Fetching(source: source) { folder, step in
                let now = Date.now, count = days * 288
                step(FetchStep(done: 0.4, reached: now.addingTimeInterval(-86_400 * Double(days) * 0.4)))
                let readings = (13...count).reversed().map { (i: Int) -> Reading in
                    let t = now.addingTimeInterval(-300 * Double(i))
                    let wave: Double = 45 * sin(t.timeIntervalSince1970 / 9000)
                    return Reading(t: t, mgdl: Int(135 + wave))
                }
                _ = await folder.keep(readings)
                let end = Int64(now.timeIntervalSince1970)
                var meals: [Treatment] = []
                for n in 3...(days * 3) {
                    let t = end - Int64(n) * 28_800
                    meals.append(Self.entry("bolus-\(n)", .rapid, Double(3 + n % 5), t))
                    meals.append(Self.entry("meal-\(n)", .carbs, Double(30 + n % 40), t))
                }
                _ = await folder.keep(meals)
                let info = PumpSourceInfo(
                    id: source == .tandem ? "tandem" : "minimed", model: source == .tandem ? nil : "minimed_780g",
                    algorithm: .pump, caps: CareLinkPumpMap.info.caps, rank: .online, everyS: 300, delayS: 0)
                _ = await folder.keep(
                    info, PumpUpdate(status: PumpStatus(t: end - 3600)))
                step(FetchStep(done: 1, reached: now.addingTimeInterval(-86_400 * Double(days))))
                return FetchEnd(alreadyHere: 288, skipped: 6)
            }
        }

        nonisolated private static func entry(_ id: String, _ kind: Treatment.Kind, _ amount: Double, _ t: Int64)
            -> Treatment
        {
            Treatment(id: "example-\(id)", k: kind, a: amount, t: t, n: "", u: t * 1000, o: .phone)
        }
    }

    /// The page as in a build that has Android's import, when the picture asks for it.
    struct WithExampleEngine<Page: View>: View {
        @ViewBuilder let page: Page
        @Environment(AppModel.self) private var model
        @State private var isThere = !ExampleEngine.isReady()

        var body: some View {
            NavigationStack { if isThere { page } }
                // what is fetched is asked about over it, as over the app's own pages
                .takesFiles()
                .task {
                    while !model.isReady { try? await Task.sleep(for: .milliseconds(50)) }
                    // also in place of Android's own, which asks no real account in a debug build
                    if ExampleEngine.isReady(), let desk = model.fileDesk {
                        desk.engine = ExampleEngine()
                        if let days = UserDefaults.standard.string(forKey: "days") {
                            ExampleLender.lend(to: desk, days)
                        }
                    }
                    isThere = true
                }
        }
    }
#endif
