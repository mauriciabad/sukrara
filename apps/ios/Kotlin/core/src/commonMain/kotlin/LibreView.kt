// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.integrations.libreview

import app.mauri.sukrara.jdk.formatted
import app.mauri.sukrara.jdk.locked
import java.util.Locale

// What the JVM's Kotlin has by itself; the files of this package find these instead.
@Suppress("UNUSED_PARAMETER")
internal inline fun <R> synchronized(on: Any, block: () -> R): R = locked(block)

internal fun String.format(vararg args: Any?): String = formatted(this, Locale.ROOT, args)

internal fun String.format(locale: Locale, vararg args: Any?): String = formatted(this, locale, args)
