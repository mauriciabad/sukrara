// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The words of an alert notification in the user's language (English, Spanish): every Mac case of
/// `contracts/alerts/copy.json`, the words Android writes too (`AlertCopyTests`; the state lines are `MuteCopy`'s).
/// Self-contained: the value, the direction and what it means, readable on the lock screen without opening the app.
struct AlertText: Equatable {
    typealias Language = AppLanguage

    let language: Language
    /// The unit every number is written in (`general.unit`; contracts/settings/units.json).
    var unit: GlucoseUnit = .mgdl
    /// The age the newest reading turns old at (`GraphReading.stale`, nil = 5 min): the value's look is the card's.
    var stale: TimeInterval?
    /// The locale the numbers are written in (`preferred`: this Mac's, as everywhere else), nil = the language's.
    var numbers: Locale?

    /// The first preferred language Sukrara speaks, else English.
    static func preferred(_ languages: [String] = Locale.preferredLanguages) -> AlertText {
        let spoken = languages.lazy
            .compactMap { Locale(identifier: $0).language.languageCode?.identifier }
            .compactMap(Language.init(rawValue:))
            .first
        let language = spoken ?? .en
        return AlertText(language: language, numbers: language.locale)
    }

    /// Why no data comes, when the source knows it and it isn't an error (contracts/alerts/copy.json `why`): LibreView's
    /// maintenance, `ends` its end as the clock writes it (nil = none known); a follower reading another version than
    /// the wearer's (docs/48), `thisApp` = this Mac updates (*Update*), else the wearer's. The alert still rings on time.
    enum Why: Equatable, Sendable {
        case maintenance(ends: String?)
        case update(thisApp: Bool)
        /// A follower's no data (#265): which side is quiet, the wearer's phone (`phone`) or its source (`sensor`,
        /// `phoneApp`, `nightscout`, `libreLinkUp`, `miniMed`: contracts/sources/status.json).
        case wearer(from: String)
        /// The iPhone's own sensor turns it away: another phone or app scanned it, `isSure` once it has done so again and again.
        case elsewhere(isSure: Bool)
        /// The iPhone's own sensor says nothing, and nothing says why.
        case silent
    }

    /// Another phone has the iPhone's sensor, or may have it. One that took it without a word can't be told from one out of
    /// reach: after an hour without readings both are said. The body then says what helps, and *Forget This Sensor* is there.
    static func mayBeElsewhere(_ f: AlertFiring, _ why: Why?, now: Date) -> Bool {
        guard f.kind == .noData else { return false }
        return switch why {
        case .elsewhere: true
        case .silent: f.reading.map { now.timeIntervalSince($0.at) >= silentTakes } ?? false
        case .maintenance, .update, .wearer, nil: false
        }
    }
    nonisolated static let silentTakes: TimeInterval = 3600

    /// The notification title: the headline only (the same words on every platform, contracts/alerts/SPEC.md §1).
    func title(_ f: AlertFiring) -> String { headline(f) }

    /// The title with why no data comes: "No data · LibreView maintenance", "No data · update Sukrara".
    func title(_ f: AlertFiring, escalated: Bool, why: Why?) -> String {
        guard f.kind == .noData, let why, why != .silent else { return title(f, escalated: escalated) }
        let en = language == .en
        let context =
            switch why {
            case .maintenance: en ? "LibreView maintenance" : "mantenimiento de LibreView"
            case .update(thisApp: true): en ? "update Sukrara" : "actualiza Sukrara"
            case .update(thisApp: false):
                en ? "their Sukrara needs an update" : "su Sukrara necesita actualizarse"
            case .wearer(let from):
                StatusWords(language).alertFrom(from == "phone" ? nil : from)
            case .elsewhere(isSure: true): en ? "another phone has the sensor" : "otro móvil tiene el sensor"
            case .elsewhere(isSure: false):
                en ? "another phone may have the sensor" : "puede que otro móvil tenga el sensor"
            case .silent: ""
            }
        return headline(f) + " · " + context
    }

