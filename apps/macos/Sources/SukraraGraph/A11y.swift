// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Every word of a card, English and Spanish: what it draws (`drawn`: the pill, durations, periods, the value's place)
/// and what VoiceOver says (Android: core/graph `values*/strings.xml`, the same wording; contracts/graph/words holds the
/// drawn words of both languages, contracts/graph/spoken the sentences both say). Kept in code, not a String Catalog:
/// the widget extension links this module and a SwiftPM resource bundle isn't packaged into the appex.
public struct CardWords: Sendable {
    /// The language: a sentence's capital letter, the decimal separator (`current`: with this Mac's region).
    private(set) var locale: Locale
    /// What the card draws.
    let drawn: Drawn

    /// The words the card draws (Android `CardWords`: the `badge_*`, `chart_*`, `duration_*`, `period_*`, `slot_*` and
    /// `card_*` strings).
    struct Drawn: Sendable {
        let durations: DurationWords
        let eatCarbs, carbsShort, takeInsulin, insulinShort, muted, replaceSensor, replaceSensorShort: String
        /// The pill beside an ended sensor's value while its readings keep arriving (#3).
        let sensorEndedPill, sensorEndedPillShort: String
        let backToNow: String
        /// "now" for a duration under a minute (a treatment logged this minute).
        let now: String
        /// "Muted · 1h 20m" (Mute all, timed).
        let mutedFor: @Sendable (String) -> String
        /// "45m left" / "quedan 45 min": `one` = a single unit of 1 ("queda 1 min").
        let timeLeft: @Sendable (_ left: String, _ one: Bool) -> String
        /// A slot's window: "1d", "12h" / "1 d", "12 h".
        let periodDays, periodHours: @Sendable (Int) -> String
        let average, gmi, cv: String
        let noReadingsYet, noReadingSince, sensorEnded, warmingUp, almostReady, waitingReading: String
        /// A moment of the chart without a reading, and the days a chart that has left now looks at (`GraphMoment`).
        let noReading, today, yesterday: String
        let readyAt: @Sendable (String) -> String
        /// LibreView's maintenance in the value's place (`CardPause`): "LibreView maintenance", "until 23:00".
        let maintenance: String
        let until: @Sendable (String) -> String
        /// Where a new sensor is started, named on the ended sensor's pill ("Replace in %@", "Ended · Replace in %@")
        /// with the app (`SensorRenew`): the Libre app, the Dexcom app, Juggluco, a site's uploader ("its app").
        let replaceInApp, sensorEndedInApp: @Sendable (String) -> String
        let appLibre, appDexcom, appJuggluco, appIts: String
        /// MiniMed's pump starts the new sensor: whole sentences ("on", not the app template's "in").
        let replaceOnPump, sensorEndedOnPump: String
        /// The active-insulin shape (`PumpShape`): alone and stopped; no pump data; a bolus's "of 6.5u"; old data's
        /// "22m ago".
        let pumpStopped, pumpNoData: String
        let pumpOf, pumpAgo: @Sendable (String) -> String
        /// A pump state's words in its header slot and the pump's action pills (`PumpSlots`, `StatusBadge.pump`).
        let pump: PumpDrawn

        /// The app `renew` names; nil = Sukrara itself (or the pump: its own sentences).
        func app(_ renew: SensorRenew) -> String? {
            switch renew {
            case .here, .pump: nil
            case .libreApp: appLibre
            case .dexcomApp: appDexcom
            case .juggluco: appJuggluco
            case .itsApp: appIts
            }
        }
        /// The ended sensor's action pill: "Replace sensor", or where ("Replace in Libre app", "Replace on your pump").
        func replaceIn(_ renew: SensorRenew) -> String {
            renew == .pump ? replaceOnPump : app(renew).map(replaceInApp) ?? replaceSensor
        }
        /// The pill beside a value past the sensor's end: "Ended · Replace sensor", or where.
        func sensorEndedIn(_ renew: SensorRenew) -> String {
            renew == .pump ? sensorEndedOnPump : app(renew).map(sensorEndedInApp) ?? sensorEndedPill
        }
    }
    /// The pump's drawn words (Android `CardWords`: `pump_slot_*`, `pump_mode_*`, `pump_pill_*`).
    struct PumpDrawn: Sendable {
        let paused, limited, manual, extended: String
        /// The systems' own mode words by their English letters, lower case ("temptarget" → "Obj. temporal").
        let modes: [String: String]
        let deliveryStopped, flowBlocked, insulinStopped, stoppedShort, blockedShort: String
        let enterBg, enterBgShort, limitedPill, limitedShort: String
    }

    /// What VoiceOver says of a pump state in its slot (Android `a11y_pump_*`).
    struct PumpSpoken: Sendable {
        let stopped, pauseOver, paused, extended, limited, manual, more, less, sleep: String
        /// "Bolus going in, 3.0 of 6.5 units".
        let bolus: @Sendable (_ count: String, _ dose: String) -> String
        /// "Bolus going in, 40%": a source that says only its share (AAPS).
        let bolusShare: @Sendable (_ share: String) -> String
        /// "1.6 units still to come".
        let toCome: @Sendable (_ units: String) -> String
        /// "Insulin paused, 40 min left" (`one`: a single unit, "queda 1 min").
        let left: @Sendable (_ head: String, _ left: String, _ one: Bool) -> String
        /// "Insulin paused for 15 min".
        let since: @Sendable (_ head: String, _ time: String) -> String
        /// The active-insulin shape (`A11y.pumpShape`): "0.8 units per hour", old data's "old pump data", lost data's
        /// "No pump data".
        let rate: @Sendable (_ units: String) -> String
        let old, noData: String
    }
    let pump: PumpSpoken

