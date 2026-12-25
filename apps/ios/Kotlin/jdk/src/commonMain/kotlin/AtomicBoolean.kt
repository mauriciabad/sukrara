// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.util.concurrent.atomic

import kotlin.concurrent.AtomicInt

class AtomicBoolean(v: Boolean = false) {
    private val of = AtomicInt(if (v) 1 else 0)

    fun get(): Boolean = of.value == 1

    fun set(v: Boolean) {
        of.value = if (v) 1 else 0
    }

    fun getAndSet(v: Boolean): Boolean = of.getAndSet(if (v) 1 else 0) == 1

    fun compareAndSet(expected: Boolean, v: Boolean): Boolean = of.compareAndSet(if (expected) 1 else 0, if (v) 1 else 0)
}
