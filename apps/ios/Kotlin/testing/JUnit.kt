// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "ktlint:standard:filename")

package org.junit

import kotlin.math.abs
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue as holds
import kotlin.test.assertEquals as same

// Android's own tests of the files that the iPhone runs too, run for Apple as they are: what they ask of JUnit.

typealias Test = kotlin.test.Test

annotation class Rule

object Assert {
    fun assertEquals(expected: Any?, actual: Any?) = same(expected, actual)

    fun assertEquals(expected: Long, actual: Long) = same(expected, actual)

    fun assertEquals(message: String, expected: Any?, actual: Any?) = same(expected, actual, message)

    fun assertEquals(message: String, expected: Long, actual: Long) = same(expected, actual, message)

    fun assertEquals(expected: Double, actual: Double, delta: Double) = holds(abs(expected - actual) <= delta, "$expected, not $actual")

    fun assertEquals(message: String, expected: Double, actual: Double, delta: Double) =
        holds(abs(expected - actual) <= delta, "$message: $expected, not $actual")

    fun assertArrayEquals(expected: ByteArray?, actual: ByteArray?) = assertContentEquals(expected, actual)

    fun assertArrayEquals(message: String, expected: ByteArray?, actual: ByteArray?) = assertContentEquals(expected, actual, message)

    fun assertTrue(actual: Boolean) = holds(actual)

    fun assertTrue(message: String, actual: Boolean) = holds(actual, message)

    fun assertFalse(actual: Boolean) = holds(!actual)

    fun assertFalse(message: String, actual: Boolean) = holds(!actual, message)

    fun assertNull(actual: Any?) = same(null, actual)

    fun assertNull(message: String, actual: Any?) = same(null, actual, message)

    fun assertNotNull(actual: Any?) = holds(actual != null)

    fun assertNotNull(message: String, actual: Any?) = holds(actual != null, message)

    fun fail(message: String? = null): Nothing = kotlin.test.fail(message)
}
