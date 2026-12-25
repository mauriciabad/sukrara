// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol

import kotlinx.serialization.json.JsonElement

/**
 * Reads a message anybody may have sent (a relay's, a nearby phone's) before a word of it is trusted. Its size and depth
 * are bounded here, by what our own messages need, so whatever goes through the element afterwards (reading, comparing,
 * writing it) stays small on any thread's stack.
 */
object WireReader {
    /** The longest message read, in characters: a relay's. Ours are a few KB; a nearby phone's end at 256 KiB (`BleFraming`). */
    const val MAX_CHARS = 1 shl 20

    /**
     * The deepest one, arrays and objects together. An event in its message takes 4, an offer to pair nearby 5, the
     * deepest thing an event holds (the mirrored settings) 6.
     */
    const val MAX_DEPTH = 32

    /** null for anything that isn't JSON within the bounds. */
    fun read(text: String): JsonElement? =
        if (text.length > MAX_CHARS) null else orNull { WireJson.parseToJsonElement(text) }

    /**
     * [read], null when the message isn't what it should be. Only that: an error of the thread's or the memory's is for
     * the one who asked, who drops the message and notes it (`:share` `fromOutside`).
     */
    internal inline fun <T> orNull(read: () -> T): T? =
        try {
            read()
        } catch (_: RuntimeException) {
            null
        }
}
