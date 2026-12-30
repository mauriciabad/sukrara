// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package app.mauri.sukrara.integrations.nightscout

import app.mauri.sukrara.jdk.formatted
import java.util.Locale
import java.util.TreeSet
import kotlin.reflect.KClass

// What the JVM's Kotlin has by itself; the files of this package find these instead.
internal object Charsets {
    val UTF_8 = this
    val US_ASCII = this
}

internal fun String.toByteArray(charset: Charsets = Charsets): ByteArray = encodeToByteArray()

internal fun String.format(vararg args: Any?): String = formatted(this, Locale.ROOT, args)

internal val Any.javaClass: KClass<*> get() = this::class

internal fun <T : Comparable<T>> Iterable<T>.toSortedSet(): TreeSet<T> = TreeSet(toList())