    let unit: (mgdl: String, mmol: String)
    let below, above: @Sendable (String) -> String
    let old, inRange, justNow: String
    let ago: @Sendable (String) -> String
    /// One word per arrow (contracts/graph/trend `words`).
    let trend:
        (
            unknown: String, steady: String, rising: String, risingFast: String, risingVeryFast: String,
            falling: String, fallingFast: String, fallingVeryFast: String
        )
    /// The range words the card draws (`RangeState`), in the sentence's lower case.
    let range: (veryLow: String, low: String, high: String, veryHigh: String, extremelyHigh: String)
    let noReadings: String
    let noReadingSince: @Sendable (String) -> String
    /// LibreView's maintenance after "no reading since": with its end, or without one.
    let maintenanceUntil: @Sendable (String) -> String
    let maintenance: String
    /// A card without a value: when its data is from (the graph widgets, `Freshness.AgeMark`).
    let lastReading: @Sendable (String) -> String
    /// The time left in a sentence: `one` = it is a single unit ("queda 1 h", "quedan 1 h 30 min").
    let warmingUp: @Sendable (_ left: String, _ one: Bool) -> String
    let almostReady, sensorEnded: String
    /// "Sensor ended. Replace it in %@" (the app, `Drawn.app`).
    let sensorEndedInApp: @Sendable (String) -> String
    /// "Sensor ended. Replace it on your pump" (MiniMed).
    let sensorEndedOnPump: String
    /// What VoiceOver says of an ended sensor, with where to replace it.
    func sensorEnded(_ renew: SensorRenew) -> String {
        renew == .pump ? sensorEndedOnPump : drawn.app(renew).map(sensorEndedInApp) ?? sensorEnded
    }
    /// LibreView's maintenance as said after "no reading since 22:04": "LibreView maintenance until 23:00".
    func paused(_ p: CardPause) -> String {
        p.until.map { maintenanceUntil(Clock.time(Date(timeIntervalSince1970: $0))) } ?? maintenance
    }
    let sensorEnds: @Sendable (_ left: String) -> String
    /// "Sensor 9 min past its end": it still sends (#343).
    let sensorPastEnd: @Sendable (_ since: String) -> String
    let days, hours: @Sendable (Int) -> String
    /// The status pill's sentence: the action an alert asks for, and the mutes with the time left.
    let eatCarbs, takeInsulin, mutedForever: String
    let mutedLeft: @Sendable (_ left: String, _ one: Bool) -> String
    let sideMuted: @Sendable (_ low: Bool, _ left: String, _ one: Bool) -> String
    let sideForever: @Sendable (_ low: Bool) -> String
    let lowAfterCarbs, highAfterInsulin: @Sendable (_ left: String, _ one: Bool) -> String
    /// A slot: the number it draws and its window.
    let slotInRange, slotVeryGood, slotGmi, slotAverage,
        slotCv: @Sendable (_ number: String, _ period: String) -> String
    /// An amount with its unit, singular for exactly one.
    let units, grams: @Sendable (_ number: String, _ one: Bool) -> String
    let lastRapid, lastLong, lastCarbs: @Sendable (_ amount: String, _ age: String) -> String
    let lastNote: @Sendable (_ age: String) -> String
    let chart: @Sendable (_ hours: Int, _ inRange: Int, _ below: Int, _ above: Int) -> String
    let chartEmpty: @Sendable (_ hours: Int) -> String
    /// The same shares for a window that isn't the last hours (`GlucoseCard.spokenWindow`).
    let shares: @Sendable (_ inRange: Int, _ below: Int, _ above: Int) -> String

