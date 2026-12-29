// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if HEALTHKIT_YES
    import HealthKit
    import UIKit

    /// The iPhone's own Health store. Sukrara only writes: it reads nothing in there, and never asks to.
    final class AppleHealth: HealthStoring {
        /// This build may ask for Health (SUKRARA_HEALTHKIT in Config/App.xcconfig).
        static var isBuiltIn: Bool { Bundle.main.object(forInfoDictionaryKey: "SukraraHealthKit") as? String == "YES" }

        private nonisolated static let store = HKHealthStore()

        var isThere: Bool { HKHealthStore.isHealthDataAvailable() }
        var isLocked: Bool { !UIApplication.shared.isProtectedDataAvailable }

        func allowed() async -> Set<HealthKind> { await Self.asked() }

        /// Away from the main actor: Health answers from a process of its own.
        @concurrent private nonisolated static func asked() async -> Set<HealthKind> {
            guard HKHealthStore.isHealthDataAvailable() else { return [] }
            return Set(HealthKind.allCases.filter { store.authorizationStatus(for: $0.type) == .sharingAuthorized })
        }

        func ask() async {
            // what the person answered is asked of Health afterwards (`allowed`)
            try? await Self.store.requestAuthorization(
                toShare: Set(HealthKind.allCases.map { $0.type as HKSampleType }), read: [])
        }

        func save(_ records: [HealthRecord]) async throws(HealthRefusal) {
            do { try await Self.write(records) } catch { throw Self.refusal(error) }
        }

        @concurrent private nonisolated static func write(_ records: [HealthRecord]) async throws {
            try await store.save(records.map(sample))
        }

        func delete(_ ids: [String], of kind: HealthKind) async throws(HealthRefusal) {
            do {
                _ = try await Self.store.deleteObjects(
                    of: kind.type,
                    predicate: HKQuery.predicateForObjects(
                        withMetadataKey: HKMetadataKeySyncIdentifier, allowedValues: ids))
            } catch HKError.errorNoData, HKError.errorInvalidArgument {
                // the person deleted them there already
            } catch { throw Self.refusal(error) }
        }

        private nonisolated static func refusal(_ error: any Error) -> HealthRefusal {
            switch (error as? HKError)?.code {
            case .errorAuthorizationDenied, .errorAuthorizationNotDetermined: .notAllowed
            case .errorDatabaseInaccessible: .locked
            case .errorHealthDataRestricted, .errorHealthDataUnavailable: .blocked
            default: .failed((error as NSError).code)
            }
        }

        private nonisolated static func sample(_ record: HealthRecord) -> HKQuantitySample {
            var about: [String: Any] = [
                HKMetadataKeySyncIdentifier: record.id, HKMetadataKeySyncVersion: NSNumber(value: record.version),
                HKMetadataKeyTimeZone: TimeZone.current.identifier,
            ]
            if record.kind == .insulin {
                let reason = record.isBasal ? HKInsulinDeliveryReason.basal : .bolus
                about[HKMetadataKeyInsulinDeliveryReason] = NSNumber(value: reason.rawValue)
            }
            if record.isTyped { about[HKMetadataKeyWasUserEntered] = true }
            return HKQuantitySample(
                type: record.kind.type, quantity: HKQuantity(unit: record.kind.unit, doubleValue: record.amount),
                start: record.at, end: record.at, device: record.isOwnSensors ? libre3 : nil, metadata: about)
        }

        private nonisolated static let libre3 = HKDevice(
            name: "FreeStyle Libre 3", manufacturer: "Abbott", model: "FreeStyle Libre 3", hardwareVersion: nil,
            firmwareVersion: nil, softwareVersion: nil, localIdentifier: nil, udiDeviceIdentifier: nil)
    }

    extension HealthKind {
        nonisolated fileprivate var type: HKQuantityType {
            switch self {
            case .glucose: HKQuantityType(.bloodGlucose)
            case .insulin: HKQuantityType(.insulinDelivery)
            case .carbs: HKQuantityType(.dietaryCarbohydrates)
            }
        }

        nonisolated fileprivate var unit: HKUnit {
            switch self {
            case .glucose: .gramUnit(with: .milli).unitDivided(by: .literUnit(with: .deci))
            case .insulin: .internationalUnit()
            case .carbs: .gram()
            }
        }
    }
#endif
