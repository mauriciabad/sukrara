// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

import org.robolectric.pluginapi.TestEnvironmentLifecyclePlugin

/**
 * Keeps a database query from freezing the test process on a Mac (robolectric/robolectric#11966, open).
 *
 * A query's answer over 16 KB makes Robolectric's native SQLite call macOS's `tmpfile()`, which blocks every signal of
 * the whole process for a moment. Two threads doing it at once can leave them blocked, and Java needs them to stop its
 * threads: the next garbage collection freezes the process at 100 % CPU, in whichever test comes later, and only KILL
 * ends it. With a window of 16 KB the answer comes in more pieces and `tmpfile()` is never called; a single row over
 * 16 KB throws `SQLiteBlobTooBigException` on a Mac.
 *
 * Robolectric finds this class by META-INF/services and runs it before each test. Linux (CI) keeps Android's own size.
 * Remove it with the first Robolectric whose Mac libraries don't call `tmpfile()`.
 */
class RobolectricOnMac : TestEnvironmentLifecyclePlugin {
    override fun onSetupApplicationState() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac")) return
        Class
            .forName("android.database.CursorWindow")
            .getDeclaredField("sCursorWindowSize")
            .apply { isAccessible = true }
            .setInt(null, WINDOW_BYTES)
    }

    private companion object {
        /** What a CursorWindow holds before it asks for shared memory (CursorWindow.cpp `kInlineSize`). */
        const val WINDOW_BYTES = 16 * 1024
    }
}