    /// The body with why no data comes: the maintenance's end first when known ("Until 23:00 · last reading 22:04 ·
    /// 72 mg/dL"), else the usual body; with a sensor elsewhere, what ends that.
    func body(_ f: AlertFiring, now: Date, why: Why?) -> String {
        if Self.mayBeElsewhere(f, why, now: now) {
            let en = language == .en
            let ends =
                if why == .elsewhere(isSure: true) {
                    en
                        ? "Forget it here, or scan it to read it here again: the other one then stops."
                        : "Olvídalo aquí, o escanéalo para volver a leerlo aquí: el otro dejará de leerlo."
                } else {
                    en
                        ? "If another phone reads it now, forget it here. If not, open Sukrara near the sensor."
                        : "Si ahora lo lee otro móvil, olvídalo aquí. Si no, abre Sukrara junto al sensor."
                }
            return body(f, now: now) + "\n" + ends
        }
        if f.kind == .noData, why == .silent {
            // swiped away, or after a restart, only opening it helps, and near the sensor it is no wrong advice in any other case
            return body(f, now: now) + "\n"
                + (language == .en
                    ? "Nothing here warns you of a low now. Open Sukrara near the sensor."
                    : "Ahora aquí nada te avisa de una baja. Abre Sukrara junto al sensor.")
        }
        guard f.kind == .noData, case .maintenance(let ends?) = why, let r = f.reading else {
            return body(f, now: now)
        }
        let at = Freshness.timeText(r.at.timeIntervalSince1970, now: now.timeIntervalSince1970)
        return language == .en
            ? "Until \(ends) · last reading \(at) · \(value(r))"
            : "Hasta las \(ends) · última lectura \(at) · \(value(r))"
    }

    /// A follower's title for the wearer's very low nobody answered on the wearer's phone (#39).
    func title(_ f: AlertFiring, escalated: Bool) -> String {
        guard escalated else { return headline(f) }
        return headline(f) + (language == .en ? " · no response" : " · sin respuesta")
    }

    /// The body (registered glyph surface `alert-notification`, contracts/graph/surfaces): the value and arrow
    /// (`69 mg/dL ↘`), with the rate for falling / rising fast (`· falling 2.4 mg/dL/min`, `· falling 0.13
    /// mmol/L/min`), and for no data when the last reading came and its value. The reading's look at `now` is the card's
    /// (`GlucoseCard.face`): once late its time follows (`69 mg/dL ↘ · 14:05`); once old the ring replaces the arrow
    /// and the rate goes (a notification can't strike text through; Android does). Never the threshold, never a made-up
    /// number: the sensor's LO / HI as such (not its stored 39 / 401), and without a reading it says so.
    func body(_ f: AlertFiring, now: Date) -> String {
        let en = language == .en
        if f.kind == .noData {
            // a source that never delivered a reading: nothing to count from but its start, nothing to show
            guard let r = f.reading else { return en ? "No reading yet" : "Aún no hay lecturas" }
            // when it came, not "for 20 min": a time never goes out of date on a notification left up
            let at = Freshness.timeText(r.at.timeIntervalSince1970, now: now.timeIntervalSince1970)
            return en ? "Last reading \(at) · \(value(r))" : "Última lectura \(at) · \(value(r))"
        }
        guard let r = f.reading else { return en ? "No recent reading" : "Sin lectura reciente" }
        let look = Self.look(r, now: now, stale: stale)
        let shown = "\(value(r)) \(look.arrowText ?? "")"
        var text = shown
        if !look.strike, let rate = r.rate, f.kind == .fallingFast || f.kind == .risingFast {
            let amount = "\(unit.rateText(abs(rate), locale: locale)) \(unit.rateSymbol)"
            switch (language, f.kind) {
            case (.en, .fallingFast): text = "\(shown) · falling \(amount)"
            case (.en, _): text = "\(shown) · rising \(amount)"
            case (.es, .fallingFast): text = "\(shown) · baja \(amount)"
            case (.es, _): text = "\(shown) · sube \(amount)"
            }
        }
        guard look.fresh != .fresh else { return text }
        return text + " · " + Freshness.timeText(r.at.timeIntervalSince1970, now: now.timeIntervalSince1970)
    }