    public static let en = CardWords(
        locale: Locale(identifier: "en"),
        drawn: Drawn(
            durations: .en, eatCarbs: "Eat carbs", carbsShort: "Carbs", takeInsulin: "Take insulin",
            insulinShort: "Insulin", muted: "Muted", replaceSensor: "Replace sensor", replaceSensorShort: "Sensor",
            sensorEndedPill: "Ended · Replace sensor", sensorEndedPillShort: "Ended", backToNow: "Now", now: "now",
            mutedFor: { "Muted · \($0)" }, timeLeft: { left, _ in "\(left) left" },
            periodDays: { "\($0)d" }, periodHours: { "\($0)h" }, average: "avg", gmi: "GMI", cv: "CV",
            noReadingsYet: "No readings yet", noReadingSince: "No reading since", sensorEnded: "Sensor ended",
            warmingUp: "Warming up", almostReady: "Almost ready", waitingReading: "Waiting for the first reading",
            noReading: "No reading", today: "Today", yesterday: "Yesterday",
            readyAt: { "Ready at \($0)" }, maintenance: "LibreView maintenance", until: { "until \($0)" },
            replaceInApp: { "Replace in \($0)" },
            sensorEndedInApp: { "Ended · Replace in \($0)" }, appLibre: "Libre app", appDexcom: "Dexcom app",
            appJuggluco: "Juggluco",
            appIts: "its app", replaceOnPump: "Replace on your pump", sensorEndedOnPump: "Ended · Replace on your pump",
            pumpStopped: "stopped", pumpNoData: "no data", pumpOf: { "of \($0)" }, pumpAgo: { "\($0) ago" },
            pump: PumpDrawn(
                paused: "suspended", limited: "limited", manual: "manual", extended: "extended",
                modes: [
                    "boost": "Boost", "premeal": "Pre-Meal", "temptarget": "Temp Target", "activity": "Activity",
                    "exercise": "Exercise", "easeoff": "Ease-off", "sleep": "Sleep",
                    "more": "More insulin", "less": "Less insulin",
                ],
                deliveryStopped: "Delivery stopped", flowBlocked: "Insulin flow blocked",
                insulinStopped: "Insulin stopped",
                stoppedShort: "Stopped", blockedShort: "Blocked", enterBg: "Enter BG", enterBgShort: "BG",
                limitedPill: "Automation limited", limitedShort: "Limited")),
        pump: PumpSpoken(
            stopped: "Insulin stopped by the pump", pauseOver: "Insulin still suspended",
            paused: "Insulin suspended",
            extended: "Extended bolus", limited: "Automation limited", manual: "Manual mode", more: "More insulin",
            less: "Less insulin", sleep: "Sleep", bolus: { "Bolus going in, \($0) of \($1)" },
            bolusShare: { "Bolus going in, \($0)" },
            toCome: { "\($0) still to come" }, left: { head, left, _ in "\(head), \(left) left" },
            since: { "\($0) for \($1)" }, rate: { "\($0) per hour" }, old: "old pump data",
            noData: "No pump data"),
        unit: ("milligrams per decilitre", "millimoles per litre"),
        below: { "below \($0)" }, above: { "above \($0)" }, old: "old reading", inRange: "in range",
        justNow: "just now", ago: { "\($0) ago" },
        trend: (
            "trend unknown", "steady", "rising", "rising fast", "rising very fast", "falling", "falling fast",
            "falling very fast"
        ),
        range: ("very low", "low", "high", "very high", "extremely high"),
        noReadings: "Glucose: no readings yet", noReadingSince: { "Glucose: no reading since \($0)" },
        maintenanceUntil: { "LibreView maintenance until \($0)" }, maintenance: "LibreView maintenance",
        lastReading: { "Glucose: last reading \($0)" },
        warmingUp: { left, _ in "Sensor warming up, \(left) left" },
        almostReady: "Sensor almost ready, waiting for the first reading", sensorEnded: "Sensor ended. Replace sensor",
        sensorEndedInApp: { "Sensor ended. Replace it in \($0)" },
        sensorEndedOnPump: "Sensor ended. Replace it on your pump",
        sensorEnds: { "Sensor ends in \($0)" }, sensorPastEnd: { "Sensor \($0) past its end" },
        days: { $0 == 1 ? "1 day" : "\($0) days" },
        hours: { $0 == 1 ? "1 hour" : "\($0) hours" },
        eatCarbs: "Eat carbs", takeInsulin: "Take insulin", mutedForever: "Alerts muted until you turn it off",
        mutedLeft: { left, _ in "Alerts muted, \(left) left" },
        sideMuted: { low, left, _ in "\(low ? "Low" : "High") alerts muted, \(left) left" },
        sideForever: { "\($0 ? "Low" : "High") alerts muted until you turn it off" },
        lowAfterCarbs: { left, _ in "Low alerts muted after carbs, \(left) left" },
        highAfterInsulin: { left, _ in "High alerts muted after insulin, \(left) left" },
        slotInRange: { "\($0)% in range over \($1)" }, slotVeryGood: { "\($0)% very good over \($1)" },
        slotGmi: { "GMI \($0)% over \($1)" }, slotAverage: { "Average \($0) over \($1)" },
        slotCv: { "Variability \($0)% over \($1)" },
        units: { "\($0) \($1 ? "unit" : "units")" }, grams: { "\($0) \($1 ? "gram" : "grams")" },
        lastRapid: { "\($1), rapid insulin \($0)" }, lastLong: { "\($1), long-acting insulin \($0)" },
        lastCarbs: { "\($1), carbs \($0)" }, lastNote: { "\($0), note" },
        chart: { "Last \($0) hours: \($1)% in range, \($2)% below, \($3)% above" },
        chartEmpty: { "Last \($0) hours: no data" },
        shares: { "\($0)% in range, \($1)% below, \($2)% above" })

