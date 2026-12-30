// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package javax.net.ssl

import java.io.IOException

class SSLException(message: String? = null, override val cause: Throwable? = null) : IOException(message)
