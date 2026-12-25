// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol.testing

import app.mauri.sukrara.protocol.SignedEvent

/** Messages as somebody else could send them, for the tests of every place that reads one. */
object OutsideMessages {
    /**
     * [event]'s JSON with one more field, which nobody reads: a value as deep as makes the whole [size] characters long
     * (objects, or [arrays]).
     */
    fun deep(event: SignedEvent, size: Int, arrays: Boolean = false): String {
        val (open, close) = if (arrays) "[" to "]" else "{\"a\":" to "}"
        val head = event.toJson().dropLast(1) + ",\"more\":"
        val levels = (size - head.length - 2) / (open.length + close.length)
        return head + open.repeat(levels) + "0" + close.repeat(levels) + "}"
    }

    /**
     * Runs [block] on a thread with the stack a phone gives those that read messages: Android's `HandlerThread` (both
     * sides of the Bluetooth link) and the coroutines' workers (relays) ask for no size of their own and get its
     * default, 1 MB. What [block] throws, this throws.
     */
    fun onAPhonesThread(block: () -> Unit) {
        var failed: Throwable? = null
        val run =
            Runnable {
                try {
                    block()
                } catch (e: Throwable) {
                    failed = e
                }
            }
        Thread(null, run, "phone", PHONE_STACK).apply {
            start()
            join()
        }
        failed?.let { throw it }
    }

    private const val PHONE_STACK = 1L shl 20
}