    public static let es = CardWords(
        locale: Locale(identifier: "es"),
        drawn: Drawn(
            durations: .es, eatCarbs: "Come hidratos", carbsShort: "Hidratos", takeInsulin: "Ponte insulina",
            insulinShort: "Insulina", muted: "Silenciadas", replaceSensor: "Cambiar sensor",
            replaceSensorShort: "Sensor", sensorEndedPill: "Terminado · Cambiar sensor",
            sensorEndedPillShort: "Terminado",
            backToNow: "Ahora", now: "ahora", mutedFor: { "Silenciadas · \($0)" },
            timeLeft: { "\(queda($1)) \($0)" }, periodDays: { "\($0) d" }, periodHours: { "\($0) h" },
            average: "media", gmi: "GMI", cv: "CV", noReadingsYet: "Aún no hay lecturas",
            noReadingSince: "Sin lecturas desde", sensorEnded: "Sensor terminado", warmingUp: "Calentando",
            almostReady: "Casi listo", waitingReading: "Esperando la primera lectura",
            noReading: "Sin lectura", today: "Hoy", yesterday: "Ayer", readyAt: { "Listo a las \($0)" },
            maintenance: "Mantenimiento de LibreView", until: { "hasta las \($0)" },
            replaceInApp: { "Cambiar en \($0)" }, sensorEndedInApp: { "Terminado · Cambiar en \($0)" },
            appLibre: "la app Libre", appDexcom: "la app Dexcom", appJuggluco: "Juggluco", appIts: "su app",
            replaceOnPump: "Cambiar en tu bomba",
            sensorEndedOnPump: "Terminado · Cambiar en tu bomba", pumpStopped: "parada", pumpNoData: "sin datos",
            pumpOf: { "de \($0)" }, pumpAgo: { "hace \($0)" },
            pump: PumpDrawn(
                paused: "suspendida", limited: "limitada", manual: "manual", extended: "extendido",
                modes: [
                    "boost": "Boost", "premeal": "Precomida", "temptarget": "Obj. temporal", "activity": "Actividad",
                    "exercise": "Ejercicio", "easeoff": "Ease-off", "sleep": "Sueño",
                    "more": "Más insulina", "less": "Menos insulina",
                ],
                deliveryStopped: "Infusión detenida", flowBlocked: "Flujo de insulina bloqueado",
                insulinStopped: "Insulina detenida", stoppedShort: "Detenida", blockedShort: "Bloqueado",
                enterBg: "Introduce GS", enterBgShort: "GS", limitedPill: "Automatización limitada",
                limitedShort: "Limitada")),
        pump: PumpSpoken(
            stopped: "Insulina detenida por la bomba", pauseOver: "Insulina aún suspendida",
            paused: "Insulina suspendida", extended: "Bolo extendido", limited: "Automatización limitada",
            manual: "Modo manual", more: "Más insulina", less: "Menos insulina", sleep: "Sueño",
            bolus: { "Bolo en curso, \($0) de \($1)" }, bolusShare: { "Bolo en curso, \($0)" },
            toCome: { "\($0) por llegar" },
            left: { "\($0), \(queda($2)) \($1)" }, since: { "\($0) desde hace \($1)" }, rate: { "\($0) por hora" },
            old: "datos de la bomba antiguos", noData: "Sin datos de la bomba"),
        unit: ("miligramos por decilitro", "milimoles por litro"),
        below: { "por debajo de \($0)" }, above: { "por encima de \($0)" }, old: "lectura antigua",
        inRange: "en rango", justNow: "ahora mismo", ago: { "hace \($0)" },
        trend: (
            "tendencia desconocida", "estable", "subiendo", "subiendo rápido", "subiendo muy rápido", "bajando",
            "bajando rápido", "bajando muy rápido"
        ),
        range: ("muy baja", "baja", "alta", "muy alta", "extremadamente alta"),
        noReadings: "Glucosa: aún no hay lecturas", noReadingSince: { "Glucosa: sin lecturas desde \($0)" },
        maintenanceUntil: { "mantenimiento de LibreView hasta las \($0)" }, maintenance: "mantenimiento de LibreView",
        lastReading: { "Glucosa: última lectura \($0)" },
        warmingUp: { "Sensor calentando, \(queda($1)) \($0)" },
        almostReady: "Sensor casi listo, esperando la primera lectura", sensorEnded: "Sensor terminado. Cambiar sensor",
        sensorEndedInApp: { "Sensor terminado. Cámbialo en \($0)" },
        sensorEndedOnPump: "Sensor terminado. Cámbialo en tu bomba",
        sensorEnds: { "El sensor termina en \($0)" },
        sensorPastEnd: { "El sensor lleva \($0) en tiempo extra" }, days: { $0 == 1 ? "1 día" : "\($0) días" },
        hours: { $0 == 1 ? "1 hora" : "\($0) horas" },
        eatCarbs: "Come hidratos", takeInsulin: "Ponte insulina",
        mutedForever: "Alertas silenciadas hasta que lo desactives",
        mutedLeft: { "Alertas silenciadas, \(queda($1)) \($0)" },
        sideMuted: { "Alertas de glucosa \($0 ? "baja" : "alta") silenciadas, \(queda($2)) \($1)" },
        sideForever: { "Alertas de glucosa \($0 ? "baja" : "alta") silenciadas hasta que lo desactives" },
        lowAfterCarbs: { "Alertas de glucosa baja silenciadas tras los hidratos, \(queda($1)) \($0)" },
        highAfterInsulin: { "Alertas de glucosa alta silenciadas tras la insulina, \(queda($1)) \($0)" },
        slotInRange: { "\($0)% en rango durante \($1)" }, slotVeryGood: { "\($0)% muy bien durante \($1)" },
        slotGmi: { "GMI \($0)% durante \($1)" }, slotAverage: { "Media \($0) durante \($1)" },
        slotCv: { "Variabilidad \($0)% durante \($1)" },
        units: { "\($0) \($1 ? "unidad" : "unidades")" }, grams: { "\($0) \($1 ? "gramo" : "gramos")" },
        lastRapid: { "\($1), insulina rápida \($0)" }, lastLong: { "\($1), insulina lenta \($0)" },
        lastCarbs: { "\($1), hidratos \($0)" }, lastNote: { "\($0), nota" },
        chart: { "Últimas \($0) horas: \($1)% en rango, \($2)% por debajo, \($3)% por encima" },
        chartEmpty: { "Últimas \($0) horas: sin datos" },
        shares: { "\($0)% en rango, \($1)% por debajo, \($2)% por encima" })

    private static func queda(_ one: Bool) -> String { one ? "queda" : "quedan" }

    /// The user's language among the two the app speaks (`AppLanguage`: the system's preferred order; English
    /// otherwise).
    public static var current: CardWords {
        let language = AppLanguage.current
        var words = language == .es ? es : en
        words.locale = language.locale
        return words
    }

    /// `current` for what a voice says: its numbers as the voice reads them (`AppLanguage.spoken`).
    public static var spoken: CardWords { spoken(.current, in: AppLanguage.current.spoken) }

    /// Those of `language`, with the numbers of `locale`.
    public static func spoken(_ language: AppLanguage, in locale: Locale) -> CardWords {
        var words = language == .es ? es : en
        words.locale = locale
        return words
    }

    /// The language's code ("en", "es").
    public var language: String { locale.language.languageCode?.identifier ?? "en" }

    // MARK: drawn words

    /// A short duration as the card draws it: "now" under a minute, else `Durations.compact` ("12m" / "12 min");
    /// `up` rounds partial minutes up (time left: "1m" until it is over).
    func duration(_ s: TimeInterval, up: Bool = false) -> String {
        let sec = Int64(max(0, s))
        let m = up ? (sec + 59) / 60 : sec / 60
        return m < 1 ? drawn.now : Durations.compact(Int(m), drawn.durations)
    }