    /// `r`'s look at `now`, old from `stale` (the newest reading's, nil = 5 min), the card's: the alert notification's
    /// surface asks `GlucoseCard.face` as itself.
    static func look(_ r: GlucoseSample, now: Date, stale: TimeInterval? = nil) -> GlucoseLook {
        let data = CardData(
            readings: [
                GraphReading(t: r.at.timeIntervalSince1970, v: r.mgdl, rate: r.rate, band: r.band, stale: stale)
            ],
            now: now.timeIntervalSince1970)
        return GlucoseCard.face(data, unit: .mgdl, surface: .alertNotification)
    }

    private var locale: Locale { numbers ?? Locale(identifier: language.rawValue) }

    /// `69 mg/dL` / `3,8 mmol/L` (the user's unit, the language's decimal separator), or the sensor's LO / HI with what
    /// it means, the bound in the unit.
    private func value(_ r: GlucoseSample) -> String {
        func shown(_ mgdl: Int) -> String { "\(unit.format(mgdl, locale: locale)) \(unit.symbol)" }
        if r.isLo {
            let b = shown(GlucoseRange.floor)
            return language == .en ? "LO · below \(b)" : "LO · por debajo de \(b)"
        }
        if r.isHi {
            let b = shown(GlucoseRange.ceiling)
            return language == .en ? "HI · above \(b)" : "HI · por encima de \(b)"
        }
        return shown(Int(r.mgdl.rounded()))
    }

    /// The headline in the language (English: the engine's SPEC copy; highs never suggest more insulin).
    func headline(_ f: AlertFiring) -> String {
        guard language == .es else { return f.headline }
        let base: String
        switch f.kind {
        case .veryLow: base = "Muy baja"
        case .low: base = "Baja"
        case .high: base = "Alta"
        case .veryHigh: base = "Muy alta"
        case .extremelyHigh: base = "Extremadamente alta"
        case .fallingFast: base = "Bajada rápida"
        case .risingFast: base = "Subida rápida"
        case .noData: base = "Sin datos"
        }
        guard f.treated > 0, f.kind.group == .level else { return base }
        if f.kind.isLowSide { return base + (f.treated == 1 ? " · come más" : " · vuelve a comer") }
        return base + (f.treated == 1 ? " · sigue tras la insulina" : " · sigue tras más insulina")
    }

    /// *Sensor ended* (SPEC §10, copy.json `sensor_ended`; not `sure`: `sensor_ended_unsure`).
    func sensorEnded(sure: Bool) -> String {
        guard sure else { return language == .en ? "No readings" : "Sin lecturas" }
        return language == .en ? "Sensor ended" : "Sensor finalizado"
    }

    func sensorEndedBody(sure: Bool) -> String {
        guard sure else {
            return language == .en
                ? "The last sensor known reached its end. A new one may have started."
                : "El último sensor conocido llegó a su fin. Puede que ya haya empezado otro."
        }
        return language == .en
            ? "No readings until a new sensor starts." : "No hay lecturas hasta que empiece un sensor nuevo."
    }

    /// A follower's notification title for the wearer's pump alarm (SPEC §8, copy.json `pump_headline`).
    func pumpHeadline(_ k: PumpAlertKind) -> String {
        let en = language == .en
        switch k {
        case .stopped: return en ? "Insulin stopped" : "Insulina detenida"
        case .blocked: return en ? "Insulin flow blocked" : "Flujo de insulina bloqueado"
        case .empty: return en ? "No insulin left" : "Sin insulina"
        case .insulinLow: return en ? "Insulin low" : "Queda poca insulina"
        case .batteryLow: return en ? "Pump battery low" : "Batería de la bomba baja"
        case .automation: return en ? "Automation off" : "Modo automático desactivado"
        case .bg: return en ? "Fingerstick needed" : "Hace falta una glucemia capilar"
        }
    }

