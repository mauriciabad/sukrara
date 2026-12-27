// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraAlerts
    import SukraraCore
    import SwiftUI

    /// *Import and Export* with a made-up file on its way in, for its pictures: `-example live -page importing`. `-import asking`: a made-up
    /// account that is being asked; `part`: one that was stopped; `added`: with the yes. `-page importingSettings`: a settings file that
    /// changes a little; `-import quiet`: one that makes nearly everything quieter; `off`: with all alerts off; `used`: with the yes; `waits`: one that
    /// waits while a request to follow does.
    struct ExampleFiles: View {
        let page: DebugPage
        @Environment(AppModel.self) private var model

        private var how: String? { UserDefaults.standard.string(forKey: "import") }

        var body: some View {
            NavigationStack {
                if how == "waits" {
                    WaitingView(who: Followed(whose: .theirs, name: "Ana"), code: "4821")
                } else {
                    FilesView()
                }
            }
            .takesFiles()
            .task { try? await show() }
        }

        private func show() async throws {
            while !model.isReady { try await Task.sleep(for: .milliseconds(50)) }
            guard let desk = model.fileDesk else { return }
            switch page {
            case .importing:
                // `-file <path>`: a made-up file of this Mac's, read as one that was chosen
                if let path = UserDefaults.standard.string(forKey: "file") {
                    let url = Self.place("carelink.csv")
                    try Data(contentsOf: URL(filePath: path)).write(to: url)
                    return desk.open(url)
                }
                guard let how else {
                    return desk.open(try Self.libreView())
                }
                // a pump's report, once its first page is behind
                if how == "careLink" || how == "tandem" {
                    return desk.fetch(
                        ExampleEngine.pump(how == "tandem" ? .tandem : .careLink, days: how == "tandem" ? 400 : 90))
                }
                desk.fetch(Self.account(isAsking: how == "asking", isPart: how == "part"))
                while how == "added" {
                    if case .asks? = desk.incoming?.stage { return await desk.incoming?.add() ?? () }
                    try await Task.sleep(for: .milliseconds(50))
                }
            case .imported:
                await desk.look()
                if desk.imports.isEmpty { _ = await desk.add(try await desk.read(try Self.libreView()) { _ in }) }
                await desk.look()
            case .importingSettings:
                var new = desk.settings
                (new.look.unit, new.alerts[.low].threshold) = (.mmol, 80)
                (new.alerts[.high].on, new.alerts[.veryLow].alarm, new.alerts.night.on) = (false, false, true)
                if how == "quiet" { new.alerts = Self.quiet(desk.settings.alerts) }
                if how == "off" {
                    new = desk.settings
                    (new.alerts.on, new.alerts[.low].threshold) = (false, 60)
                }
                let url = Self.place("sukrara-settings.json")
                try SettingsFile.write(new, app: "0").write(to: url)
                desk.open(url, aside: how == "waits")
                while how == "used" {
                    if case .asksSettings? = desk.incoming?.stage { return await desk.incoming?.takeSettings() ?? () }
                    try await Task.sleep(for: .milliseconds(50))
                }
            case .importingOther:
                let url = Self.place("other.csv")
                try Data("name,amount\nrent,800\n".utf8).write(to: url)
                desk.open(url)
            default: break
            }
        }

        /// Two of the alerts that keep a person safe, and others in every way there is.
        private static func quiet(_ now: AlertSettings) -> AlertSettings {
            var rules = now
            rules[.veryLow].alarm = false
            (rules[.low].threshold, rules[.low].repeatMin) = (60, 30)
            rules[.high].threshold = 220
            rules[.veryHigh].repeatMin = 60
            rules[.noData].threshold = 60
            rules.turnNight(on: true)
            (rules.night[.noData].on, rules.night[.low].on) = (false, false)
            rules.muteAfterCarbs = QuietRule(on: true, min: 60)
            rules.persistence.highMin = 30
            rules.escalation.on = false
            return rules
        }

        /// Two months of a made-up Tidepool account; `isAsking`: still on its way back.
        private static func account(isAsking: Bool, isPart: Bool) -> Fetching {
            Fetching(source: .tidepool) { folder, step in
                let now = Date.now
                let readings = stride(from: 60 * 288, to: 12, by: -1).map { i in
                    let t = now.addingTimeInterval(-300 * Double(i))
                    return Reading(t: t, mgdl: Int(130 + 40 * sin(t.timeIntervalSince1970 / 9000)))
                }
                _ = await folder.keep(readings)
                step(FetchStep(reached: readings.first?.t))
                while isAsking, !Task.isCancelled { try? await Task.sleep(for: .milliseconds(100)) }
                return FetchEnd(alreadyHere: 214, tooNew: 3, skipped: 12, isStopped: isPart || isAsking)
            }
        }

        private static func place(_ name: String) -> URL { .temporaryDirectory.appending(path: name) }

        /// Two years in LibreView's layout, up to an hour ago: a reading every 15 minutes, meals and their insulin.
        static func libreView() throws -> URL {
            let now = Date.now.timeIntervalSince1970
            var lines = ["Glucose Data,x", GlucoseCsv.header(.mgdl).prefix(19).joined(separator: ",")]
            let format = DateFormatter()
            format.locale = Locale(identifier: "en_US_POSIX")
            format.dateFormat = "yyyy-MM-dd HH:mm"
            func row(_ t: TimeInterval, _ kind: Int, _ at: Int, _ value: Int) {
                var cells = [String](repeating: "", count: 19)
                (cells[0], cells[1], cells[3]) = ("FreeStyle LibreLink", "a", "\(kind)")
                (cells[2], cells[at]) = (format.string(from: Date(timeIntervalSince1970: t)), "\(value)")
                lines.append(cells.joined(separator: ","))
            }
            for i in stride(from: 730 * 96, to: 3, by: -1) {
                let t = now - Double(i) * 900
                row(t, 0, 4, Int(125 + 45 * sin(t / 9000) + 20 * sin(t / 2300)))
                if i % 32 == 0 {
                    row(t, 4, 7, 4 + i % 5)
                    row(t, 5, 9, 30 + i % 40)
                }
                if i % 400 == 0 { row(t, 2, 14, 110) }
            }
            let url = place("libreview.csv")
            try Data(lines.joined(separator: "\r\n").utf8).write(to: url)
            return url
        }
    }
#endif