    /// The pill's time left of a mute ending in `minutes`: "45m left" / "quedan 45 min".
    func timeLeft(_ minutes: Int) -> String {
        drawn.timeLeft(Durations.compact(minutes, drawn.durations), Durations.compactIsOne(minutes))
    }

    /// A slot's window: "1d", "12h" ("1 d", "12 h").
    func period(_ window: TimeInterval) -> String {
        let s = Int(window)
        return s % 86_400 == 0 ? drawn.periodDays(s / 86_400) : drawn.periodHours(s / 3_600)
    }

    /// A slot kind's short name under its number ("avg", "GMI", "CV"; a ring has none).
    func short(_ kind: SlotKind) -> String {
        switch kind {
        case .iob, .tir: ""
        case .gmi: drawn.gmi
        case .average: drawn.average
        case .cv: drawn.cv
        }
    }

    /// The range word the card draws under an out-of-range value ("Low", "Very high" / "Baja", "Muy alta").
    func rangeWord(_ r: RangeState) -> String {
        let word =
            switch r {
            case .veryLow: range.veryLow
            case .low: range.low
            case .high: range.high
            case .veryHigh: range.veryHigh
            case .extremelyHigh: range.extremelyHigh
            }
        return sentence(word)
    }

    func unit(_ u: GlucoseUnit) -> String { u == .mgdl ? unit.mgdl : unit.mmol }
}

extension GlucoseUnit {
    /// A value as the card writes it: in the card's language (`CardWords.current`), "7.8" / "7,8".
    public func cardText(_ mgdl: Int) -> String { format(mgdl, locale: CardWords.current.locale) }
}

extension CardWords {

    /// The trend in words, one word per arrow (the trend's band, `Trend`; nil = unknown).
    func trend(_ band: Int?) -> String {
        guard let band else { return trend.unknown }
        return switch Trend(band: band) {
        case .risingVeryFast: trend.risingVeryFast
        case .risingFast: trend.risingFast
        case .rising: trend.rising
        case .steady: trend.steady
        case .falling: trend.falling
        case .fallingFast: trend.fallingFast
        case .fallingVeryFast: trend.fallingVeryFast
        }
    }

    /// The range in words (never by colour alone): the card's range word (`RangeState`), "in range" inside it.
    func range(_ sgv: Int, _ b: Bands) -> String {
        switch RangeState.of(sgv, b) {
        case nil: inRange
        case .veryLow: range.veryLow
        case .low: range.low
        case .high: range.high
        case .veryHigh: range.veryHigh
        case .extremelyHigh: range.extremelyHigh
        }
    }

    /// "just now" under a minute, else "2 min ago" / "1 h 5 min ago".
    func age(_ s: TimeInterval) -> String { s < 60 ? justNow : ago(Durations.text(Int(s / 60))) }

    /// A number the card drew ("6.7") with this language's decimal separator, so it is read as one number.
    func decimal(_ number: String) -> String {
        let sep = locale.decimalSeparator ?? "."
        return number.replacingOccurrences(of: ".", with: sep).replacingOccurrences(of: ",", with: sep)
    }

    /// `s` as a sentence: its first letter a capital.
    func sentence(_ s: String) -> String { s.prefix(1).uppercased(with: locale) + s.dropFirst() }
}

/// THE sentence VoiceOver says for the glucose card (#25; Android: graph/A11y.kt, the same sentence, both checked by
/// contracts/graph/spoken), on every surface that shows the card or its value: the menu bar title and panel and the
/// widgets. Most important first: the value with its unit (once), "old reading" when struck, the trend, the range in
/// words (never by colour alone), the age; the alert or mute the pill shows; the slots; the sensor's time left where
/// the card shows it; the chart summary. No symbols read as punctuation (arrows, "·", "<"). Built from the decisions
/// the card draws with (`GlucoseCard.face`, `StatusBadge.look`, `SensorBadge.look`, `GlucoseCard.slotItems`).
enum A11y {
    /// A value with its unit, once: "112 milligrams per decilitre"; LO / HI as "below 40 …" / "above 400 …".
    static func number(_ sgv: Int, unit: GlucoseUnit, words w: CardWords) -> String {
        let u = w.unit(unit)
        return switch sgv {
        case ..<GlucoseRange.floor: w.below("\(unit.format(GlucoseRange.floor, locale: w.locale)) \(u)")
        case GlucoseRange.hi...: w.above("\(unit.format(GlucoseRange.ceiling, locale: w.locale)) \(u)")
        default: "\(unit.format(sgv, locale: w.locale)) \(u)"
        }
    }

    /// A past reading as VoiceOver says it: the value with its unit and its trend's word, "142 milligrams per
    /// decilitre, rising" (no age, range or alert: the place says when it is from). `band` = the reading's trend band.
    static func reading(_ sgv: Int, band: Int?, unit: GlucoseUnit, words w: CardWords) -> String {
        number(sgv, unit: unit, words: w) + ", " + w.trend(band)
    }

