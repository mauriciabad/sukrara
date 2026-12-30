// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.util.concurrent

/** The iPhone's network has times of its own (Swift's `UploadWeb`): what the shared files ask for here says only how patient they are. */
enum class TimeUnit(internal val seconds: Long) { SECONDS(1), MINUTES(60) }
