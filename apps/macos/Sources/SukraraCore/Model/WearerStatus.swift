// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The wearer's source status as a follower keeps it (#265, PROTOCOL-v2 "Source status", contracts/sources/status.json):
/// where the wearer's phone gets the glucose (`src`, a sources.json id), how that is going (`st`), the sensor family
/// when the phone reads it itself (`sensor`), LibreView's maintenance end (`until`, epoch s), the most seconds to the
/// phone's next sign of life (`every`) and when the phone said it (`at`, the event's `created_at`). Unknown values are
/// kept as sent and shown as unknown. Android `StatusPayload` + `WearerSource`.
public struct WearerStatus: Codable, Sendable, Equatable {
    public var src: String
    public var st: String
    public var sensor: String?
    public var until: Int?
    public var every: Int
    public var at: Int

    public init(src: String, st: String, sensor: String? = nil, until: Int? = nil, every: Int = 300, at: Int) {
        self.src = src
        self.st = st
        self.sensor = sensor
        self.until = until
        self.every = every
        self.at = at
    }

    public static let everyDefault = 300
    public static let everyMin = 60
    public static let everyMax = 3600
    /// How late past `2 × every` a phone still counts as heard (status.json `grace_s`).
    public static let grace = 120

    /// The states that bring readings (status.json `fine`).
    public static let fine: Set<String> = ["live", "late", "connecting", "warmingUp"]

    /// Every `st` of status.json `states`.
    public static let states: Set<String> = fine.union([
        "noReadings", "bluetoothOff", "twoApps", "scanNeeded", "pairAgain", "needsThem", "ended", "noSensor",
        "monitoringStopped", "clockBehind", "appMissing", "appUnreachable", "appRefused", "noNewReadings", "offline",
        "unreachable", "signedOut", "rateLimited", "actionNeeded", "notShared", "stopped", "maintenance",
        "notificationAccess", "pumpOutOfRange", "pumpAppQuiet", "pumpAppChanged",
        "dexcomAccess", "dexcomMissing", "dexcomQuiet", "dexcomChanged", sameNumber, oldNumber, unsureNumber,
    ])

    /// The Dexcom app keeps showing the last reading's number, and it can be a steady one (`SameNumberBelief`).
    public static let sameNumber = "dexcomSame"
    /// The same, and it can't be a steady one: LOW, HIGH, a slanted arrow.
    public static let oldNumber = "dexcomOld"
    /// It still shows a possible low of unknown age, which came as an alert event.
    public static let unsureNumber = "dexcomUnsure"

    /// The sources a wearer shares from (status.json `sources`).
    public static let sources = [
        "sensor", "phoneApp", "nightscout", "libreLinkUp", "miniMed", "dexcomApp", "dexcomShare",
    ]

    /// A known state that says why nothing comes.
    public var problem: Bool { Self.states.contains(st) && !Self.fine.contains(st) }

    /// `every` as a follower uses it: missing = 300, clamped to 60…3600.
    public static func everyOf(_ every: Int?) -> Int { min(max(every ?? everyDefault, everyMin), everyMax) }

    /// The wearer's phone is connected (status.json `connected`): heard (`heardAt`, epoch s; nil = never) within
    /// `2 × every + 120` s of `now`.
    public static func connected(heardAt: Int?, every: Int?, now: Int) -> Bool {
        guard let heardAt else { return false }
        return now - heardAt <= 2 * everyOf(every) + grace
    }

    /// When the wearer's phone was last heard: the newest of the newest reading's time and the status's, never later
    /// than now. nil = never.
    public static func heard(reading: Int?, status: WearerStatus?, now: Int) -> Int? {
        let newest = [reading, status?.at].compactMap { $0 }.max()
        return newest.map { min($0, now) }
    }
}