    /// "112 milligrams per decilitre, falling, in range, 2 min ago" (or why there's no value), then the alert or mute
    /// the status pill says when a value is shown and the place draws the badge.
    static func value(_ data: CardData, unit: GlucoseUnit, surface: CardSurface, style: CardStyle, words w: CardWords)
        -> String
    {
        let look = GlucoseCard.face(data, unit: unit, surface: surface)
        let glucose: String
        switch look.state {
        case .ended, .warmingUp: glucose = sensorState(data, words: w)
        case .none: glucose = w.noReadings
        case .noReadings:
            glucose =
                w.noReadingSince(data.latest.map { Freshness.timeText($0.t, now: data.now) } ?? "")
                + (data.pause.map { ", " + w.paused($0) } ?? "")
        case .value:
            guard let r = data.latest else { return w.noReadings }
            let bound = r.sgv < GlucoseRange.floor || r.sgv >= GlucoseRange.hi
            let parts = [
                number(r.sgv, unit: unit, words: w), look.strike ? w.old : nil,
                look.strike ? nil : w.trend(look.trend == .arrow ? look.band : nil),
                bound ? nil : w.range(r.sgv, style.bands.sane()), w.age(data.now - r.t),
            ]
            glucose = parts.compactMap { $0 }.joined(separator: ", ")
        }
        // the pill the card draws: an alert's, or the pump's action pill in its own words (StatusBadge.card)
        let pill = StatusBadge.card(data.alerts.status, pump: style.pump, now: data.now, words: w)
        let said: String? =
            if let pill {
                pill.kind.hasPrefix("pump-") ? pill.text : status(data.alerts.status, now: data.now, words: w)
            } else { nil }
        let alert = style.badge && look.state == .value ? said : nil
        // a sensor past its end (#343) or just ended: that and its pill's words after the value
        var over = look.ended ? w.sensorEnded(look.renew) : nil
        if look.pastEnd, let end = data.sensor?.end {
            over = sentences([pastEnd(data.now - end, words: w), w.drawn.replaceIn(look.renew)], w)
        }
        return sentences([glucose, alert, over].compactMap { $0 }, w)
    }

    /// "Last 12 hours: 82% in range, 3% below, 15% above" (or "no data"): the window the chart shows.
    static func chart(_ data: CardData, _ g: GraphStyle, words w: CardWords) -> String {
        let hours = Int(g.window / 3600)
        let tir = GlucoseStats.timeInRange(
            data.readings, from: data.now - g.window, to: data.now, bands: g.bands.sane())
        if tir.empty { return w.chartEmpty(hours) }
        let (below, inRange, above) = GlucoseGraph.pct3(tir.below, tir.inRange, tir.above)
        return w.chart(hours, inRange, below, above)
    }

    /// The whole card: the glucose sentence (a card without a value says how old its chart is, as its pill does), the
    /// slots, the sensor's time left where the card shows it (in the chart's hour row or as the countdown ring over the
    /// main slot), then the chart summary. A glyph surface (the menu bar title) says the glucose sentence only.
    static func card(_ data: CardData, unit: GlucoseUnit, surface: CardSurface, style: CardStyle, words w: CardWords)
        -> String
    {
        let first: String? =
            style.value || surface.glyph
            ? value(data, unit: unit, surface: surface, style: style, words: w)
            : age(data, surface: surface, words: w)
        guard !surface.glyph else { return first ?? "" }
        let slots = style.value ? GlucoseCard.slotItems(data, style, max: Slots.maxCount) : []
        let spoken = slots.compactMap { slot($0, now: data.now, unit: unit, words: w) }
        let now = data.now
        let fr = Freshness.of(data.latest, now: now)
        let life = SensorBadge.look(style.sensor, now: now, latest: data.latest?.t, words: w).flatMap { s -> String? in
            // past its end the value's sentence says it already
            if s.pastEnd {
                let drawn = !style.value && GlucoseCard.sensorSpot(style, s, fr) == .graph
                return drawn ? pastEnd(now - s.end, words: w) : nil
            }
            return GlucoseCard.sensorSpot(style, s, fr) == .graph
                || (s.warmup == nil && !s.ended && !slots.isEmpty
                    && SensorLife.countdownFraction(end: s.end, now: now, hours: style.countdownHours) != nil)
                ? sensorLeft(s.end - now, words: w) : nil
        }
        // the pump's parts where the chart's hour row shows their stack: one sentence per badge, after the sensor's
        let parts =
            style.graph.flatMap { g in
                g.axisLabels ? data.pump.map { PumpBadges.items($0.parts, words: w, g).map(\.spoken) } : nil
            } ?? []
        let chart = style.graph.map { chart(data, $0, words: w) }
        // the chart's pump words after its summary; its active insulin only when no shape said it already
        let shape = slots.contains { if case .pump = $0 { true } else { false } }
        let pump = style.graph.flatMap { g in
            data.pump.flatMap {
                PumpArea.spoken(
                    $0, now: Int64(now), window: Int64(g.window), words: w, active: !shape && g.pumpArea,
                    line: g.pumpLine)
            }
        }
        return sentences(
            [first].compactMap { $0 } + spoken + [life].compactMap { $0 } + parts + [chart, pump].compactMap { $0 }, w)
    }

    /// A card without a value says how old its chart is, as the picture does (`Freshness.AgeMark`): "last reading
    /// 9:50" at every age, "old reading" too from 5 min, "no reading since 9:50" from 20 min (and once the chart is
    /// gone), "no readings yet" without any; a sensor that ended or is warming up says so, as the value's place does.
    static func age(_ data: CardData, surface: CardSurface, words w: CardWords) -> String? {
        let face = GlucoseCard.face(data, unit: .mgdl, surface: surface)
        switch face.state {
        case .ended, .warmingUp: return sensorState(data, words: w)
        default: if face.ended { return sensorState(data, words: w) }  // past its end: the reading's time, as any other
        }
        guard let t = data.latest?.t else { return w.noReadings }
        let time = Freshness.timeText(t, now: data.now)
        switch Freshness.of(data.latest, now: data.now).ageMark {
        case .none: return nil
        case .time: return w.lastReading(time)
        case .dimmed: return "\(w.lastReading(time)), \(w.old)"
        case .noReadings, .face: return w.noReadingSince(time) + (data.pause.map { ", " + w.paused($0) } ?? "")
        }
    }

