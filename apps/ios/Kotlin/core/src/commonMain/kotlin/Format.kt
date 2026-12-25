// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.core.model

import app.mauri.sukrara.jdk.formatted
import java.util.Locale

// Only the JVM's Kotlin has `format`; the files of this package find this one instead.
internal fun String.format(vararg args: Any?): String = formatted(this, Locale.getDefault(), args)

internal fun String.Companion.format(
    locale: Locale,
    form: String,
    vararg args: Any?,
): String = formatted(form, locale, args)
