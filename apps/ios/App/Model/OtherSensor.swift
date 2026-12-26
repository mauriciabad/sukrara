// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A sensor of another brand that this iPhone reads itself. **Nobody has held a real one to Sukrara yet**: wherever one is chosen or
/// read, the screens say so (`isTried`).
nonisolated enum OtherSensorFamily: String, Codable, CaseIterable, Identifiable, Sendable {
    // Android's `SensorProfile.id`s
    case dexcomG7 = "dexcom-g7"
    case dexcomG7Long = "dexcom-g7-15"
    case smartGuide = "accu-chek-smartguide"

    var id: String { rawValue }

    /// Whether anybody has read a real one with Sukrara: the one switch for every *Not Tried Yet*.
    var isTried: Bool { false }

    /// A brand's name: the same in every language.
    var name: String {
        switch self {
        case .dexcomG7: "Dexcom G7 / ONE+"
        case .dexcomG7Long: "Dexcom G7 15 Day / Stelo"
        case .smartGuide: "Accu-Chek SmartGuide"
        }
    }

    var look: SensorLook {
        switch self {
        case .dexcomG7, .dexcomG7Long: .dexcomG7
        case .smartGuide: .smartguide
        }
    }

    /// Those whose driver is linked (`BrandSensor.profiles`): the SmartGuide's isn't yet, so it can't be chosen.
    static let readHere: [OtherSensorFamily] = [.dexcomG7, .dexcomG7Long]

    /// Its maker's app opens it, and Sukrara listens beside that app.
    var isReadAlong: Bool { self != .smartGuide }

    /// Without a reading for so long its silence is worth a word: it sends one every five minutes, and one may be missed.
    var quietAfter: TimeInterval { 11 * 60 }

    /// Who measured its readings, by contracts/sources: the 15-day G7 is a G7 to whoever gets them.
    var reader: String { self == .dexcomG7Long ? OtherSensorFamily.dexcomG7.rawValue : rawValue }

    /// This build has Android's drivers in it (docs/DEVELOPMENT.md).
    static var isInThisBuild: Bool {
        #if canImport(SukraraKotlin)
            true
        #else
            false
        #endif
    }
}

/// The histories of this iPhone's own sensors: a Libre 3's, and one for each other kind. So whatever of them leaves the iPhone says
/// which sensor measured it, also when it waited and another kind is worn by then.
nonisolated enum OwnSensors {
    static let libre3 = "sensor-own"

    static func history(_ family: OtherSensorFamily?) -> String { family.map { "sensor-" + $0.reader } ?? libre3 }

    static var histories: [String] {
        var all = [libre3]
        for one in OtherSensorFamily.allCases.map(history) where !all.contains(one) { all.append(one) }
        return all
    }

    /// Who measured what is in `history`, by contracts/sources.
    static func reader(_ history: String?) -> String {
        OtherSensorFamily.allCases.first { Self.history($0) == history }?.reader ?? "libre3"
    }
}

/// How a sensor of another brand stands while it gives no reading.
nonisolated struct OtherSensor: Equatable, Sendable {
    enum State: Hashable, Sendable {
        case searching
        /// Still searching, and it should have shown up by now.
        case notFound
        /// Found, and its first reading is to come.
        case found
        /// iOS asks for the PIN of its cap, or will.
        case enterPin
        /// Its maker's app has no session with it.
        case waitsForApp
        /// Nobody has started its session.
        case noSession
        /// It started then, long before it was chosen here.
        case isItYours(Date)
        case calibration
        case temporary
        case sensorError
        case noNumber
        case refused
        case wrongPin
        /// What was kept of it can't be read any more.
        case unreadable

        /// Nothing is wrong yet: it is on its way to the first reading.
        var isOnItsWay: Bool { [.searching, .found, .enterPin].contains(self) }
        /// It is given up until the person sets it up again.
        var needsSetUp: Bool { [.refused, .wrongPin, .unreadable].contains(self) }
    }

    var state: State
    var family: OtherSensorFamily
}