    /// What the status pill says, in full words: the action an alert asks for, or the mute and its time left. Nothing
    /// when the card draws no pill (`StatusBadge.look`: none, or a mute that has ended).
    static func status(_ s: AlertStatus, now: TimeInterval, words w: CardWords) -> String? {
        guard StatusBadge.look(s, now: now, words: w) != nil else { return nil }
        switch s.current(at: now) {
        case .none: return nil
        case .needed(let k): return k == .low ? w.eatCarbs : w.takeInsulin
        case .taken(_, let tr, let until):
            let (l, one) = left(until - now)
            return tr.k == "carbs" ? w.lowAfterCarbs(l, one) : w.highAfterInsulin(l, one)
        case .paused(let k, let until):
            let (l, one) = left(until - now)
            return until >= AlertStatus.never ? w.sideForever(k == .low) : w.sideMuted(k == .low, l, one)
        case .muted(let until):
            let (l, one) = left(until - now)
            return until >= AlertStatus.never ? w.mutedForever : w.mutedLeft(l, one)
        }
    }

    /// A drawn slot in words (`metric`, `last`); nil for a ring without data (the card draws none).
    private static func slot(_ item: SlotItem, now: TimeInterval, unit: GlucoseUnit, words w: CardWords) -> String? {
        switch item {
        case let .metric(spec, m, _):
            guard !m.empty else { return nil }
            let text =
                spec.kind == .tir
                ? TirRing.text(m.tir, spec)
                : MetricGauge.text(spec.kind, m, unit: unit, locale: w.locale).0
            return metric(spec.kind, spec.range, window: spec.window, text: text, words: w)
        case let .last(info):
            return last(info, now: now, words: w)
        case let .pump(face, _, card):
            return pumpShape(face, card, now: Int64(now), words: w)
        case let .state(slot, _):
            return pumpState(slot, words: w)
        }
    }

    /// The active-insulin shape (contracts/graph/spoken/slots.json `shape`; A11y.pumpShape on Android; docs/50 "The
    /// active-insulin shape"): what it shows, in the order it is read: the active insulin ("Active insulin 2.4 units";
    /// a minus as the source sends it), then what goes in now ("0.8 units per hour", 0 while held, paused or stopped),
    /// or, on the shape alone, the state it wears (its icon or the stop: "insulin paused", "more insulin"); old data
    /// "old pump data, 22 min ago"; lost data "No pump data". The outside ring of the shape alone as a sentence of its
    /// own: a bolus by its count-up, an extended bolus by its time left.
    static func pumpShape(_ face: PumpFace, _ p: PumpCard, now: Int64, words w: CardWords) -> String {
        let s = w.pump
        if face.body == .missing { return s.noData }
        func units(_ n: String) -> String { w.units(n, n == "1") }
        // "−0.3" as the source sends it: a screen reader says "minus" for the plain sign
        func amount(_ v: Double) -> String {
            PumpAmount.of(v, locale: w.locale).replacingOccurrences(of: "\u{2212}", with: "-")
        }
        let head = w.floor.active(units(amount(p.iob ?? 0)))
        let f = w.floor
        let state: String?
        if face.strike {
            state = s.old + ", " + w.age(TimeInterval(now - p.numberT))
        } else if face.body == .stopped {
            state = f.stopped
        } else if let icon = face.icon {
            state =
                switch icon {
                case .paused: f.paused
                case .limited: f.limited
                case .manual: f.manual
                case .more: f.more
                case .less: f.less
                default: f.sleep
                }
        } else if face.underKind == .rate {
            state = s.rate(units(amount(p.flow == .flowing ? p.rate ?? 0 : 0)))
        } else {
            state = nil
        }
        var ring: String? = nil
        switch face.ringKind {
        case .bolus:
            ring = p.bolus.map { b in
                if let pct = b.percent { return s.bolusShare(w.floor.percent("\(Int(clamping: pct.rounded()))")) }
                return s.bolus(
                    w.decimal(String(format: "%.1f", b.delivered)), units(PumpAmount.of(b.programmed, locale: w.locale))
                )
            }
        case .extended:
            ring = p.extended.map { e in
                let (l, one) = left(TimeInterval(max(0, e.end - now)))
                return s.left(s.extended, l, one)
            }
        default: break
        }
        return
            ([w.sentence([head, state].compactMap { $0 }.joined(separator: ", "))]
            + [ring.map(w.sentence)].compactMap { $0 })
            .joined(separator: ". ")
    }

    /// A pump state's slot (contracts/graph/spoken/slots.json `state`; A11y.pumpState on Android): the state, its value
    /// or word, then its time left ("Less insulin, 150, 1 h 30 min left") or since ("Insulin paused for 15 min"); a
    /// bolus by its count-up ("Bolus going in, 3.0 of 6.5 units"); an extended bolus with what is still to come.
    static func pumpState(_ s: PumpSlot, words w: CardWords) -> String {
        let p = w.pump
        func units(_ n: String) -> String { w.units(n, n == "1") }
        let title: String
        switch s.kind {
        case .stopped: title = p.stopped
        case .pauseOver: title = p.pauseOver
        case .paused: title = p.paused
        case .bolus:
            return w.sentence(
                s.dose.map { p.bolus(s.detail ?? s.main, units($0)) } ?? p.bolusShare(s.detail ?? s.main))
        case .extended: title = p.extended
        case .limited: title = p.limited
        case .manual: title = p.manual
        case .more: title = p.more
        case .less: title = p.less
        case .sleep: title = p.sleep
        case .treatment: return ""
        }
        let detail: String? =
            s.kind == .extended
            ? s.detail.map { p.toCome(units($0)) }
            : s.detail.flatMap { $0.lowercased() == title.lowercased() ? nil : $0 }
        let head = [title, detail].compactMap { $0 }.joined(separator: ", ")
        if let l = s.leftS {
            let (text, one) = left(TimeInterval(l))
            return w.sentence(p.left(head, text, one))
        }
        if let since = s.sinceS, since >= 60 { return w.sentence(p.since(head, Durations.text(Int(since / 60)))) }
        return w.sentence(head)
    }

