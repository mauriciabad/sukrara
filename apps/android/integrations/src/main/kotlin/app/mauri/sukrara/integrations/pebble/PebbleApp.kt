// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.integrations.garmin.WatchProfile

/**
 * Sukrara's Pebble apps, contracts/watchface/payload/pebble.json (PebbleAppsTest holds them to it): the watch knows each by
 * its UUID, and a write is taken only from one of these.
 */
enum class PebbleApp(
    val key: String,
    val id: String,
    /** The UUID of a build handed out as a file: treated the same. */
    val test: String,
    /** The payload it gets; null = the plugin, which fetches the face's from the local server. */
    val profile: WatchProfile?,
    /** It writes entries, undos and mutes, and gets the signing key with its payload. */
    val logs: Boolean,
) {
    App(
        "app",
        id = "601e0ba4-8456-43ff-b8ba-82cc88729b29",
        test = "5f125102-a191-45a0-83b2-fff945cbfd3e",
        profile = WatchProfile.App,
        logs = true,
    ),
    Hills(
        "hills",
        id = "b852af2f-932f-4709-be04-fd8b639f22f5",
        test = "412a23bc-5c88-44ab-9e41-c196b837ef6d",
        profile = WatchProfile.Face,
        logs = false,
    ),
    Tilt(
        "tilt",
        id = "afff6ddf-1689-478f-8203-6d0d63b6844b",
        test = "52d118db-11db-4e5c-b5cf-5721c64c2181",
        profile = WatchProfile.Face,
        logs = false,
    ),
    Plugin(
        "plugin",
        id = "44993526-5aa9-43bd-a0a3-060cafb80a91",
        test = "38b0dda4-3896-49c9-8306-3f46ff6fbce0",
        profile = null,
        logs = false,
    ),
    ;

    companion object {
        /** The app a message with the UUID [id] is from, public or test; null = not Sukrara's: nothing of it is read. */
        fun of(
            id: String,
        ): PebbleApp? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.test.equals(id, ignoreCase = true) }
    }
}
