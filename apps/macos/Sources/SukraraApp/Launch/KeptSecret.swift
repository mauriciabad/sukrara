// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare

/// A source's secret the app hands over with its settings (Nightscout's token, Juggluco's API secret), read from the
/// Keychain at launch and kept as the windows change it. A Keychain that won't be read (locked at login, access denied)
/// is no empty secret (#353): `unreadable` says so, and it is read again after 5 s, doubling to 5 min, and by `readNow`.
final class KeptSecret {
    private(set) var value = ""
    private(set) var unreadable = false
    /// The Keychain gave it after all.
    var onRead: () -> Void = {}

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
        if unreadable { retry = Task { [weak self] in await self?.keepTrying() } }
    }

    deinit { retry?.cancel() }

    /// The person entered or removed it.
    func set(_ new: String) {
        value = new
        done()
    }

    /// Try Again, the network back, the Mac awake: now instead of after the wait.
    func readNow() {
        guard unreadable else { return }
        load()
        guard !unreadable else { return }
        done()
        onRead()
    }

    private func load() {
        do {
            value = try read()
            unreadable = false
        } catch {
            unreadable = true
        }
    }

    private func done() {
        unreadable = false
        retry?.cancel()
        retry = nil
    }

    private func keepTrying() async {
        var attempt = 0
        while unreadable {
            do { try await sleep(FollowerRuntime.keychainBackoff.delay(attempt: attempt, jitter: 1)) } catch { return }
            attempt += 1
            readNow()
        }
    }
}
