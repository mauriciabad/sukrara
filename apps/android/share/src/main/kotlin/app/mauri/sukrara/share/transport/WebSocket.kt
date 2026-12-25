// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.transport

/** What a relay socket reports. Delivered on any thread; the pool hands it to its own dispatcher. */
sealed interface SocketEvent {
    data class Message(val text: String) : SocketEvent

    /** The socket is gone (closed by either side or failed); [reason] is for the status line, never user data. */
    data class Closed(val reason: String) : SocketEvent
}

/** One text WebSocket. [send] returns false when the socket can't take it (closed or its queue is full). */
interface RelaySocket {
    fun send(text: String): Boolean

    fun cancel()
}

/** Opens relay sockets. Production: [OkHttpWebSockets]; tests: a fake that never touches the network. */
fun interface WebSocketFactory {
    fun connect(url: String, onEvent: (SocketEvent) -> Unit): RelaySocket
}
