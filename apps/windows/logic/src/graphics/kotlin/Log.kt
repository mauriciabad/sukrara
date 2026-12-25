// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package android.util

object Log {
    fun w(tag: String, line: String, e: Throwable? = null) = System.err.println("$tag $line ${e?.javaClass?.simpleName.orEmpty()}").let { 0 }

    fun e(tag: String, line: String, e: Throwable? = null) = w(tag, line, e)
}