/// What a follower says when the wearer's readings don't come (status.json `reasons`).
public enum WearerQuiet: Codable, Sendable, Equatable {
    /// The wearer's phone isn't heard: `since` = when it last was (epoch s), nil = never.
    case silent(since: TimeInterval?)
    /// The phone is connected (heard at `heardAt`) and its source says why nothing comes, or (a fine or unknown state)
    /// its readings simply haven't arrived here.
    case source(WearerStatus, heardAt: TimeInterval)

    /// The reason for `status` at `now` with the phone last heard at `heardAt` (epoch s).
    public static func of(status: WearerStatus?, heardAt: Int?, now: Int) -> WearerQuiet {
        guard let status, let heardAt, WearerStatus.connected(heardAt: heardAt, every: status.every, now: now) else {
            return .silent(since: heardAt.map(TimeInterval.init))
        }
        return .source(status, heardAt: TimeInterval(heardAt))
    }

    /// The no-data alert's headline context (status.json `alert`, copy.json `why`): `phone` when not heard,
    /// `maintenance` for LibreView's, the source's id for another problem, nil for a fine or unknown state.
    public var alert: String? {
        switch self {
        case .silent: return "phone"
        case .source(let s, _):
            guard s.problem else { return nil }
            if s.st == "maintenance" { return "maintenance" }
            return WearerStatus.sources.contains(s.src) ? s.src : "phone"
        }
    }
}

/// The follower's words for the wearer's source (contracts/sources/status.json `sources`, `phone`, `sensors`,
/// `states`, `words`), in the two languages Sukrara speaks: the panel, the widget, the alert and Settings use these
/// (`StatusWordsTests` checks them against the contract).
public struct StatusWords: Sendable {
    public let language: AppLanguage

    public init(_ language: AppLanguage = .current) { self.language = language }

    private var en: Bool { language == .en }

    /// The source's name (Settings' row), nil for an unknown one.
    public func name(_ src: String) -> String? {
        switch src {
        case "sensor": en ? "Sensor, read by Sukrara" : "Sensor, leído por Sukrara"
        case "phoneApp": "Juggluco"
        case "nightscout": "Nightscout"
        case "libreLinkUp": "LibreLinkUp"
        case "miniMed": "MiniMed"
        case "dexcomApp": en ? "Dexcom app" : "App Dexcom"
        case "dexcomShare": "Dexcom Share"
        default: nil
        }
    }

    /// The source after "No readings from" and "nothing from"; an unknown one, and the phone, is "their phone".
    public func from(_ src: String?) -> String {
        switch src {
        case "sensor": en ? "their sensor" : "su sensor"
        case "phoneApp": "Juggluco"
        case "nightscout": en ? "their Nightscout site" : "su sitio de Nightscout"
        case "libreLinkUp": "LibreLinkUp"
        case "miniMed": "MiniMed"
        case "dexcomApp": en ? "their Dexcom app" : "su app Dexcom"
        case "dexcomShare": "Dexcom Share"
        default: en ? "their phone" : "su móvil"
        }
    }

    /// The sensor family's name (brand names: the same in both languages), nil for an unknown one.
    public static func sensor(_ family: String?) -> String? {
        switch family {
        case "libre3": "FreeStyle Libre 3"
        case "dexcom-g7": "Dexcom G7"
        case "dexcom-g6": "Dexcom G6"
        case "accu-chek-smartguide": "Accu-Chek SmartGuide"
        case "aidex-x": "AiDEX X"
        default: nil
        }
    }

