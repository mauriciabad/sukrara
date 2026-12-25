// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package org.robolectric.annotation

annotation class Config(val sdk: IntArray = [], val qualifiers: String = "")

annotation class GraphicsMode(val value: Mode) {
    enum class Mode { NATIVE, LEGACY }
}