    /// A report slot by the number it draws (`text`: "86", "6.7"): "86% in range over 1 day", "GMI 6.7% over
    /// 14 days", "Average 141 over 1 day" (the unit is said once, by the value), "Variability 37% over 1 day".
    static func metric(_ kind: SlotKind, _ range: TirRange, window: TimeInterval, text: String, words w: CardWords)
        -> String
    {
        let number = w.decimal(text)
        let s = Int(window)
        let period = s % 86_400 == 0 ? w.days(s / 86_400) : w.hours(s / 3_600)
        let phrase =
            switch kind {
            // active insulin has its own sentence (`pumpShape`)
            case .iob: ""
            case .tir: range == .tight ? w.slotVeryGood(number, period) : w.slotInRange(number, period)
            case .gmi: w.slotGmi(number, period)
            case .average: w.slotAverage(number, period)
            case .cv: w.slotCv(number, period)
            }
        return w.sentence(phrase)
    }

    /// The last-treatment slot: "10 min ago, rapid insulin 3 units", then the carbs drawn inside it.
    static func last(_ info: LastTreatment.Info, now: TimeInterval, words w: CardWords) -> String {
        ([info.tr] + [info.carbs?.tr].compactMap { $0 })
            .map { w.sentence(treatment($0.k, amount: $0.a, age: now - $0.t, words: w)) }
            .joined(separator: ". ")
    }

    /// One treatment, its age first as the slot draws it (#206), then its kind and amount ("just now, carbs 45 grams",
    /// "10 min ago, note"); `last` makes it a sentence.
    static func treatment(_ k: String, amount: Double, age: TimeInterval, words w: CardWords) -> String {
        logged(k, amount: amount, at: w.age(age), words: w)
    }

    /// The same with its time in words of its own (`GraphMoment`: "2:12 PM, carbs 45 grams").
    static func logged(_ k: String, amount: Double, at time: String, words w: CardWords) -> String {
        let number = k == "carbs" ? AmountText.grams(amount) : AmountText.of(amount, locale: w.locale)
        switch k {
        case "rapid": return w.lastRapid(w.units(number, amount == 1), time)
        case "long": return w.lastLong(w.units(number, amount == 1), time)
        case "carbs": return w.lastCarbs(w.grams(number, amount == 1), time)
        default: return w.lastNote(time)
        }
    }

    /// "Sensor ends in 13 days" (whole days from 24 h, as the badge), "… in 5 h", "… in 45 min".
    private static func sensorLeft(_ s: TimeInterval, words w: CardWords) -> String {
        w.sensorEnds(span(Int(max(0, s)) / 60, w))
    }

    /// "Sensor 9 min past its end", `s` seconds after it (at least 1 min: its badge says "0m" then).
    private static func pastEnd(_ s: TimeInterval, words w: CardWords) -> String { w.sensorPastEnd(since(s, w)) }

    /// The time since a sensor's end, `s` seconds after it, in words: "9 min", "2 days"; at least 1 min.
    static func since(_ s: TimeInterval, _ w: CardWords) -> String { span(max(1, Int(s) / 60), w) }

    /// "13 days" (whole days from 24 h), "5 h 20 min", "45 min".
    private static func span(_ min: Int, _ w: CardWords) -> String {
        min >= 1440 ? w.days(min / 1440) : Durations.text(min)
    }

    /// The sensor's own states where the value goes: warming up (its time left) or ended.
    private static func sensorState(_ data: CardData, words w: CardWords) -> String {
        guard let s = SensorBadge.look(data.sensor, now: data.now, latest: data.latest?.t, words: w), !s.ended else {
            return w.sensorEnded(data.sensor?.renew ?? .here)
        }
        if s.waiting(now: data.now) { return w.almostReady }
        let (l, one) = left(s.readyAt - data.now)
        return w.warmingUp(l, one)
    }

    /// The time left of `s` seconds, partial minutes rounded up ("1 min" until it is over), and whether it is a single
    /// unit, for the plural it agrees with ("queda 1 h" / "quedan 1 h 30 min"; Android's `Durations.textQuantity`).
    private static func left(_ s: TimeInterval) -> (String, Bool) {
        let m = BadgeCopy.leftMin(s)
        return (Durations.text(m), (m >= 60 && m % 60 == 0 ? m / 60 : m) == 1)
    }

    private static func sentences(_ parts: [String], _ w: CardWords) -> String {
        parts.map(w.sentence).joined(separator: ". ")
    }
}

extension CardWords {
    /// A mode by its `name` as it arrived, else by what its `kind` does, as the card says it.
    public func modeName(_ name: String?, _ kind: OverrideKind) -> String { drawn.pumpMode(name, kind) }

    /// "80%", "80 %".
    public func percent(_ n: Int) -> String { floor.percent("\(n)") }
}

extension CardWords.Drawn {
    var pumpPaused: String { pump.paused }
    var pumpLimited: String { pump.limited }
    var pumpManual: String { pump.manual }
    var pumpExtended: String { pump.extended }

    /// A mode's word: the `name` her system sends, in this language when it is one of the systems' known words ("Temp
    /// Target" → "Obj. temporal"), her own names as they are; without one what the kind does (More insulin, Less insulin, Sleep)
    /// (Android `CardWords.pumpMode`).
    func pumpMode(_ name: String?, _ kind: OverrideKind) -> String {
        if let name {
            let key = String(
                name.lowercased().unicodeScalars.filter { CharacterSet.letters.contains($0) }.map(Character.init))
            if let w = pump.modes[key] { return w }
            if !name.trimmingCharacters(in: .whitespaces).isEmpty { return name }
        }
        return pump.modes[kind == .more ? "more" : kind == .sleep ? "sleep" : "less"]!
    }
}
