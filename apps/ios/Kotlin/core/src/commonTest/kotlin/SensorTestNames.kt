// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package app.mauri.sukrara.sensor.brand

// What the JVM's Kotlin has by itself; Android's fakes of this package find these instead.

internal typealias Runnable = kotlinx.coroutines.Runnable

internal object Charsets {
    val US_ASCII = this
}

internal fun String.toByteArray(charset: Charsets): ByteArray = encodeToByteArray()
