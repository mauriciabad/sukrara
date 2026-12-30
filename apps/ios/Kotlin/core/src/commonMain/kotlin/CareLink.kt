// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package app.mauri.sukrara.core.data.carelink

import java.net.URLEncoder

// What the JVM's Kotlin has by itself; the files of this package find these instead.
internal typealias Math = java.lang.Math

internal enum class Charsets { UTF_8, US_ASCII }

internal fun String.toByteArray(charset: Charsets): ByteArray = encodeToByteArray()

internal fun URLEncoder.encode(s: String, charset: Charsets): String = encode(s, "UTF-8")

internal fun <K : Comparable<K>, V> Map<K, V>.toSortedMap(): Map<K, V> = entries.sortedBy { it.key }.associate { it.key to it.value }

internal fun <K, V : Any> HashMap<K, V>.putIfAbsent(key: K, value: V): V? = this[key].also { if (it == null) this[key] = value }
