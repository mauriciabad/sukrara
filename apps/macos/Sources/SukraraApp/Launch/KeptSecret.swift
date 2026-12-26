// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// A source's secret the app hands over with its settings (Nightscout's token, Juggluco's API secret), read from the
/// Keychain at launch and kept as the windows change it. A Keychain that won't be read (locked at login, access denied)
/// is no empty secret (#353): `unreadable` says so. It is read again after 5 s, doubling to 5 min, and by `readNow`; once
/// the person refused it (`refused`) only when they ask, or at the next start.
final class KeptSecret {
    private(set) var value = ""
    private(set) var unreadable = false
    /// Unreadable because the person said no when macOS asked.
    private(set) var refused = false
    /// The Keychain gave it after all, or the person refused it.
    var onChange: () -> Void = {}

    private let read: () throws -> String
    private let sleep: @Sendable (Double) async throws -> Void
    private var retry: Task<Void, Never>?

    init(
        sleep: @escaping @Sendable (Double) async throws -> Void = { try await Task.sleep(for: .seconds($0)) },
        read: @escaping () throws -> String
    ) {
        self.sleep = sleep
        self.read = read
        load()
        tryAgainLater()
    }

    deinit { retry?.cancel() }

    /// The person entered or removed it.
    func set(_ new: String) {
        value = new
        unreadable = false
        refused = false
        tryAgainLater()
    }

    /// Try Again (`byPerson`), the network back, the Mac awake: now instead of after the wait.
    func readNow(byPerson: Bool) {
        guard unreadable, byPerson || !refused else { return }
        let was = refused
        load()
        tryAgainLater()
        if !unreadable || refused != was { onChange() }
    }

    private func load() {
        do {
            value = try read()
            unreadable = false
            refused = false
        } catch {
            unreadable = true
            refused = KeychainError.isRefusal(error)
        }
    }

    /// Read again by itself while that can help: not once it is read, nor after a refusal.
    private func tryAgainLater() {
        guard unreadable, !refused else {
            retry?.cancel()
            retry = nil
            return
        }
        guard retry == nil else { return }
        retry = Task { [weak self, sleep] in
            var attempt = 0
            while !Task.isCancelled {
                do { try await sleep(FollowerRuntime.keychainBackoff.delay(attempt: attempt, jitter: 1)) } catch {
                    return
                }
                attempt += 1
                guard !Task.isCancelled, let self else { return }
                self.readNow(byPerson: false)
            }
        }
    }
}
