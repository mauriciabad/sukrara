// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.text

import java.util.Locale
import java.util.point

class DecimalFormatSymbols private constructor(val decimalSeparator: Char) {
    companion object {
        fun getInstance(locale: Locale) = DecimalFormatSymbols(locale.point())
    }
}