/// The public form for how such a sensor goes (`.github/ISSUE_TEMPLATE/sensor-feedback.yml`), with nothing of the person in it.
nonisolated enum OtherSensorFeedback {
    static func issue(_ family: OtherSensorFamily, version: String, ios: String) -> URL? {
        var url = URLComponents(string: "https://github.com/mauriciabad/sukrara/issues/new")
        url?.queryItems = [
            .init(name: "template", value: "sensor-feedback.yml"),
            .init(name: "title", value: "Sensor feedback: \(family.name) (iPhone)"),
            .init(name: "sensor", value: family.name),
            .init(name: "app-version", value: "Sukrara for iPhone \(version)"),
            .init(name: "android", value: "iOS \(ios)"), .init(name: "phone", value: "iPhone"),
        ]
        return url?.url
    }
}

nonisolated extension LocalizedStringResource {
    static func sensors(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Sensors")
    }
}

nonisolated extension Words {
    static func title(_ sensor: OtherSensor) -> String {
        let name = sensor.family.name
        return switch sensor.state {
        case .searching: String(localized: .sensors("Looking for your \(name)"))
        case .notFound: String(localized: .sensors("Your \(name) isn't found yet"))
        case .found: String(localized: .sensors("Found your \(name)"))
        case .enterPin: String(localized: .sensors("Type the PIN of the sensor's cap"))
        case .waitsForApp: String(localized: .sensors("Waiting for the Dexcom app"))
        case .noSession: String(localized: .sensors("The sensor isn't started"))
        case .isItYours: String(localized: .sensors("Is this your sensor?"))
        case .calibration: String(localized: .sensors("The sensor asks for a calibration"))
        case .temporary, .noNumber: String(localized: .sensors("The sensor has no value now"))
        case .sensorError: String(localized: .sensors("The sensor reports an error"))
        case .refused: String(localized: .sensors("The sensor turned Sukrara away"))
        case .wrongPin: String(localized: .sensors("The pairing wasn't finished"))
        case .unreadable: String(localized: .sensors("Your sensor has to be set up again"))
        }
    }

    static func line(_ sensor: OtherSensor) -> String {
        let isDexcom = sensor.family.isReadAlong
        return switch sensor.state {
        case .searching where isDexcom:
            String(
                localized: .sensors(
                    "It calls every five minutes, and Sukrara takes it once the Dexcom app is connected to it. Keep Sukrara open until then."
                ))
        case .searching:
            String(localized: .sensors("Keep Sukrara open and the iPhone near the sensor until it is found."))
        case .notFound where isDexcom:
            String(
                localized: .sensors(
                    "Does the Dexcom app on this iPhone show readings? Sukrara only finds a sensor that app is connected to."
                ))
        case .notFound:
            String(
                localized: .sensors(
                    "Another app or phone may still have it: it sends to one at a time. End it there and stay near it.")
            )
        case .found where isDexcom:
            String(localized: .sensors("The first reading comes with its next call, within five minutes."))
        case .found: String(localized: .sensors("The first reading comes within five minutes."))
        case .enterPin:
            String(
                localized: .sensors(
                    "iOS asks for it by itself, as a pairing request. The six digits are printed on the cap the sensor came in."
                ))
        case .waitsForApp:
            String(
                localized: .sensors(
                    "The sensor calls, but the Dexcom app doesn't answer it. Open the Dexcom app on this iPhone: without it the sensor says nothing to Sukrara."
                ))
        case .noSession where isDexcom:
            String(localized: .sensors("Start it in the Dexcom app. Readings then come here by themselves."))
        case .noSession: String(localized: .sensors("It was stopped, or never started."))
        case .isItYours(let start):
            String(
                localized: .sensors(
                    "The Dexcom app is connected to a sensor that started \(day(start)). Do you wear that one? Until you say so, nothing of it is shown and nothing rings."
                ))
        case .calibration where isDexcom:
            String(localized: .sensors("Until it gets one in the Dexcom app, it sends no readings."))
        case .calibration: String(localized: .sensors("Until it gets one, it sends no readings."))
        case .temporary, .noNumber:
            String(localized: .sensors("Readings come back by themselves. Use a meter until then."))
        case .sensorError:
            String(localized: .sensors("If it stays so, the maker's support can help. Use a meter until then."))
        case .refused, .unreadable: String(localized: .sensors("Set it up again. Its readings until now stay."))
        case .wrongPin:
            String(
                localized: .sensors(
                    "The PIN didn't match, or the question was closed. Set the sensor up again and type the six digits of its cap."
                ))
        }
    }

    private static func day(_ date: Date) -> String {
        date.formatted(.dateTime.weekday(.wide).day().month().hour().minute().locale(AppLanguage.current.locale))
    }
}
