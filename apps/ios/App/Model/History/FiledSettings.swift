// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// A settings file, setting by setting: what of this iPhone's it changes, what is so already, and what of it isn't taken, with why. The
/// sheet says it before *Use*, and what was done after it.
struct FiledSettings: Equatable {
    struct Line: Equatable, Identifiable {
        /// The schema's id, and the alert where one setting has all of them.
        let id: String
        let name: String
        let now: String
        let then: String
        var isChanged: Bool { now != then }
    }

    /// Settings of the file that stay out, of one kind.
    struct Left: Equatable, Identifiable {
        let area: Area
        var count: Int
        var id: Area { area }
    }

    /// Why a setting isn't taken, and what it is about.
    enum Area: CaseIterable, Hashable {
        /// Known here, with a value it can't have.
        case broken
        /// Each phone's own, on Android too: its source and accounts, who follows, the calendar, the widgets.
        case own
        case graph, pump, pens
        case statusBar, lockScreen, car, androidAlerts, updates, apps
        /// No setting of this version.
        case unknown
    }

    var lines: [Line] = []
    var left: [Left] = []

    var changed: [Line] { lines.filter(\.isChanged) }
    var same: [Line] { lines.filter { !$0.isChanged } }
}

/// A treatment's kinds and what each shows on the graph, by the schema's ids (`MarkShow`): their page's words, and the settings file's.
enum GraphWords {
    static func name(kind: String) -> LocalizedStringResource {
        switch kind {
        case "rapid": .settings("Rapid Insulin")
        case "long": .settings("Long-Acting Insulin")
        case "carbs": .settings("Carbs")
        default: .settings("Notes")
        }
    }

    static func name(part: String) -> LocalizedStringResource {
        switch part {
        case "point": .settings("Mark")
        case "line": .settings("Mute Line")
        case "amount": .settings("Amount")
        default: .settings("How Long Ago")
        }
    }
}

extension FiledSettings {
    init(_ found: SettingsFile.Found, over now: OwnSettings) {
        let unit = found.settings.look.unit
        lines = found.used.flatMap { id in
            Self.entries(id).map { entry in
                Line(id: entry.id, name: entry.name, now: entry.text(now, unit), then: entry.text(found.settings, unit))
            }
        }
        var counts: [Area: Int] = [.broken: found.broken.count, .unknown: found.unknown]
        for id in found.stays { counts[Self.area(id), default: 0] += 1 }
        left = Area.allCases.compactMap { area in
            counts[area].flatMap { $0 > 0 ? Left(area: area, count: $0) : nil }
        }
    }

    /// Of what a setting of the schema that this iPhone doesn't take is.
    static func area(_ id: String) -> Area {
        let parts = id.split(separator: ".", maxSplits: 1).map(String.init)
        switch parts[0] {
        case "graph", "glucose": return .graph
        case "pump": return id == "pump.iobBeside" ? .statusBar : id == "pump.easyViewSecret" ? .own : .pump
        case "pens": return id == "pens.pen" ? .own : .pens
        case "statusbar", "root": return .statusBar
        case "lock": return .lockScreen
        case "car": return .car
        case "alerts":
            let own = ["alerts.thresholdsConfirmedAt", "alerts.source", "alerts.rings", "alerts.ringsPump"]
            return own.contains(id) ? .own : .androidAlerts
        case "update": return .updates
        case "apps":
            return ["apps.libreview", "apps.tidepool", "apps.nightscoutUpload"].contains(id) ? .own : .apps
        // source, sharing, follower, sensor, sensorCalendar, healthConnect, widget, general, settings, setup
        default: return .own
        }
    }

    // MARK: each setting's name and value

    private struct Entry {
        let id: String
        let name: String
        let text: (OwnSettings, GlucoseUnit) -> String
    }

