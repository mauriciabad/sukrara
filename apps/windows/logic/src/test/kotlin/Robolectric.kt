// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("ktlint", "PackageDirectoryMismatch")

package org.robolectric

import android.content.Context
import android.content.res.Resources
import org.junit.runners.BlockJUnit4ClassRunner
import java.io.File
import java.util.Locale

/** Stands in for Robolectric, so Android's own card tests run here unchanged over the desktop's drawing. */
class RobolectricTestRunner(c: Class<*>) : BlockJUnit4ClassRunner(c)

object RuntimeEnvironment {
    private val android = File(System.getProperty("sukrara.contracts"), "../apps/android")
    private val app by lazy {
        val res = listOf("core/graph", "core/designsystem", "monitor").map { File(android, "$it/src/main/res") }
        Context(Resources(res, File(android, "core/graph/src/main/assets"), Locale.ENGLISH))
    }

    fun getApplication() = app
}
