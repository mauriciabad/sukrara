// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.util.concurrent

/** An ordinary map: the shared files that name it are only ever used by one thread at a time here (`PenBook`). */
class ConcurrentHashMap<K, V> private constructor(private val of: HashMap<K, V>) : MutableMap<K, V> by of {
    constructor() : this(HashMap())
}