    /// What the page of a setting calls it and says of it: `id` as in the schema. Several where one setting of the file holds
    /// many. None = the file has a setting that no page names, which a test refuses.
    private static func entries(_ id: String) -> [Entry] {
        func one(_ name: String, _ text: @escaping (OwnSettings, GlucoseUnit) -> String) -> [Entry] {
            [Entry(id: id, name: name, text: text)]
        }
        func band(_ name: LocalizedStringResource, _ kind: AlertKind, _ at: KeyPath<Bands, Int>) -> [Entry] {
            one(String(localized: name)) { Words.levelValue(kind, Double($0.look.config.bands[keyPath: at]), $1) }
        }
        func isOn(_ name: String, _ at: KeyPath<GraphConfig, Bool>) -> [Entry] {
            one(name) { settings, _ in onOff(settings.look.config[keyPath: at]) }
        }
        func hours(_ name: String, _ of: @escaping (OwnSettings) -> Double) -> [Entry] {
            one(name) { settings, _ in time(of(settings) * 60) }
        }
        func inPlace(_ name: String, _ at: KeyPath<PlaceOverrides, Bool?>) -> [Entry] {
            one(name) { settings, _ in settings.look.place[keyPath: at].map(onOff) ?? asInTheApp }
        }
        func number(_ of: String, _ name: String, _ id: String) -> [Entry] {
            one("\(of) · \(name)") { settings, _ in PumpGraphWords.number(id, settings.look.config) }
        }
        switch id {
        case "general.unit":
            return one(String(localized: .history("Unit"))) { settings, _ in settings.look.unit.symbol }
        case "graph.band.extremelyHigh": return band("Extremely High From", .high, \.extremelyHigh)
        case "graph.band.veryHigh": return band("Very High From", .high, \.veryHigh)
        case "graph.band.high": return band("High From", .high, \.high)
        case "graph.band.tight": return band("Very Good Up To", .high, \.tight)
        case "graph.band.low": return band("Low Below", .low, \.low)
        case "graph.band.veryLow": return band("Very Low Up To", .low, \.veryLow)
        case "glucose.trend":
            return one(L10n.t("How the trend is calculated")) { settings, _ in
                TrendWords.name(settings.look.config.trend, pump: false)
            }
        case "glucose.trendSame":
            return one(TrendWords.sameTitle(pump: false)) { settings, _ in
                switch settings.look.config.trendSame {
                // on with a pump that sends its arrow
                case .auto: String(localized: .history("Automatic"))
                case .on: onOff(true)
                case .off: off
                }
            }
        case "graph.arrowStyle":
            return one(L10n.t("How the arrow looks")) { settings, _ in TrendWords.name(settings.look.config.arrows) }
        case "graph.hours":
            return hours(String(localized: "Time Shown")) { Double($0.look.config.hours) }
        case "graph.gridHours":
            return one(String(localized: "Vertical Lines")) { settings, _ in
                settings.look.config.gridHours == 0 ? off : every(settings.look.config.gridHours * 60)
            }
        case "graph.side": return isOn(String(localized: "Time in Range Beside the Graph"), \.side)
        case "graph.columnCrown": return isOn(L10n.t("Crown at \(Percent.text(100))"), \.columnCrown)
        case "graph.sensorTime": return isOn(String(localized: "Sensor Time Left"), \.sensorTime)
        case "graph.metricsCount":
            return one(L10n.t("Metrics Shown")) { settings, _ in
                MetricWords.shown(settings.look.config.metricsShown).title
            }
        case "graph.slots":
            return one(L10n.t("Your metrics")) { settings, _ in
                settings.look.config.slots.map { $0.map(MetricWords.summary).joined(separator: ", ") }
                    ?? String(localized: .history("Standard"))
            }
        case "graph.marks":
            return MarkShow.kindIds.map { kind in
                Entry(
                    id: "\(id).\(kind)",
                    name:
                        "\(String(localized: .settings("Treatments"))) · \(String(localized: GraphWords.name(kind: kind)))"
                ) { settings, _ in
                    let parts = MarkShow.partsOf(kind).filter { settings.look.config.marks.shows(kind, $0) }
                    return parts.isEmpty
                        ? off : parts.map { String(localized: GraphWords.name(part: $0)) }.joined(separator: ", ")
                }
            }
        case "graph.lines":
            return one(String(localized: .settings("Lines Across the Graph"))) { settings, unit in
                let lines = settings.look.config.lines
                guard !lines.isEmpty else { return String(localized: .history("None")) }
                // card-ok: a setting's numbers
                return lines.map { unit.cardText($0) }.joined(separator: ", ") + " " + unit.symbol
            }
        case "graph.metricsFit":
            return one(L10n.t("When they don't fit")) { settings, _ in
                settings.look.config.metricsSmaller ? L10n.t("Make them smaller") : L10n.t("Show fewer")
            }
        case "graph.metricsSide":
            return one(L10n.t("Main metric")) { settings, _ in
                settings.look.config.mainLeft ? L10n.t("On the left") : L10n.t("On the right")
            }
        case "graph.temporaryPlace":
            return one(L10n.t("Temporary metrics")) { settings, _ in
                settings.look.config.temporaryBefore
                    ? L10n.t("Before the main metric") : L10n.t("After the main metric")
            }
        case "graph.ringRange":
            return one(L10n.t("Time in Range Ring")) { settings, _ in
                settings.look.config.ringRange == .tight ? L10n.t("Very good") : L10n.t("In range")
            }
        case "graph.ringOrder":
            return one(String(localized: .history("Colours of the Ring"))) { settings, _ in
                settings.look.config.ringOrder == GraphConfig().ringOrder
                    ? String(localized: .history("Standard")) : String(localized: .history("An order of your own"))
            }
        case "graph.ringMarks": return isOn(L10n.t("Rewards"), \.ringMarks)
        case "pump.statusMetrics":
            return one(L10n.t("Pump Status")) { settings, _ in
                String(localized: .history("\(settings.look.config.pump.statuses.count) shown"))
            }
        case "graph.last": return isOn(L10n.t("Last Treatment"), \.lastOn)
        case "graph.lastRapidHours":
            return hours("\(L10n.t("Last Treatment")) · \(L10n.t("Rapid insulin"))") {
                $0.look.config.lastShown.rapid / 3600
            }
        case "graph.lastCarbsHours":
            return hours("\(L10n.t("Last Treatment")) · \(L10n.t("Carbs"))") { $0.look.config.lastShown.carbs / 3600 }
        case "graph.hours.place":
            return one(inLiveActivity("Time Shown")) { settings, _ in
                settings.look.place.hours.map { time(Double($0 * 60)) } ?? asInTheApp
            }
        case "graph.metricsCount.place":
            return one(inLiveActivity("Metrics Shown")) { settings, _ in
                settings.look.place.slots.map { MetricWords.shown($0).title } ?? asInTheApp
            }
        case "graph.sensorTime.place": return inPlace(inLiveActivity("Sensor Time Left"), \.sensor)
        case "graph.setTime.place": return inPlace(inLiveActivity(.look("Set Time Left")), \.set)
        case "graph.reservoir.place": return inPlace(inLiveActivity(.look("Reservoir")), \.reservoir)
        case "graph.battery.place": return inPlace(inLiveActivity(.look("Pump Battery")), \.battery)
        case "watch.opensOn":
            return one("Apple Watch · \(String(localized: .watch("Opens On")))") { settings, _ in
                String(localized: (settings.look.watchOpensOn ?? .overview).name)
            }
        case "graph.iob": return isOn(L10n.t("Active Insulin Graph"), \.iobGraph)
        case "pump.line": return isOn(L10n.t("Pump Status Line"), \.pumpLine)
        case "graph.setTime": return isOn(String(localized: .look("Set Time Left")), \.setTime)
        case "graph.reservoir": return isOn(L10n.t("Reservoir"), \.reservoir)
        case "graph.battery": return isOn(L10n.t("Pump Battery"), \.battery)
        case "pump.lineKinds":
            return one("\(L10n.t("Pump Status Line")) · \(L10n.t("What it shows"))") { settings, _ in
                let look = settings.look.config.pump
                return String(localized: .history("\(PumpLook.lineOptions.count(where: look.line.contains)) shown"))
            }
        case "pump.bands":
            return one("\(L10n.t("Pump Status Line")) · \(L10n.t("Line and Shading"))") { settings, _ in
                let look = settings.look.config.pump
                return String(localized: .history("\(PumpLook.bandOptions.count(where: look.bands.contains)) shown"))
            }
        case "pump.reservoirFormat":
            return one("\(L10n.t("Reservoir")) · \(L10n.t("What it shows"))") { settings, _ in
                PumpGraphWords.name(settings.look.config.pump.reservoir, of: .insulin)
            }
        case "pump.batteryFormat":
            return one("\(L10n.t("Pump Battery")) · \(L10n.t("What it shows"))") { settings, _ in
                PumpGraphWords.name(settings.look.config.pump.battery, of: .battery)
            }
        case "pump.modeNames":
            return one(String(localized: .pump("Mode Names"))) { settings, _ in
                let names = settings.look.config.pump.modeNames
                let all = PumpLook.modes.compactMap { names[$0.kind] }
                return all.isEmpty ? L10n.t("As on your pump") : all.joined(separator: ", ")
            }
        case "pump.shape":
            return one(L10n.t("Active Insulin Shape")) { settings, _ in
                PumpGraphWords.name(settings.look.config.pump.shape)
            }
        case "pump.scaleAuto": return isOn("\(L10n.t("Scale")) · \(L10n.t("Automatic"))", \.pump.scale.auto)
        case "pump.colourTimes": return number(L10n.t("Darkest colour"), L10n.t("Multiplier"), id)
        case "pump.colourDays": return number(L10n.t("Darkest colour"), L10n.t("Days counted"), id)
        case "pump.colourExtra": return number(L10n.t("Darkest colour"), L10n.t("Extra"), id)
        case "pump.tipTimes": return number(L10n.t("Longest tip"), L10n.t("Multiplier"), id)
        case "pump.tipDays": return number(L10n.t("Longest tip"), L10n.t("Days counted"), id)
        case "pump.tipExtra": return number(L10n.t("Longest tip"), L10n.t("Extra"), id)
        case "pump.rateWindow": return number(L10n.t("Insulin rate"), L10n.t("Time averaged"), id)
        case "pump.rateCorrections":
            return isOn("\(L10n.t("Insulin rate")) · \(L10n.t("Automatic corrections"))", \.pump.corrections)
        case "sensor.countdownHours":
            return hours(String(localized: .history("Countdown Starts"))) { Double($0.look.config.countdownHours) }
        case "sensor.reminders": return sensorEnd
        case "sharing.nostrInterval":
            return one(String(localized: .history("Upload Interval of Sharing"))) { settings, _ in
                settings.uploadsEvery.map { $0 == 0 ? always : every($0) } ?? ""
            }
        case "apps.libreviewInterval":
            return one(String(localized: .history("Upload Interval of LibreView"))) { settings, _ in
                settings.libreViewEvery.map { time($0) } ?? ""
            }
        case "alerts.on": return alerts
        case "pens.primeBelow": return pens(id, .pens("Priming Is Smaller Than"), \.primeBelow, "u")
        case "pens.primeBefore": return pens(id, .pens("Priming Ahead of an Injection"), \.primeBefore)
        case "pens.cluster": return pens(id, .pens("Doses of One Injection Are Within"), \.cluster)
        case "pens.pending": return pens(id, .pens("Small Doses Wait for an Injection"), \.pending)
        case "pens.offer":
            return one(String(localized: .pens("Last Injection of a New Pen, up to"))) { settings, _ in
                time(settings.pens.offer * 60)
            }
        case "pens.match": return pens(id, .pens("Logged by Hand, the Same if Within"), \.match)
        case "pens.matchUnits": return pens(id, .pens("And if the Amounts Differ by up to"), \.matchUnits, "u")
        case "pens.matchShare": return pens(id, .pens("Or, of a Big Dose, by up to"), \.matchShare, "%")
        case "pump.sets":
            return one(String(localized: .pump("My Infusion Sets"))) { settings, _ in
                settings.pump.sets.isEmpty
                    ? String(localized: .history("None"))
                    : settings.pump.sets.map { $0.name ?? PumpSets.set($0.id)?.name ?? $0.id }.joined(separator: ", ")
            }
        case "pump.setReminders": return setReminders
        case "pump.clockPrompt":
            return one(
                "\(String(localized: .pump("Pump’s Clock"))) · \(String(localized: .pump("Tell Me When It Differs")))"
            ) {
                settings, _ in onOff(settings.pump.clockPrompt)
            }
        case "pump.clockApartMin":
            return one(
                "\(String(localized: .pump("Pump’s Clock"))) · \(String(localized: .pump("Difference Allowed")))"
            ) {
                settings, _ in time(Double(settings.pump.clockApartMin))
            }
        default: return []
        }
    }

