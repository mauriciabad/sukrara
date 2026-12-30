// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

/**
 * The [key] for what a link sends to Sukrara's watch app. Without one the payload still goes (the glucose never waits for it), and the log
 * and the link's page say what doesn't work meanwhile; each payload asks again.
 */
internal class PushedKey(
    /** null = this link has none to give, and nothing is said. */
    private val key: WatchKey?,
    private val log: (String) -> Unit,
    /** Whether there was none, each time it was asked for: the page's line. */
    private val keyless: (Boolean) -> Unit,
) {
    /** What was last said of it in the log: said once, not at every reading. */
    @Volatile private var trouble: String? = null

    suspend fun hex(): String? {
        val k = key ?: return null
        val made = k.get()
        val now = k.error.takeIf { made == null }
        if (now != trouble) {
            trouble = now
            log(if (now == null) "the watch's key is there again" else "no key for the watch ($now): it can't log or mute here")
        }
        keyless(made == null)
        return made?.let(WatchKey::hex)
    }
}
