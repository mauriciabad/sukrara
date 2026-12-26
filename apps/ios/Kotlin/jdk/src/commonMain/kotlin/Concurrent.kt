// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.jdk

import platform.Foundation.NSRecursiveLock

/** One for all: what the shared files guard with it takes no time. */
val lock = NSRecursiveLock()

/** The JVM's `synchronized`, which Kotlin for Apple lacks; a package that uses it finds it by a line in :core. */
inline fun <R> locked(block: () -> R): R {
    lock.lock()
    return try {
        block()
    } finally {
        lock.unlock()
    }
}
