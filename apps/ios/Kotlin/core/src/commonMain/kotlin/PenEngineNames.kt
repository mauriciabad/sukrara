// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.pen.engine

import java.util.TreeMap

internal typealias Math = java.lang.Math

internal fun <K : Comparable<K>, V> sortedMapOf(): TreeMap<K, V> = TreeMap()

internal fun <T> MutableList<T>.replaceAll(change: (T) -> T) {
    for (i in indices) this[i] = change(this[i])
}
