// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

/** A file of `<repo>/contracts` as text, by its path there; fails clearly when it is missing. */
expect fun contractText(path: String): String

/** The names of the files in a folder of `<repo>/contracts`, sorted. */
expect fun contractNames(dir: String): List<String>
