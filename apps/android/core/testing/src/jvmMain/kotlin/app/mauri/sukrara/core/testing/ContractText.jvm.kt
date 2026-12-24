// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

actual fun contractText(path: String): String = Contracts.file(path).readText()

actual fun contractNames(dir: String): List<String> =
    Contracts.root
        .resolve(dir)
        .list()
        .orEmpty()
        .sorted()
