// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

/** In place of Sukrara's own, which reads the stored settings (build.gradle.kts): for its guide and its example day, which this app never shows. */
internal object GraphSettings {
    @Suppress("UNUSED_PARAMETER")
    fun pumpMarks(
        marks: MarkShow,
        pump: Boolean,
    ): MarkShow = marks
}
