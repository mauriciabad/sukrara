// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// The sentences that are put together: a treatment, a time, an alert's line. Texts of one piece stay in the views.
/// Titles, buttons and names of alerts are in Title Case in English, sentences aren't; Spanish never is.
nonisolated enum Words {
    // MARK: Treatments

    /// "6u rapid insulin", "55g carbs", a note's own words.
    static func treatment(_ entry: Treatment) -> String {
        switch entry.k {
        case .rapid: String(localized: "\(units(entry.a))u rapid insulin")
        case .long: String(localized: "\(units(entry.a))u long-acting insulin")
        case .carbs: carbs(entry.a)
        case .note: entry.n
        case .site: String(localized: "Set changed")
        }
    }

    static func carbs(_ grams: Double) -> String { String(localized: "\(AmountText.grams(grams))g carbs") }

    static func units(_ amount: Double) -> String { AmountText.of(amount, locale: AppLanguage.current.locale) }

    /// "6:52 PM · 8m", in its first minute "7:00 PM · now".
    static func timeAndAge(_ t: Int64, now: Date) -> String {
        "\(time(t)) · \(age(t, now: now))"
    }

    static func time(_ t: Int64) -> String { Clock.time(Date(timeIntervalSince1970: TimeInterval(t))) }

    /// "8m", "3h 50m", "now".
    static func age(_ t: Int64, now: Date) -> String {
        let minutes = Int(now.timeIntervalSince1970 - TimeInterval(t)) / 60
        return minutes < 1 ? String(localized: "now") : Durations.compact(minutes, .current)
    }

    /// VoiceOver's: "6 rapid insulin…, 6:52 PM, 8 minutes ago".
    static func spokenTimeAndAge(_ t: Int64, now: Date) -> String {
        let minutes = Int(now.timeIntervalSince1970 - TimeInterval(t)) / 60
        let ago =
            minutes < 1
            ? String(localized: "now") : String(localized: "\(Durations.spoken(minutes)) ago")
        return "\(time(t)), \(ago)"
    }

    /// "Today", "Yesterday", "Mon, 26 Oct".
    static func day(_ day: Date, now: Date, calendar: Calendar = .current) -> String {
        if calendar.isDate(day, inSameDayAs: now) { return String(localized: "Today") }
        if let before = calendar.date(byAdding: .day, value: -1, to: now), calendar.isDate(day, inSameDayAs: before) {
            return String(localized: "Yesterday")
        }
        return day.formatted(.dateTime.weekday(.wide).day().month(.abbreviated))
    }

    /// "Undo 2u rapid insulin, 20g carbs".
    static func undo(_ change: LogChange) -> String {
        let what = change.entries.map(treatment).joined(separator: ", ")
        return switch change.kind {
        case .added: String(localized: "Undo \(what)")
        case .edited: String(localized: "Undo the change to \(what)")
        case .deleted: String(localized: "Undo deleting \(what)")
        }
    }

    /// What iOS puts after "Undo" when the phone is shaken: "Undo 2u rapid insulin", "Undo Deleting 20g carbs".
    static func undoName(_ change: LogChange) -> String {
        let what = change.entries.map(treatment).joined(separator: ", ")
        return switch change.kind {
        case .added: what
        case .edited: String(localized: "Changing \(what)")
        case .deleted: String(localized: "Deleting \(what)")
        }
    }

    /// Why the log, or an entry of it, can't be changed here.
    static func lock(_ why: LogLock) -> String {
        switch why {
        case .noLogic: String(localized: "This version can't add treatments yet")
        case .noSensor: String(localized: "Scan a sensor or choose another source first")
        case .notAllowed(let who):
            switch who.whose {
            case .theirs: String(localized: "\(sentence(who)) doesn't let this phone add treatments")
            case .yours: String(localized: "Your other phone doesn't let this one add treatments")
            }
        case .entry(.others): String(localized: "Someone else logged it")
        case .entry(.pump): String(localized: "It comes from the pump")
        case .entry(.nightscout): String(localized: "It comes from Nightscout: change it there")
        }
    }

    /// What Save would mute, under the form: "Mutes highs for 1 h, lows for 15 min". nil = nothing, or not this phone's
    /// to say. The minutes are the settings' that are left at `now` for entries at `at`.
    static func mutes(rapid: Bool, carbs: Bool, at: Int64, now: Int64, rules: AlertSettings, mirroring: Bool)
        -> String?
    {
        guard rules.on, !mirroring else { return nil }
        func left(_ logged: Bool, _ rule: QuietRule) -> String? {
            let minutes = Int((at + Int64(rule.min * 60) - now) / 60)
            return logged && rule.on && minutes > 0 ? Durations.text(minutes) : nil
        }
        return switch (left(rapid, rules.muteAfterInsulin), left(carbs, rules.muteAfterCarbs)) {
        case (let highs?, let lows?): String(localized: "Mutes highs for \(highs), lows for \(lows)")
        case (let highs?, nil): String(localized: "Mutes highs for \(highs)")
        case (nil, let lows?): String(localized: "Mutes lows for \(lows)")
        case (nil, nil): nil
        }
    }

    // MARK: Alerts

    static func alert(_ kind: AlertKind) -> String {
        switch kind {
        case .veryLow: String(localized: "Very Low")
        case .low: String(localized: "Low")
        case .high: String(localized: "High")
        case .veryHigh: String(localized: "Very High")
        case .extremelyHigh: String(localized: "Extremely High")
        case .fallingFast: String(localized: "Falling Fast")
        case .risingFast: String(localized: "Rising Fast")
        case .noData: String(localized: "No Readings")
        }
    }

    /// "Lows muted · 15 min left"; without an end of its own (glucose on its way back), "Lows muted while rising back
    /// into range".
    static func muted(_ side: AlertSide, until: Date?, now: Date) -> String {
        if side == .noData {
            let left = Durations.text(minutesLeft(until ?? now, now))
            return String(localized: "No readings muted · \(left) left")
        }
        guard let until else { return side == .low ? MuteCopy.sideRising(side) : MuteCopy.sideFalling(side) }
        return MuteCopy.sideMuted(side, leftMin: minutesLeft(until, now))
    }

    /// "Alerts muted · 1 h left", "Alerts muted until you turn it off".
    static func muted(_ mute: MuteAll, now: Date) -> String {
        switch mute {
        case .until(let end): MuteCopy.allTimed(leftMin: minutesLeft(end, now))
        case .untilTurnedOff: MuteCopy.allForever()
        }
    }

    private static func minutesLeft(_ end: Date, _ now: Date) -> Int {
        Durations.minutesLeft(end.timeIntervalSince(now))
    }

    /// "Repeats every 5 min".
    static func repeats(everyMin minutes: Int) -> String {
        minutes > 0
            ? String(localized: "Repeats every \(Durations.text(minutes))") : String(localized: "Doesn't repeat")
    }

    /// An alert's level as its row says it: "Below 70 mg/dL", "55 mg/dL or less", "180 mg/dL or more", "After 20 min".
    static func level(_ kind: AlertKind, _ threshold: Double, _ unit: GlucoseUnit) -> String {
        let text = levelValue(kind, threshold, unit)
        return switch kind {
        case .low: String(localized: "Below \(text)")
        case .veryLow: String(localized: "\(text) or less")
        case .high, .veryHigh, .extremelyHigh, .fallingFast, .risingFast: String(localized: "\(text) or more")
        case .noData: String(localized: "After \(text)")
        }
    }

    /// A level with its unit: "70 mg/dL", "2.0 mg/dL/min", "20 min".
    static func levelValue(_ kind: AlertKind, _ threshold: Double, _ unit: GlucoseUnit) -> String {
        let number = localNumber(AlertLimits.threshold(kind).text(threshold, unit))
        return switch kind {
        case .noData: Durations.text(Int(threshold))
        case .fallingFast, .risingFast: "\(number) \(unit.rateSymbol)"
        case .veryLow, .low, .high, .veryHigh, .extremelyHigh: "\(number) \(unit.symbol)"
        }
    }

    /// "Low at Night".
    static func alertAtNight(_ kind: AlertKind) -> String { String(localized: "\(alert(kind)) at Night") }

    /// Minutes after midnight as the clock shows them: "22:00", "10:00 PM".
    static func time(ofDay minute: Int) -> String {
        // a day without a change of the clock
        let day = DateComponents(year: 2026, month: 1, day: 15, hour: minute / 60, minute: minute % 60)
        return Calendar.current.date(from: day).map { Clock.time($0) } ?? ""
    }

    /// "22:00–7:00", "On now · until 7:00", "Off"; "Never apply" when they end as they start.
    static func night(_ night: NightSettings, until: Date?) -> String {
        // Night Alerts are several: in Spanish that is another word than an alert's
        guard night.on else { return String(localized: .history("Off")) }
        if night.isNever { return String(localized: "Never apply") }
        if let until { return String(localized: "On now · until \(Clock.time(until))") }
        return "\(time(ofDay: night.from))–\(time(ofDay: night.to))"
    }

    /// "every 5 min", "once"; `isFirst`: it begins the line, "Every 5 min", "Once".
    static func repeats(short minutes: Int, isFirst: Bool = false) -> String {
        switch (minutes > 0, isFirst) {
        case (true, false): String(localized: "every \(Durations.text(minutes))")
        case (true, true): String(localized: "Every \(Durations.text(minutes))")
        case (false, false): String(localized: "once")
        case (false, true): String(localized: .history("Once"))
        }
    }

    static func reach(_ reach: Reach) -> String {
        switch reach {
        case .off: String(localized: "Off")
        case .alarm: String(localized: "Alarm")
        case .notification: String(localized: "Notification")
        case .silent: String(localized: "No Sound")
        }
    }

    // MARK: asked before it gets quieter

    static func title(_ asked: AlertsDraft.Asked) -> String {
        switch asked.by {
        case .alerts: String(localized: "Turn off all alerts?")
        case .alert(.noData, atNight: false): String(localized: "Turn off the no readings alert?")
        case .alert(.noData, atNight: true): String(localized: "Turn off the no readings alert at night?")
        case .alert: String(localized: "Turn off the very low alert?")
        case .alarm(.noData, atNight: false): String(localized: "Stop the no readings alarm?")
        case .alarm(.noData, atNight: true): String(localized: "Stop the no readings alarm at night?")
        case .alarm(_, atNight: false): String(localized: "Stop the very low alarm?")
        case .alarm(_, atNight: true): String(localized: "Stop the very low alarm at night?")
        case .sound:
            switch Set(asked.what.losses.map(\.kind)) {
            case [.noData]: String(localized: "No sound for the no readings alert?")
            case [.veryLow]: String(localized: "No sound for a very low?")
            default: String(localized: "No sound for a very low and no readings?")
            }
        case .night:
            asked.rules.night.on
                ? String(localized: "Turn on Night Alerts?") : String(localized: "Turn off Night Alerts?")
        case .nightStart, .nightEnd: String(localized: "Change the hours of Night Alerts?")
        case .rings:
            asked.what.lowsByPump == .notification
                ? String(localized: .pump("No alarm for a low?"))
                : String(localized: .pump("No sound for lows and highs?"))
        case .source, nil:
            asked.what.losses.isEmpty && asked.what.lowWaits != nil
                ? String(localized: .settings("Alert later for a low?")) : String(localized: "Make alerts quieter?")
        }
    }

    /// What happens then.
    static func text(_ asked: AlertsDraft.Asked) -> String {
        if asked.what.allOff {
            return String(
                localized: "No low, high or no readings alert will sound until you turn alerts on again here.")
        }
        let losses = asked.what.losses
        // the title says which alert
        if case .alarm(let kind, _) = asked.by, losses.count == 1, losses[0].kind == kind,
            losses[0].to == .notification,
            let text = asNotification(losses[0].when)
        {
            return text
        }
        // two that get the same are one sentence
        var said: [(kinds: [AlertKind], loss: Quieter.Loss)] = []
        for loss in losses {
            if let i = said.firstIndex(where: { $0.loss.when == loss.when && $0.loss.to == loss.to }) {
                said[i].kinds.append(loss.kind)
            } else {
                said.append(([loss.kind], loss))
            }
        }
        return
            (said.map { text($0.kinds, $0.loss.when, $0.loss.to) } + [lowWaits(asked)].compactMap(\.self)
            + byPump(asked))
            .joined(separator: " ")
    }

    /// Who rings for a low then, what still rings here, and what becomes of it when nobody hears the pump any more.
    private static func byPump(_ asked: AlertsDraft.Asked) -> [String] {
        guard let lows = asked.what.lowsByPump else { return [] }
        let rules = asked.rules
        // without its own alert a very low is a low like any other
        let ringsVeryLow = rules[.veryLow].on && (!rules.night.applies || rules.night[.veryLow].on)
        let isRead = PumpSystem(rawValue: rules.ringsPump)?.unread != true
        if lows == .notification {
            return [
                String(
                    localized: .pump(
                        "Beside your pump a low comes as a notification: it sounds once, and silent mode or Focus keeps it quiet."
                    )),
                ringsVeryLow
                    ? String(localized: .pump("A very low still rings as you set it."))
                    : String(localized: .pump("So does a very low while its own alert is off.")),
            ]
        }
        return [
            String(
                localized: .pump(
                    "Only your pump or its app rings for them, and for fast changes: Sukrara shows them without a sound."
                )),
            ringsVeryLow
                ? String(localized: .pump("A very low, an extremely high and no readings still ring as you set them."))
                : String(
                    localized: .pump(
                        "An extremely high and no readings still ring as you set them, but a very low makes no sound either while its own alert is off."
                    )),
            isRead
                ? String(localized: .pump("If your pump’s data stops, every alert rings as you set it."))
                : String(localized: .pump("Sukrara can’t read this pump, so it won’t know if it stops ringing.")),
        ]
    }

    /// How `kind` comes now by the answer in *Where Alerts Ring*; nil = as it is set. The very low, the extremely high and no
    /// readings always are.
    static func byPump(_ kind: AlertKind, _ rules: AlertSettings, _ preset: RingPreset) -> String? {
        guard !RingPreset.safetyNet.contains(kind) else { return nil }
        switch preset {
        case .asSet: return nil
        case .quiet: return String(localized: .pump("Without a sound now: your pump rings (Where Alerts Ring)."))
        case .beside:
            guard rules[kind].alarm || rules.night.applies && rules.night[kind].alarm else { return nil }
            return String(
                localized: .pump("As a notification now, not an alarm: your pump rings too (Where Alerts Ring)."))
        }
    }

    private static func lowWaits(_ asked: AlertsDraft.Asked) -> String? {
        guard let minutes = asked.what.lowWaits else { return nil }
        let wait = Durations.text(minutes)
        // without its own alert a very low is a low like any other, and waits as one
        return asked.rules[.veryLow].on
            ? String(
                localized: .settings(
                    "A low will alert only after \(wait) in a row below its level. A very low still alerts at once."))
            : String(
                localized: .settings(
                    "A low will alert only after \(wait) in a row below its level, and so will a very low while its own alert is off."
                ))
    }

    private static func asNotification(_ when: Quieter.When) -> String? {
        switch when {
        case .always:
            String(
                localized: "It will come as a notification: it sounds once, and silent mode or Focus keeps it quiet.")
        case .day:
            String(
                localized:
                    "By day it will come as a notification: it sounds once, and silent mode or Focus keeps it quiet."
            )
        case .night:
            String(
                localized:
                    "At night it will come as a notification: it sounds once, and silent mode or Focus keeps it quiet.")
        case .hours: nil
        }
    }

    private static func text(_ kinds: [AlertKind], _ when: Quieter.When, _ to: Reach) -> String {
        let hours =
            switch when {
            case .always: String(localized: "By day and at night")
            case .day: String(localized: "By day")
            case .night: String(localized: "At night")
            case .hours(let from, let to):
                String(localized: "From \(Words.time(ofDay: from)) to \(Words.time(ofDay: to))")
            }
        return switch (kinds, to) {
        case ([.veryLow], .off):
            when == .always
                ? String(
                    localized:
                        "Nothing will alert you when your glucose goes very low. The low alert, if on, still sounds.")
                : String(
                    localized:
                        "\(hours) nothing will alert you when your glucose goes very low. The low alert, if on, still sounds."
                )
        case ([.noData], .off):
            when == .always
                ? String(
                    localized:
                        "Nothing will tell you when readings stop arriving (sensor, Bluetooth or phone problems).")
                : String(
                    localized:
                        "\(hours) nothing will tell you when readings stop arriving (sensor, Bluetooth or phone problems)."
                )
        case (_, .off):
            String(
                localized: "\(hours) nothing will alert you when your glucose goes very low or readings stop arriving.")
        case ([.veryLow], .silent):
            String(localized: "\(hours) a very low will make no sound: you only see it.")
        case ([.noData], .silent):
            String(localized: "\(hours) the no readings alert will make no sound: you only see it.")
        case (_, .silent):
            String(localized: "\(hours) a very low and no readings will make no sound: you only see them.")
        case ([.veryLow], _):
            String(
                localized:
                    "\(hours) a very low will come as a notification: it sounds once, and silent mode or Focus keeps it quiet."
            )
        case ([.noData], _):
            String(
                localized:
                    "\(hours) the no readings alert will come as a notification: it sounds once, and silent mode or Focus keeps it quiet."
            )
        default:
            String(
                localized:
                    "\(hours) a very low and no readings will come as notifications: they sound once, and silent mode or Focus keeps them quiet."
            )
        }
    }

    static func button(_ asked: AlertsDraft.Asked) -> String {
        switch asked.by {
        case .rings where asked.what.lowsByPump == .notification: String(localized: "Change")
        case .sound, .rings: String(localized: "No Sound")
        case .night where asked.rules.night.on: String(localized: "Turn On")
        case .alerts, .night, .alert, .alarm: String(localized: "Turn Off")
        case .source, .nightStart, .nightEnd, nil: String(localized: "Change")
        }
    }

    /// What a settings file, or the settings from before it, makes quieter of what keeps a person safe: one line each, its
    /// title the alert and what becomes of it. No question, as a page of Settings has: what answers it is *Use*.
    static func file(_ asked: AlertsDraft.Asked) -> [(title: String, text: String)] {
        if asked.what.allOff {
            return [
                (
                    String(localized: .history("All Alerts: Off")),
                    String(localized: "With these settings alerts are off: this iPhone won't ring.")
                )
            ]
        }
        var lines = asked.what.losses.map { loss in
            (
                title(alert(loss.kind, loss.when), loss.to),
                // the title says when
                (loss.to == .notification ? asNotification(.always) : nil) ?? text([loss.kind], loss.when, loss.to)
            )
        }
        if let lows = asked.what.lowsByPump {
            lines.append((title(alert(.low), lows), byPump(asked).joined(separator: " ")))
        }
        if let waits = lowWaits(asked) { lines.append((String(localized: .history("\(alert(.low)): Later")), waits)) }
        return lines
    }

    /// "Very Low at Night: No Alarm".
    private static func title(_ alert: String, _ to: Reach) -> String {
        switch to {
        case .off: String(localized: .history("\(alert): Off"))
        case .silent: String(localized: .history("\(alert): No Sound"))
        case .notification, .alarm: String(localized: .history("\(alert): No Alarm"))
        }
    }

    /// "Low", "Low by Day", "Low at Night", "Low, 21:00–22:00".
    static func alert(_ kind: AlertKind, _ when: Quieter.When) -> String {
        switch when {
        case .always: alert(kind)
        case .day: String(localized: "\(alert(kind)) by Day")
        case .night: alertAtNight(kind)
        case .hours(let from, let to): "\(alert(kind)), \(time(ofDay: from))–\(time(ofDay: to))"
        }
    }

    /// The settings of a file, or those from before it, are told to whoever follows you, as every change is. `areOn`: any
    /// alert is; else nothing of a low or a high goes out.
    static func followersToo(areOn: Bool) -> (title: String, text: String) {
        areOn
            ? (
                String(localized: "Your followers get these alerts too"),
                String(localized: "A phone that uses your settings alerts by them from then on.")
            )
            : (
                String(localized: "Your followers get no low or high alerts either"),
                String(localized: "A phone that uses your settings won't ring for them from then on.")
            )
    }

    /// From when the rest gets quieter. `inTheirs`: this iPhone goes by the followed person's settings.
    static func when(_ later: QuieterFile.Later.When, inTheirs: Bool) -> String {
        switch later {
        case .alertsOn where inTheirs: String(localized: .history("From when you or they turn alerts on again."))
        case .alertsOn: String(localized: .history("From when you turn alerts on again."))
        case .turnedOn where inTheirs:
            String(localized: "From when you or they turn on Night Alerts, or an alert that is off.")
        case .turnedOn: String(localized: "From when you turn on Night Alerts, or an alert that is off.")
        case .ownSettings:
            String(localized: "From when you choose This iPhone in Settings From, or follow nobody.")
        }
    }

    /// "Low at Night", "Mute Lows After Carbs", "Sensor End".
    @MainActor static func name(_ way: QuieterWay) -> String {
        switch way.what {
        case .alert(let kind, let when): alert(kind, when)
        case .mute(let mute): title(mute)
        case .fewerReminders, .remindersWait: String(localized: "Sensor End")
        case .noAnswer(toFollowers: true): String(localized: .sharing("Tell My Followers"))
        case .noAnswer(toFollowers: false): String(localized: .sharing("Tell Me When They Don't Answer"))
        case .waits(.low): String(localized: .settings("Low Alerts Wait"))
        case .waits(.high): String(localized: .settings("High Alerts Wait"))
        case .waits: ""
        case .bounces: String(localized: .settings("Ignore Bounces Within"))
        case .pressed(.mute): String(localized: .settings("Mute For"))
        case .pressed(.repeatLess): String(localized: .settings("Repeat Less: Every"))
        case .pressed(.backBy): String(localized: .settings("Back in Range By"))
        case .pressed(.backFor): String(localized: .settings("Back in Range For"))
        case .sensorEnded: String(localized: .history("Sensor Ended"))
        case .highCheck: String(localized: .pump("High That Won’t Come Down"))
        case .pumpAlarms(let gone):
            gone.sorted { $0.rawValue < $1.rawValue }.map { AlertText.preferred().pumpHeadline($0) }.formatted(
                .list(type: .and))
        }
    }

    /// How it comes then, and how it does now where that is something else than "more".
    @MainActor static func change(_ way: QuieterWay, _ unit: GlucoseUnit) -> (then: String, now: String?) {
        switch way.what {
        case .fewerReminders: (String(localized: "Fewer reminders"), nil)
        case .remindersWait: (String(localized: "Its reminders wait for the end of a longer night"), nil)
        case .alert, .mute, .noAnswer, .waits, .bounces, .pressed, .sensorEnded, .highCheck, .pumpAlarms:
            (parts(way.then, of: way, unit), parts(way.now, of: way, unit))
        }
    }

    /// How it is, or will be: "Below 60 mg/dL · every 30 min".
    @MainActor private static func parts(_ parts: [QuieterWay.Part], of way: QuieterWay, _ unit: GlucoseUnit) -> String
    {
        parts.enumerated().map { i, part in
            switch (part, way.what) {
            case (.instead(let kind), _): alert(kind)
            case (.reach(let it), _): reach(it)
            case (.level(let it), .alert(let kind, _)): level(kind, it, unit)
            case (.repeats(let minutes), _): repeats(short: minutes, isFirst: i == 0)
            case (.mute(let minutes), .mute(let mute)): line(mute, QuietRule(on: minutes != nil, min: minutes ?? 0))
            // where the range begins that glucose must be back in
            case (.level(let it), .mute): String(localized: "Below \(levelValue(.high, it, unit))")
            case (.told(after: nil), _), (.wait(0), _), (.isOn(false), _): String(localized: "Off")
            case (.isOn(true), _): String(localized: .history("On"))
            case (.wait(let minutes), _): Durations.text(minutes)
            case (.margin(let mgdl), _): "\(unit.cardText(mgdl)) \(unit.symbol)"  // card-ok: a setting's number
            case (.told(let minutes?), .noAnswer(toFollowers: true)): noAnswer(after: minutes)
            case (.told, _): String(localized: "On")
            case (.level, _), (.mute, _): ""
            }
        }
        .joined(separator: " · ")
    }

    // MARK: Automatic mute

    static func title(_ mute: AutomaticMute) -> String {
        switch mute {
        case .afterInsulin: String(localized: "Mute Highs After Insulin")
        case .afterCarbs: String(localized: "Mute Lows After Carbs")
        case .fallingHigh: String(localized: "Mute Highs Falling Back into Range")
        case .risingLow: String(localized: "Mute Lows Rising Back into Range")
        }
    }

    /// "For 1 h", "Back in range within 20 min", "Off".
    static func line(_ mute: AutomaticMute, _ rule: QuietRule) -> String {
        guard rule.on else { return String(localized: "Off") }
        let time = Durations.text(Int(rule.min))
        return mute.goesByTrend
            ? String(localized: "Back in range within \(time)") : String(localized: "For \(time)")
    }

    /// What it does and when it lets go. `isTheirs`: this phone follows someone, whose very low is never quiet here.
    static func what(_ mute: AutomaticMute, isTheirs: Bool) -> String {
        switch mute {
        case .afterInsulin:
            isTheirs
                ? String(
                    localized:
                        "Rapid insulin they log mutes every high and rising fast alert while it starts working. If glucose is still high after that, it alerts at once."
                )
                : String(
                    localized:
                        "Rapid insulin you log mutes every high and rising fast alert while it starts working. If glucose is still high after that, it alerts at once."
                )
        case .afterCarbs:
            isTheirs
                ? String(
                    localized:
                        "Carbs they log mute low and falling fast alerts while they work. If glucose is still low after that, it alerts at once. A very low always alerts on this iPhone."
                )
                : String(
                    localized:
                        "Carbs you log mute low, very low and falling fast alerts while they work. If glucose is still low after that, it alerts at once."
                )
        case .fallingHigh:
            String(
                localized:
                    "While the last readings show glucose clearly falling back into range in time, high and very high alerts wait. They come at once if it stalls or the readings stop."
            )
        case .risingLow:
            isTheirs
                ? String(
                    localized:
                        "While the last readings show glucose clearly rising back into range in time, low alerts wait. They come at once if it stalls or the readings stop. A very low never waits on this iPhone."
                )
                : String(
                    localized:
                        "While the last readings show glucose clearly rising back into range in time, low alerts wait. They come at once if it stalls or the readings stop. The first alert of a very low never waits."
                )
        }
    }

    // MARK: Sounds

    /// "Quest", "System Sound", "No Sound".
    static func sound(_ choice: String) -> String {
        switch choice {
        case "arcade": String(localized: "Arcade")
        case "kart": String(localized: "Kart")
        case "quest": String(localized: "Quest")
        case "soft": String(localized: "Soft")
        case "system": String(localized: "System Sound")
        case "none": String(localized: "No Sound")
        default: choice.localizedCapitalized
        }
    }

    /// How an alert of this sound comes by day and at night, in one line; nil = it is off.
    static func howItRings(day: Reach, night: Reach) -> String? {
        let on = [day, night].filter { $0 != .off }
        if on.isEmpty { return nil }
        if on.contains(.silent) {
            return String(localized: "Without a sound the alert only shows, also one set to ring like an alarm.")
        }
        if on.allSatisfy({ $0 == .alarm }) {
            return String(localized: "Rings until you stop it, in silent mode and Focus too.")
        }
        if on.allSatisfy({ $0 == .notification }) {
            return String(localized: "Sounds once. Silent mode and Focus keep it quiet.")
        }
        return night == .alarm
            ? String(
                localized:
                    "At night it rings until you stop it. By day it sounds once, and silent mode and Focus keep it quiet."
            )
            : String(
                localized:
                    "By day it rings until you stop it. At night it sounds once, and silent mode and Focus keep it quiet."
            )
    }

    /// A number written with a point, with the decimal separator of the person's language.
    static func localNumber(_ text: String) -> String {
        text.replacingOccurrences(of: ".", with: AppLanguage.current.locale.decimalSeparator ?? ".")
    }

    /// Why there are no readings, as a block's title.
    static func noReadings(_ state: WhyFacts.State, _ who: Followed, _ kind: SourceKind? = nil) -> String {
        switch state {
        case .connecting(let link):
            switch (link.isConnected, link.isLate) {
            case (false, false): String(localized: "Looking for the sensor")
            case (false, true): String(localized: "The sensor isn't answering yet")
            case (true, false): String(localized: "Connected to the sensor")
            case (true, true): String(localized: "The sensor gives no reading yet")
            }
        case .sensorElsewhere: String(localized: "Another phone or app may have the sensor")
        case .sensorTaken: String(localized: "Another phone or app reads the sensor")
        case .bluetoothOff: String(localized: "Bluetooth is off")
        case .bluetoothRefused: String(localized: "Bluetooth is off for Sukrara")
        case .sensorEnded: String(localized: "The sensor has ended")
        case .otherSensor(let sensor): title(sensor)
        case .wearerQuiet: String(localized: "No readings from \(person(who))")
        case .offline: String(localized: "No internet")
        case .maintenance: String(localized: "LibreView maintenance")
        case .account(let trouble): title(trouble, kind)
        case .theirSource(let status): StatusWords().titleSource(status.src)
        case .otherVersion(true): String(localized: "Update Sukrara")
        case .otherVersion(false):
            who.whose == .yours
                ? String(localized: "Update Sukrara on your other phone")
                : String(localized: "\(sentence(who)) needs to update Sukrara")
        case .live where kind != nil && kind != .sensor: String(localized: "No Readings")
        case .live, .sensorQuiet, .sensorSilent, .warmUp, .noLogic: String(localized: "No readings from the sensor")
        }
    }

    /// What a person can do between the scan and the first reading.
    static func line(_ link: FirstLink) -> String {
        switch (link.isConnected, link.isLate) {
        case (true, false):
            return String(localized: "The first reading comes within two minutes. You can lock the iPhone.")
        case (true, true): return String(localized: "It is connected. A sensor can need some more minutes.")
        case (false, true) where link.tookOver:
            return String(
                localized:
                    "Often another phone or app still holds it. Turn off Bluetooth there and keep Sukrara open: the first reading then comes by itself."
            )
        case (false, let isLate):
            let open = String(localized: "Keep Sukrara open and the iPhone near the sensor until it is found.")
            if let ready = link.ready {
                return String(localized: "It warms up until \(Clock.time(ready)).").oneStop + " " + open
            }
            // it calls once a minute, and the first call may be missed
            return isLate ? open : String(localized: "It can take two minutes.") + " " + open
        }
    }

    // MARK: Following

    /// "Last heard just now", "Last heard 12m ago".
    static func lastHeard(_ at: Date?, now: Date) -> String {
        guard let at else { return String(localized: "Not heard yet") }
        let minutes = Int(now.timeIntervalSince(at)) / 60
        return minutes < 1
            ? String(localized: "Last heard just now")
            : String(localized: "Last heard \(Durations.compact(minutes, .current)) ago")
    }

    /// Who is followed, inside a sentence: their name, "the person you follow", "your other phone".
    static func person(_ who: Followed) -> String {
        switch who.whose {
        case .yours: String(localized: "your other phone")
        case .theirs: who.name ?? String(localized: "the person you follow")
        }
    }

    /// The same where a sentence begins with it.
    static func sentence(_ who: Followed) -> String {
        let text = person(who)
        return text.prefix(1).localizedUppercase + text.dropFirst()
    }

    /// The same as a page's title.
    static func pageTitle(_ who: Followed) -> String {
        switch who.whose {
        case .yours: String(localized: "Your Other Phone")
        case .theirs: who.name ?? String(localized: "Following")
        }
    }

    // MARK: What iOS doesn't let through

    /// "Alarms are off": what is off by its name, while it is one thing or the two that ring.
    static func off(_ phone: PhoneFacts, readsSensor: Bool) -> String {
        switch (
            phone.notifications == .denied, phone.alarms == .denied, readsSensor && phone.bluetooth == .denied
        ) {
        case (true, false, false): String(localized: "Notifications are off")
        case (false, true, false): String(localized: "Alarms are off")
        case (false, false, true): String(localized: "Bluetooth is off for Sukrara")
        case (true, true, false): String(localized: "Notifications and alarms are off")
        default: String(localized: "Some permissions are off")
        }
    }

    // MARK: What didn't work

    static func title(_ problem: Problem) -> String {
        switch problem.why {
        case .updateHere: return String(localized: "Update Sukrara")
        case .updateThere: return String(localized: "They need to update Sukrara")
        default: break
        }
        return switch problem.doing {
        case .log: String(localized: "Not Saved")
        case .undo: String(localized: "Not Undone")
        case .mute: String(localized: "Not Muted")
        case .unmute: String(localized: "Still Muted")
        case .repeating, .settings, .choose: String(localized: "Not Changed")
        case .invite: String(localized: "This Invite Can't Be Used")
        case .picture: String(localized: "No QR Code Found")
        case .follow: String(localized: "Not Following Yet")
        case .stopFollowing: String(localized: "Still Following")
        case .scan: String(localized: "The Sensor Wasn't Read")
        case .signIn: String(localized: "Not Signed In")
        case .signOut: String(localized: "Still Signed In")
        case .inviteSomeone: String(localized: "No Invite Yet")
        case .allow:
            problem.why == .used
                ? String(localized: "This Request Is Gone") : String(localized: "Not Allowed Yet")
        case .dontAllow: String(localized: "Not Answered Yet")
        case .stopSharing: String(localized: "Still Shared")
        case .sharing, .uploading: String(localized: "Not Changed")
        case .takeOver: String(localized: "Not Taken Over")
        case .other(let title): String(localized: title)
        }
    }

    /// The same refusal means another thing by what was asked.
    static func text(_ problem: Problem) -> String {
        switch (problem.doing, problem.why) {
        case (_, .noLogic): String(localized: "This version of Sukrara can't do it yet.")
        case (.inviteSomeone, .offline), (.allow, .offline), (.dontAllow, .offline), (.stopSharing, .offline):
            String(localized: "Sharing is off, and this has to reach the other phone. Turn sharing on first.")
        case (.inviteSomeone, .notStored):
            String(
                localized:
                    "This iPhone couldn't keep what it needs to share as you, so nobody was invited. Restart the iPhone and try again."
            )
        case (.allow, .notStored), (.dontAllow, .notStored), (.stopSharing, .notStored), (.sharing, .notStored):
            String(localized: "This iPhone couldn't keep the change, so everything is as before. Try again.")
        case (.allow, .used), (.dontAllow, .used):
            String(localized: "It was taken back or is too old. Send them a new invite.")
        case (.allow, .otherCode): String(localized: "That isn't the code on their phone.")
        case (.inviteSomeone, .notAllowed), (.allow, .notAllowed), (.dontAllow, .notAllowed),
            (.stopSharing, .notAllowed), (.sharing, .notAllowed):
            String(localized: "This iPhone doesn't share as you now. Settings › Sharing says why.")
        case (_, .offline): String(localized: "No internet. Connect and try again.")
        case (.picture, _): String(localized: "Choose a picture that shows the whole code.")
        case (.log, .notAllowed), (.undo, .notAllowed):
            String(localized: "This phone can't add or change treatments here.")
        case (.scan, .noNfc): String(localized: "This iPhone can't scan now. Turn off Airplane Mode, or restart it.")
        case (.scan, .noAnswer):
            String(
                localized:
                    "It moved away too soon. Scan again now: your other phone may have lost the sensor already. Hold the top of the iPhone to it until it says it's done."
            )
        case (.scan, .timedOut): String(localized: "Nothing was held to the iPhone. Scan again.")
        case (.scan, .libre2): String(localized: "It's a Libre 1 or 2. Sukrara reads the Libre 3 and 3 Plus.")
        case (.scan, .notASensor): String(localized: "It isn't a Libre 3 or 3 Plus.")
        case (.scan, .sensorEnded): String(localized: "This sensor has ended. Start a new one.")
        case (.scan, .otherAccount):
            String(
                localized:
                    "It was started with another LibreView account, or by the app Libre by Abbott 1.4 or newer, which Sukrara can't take over yet. Nothing changed: what reads it now goes on. If it was another account, scan again and sign in with that one."
            )
        case (.signIn, .terms):
            String(localized: "LibreView has new terms. Accept them in the Libre or LibreLinkUp app, then try again.")
        case (.signIn, .tooManyTries): String(localized: "Too many tries. Wait some minutes and try again.")
        case (.signIn, .maintenance), (.takeOver, .maintenance):
            String(localized: "LibreView is down for maintenance. Try again later.")
        case (.signIn, .noAnswer), (.takeOver, .noAnswer):
            String(localized: "LibreView didn't answer as expected. Try again later.")
        case (.takeOver, .refused): String(localized: "LibreView no longer takes the password. Sign in again.")
        case (.signIn, .refused): String(localized: "The email or the password isn't right.")
        case (.follow, .following):
            String(localized: "You already follow someone, or asked to. Stop that first.")
        case (.invite, .used), (.follow, .used): String(localized: "Another device used it. Ask for a new one.")
        case (.invite, .expired), (.follow, .expired): String(localized: "It's too old. Ask for a new one.")
        case (.invite, .notFound), (.follow, .notFound): String(localized: "It wasn't found. Ask for a new one.")
        case (_, .updateHere):
            String(localized: "This invite needs a newer Sukrara. Open it again once this one is updated.")
        case (_, .updateThere):
            String(localized: "Their Sukrara is older than this one. Open the invite again once they update it.")
        case (.invite, .notAnInvite), (.follow, .notAnInvite):
            String(localized: "It isn't an invite to follow someone in Sukrara.")
        default: String(localized: "Something went wrong. Try again.")
        }
    }
}
