// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.transport

/**
 * The network came back: the relays reconnect now instead of waiting out their backoff. The engines open a watch
 * while they run (the wearer's sharing, the follower's connection) and close it when they stop, so nothing stays
 * registered for a sharing that ended.
 */
fun interface NetworkWatch {
    /** Calls [onAvailable] whenever a new default network is up, until the returned handle is closed (idempotent). */
    fun watch(onAvailable: () -> Unit): AutoCloseable

    companion object {
        /** No network news (tests). */
        val None = NetworkWatch { AutoCloseable {} }
    }
}