    private static func pens(
        _ id: String, _ name: LocalizedStringResource, _ at: KeyPath<PenSettings, Double>, _ unit: String? = nil
    ) -> [Entry] {
        [
            Entry(id: id, name: String(localized: name)) { settings, _ in
                let value = settings.pens[keyPath: at]
                guard let unit else { return time(value) }
                return "\(value.formatted(.number.precision(.fractionLength(0...1)))) \(unit)"
            }
        ]
    }

    private static var sensorEnd: [Entry] {
        [
            Entry(id: "sensor.reminders", name: String(localized: .history("Sensor end reminders"))) { settings, _ in
                list(
                    settings.sensorEnd.reminders.map { one in
                        if let hours = one.hours { return String(localized: "\(hours) hours before the end") }
                        let day =
                            one.days == 0
                            ? String(localized: "On the end day") : String(localized: "\(one.days) days before")
                        return "\(day), \(Clock.minuteOfDay(one.minute))"
                    })
            },
            Entry(id: "sensor.reminders.evening", name: String(localized: "Remind the Evening Before")) { settings, _ in
                onOff(settings.sensorEnd.evening)
            },
            Entry(id: "sensor.reminders.again", name: String(localized: .history("Sensor Ended, Again"))) {
                settings, _ in
                settings.sensorEnd.endedRepeatHours == 0 ? never : every(settings.sensorEnd.endedRepeatHours * 60)
            },
        ]
    }

