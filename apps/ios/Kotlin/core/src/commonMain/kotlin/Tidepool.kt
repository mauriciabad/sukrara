// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package app.mauri.sukrara.integrations.tidepool

import app.mauri.sukrara.jdk.formatted
import java.util.Locale
import kotlin.reflect.KClass

// What the JVM's Kotlin has by itself; the files of this package find these instead.
internal typealias Math = java.lang.Math

internal fun String.toByteArray(): ByteArray = encodeToByteArray()

internal fun String.format(vararg args: Any?): String = formatted(this, Locale.ROOT, args)

internal val Any.javaClass: KClass<*> get() = this::class
