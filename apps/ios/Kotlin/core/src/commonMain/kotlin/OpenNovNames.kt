// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "ktlint:standard:filename")

package app.mauri.sukrara.pen.opennov

import app.mauri.sukrara.jdk.formatted
import java.util.Locale

internal typealias System = java.lang.System

internal typealias ThreadLocal<T> = java.lang.ThreadLocal<T>

internal typealias Integer = java.lang.Integer

internal object Charsets {
    object Latin1

    val ISO_8859_1 = Latin1
}

/** Latin-1: a byte is its character. */
@Suppress("UNUSED_PARAMETER", "TestFunctionName", "ktlint:standard:function-naming")
internal fun String(
    bytes: ByteArray,
    charset: Charsets.Latin1,
): String = CharArray(bytes.size) { (bytes[it].toInt() and 0xFF).toChar() }.concatToString()

internal fun String.format(vararg args: Any?): String = formatted(this, Locale.ROOT, args)