    /// Why nothing comes, for a problem state; nil for a fine or unknown one.
    public func why(_ st: String) -> String? {
        switch st {
        case "noReadings":
            en
                ? "The sensor may be out of range of their phone."
                : "Puede que el sensor esté fuera del alcance de su móvil."
        case "bluetoothOff": en ? "Bluetooth is off on their phone." : "El Bluetooth de su móvil está apagado."
        case "twoApps":
            en ? "Another app on their phone has the sensor too." : "Otra app de su móvil también tiene el sensor."
        case "scanNeeded":
            en ? "They need to scan the sensor with their phone." : "Tienen que escanear el sensor con su móvil."
        case "pairAgain": en ? "They need to pair the sensor again." : "Tienen que volver a emparejar el sensor."
        case "needsThem":
            en ? "Sukrara on their phone needs them to do something." : "Sukrara en su móvil necesita que hagan algo."
        case "ended": en ? "The sensor has ended." : "El sensor ha terminado."
        case "noSensor":
            en ? "Their phone has no sensor set up." : "Su móvil no tiene ningún sensor configurado."
        case "monitoringStopped":
            en
                ? "Android stopped Sukrara on their phone; opening Sukrara resumes it."
                : "Android detuvo Sukrara en su móvil; al abrir Sukrara se reanuda."
        case "clockBehind":
            en
                ? "Their phone's clock is behind, so it drops the new readings."
                : "El reloj de su móvil va atrasado, así que descarta las lecturas nuevas."
        case "appMissing": en ? "Juggluco isn't installed on their phone." : "Juggluco no está instalado en su móvil."
        case "appUnreachable":
            en
                ? "Juggluco doesn't answer: its web server may be off."
                : "Juggluco no responde: puede que su servidor web esté apagado."
        case "appRefused":
            en
                ? "Juggluco refuses Sukrara: the API secrets differ."
                : "Juggluco rechaza Sukrara: los secretos de la API no coinciden."
        case "noNewReadings": en ? "It answers, but has nothing new." : "Responde, pero no tiene nada nuevo."
        case "offline": en ? "Their phone has no internet." : "Su móvil no tiene internet."
        case "unreachable": en ? "It doesn't answer their phone." : "No responde a su móvil."
        case "signedOut":
            en
                ? "It signed their phone out: they sign in again in Sukrara."
                : "Cerró la sesión de su móvil: tienen que volver a iniciarla en Sukrara."
        case "rateLimited":
            en
                ? "It asked their phone to wait; it tries again by itself."
                : "Pidió a su móvil que espere; lo vuelve a intentar solo."
        case "actionNeeded":
            en ? "It asks them to accept new terms in its app." : "Les pide aceptar condiciones nuevas en su app."
        case "notShared": en ? "No one shares with their account any more." : "Ya nadie comparte con su cuenta."
        case "stopped":
            en
                ? "It stopped answering Sukrara; an update of Sukrara may fix it."
                : "Dejó de responder a Sukrara; una actualización de Sukrara puede arreglarlo."
        case "maintenance":
            en
                ? "LibreView is down for maintenance; it comes back by itself."
                : "LibreView está en mantenimiento; vuelve solo."
        case "notificationAccess":
            en
                ? "Sukrara on their phone can't read MiniMed Mobile's notification."
                : "Sukrara en su móvil no puede leer la notificación de MiniMed Mobile."
        case "pumpOutOfRange":
            en ? "Their pump is out of range of their phone." : "Su bomba está fuera del alcance de su móvil."
        case "pumpAppQuiet":
            en ? "MiniMed Mobile on their phone isn't posting." : "MiniMed Mobile no publica nada en su móvil."
        case "pumpAppChanged":
            en
                ? "Sukrara can't read MiniMed Mobile since its update."
                : "Sukrara no puede leer MiniMed Mobile desde su actualización."
        case "dexcomAccess":
            en
                ? "Sukrara on their phone can't read the Dexcom app's notification."
                : "Sukrara en su móvil no puede leer la notificación de la app Dexcom."
        case "dexcomMissing":
            en ? "The Dexcom app isn't installed on their phone." : "La app Dexcom no está instalada en su móvil."
        case "dexcomQuiet":
            en
                ? "The Dexcom app on their phone shows no notification with the glucose."
                : "La app Dexcom no muestra ninguna notificación con la glucosa en su móvil."
        case "dexcomChanged":
            en
                ? "Sukrara can't read the Dexcom app since its update."
                : "Sukrara no puede leer la app Dexcom desde su actualización."
        case WearerStatus.sameNumber:
            en
                ? "The Dexcom app on their phone keeps showing the same number: steady, or the sensor is out of range."
                : "La app Dexcom de su móvil sigue mostrando el mismo número: está estable o el sensor está fuera de alcance."
        case WearerStatus.oldNumber:
            en
                ? "The Dexcom app on their phone keeps showing the same number: it can be old."
                : "La app Dexcom de su móvil sigue mostrando el mismo número: puede ser antiguo."
        case WearerStatus.unsureNumber:
            en
                ? "The Dexcom app on their phone shows a number of unknown age."
                : "La app Dexcom de su móvil muestra un número de antigüedad desconocida."
        default: nil
        }
    }

