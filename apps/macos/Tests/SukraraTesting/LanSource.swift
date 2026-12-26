// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

extension JugglucoLanSource {
    /// Juggluco read into the stores given, whoever's it is (the tests that are about one person).
    public init(
        http: any LanHTTP, store: any ReadingsStoring, clock: any TimeSource,
        interfaces: @escaping @Sendable () -> [LanInterface] = { [] },
        sleep: @escaping @Sendable (Double) async throws -> Void, treatmentLog: JSONFileStore<TreatmentLog>? = nil,
        history: JSONFileStore<FillMemory>? = nil,
        pause: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) }
    ) {
        self.init(
            http: http, open: { _ in LanHistory(readings: store, log: treatmentLog, fill: history) }, kept: nil,
            people: nil, clock: clock, interfaces: interfaces, sleep: sleep, pause: pause)
    }
}
