// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

/** The release build's: no argument changes them. */
fun serversOf(@Suppress("UNUSED_PARAMETER") args: Array<String>): Servers = RealServers

/** Nor does any argument make up a world. */
fun stageOf(@Suppress("UNUSED_PARAMETER") args: Array<String>): Stage? = null
