// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.net

import java.io.IOException

class UnknownHostException(message: String? = null) : IOException(message)

open class SocketException(message: String? = null) : IOException(message)

class ConnectException(message: String? = null) : SocketException(message)

class NoRouteToHostException(message: String? = null) : SocketException(message)