    private static var setReminders: [Entry] {
        [
            Entry(id: "pump.setReminders", name: String(localized: .history("Infusion set reminders"))) { settings, _ in
                guard settings.pump.reminders.on else { return off }
                return list(
                    settings.pump.reminders.reminders.map { one in
                        let day =
                            one.days == 0
                            ? String(localized: .history("On the day it is due"))
                            : String(localized: "\(one.days) days before")
                        return "\(day), \(Clock.minuteOfDay(one.minute))"
                    })
            },
            Entry(id: "pump.setReminders.daily", name: String(localized: .history("Every Day Once It Is Late"))) {
                settings, _ in onOff(settings.pump.reminders.daily)
            },
        ]
    }

    /// The alerts, which are one setting of the file: each with its level, how often it comes and how it sounds, by day and at
    /// night; then what is about several.
    private static var alerts: [Entry] {
        func entry(_ id: String, _ name: String, _ text: @escaping (AlertSettings, GlucoseUnit) -> String) -> Entry {
            Entry(id: "alerts." + id, name: name) { text($0.alerts, $1) }
        }
        func minutes(_ id: String, _ name: LocalizedStringResource, _ at: KeyPath<AlertSettings, Int>) -> Entry {
            entry(id, String(localized: name)) { rules, _ in
                rules[keyPath: at] == 0 ? off : time(Double(rules[keyPath: at]))
            }
        }
        func distance(_ mgdl: Int, _ unit: GlucoseUnit) -> String {
            "\(unit.cardText(mgdl)) \(unit.symbol)"  // card-ok: a setting's number
        }
        var all = [entry("on", String(localized: "Alerts")) { rules, _ in onOff(rules.on) }]
        all += AlertKind.asListed.map { kind in
            entry(kind.rawValue, Words.alert(kind)) { rules, unit in rule(kind, rules[kind], rules, unit) }
        }
        all.append(
            entry("night", String(localized: "Night Alerts")) { rules, _ in Words.night(rules.night, until: nil) })
        all += AlertKind.asListed.map { kind in
            entry("night.\(kind.rawValue)", Words.alertAtNight(kind)) { rules, unit in
                rules.night.isSet
                    ? rule(kind, rules.night[kind], rules, unit) : String(localized: .history("As by day"))
            }
        }
        all += AutomaticMute.allCases.map { mute in
            entry("mute.\(mute)", Words.title(mute)) { rules, _ in Words.line(mute, rules[keyPath: mute.rule]) }
        }
        all += [
            entry("sounds", String(localized: "Sound Pack")) { rules, _ in Words.sound(rules.sounds.pack) },
            entry("shuffle", String(localized: "Different Sound Each Time")) { rules, _ in onOff(rules.sounds.shuffle)
            },
            minutes("wait.low", .settings("Low Alerts Wait"), \.persistence.lowMin),
            minutes("wait.high", .settings("High Alerts Wait"), \.persistence.highMin),
            entry("wait.margin", String(localized: .settings("Ignore Bounces Within"))) { rules, unit in
                distance(rules.persistence.marginMgdl, unit)
            },
            minutes("action.mute", .settings("Mute For"), \.notificationActions.muteMin),
            minutes("action.less", .settings("Repeat Less: Every"), \.notificationActions.relaxMin),
            entry("back.by", String(localized: .settings("Back in Range By"))) { rules, unit in
                distance(rules.notificationActions.backMgdl, unit)
            },
            minutes("back.for", .settings("Back in Range For"), \.notificationActions.backMin),
            entry("followers", String(localized: .sharing("Tell My Followers"))) { rules, _ in Words.noAnswer(rules) },
            entry("follow", String(localized: .sharing("Tell Me When They Don't Answer"))) { rules, _ in
                onOff(rules.escalation.follow)
            },
            entry("sensorEnded", String(localized: .history("Sensor Ended"))) { rules, _ in onOff(rules.sensorEnded) },
            entry("pump", String(localized: .history("Alarms of a Followed Pump"))) { rules, _ in
                String(localized: .history("\(rules.pump.count) of \(PumpAlertKind.allCases.count) on"))
            },
            entry("highCheck", String(localized: .pump("High That Won’t Come Down"))) { rules, _ in
                onOff(rules.highCheck)
            },
        ]
        return all
    }