    /// Its body: what the wearer does on the pump, per pump alarm (copy.json `pump_body`; nil = not one a follower
    /// hears).
    func pumpBody(_ alarm: AlarmKind) -> String? {
        let en = language == .en
        switch alarm {
        case .deliveryStopped: return en ? "Restart it on the pump" : "Hay que reanudarla en la bomba"
        case .batteryEmpty:
            return en ? "Battery empty · change or charge it" : "Batería agotada · hay que cambiarla o cargarla"
        case .podExpired: return en ? "Pod expired · change the pod" : "Pod caducado · hay que cambiar el pod"
        case .siteDetached:
            return en ? "The set came off · change the set" : "El set se ha soltado · hay que cambiar el set"
        case .occlusion:
            return en
                ? "Check glucose and change the set or pod" : "Hay que revisar la glucosa y cambiar el set o el pod"
        case .insulinEmpty:
            return en
                ? "Refill the reservoir or change the pod" : "Hay que rellenar el reservorio o cambiar el pod"
        case .insulinLow:
            return en
                ? "Refill the reservoir or change the pod soon"
                : "Pronto habrá que rellenar el reservorio o cambiar el pod"
        case .batteryLow: return en ? "Change or charge it soon" : "Pronto habrá que cambiarla o cargarla"
        case .automationExit: return en ? "Turn it back on at the pump" : "Hay que reactivarlo en la bomba"
        case .bgRequired:
            return en
                ? "Enter it on the pump to stay automatic"
                : "Hay que introducirla en la bomba para seguir en automático"
        case .pumpLinkLost, .sensorSignal, .other: return nil
        }
    }

    /// The muted note: "Lows muted" / "Until 10:42" (`MuteCopy`, contracts/alerts/copy.json).
    func mutedTitle(_ side: AlertSide) -> String { MuteCopy.notificationTitle(side, language) }

    func mutedBody(until: String) -> String { MuteCopy.notificationText(until: until, language) }

    /// Settings › Alerts › Send Test Alert: "Test · Low".
    func testTitle(_ f: AlertFiring) -> String { "\(language == .en ? "Test" : "Prueba") · \(title(f))" }

    // Action titles: HIG title case in English, a short name for the result, never an ellipsis (the owner's review,
    // 2026-11-14: Treatment opens a window without one, so the ellipsis no longer meant anything).
    var mute: String { language == .en ? "Mute" : "Silenciar" }
    var muteButton: String { language == .en ? "Mute" : "Silenciar" }
    var mutePlaceholder: String { "30 min, 1 h, 2 h" }
    #if os(iOS)
        // GLOSSARY.md's words, which the iPhone's own pages have already
        var remindLess: String { language == .en ? "Repeat Less" : "Repetir menos" }
        var remindAsUsual: String { language == .en ? "Repeat as Usual" : "Repetir como siempre" }
    #else
        var remindLess: String { language == .en ? "Remind Less" : "Avisar menos" }
        var remindAsUsual: String { language == .en ? "Remind as Usual" : "Avisar como siempre" }
    #endif
    var unmute: String { language == .en ? "Unmute" : "Reactivar" }

    // the unexplained-high checklist (contracts/alerts/SPEC.md §9): never a dose
    var highCheckTitle: String { language == .en ? "Still high after your bolus" : "Sigue alta tras tu bolo" }
    var highCheckBody: String {
        language == .en
            ? "Site: wet, sore, red, or the cannula out?\nTubing or pod: air, a kink, a leak?\n"
                + "Ketones: test them, and follow your care team’s plan."
            : "Zona: ¿mojada, dolorida, roja o la cánula fuera?\nTubo o pod: ¿aire, un pliegue, una fuga?\n"
                + "Cetonas: mídelas y sigue el plan de tu equipo médico."
    }
    var highCheckChanged: String { language == .en ? "Set Changed" : "Equipo cambiado" }
    var highCheckOff: String { language == .en ? "Turn Off" : "Desactivar" }
    var treatment: String { language == .en ? "Treatment" : "Tratamiento" }
    var update: String { language == .en ? "Update" : "Actualizar" }
    var forget: String { language == .en ? "Forget This Sensor" : "Olvidar este sensor" }
}
