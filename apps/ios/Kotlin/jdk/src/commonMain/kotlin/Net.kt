// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.io

/** What the network says on the JVM: the shared files tell these apart (`UserErrors`), and the iPhone's network throws them. */
open class IOException(message: String? = null) : Exception(message)

open class InterruptedIOException(message: String? = null) : IOException(message)