    /// "LibreView is down for maintenance until 23:00." (`until` as the clock writes it).
    public func maintenanceUntil(_ until: String) -> String {
        en ? "LibreView is down for maintenance until \(until)." : "LibreView está en mantenimiento hasta las \(until)."
    }

    /// "Their phone is connected: last heard 10:12."
    public func connected(_ time: String) -> String {
        en ? "Their phone is connected: last heard \(time)." : "Su móvil está conectado: última señal \(time)."
    }

    public var titleSilent: String { en ? "No readings from their phone" : "No llegan lecturas de su móvil" }
    public var titleNotArriving: String { en ? "Readings aren't arriving" : "Las lecturas no llegan" }
    /// "No readings from LibreLinkUp" (an unknown source: "from their phone").
    public func titleSource(_ src: String?) -> String {
        en ? "No readings from \(from(src))" : "Sin lecturas de \(from(src))"
    }

    public func silent(_ time: String) -> String {
        en
            ? "Last heard \(time). Their phone may be off, offline or out of battery."
            : "Última señal \(time). Puede que su móvil esté apagado, sin conexión o sin batería."
    }

    public var silentNever: String {
        en
            ? "Nothing heard yet. Their phone may be off, offline or out of battery."
            : "Aún no ha llegado nada. Puede que su móvil esté apagado, sin conexión o sin batería."
    }

    public func notArriving(_ src: String?) -> String {
        en
            ? "Their phone gets readings from \(from(src)), but they haven't arrived here."
            : "Su móvil recibe lecturas de \(from(src)), pero no han llegado aquí."
    }

    public var rowSource: String { en ? "Their source" : "Su fuente" }
    public var rowSensor: String { "Sensor" }
    public var rowFine: String { en ? "Working" : "Funciona" }

    /// The no-data alert's context for a source: "nothing from LibreLinkUp".
    public func alertFrom(_ src: String?) -> String { en ? "nothing from \(from(src))" : "nada de \(from(src))" }

    /// The reason's title and body (status.json `reasons`): `time` = when the phone was last heard as the card writes
    /// a time, `until` = LibreView maintenance's end as the clock writes it.
    public func reason(_ quiet: WearerQuiet, time: (TimeInterval) -> String, until: (Int) -> String)
        -> (title: String, body: String)
    {
        switch quiet {
        case .silent(let since):
            return (titleSilent, since.map { silent(time($0)) } ?? silentNever)
        case .source(let s, let heardAt):
            let line = connected(time(heardAt))
            guard s.problem else { return (titleNotArriving, notArriving(s.src) + " " + line) }
            let reason =
                s.st == "maintenance" && s.until != nil ? maintenanceUntil(until(s.until!)) : (why(s.st) ?? "")
            return (titleSource(s.src), reason + " " + line)
        }
    }

    /// How the source is doing in Settings' row: *Working* for a fine state, else why (an unknown state: nothing).
    public func state(_ s: WearerStatus, until: (Int) -> String) -> String? {
        if WearerStatus.fine.contains(s.st) { return rowFine }
        if s.st == "maintenance", let u = s.until { return maintenanceUntil(until(u)) }
        return why(s.st)
    }
}