    /// "Below 70 mg/dL · every 15 min · Alarm · Quest", or "Off".
    private static func rule(_ kind: AlertKind, _ rule: AlertRule, _ rules: AlertSettings, _ unit: GlucoseUnit)
        -> String
    {
        guard rule.on else { return off }
        return [
            Words.level(kind, rule.threshold, unit), Words.repeats(short: rule.repeatMin),
            rule.alarm ? String(localized: "Alarm") : String(localized: "Notification"),
            Words.sound(rules.soundPack(for: kind)),
        ].joined(separator: " · ")
    }

    // MARK: words

    private static func onOff(_ on: Bool) -> String { on ? String(localized: .history("On")) : off }
    private static var off: String { String(localized: "Off") }
    private static var never: String { String(localized: "Never") }
    private static var always: String { String(localized: .history("Every reading")) }
    private static var asInTheApp: String { String(localized: .history("Same as the app")) }
    private static func time(_ minutes: Double) -> String { Durations.text(Int(minutes.rounded())) }
    private static func every(_ minutes: Int) -> String { String(localized: "Every \(Durations.text(minutes))") }
    private static func list(_ all: [String]) -> String {
        all.isEmpty ? String(localized: "No reminders") : all.joined(separator: "\n")
    }
    private static func inLiveActivity(_ name: LocalizedStringResource) -> String {
        "\(String(localized: "Live Activity")) · \(String(localized: name))"
    }
}
