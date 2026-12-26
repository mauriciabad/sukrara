// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/**
 * The apps that put this phone's notifications on a watch and leave the ongoing ones out, so a watch gets Sukrara's alerts only
 * with *Separate alert notifications* (docs/36 §15). One is here only where that is known from its source or its maker's
 * documentation. What of this phone they are looked for with: `:feature:settings`' manifest (`<queries>`).
 */
object WatchApps {
    /** Android's own way to a Wear OS watch, and Samsung's: Wear OS, Pixel Watch, Galaxy Wearable. */
    val BRIDGES: List<String> =
        listOf(
            "com.google.android.wearable.app",
            "com.google.android.apps.wear.companion",
            "com.samsung.android.app.watchmanager",
        )

    /**
     * Those that read every notification themselves (*notification access*) and send it on by rules of their own: a changed one is
     * a new one and buzzes, *alert only once* or not (`:monitor` `WatchReaders`).
     */
    val READERS: List<String> =
        listOf(
            // Pebble's own app; Gravel, the same without Google's services; microPebble, on the same library
            "coredevices.coreapp",
            "com.anopticlabs.gravel",
            "com.matejdro.micropebble",
            // Gadgetbridge (Pebble, Amazfit, Bangle.js and many more), its nightly builds and Bangle.js's own
            "nodomain.freeyourgadget.gadgetbridge",
            "nodomain.freeyourgadget.gadgetbridge.nightly",
            "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble",
            "com.espruino.gadgetbridge.banglejs",
        )

    val ALL: List<String> = BRIDGES + READERS
}
