// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.core.model

import app.mauri.sukrara.jdk.formatted
import java.util.Locale

// What the JVM's Kotlin has by itself; the files of this package find these instead.

/** GlucoseUnit.kt names it without an import: it runs inside Android's System UI, whose restart every change of it asks for. */
internal typealias Math = java.lang.Math

internal fun String.format(vararg args: Any?): String = formatted(this, Locale.getDefault(), args)

internal fun String.Companion.format(
    locale: Locale,
    form: String,
    vararg args: Any?,
): String = formatted(form, locale, args)
