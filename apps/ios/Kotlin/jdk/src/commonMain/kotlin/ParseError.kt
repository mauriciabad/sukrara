// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.time.format

import java.time.DateTimeException

/** A text that isn't the date or time it should be. */
class DateTimeParseException(message: String) : DateTimeException(message)
